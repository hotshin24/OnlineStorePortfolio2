// 브라우저·DB 없이 실제 session.ts를 실행한다. 문서 종료 때의 통신은 대역이다.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const root = path.resolve(__dirname, '..');
const ts = require(path.join(root, 'customer/node_modules/typescript'));
const file = path.join(root, 'customer/src/components/layout/session.ts');
const source = fs.readFileSync(file, 'utf8');
const token = `header.${Buffer.from(JSON.stringify({ sub: 'member-a' })).toString('base64url')}.signature`;
function load(source, fetch) {
  const exports = {};
  const mocks = {
    react: {}, '@/lib/aiRun': { clearAiStorage() {} },
    '@/lib/channel': { channelFromUserAgent: () => 'PC' },
    '@/lib/paying': { keepPayingFor() {} }, '@/lib/socialWindow': { inSocialWindow: () => false },
    './bag': { clearBag() {} },
  };
  vm.runInNewContext(ts.transpileModule(source + '\nexport { refresh };', {
    compilerOptions: { module: ts.ModuleKind.CommonJS },
  }).outputText, {
    exports, require: name => mocks[name], fetch,
    navigator: { userAgent: 'test' }, localStorage: { getItem: () => null, setItem() {} },
    atob, setTimeout: fn => { fn(); return 0; },
    window: { addEventListener() {} }, document: { addEventListener() {} },
  });
  return exports;
}
const ok = () => ({ ok: true, json: async () => ({ accessToken: token }) });
async function navigation(source) {
  let finish, unload, cookie = 'original';
  const session = load(source, async (url, options) => {
    assert.equal(url, '/api/members/token/refresh');
    assert.equal(options.credentials, 'same-origin');
    // 서버의 회전은 끝났으나, Set-Cookie 응답은 아직 도착하지 않은 상태.
    return new Promise((resolve, reject) => {
      unload = () => { if (!options.keepalive) reject(new Error('document unloaded')); };
      finish = () => { if (options.keepalive) { cookie = 'rotated'; resolve(ok()); } };
    });
  });
  const pending = session.refresh(true);
  unload(); finish(); await pending;
  return { session, cookie };
}
(async () => {
  // 같은 종료 순서에서 변경 전은 새 쿠키를 잃고 변경 후는 응답을 끝낸다.
  const before = await navigation(source.replace('keepalive: true,', ''));
  assert.equal(before.cookie, 'original');
  assert.equal(before.session.accessToken(), null);
  const after = await navigation(source);
  assert.equal(after.cookie, 'rotated');
  assert.equal(after.session.accessToken(), token);
  let calls = 0;
  const retry = load(source, async () => ++calls === 1 ? { ok: false, status: 409 } : ok());
  await retry.refresh(true);
  assert.equal(calls, 2); assert.equal(retry.accessToken(), token);
  const rejected = load(source, async () => ({ ok: false, status: 401 }));
  await rejected.refresh(true); assert.equal(rejected.accessToken(), null);
  let finish;
  const logout = load(source, () => new Promise(resolve => { finish = resolve; }));
  const pending = logout.refresh(true);
  logout.signedOut(); finish(ok()); await pending;
  assert.equal(logout.accessToken(), null, '늦은 재발급 응답이 명시적 로그아웃을 되돌리면 안 됨');
  console.log('C32-063 통과: 문서 종료 통신 대역에서 변경 전 실패/후 통과, 409 재시도, 401, 로그아웃 경합');
})().catch(error => { console.error(error); process.exitCode = 1; });
