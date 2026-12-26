import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, writeFile, appendFile, rename } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { randomInt, randomUUID } from 'node:crypto';
import { freshNotification, unsubscribeLink, adminQuery } from '../../lib/identityLive.ts';
// 모두 임시 폴더의 합성 자료. 실제 코드·링크·로그인 파일을 읽지 않는다.
test('요청 전 로그 제외, 채널/수신처 일치, 불완전한 줄 완성 후 반환', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'c36-039-')), file = join(dir, 'fake.log');
  process.env.C36_FAKE_LOG = file;
  const code = String(randomInt(100000, 1000000));
  const line = (channel, suffix, value) => `[가짜 알림] ${channel} ****${suffix} ${value}\n`;
  await writeFile(file, line('EMAIL', 'test', String(randomInt(100000, 1000000))));
  const read = await freshNotification('EMAIL', 'new@test');
  await appendFile(file, line('SMS', 'test', code) + line('EMAIL', 'else', code));
  const pending = read();
  await appendFile(file, line('EMAIL', 'test', code).trimEnd());
  setTimeout(() => void appendFile(file, '\n'), 150);
  assert.equal(await pending, code);
});
test('로그 회전을 과거 코드 재사용 대신 실패로 처리', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'c36-039-')), file = join(dir, 'fake.log');
  process.env.C36_FAKE_LOG = file; await writeFile(file, 'old\n');
  const read = await freshNotification('SMS', '01000000000');
  await rename(file, join(dir, 'old.log')); await writeFile(file, 'new\n');
  await assert.rejects(read(), /교체\/축소/);
});
test('새 회원 광고만 선택하고 실제 발송 토큰 보존, 사유 헤더 전달, 본문 비노출', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'c36-039-')), module = join(dir, 'transport.mjs');
  const token = randomUUID();
  process.env.PREP_TRANSPORT = module;
  await writeFile(module, `
    export async function request(role, method, url, body, headers) {
      if (headers['X-Access-Reason'] !== 'CUSTOMER_INQUIRY') throw Error('wrong reason');
      if (url.endsWith('/fail')) return {status:403,body:${JSON.stringify(token)}};
      if (url.includes('/notification-sends?')) return {status:200,body:{items:[{MEMBER_NO: url.includes('memberNo=other') ? 'wrong' : 'new',NOTIFICATION_SEND_ID:1}]}};
      return {status:200,body:{attempts:[{TEMPLATE_VARIABLE_JSON:JSON.stringify({'수신거부링크':'http://localhost:3001/unsubscribe#token=${token}'})}]}};
    }
  `);
  assert.equal(await unsubscribeLink('new'), `/unsubscribe#token=${token}`);
  await assert.rejects(unsubscribeLink('other'), /회원 불일치/);
  await assert.rejects(adminQuery('GET', '/fail'), e => !e.message.includes(token) && e.message.includes('본문 비기록'));
});
