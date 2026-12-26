import { pathToFileURL } from 'node:url';
import { resolve } from 'node:path';
import { createInterface } from 'node:readline';

const env = process.env, origin = 'http://127.0.0.1:8402';
const need = (ok, text) => { if (!ok) throw Error(text); };
let input;
try {
  need(env.BACKEND_URL === origin && env.C36_TARGET_DB === 'shop_try', '환경: 8402/shop_try 명시 필요');
  const mode = process.argv[2];
  need(['F071', 'F075', 'F084', 'F068'].includes(mode), '환경: 기능 번호 필요');
  // 새 요청 이후의 가짜 업체 로그만 파이프로 받는다. 전체 로그·인증 파일을 읽지 않는다.
  function freshCode(channel, recipient) {
    need(recipient && recipient.length >= 4, '자료: 수신처 필요');
    input = createInterface({ input: process.stdin });
    return new Promise((resolveCode, reject) => {
      const timer = setTimeout(() => { input.close(); reject(Error('환경: 새 가짜 알림 코드 미수신')); }, 30000);
      input.on('line', line => {
        const match = line.match(/\[가짜 알림\] (EMAIL|SMS) \*{4}(\S+) (\d{6})\s*$/);
        if (match && match[1] === channel && match[2] === recipient.slice(-4)) {
          clearTimeout(timer); resolveCode(match[3]); input.close();
        }
      });
      input.on('close', () => { clearTimeout(timer); reject(Error('환경: 새 코드 없이 로그 스트림 종료')); });
    });
  }
  if (mode === 'F084') {
    // 비회원의 발급 쿠키를 같은 메모리 세션에서 접수까지 유지한다.
    const cookies = new Map();
    const q = async (method, path, body) => {
      const multipart = body instanceof FormData;
      const r = await fetch(origin + path, { method, redirect: 'error', signal: AbortSignal.timeout(30000),
        headers: { 'X-Sales-Channel': 'PC', Cookie: [...cookies].map(([k,v]) => `${k}=${v}`).join('; '),
          ...(!multipart && body !== undefined ? { 'Content-Type': 'application/json' } : {}) },
        body: body === undefined ? undefined : multipart ? body : JSON.stringify(body) });
      for (const value of r.headers.getSetCookie()) {
        const pair = value.split(';')[0], i = pair.indexOf('=');
        cookies.set(pair.slice(0, i), pair.slice(i + 1));
      }
      need(r.ok, `API: ${method} ${path} HTTP ${r.status}`);
      return r.status === 204 ? null : r.json();
    };
    need(/^01\d{8,9}$/.test(env.C36_GUEST_MOBILE || ''), '자료: 전용 C36_GUEST_MOBILE 필요');
    const options = await q('GET', '/api/inquiries/guest/options');
    need(options.types.some(t => t.code === env.C36_GUEST_TYPE), '자료: 현재 비회원 문의 유형 필요');
    const pending = freshCode('SMS', env.C36_GUEST_MOBILE); pending.catch(() => {});
    const issued = await q('POST', '/api/inquiries/guest/codes', { purpose: 'SUBMIT', mobile: env.C36_GUEST_MOBILE });
    const form = new FormData();
    form.set('inquiry', new Blob([JSON.stringify({ type: env.C36_GUEST_TYPE, title: 'C36-037 비회원 문의 확인',
      body: '버려도 되는 사본에서 인증 성공 후 문의 접수 확인', name: '시험고객', mobile: env.C36_GUEST_MOBILE,
      agreementVersion: options.agreementVersion, codeId: issued.codeId, code: await pending })], { type: 'application/json' }), 'inquiry.json');
    const submitted = await q('POST', '/api/inquiries/guest', form);
    need(submitted.inquiryNo, 'API: 접수 번호 없음');
    console.log(JSON.stringify({ feature: mode, inquiryNo: submitted.inquiryNo }));
  } else {
    need(env.PREP_TRANSPORT, '환경: 1번 제공 PREP_TRANSPORT 필요');
    const transport = await import(pathToFileURL(resolve(env.PREP_TRANSPORT)).href);
    const q = async (role, method, path, body) => {
      const r = await transport.request(role, method, origin + path, body);
      need(r.status >= 200 && r.status < 300, `API: ${method} ${path} HTTP ${r.status}`);
      return r.body;
    };
    if (mode === 'F071') {
      const base = '/api/members/me/employee', before = await q('member', 'GET', base);
      need(before.open && before.termsVer && !before.employee, '자료: 개방된 인증과 새 전용 회원 필요');
      need(env.C36_EMPLOYEE_TERMS_VER === before.termsVer, '자료: 읽고 동의한 약관 버전 필요');
      const pending = freshCode('EMAIL', env.EMPLOYEE_EMAIL); pending.catch(() => {});
      await q('member', 'POST', base + '/verification-code', { email: env.EMPLOYEE_EMAIL });
      await q('member', 'POST', base + '/verification', { code: await pending, agreed: true, termsVer: before.termsVer });
      const after = await q('member', 'GET', base);
      need(after.employee && !after.reviewing, '자료: 임직원 인증/심사 미완료');
      console.log('F071 EMPLOYEE_READY');
    } else if (mode === 'F075') {
      need(/^\d+$/.test(env.C36_SEND_ID || ''), '자료: 전용 광고 발송 C36_SEND_ID 필요');
      const detail = await q('admin', 'GET', `/api/admin/notification-sends/${env.C36_SEND_ID}`);
      const links = detail.attempts.flatMap(a => {
        const vars = typeof a.TEMPLATE_VARIABLE_JSON === 'string' ? JSON.parse(a.TEMPLATE_VARIABLE_JSON) : a.TEMPLATE_VARIABLE_JSON;
        return typeof vars?.['수신거부링크'] === 'string' ? [vars['수신거부링크']] : [];
      });
      need(links.length > 0, '자료: 수신거부 링크 없음');
      const link = new URL(links.at(-1));
      need(['http:', 'https:'].includes(link.protocol), '자료: 링크 형식 오류');
      // 원문은 stdout 파이프로 시험에만 전달. 파일/결과 글/CI 로그로 보내지 않는다.
      process.stdout.write(link.href);
    } else {
      const me = await q('member', 'GET', '/api/members/me');
      need(env.C36_EXPIRED_MEMBER_NO && me.memberNo === env.C36_EXPIRED_MEMBER_NO, '자료: 회원319의 공개 회원번호와 전용 세션 필요');
      const history = await q('member', 'GET', '/api/members/me/points/history?group=EXPIRED&size=50');
      need(history.items.length > 0, '자료: 만료 이력 없음; 만료 예정과 처리 완료는 다름');
      console.log(JSON.stringify({ feature: mode, memberNo: me.memberNo, expiredHistory: history.items }));
    }
  }
} catch {
  // 전송기/서버 예외 본문에는 민감값이 포함될 수 있어 출력하지 않는다.
  console.error('C36-037 차단: 환경·전용 자료·API 상태를 담당자가 확인 (본문 비기록)');
  process.exitCode = 1;
} finally { input?.close(); }
