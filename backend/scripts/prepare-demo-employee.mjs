// 1번이 실행: node s33/jobs/임직원_준비.mjs --company-email 데모주소@허용된회사도메인
// 기존 회원 재사용: --email 로그인주소 --password 비밀번호 --existing
// 파일·환경변수·DB를 읽지 않는다. 서버 설정과 회사 도메인은 기존 운영 승인값을 그대로 쓴다.
import { randomUUID } from 'node:crypto';
import { parseArgs } from 'node:util';

const { values: args } = parseArgs({ options: {
  'company-email': { type: 'string' }, email: { type: 'string' },
  password: { type: 'string' }, existing: { type: 'boolean', default: false },
  help: { type: 'boolean', default: false },
} });

if (args.help) {
  console.log('사용: node 임직원_준비.mjs --company-email 데모주소@허용된회사도메인 [--email 로그인주소 --password 비밀번호 --existing]');
  process.exit(0);
}
if (!args['company-email'] || !/^[a-z0-9._-]+@[a-z0-9.-]+\.[a-z0-9-]+$/.test(args['company-email'])) {
  throw new Error('실제 개인정보가 아닌, 이미 허용된 회사 도메인의 데모 이메일을 지정하세요.');
}
if (args.existing && (!args.email || !args.password)) throw new Error('기존 회원은 --email과 --password가 필요합니다.');

const base = 'http://127.0.0.1:8401';
const email = args.email ?? `demo-employee-${randomUUID().slice(0, 12)}@monowave.test`;
const password = args.password ?? 'DemoEmployee1234!';
const cookies = new Map();
let token;

async function api(path, body) {
  const headers = { 'X-Sales-Channel': 'PC' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  if (cookies.size) headers.Cookie = [...cookies].map(([k, v]) => `${k}=${v}`).join('; ');
  const r = await fetch(`${base}${path}`, {
    method: body === undefined ? 'GET' : 'POST', headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    redirect: 'error', signal: AbortSignal.timeout(15000),
  });
  for (const value of r.headers.getSetCookie()) {
    const pair = value.split(';', 1)[0];
    const at = pair.indexOf('=');
    cookies.set(pair.slice(0, at), pair.slice(at + 1));
  }
  if (!r.ok) {
    // 서버 본문에는 토큰이나 이메일이 들어갈 수 있어 출력하지 않는다.
    let code = '';
    try { const b = await r.json(); code = b.code ?? b.error?.code ?? ''; } catch {}
    throw new Error(`${path}: HTTP ${r.status()} ${String(code).replace(/[^A-Z0-9_]/g, '')}`);
  }
  return r.status === 204 ? undefined : r.json();
}

try {
  if (!args.existing) {
    const started = await api('/api/members/identity-verifications', { method: 'MOBILE_PHONE', purpose: 'JOIN' });
    const tx = encodeURIComponent(started.transactionNo);
    await api(`/api/members/identity-verifications/${tx}/demo-subject`, { subject: 'NEW_PERSON' });
    await api(`/api/members/identity-verifications/${tx}/complete`, {});
    const required = new Set(['TERMS_OF_SERVICE', 'PRIVACY_NOTICE', 'PRIVACY_USAGE_NOTICE']);
    const consents = ['TERMS_OF_SERVICE', 'PRIVACY_NOTICE', 'ADVERTISING_SMS', 'ADVERTISING_EMAIL',
      'ADVERTISING_PUSH', 'NIGHT_ADVERTISING', 'MARKETING_PRIVACY_COLLECTION', 'BODY_INFORMATION',
      'ADVERTISING_PLATFORM_SHARE', 'ANALYTICS_OVERSEAS_TRANSFER', 'PRIVACY_USAGE_NOTICE', 'REFUND_ACCOUNT_STORAGE']
      .map(item => ({ item, agreed: required.has(item) }));
    const joined = await api('/api/members/signup', { email, password, nickname: null, consents });
    console.log(JSON.stringify({ 단계: '회원 생성', memberNo: joined.memberNo, email }));
    if (!args.password) console.log('데모 비밀번호: DemoEmployee1234!');
  }
  const login = await api('/api/members/login', { email, password, deviceIdentifier: `demo-employee-${randomUUID()}` });
  if (!login.accessToken) throw new Error('로그인 응답에 접근 토큰이 없습니다.');
  token = login.accessToken;
  let view = await api('/api/members/me/employee');
  if (!view.employee || view.reviewing) {
    if (!view.open || !view.termsVer) throw new Error('임직원 인증이 닫혀 있습니다. 승인된 문서 버전 설정이 필요합니다. 설정을 우회하지 않습니다.');
    if (view.reviewing) throw new Error('자격 심사 중입니다. 기존 심사·다른 승인자 흐름으로 처리한 뒤 다시 실행하세요.');
    await api('/api/members/me/employee/verification-code', { email: args['company-email'] });
    const demo = await api('/api/members/me/employee/verification-code/demo');
    if (!demo.code || !/^\d{6}$/.test(demo.code)) throw new Error('데모 알림함의 인증번호가 없습니다. fake 알림 설정과 서버 발송 처리를 확인하세요.');
    await api('/api/members/me/employee/verification', { code: demo.code, agreed: true, termsVer: view.termsVer });
    view = await api('/api/members/me/employee');
  }
  if (!view.employee || view.reviewing || !view.limit) throw new Error('자격 또는 연간 한도가 확인되지 않았습니다.');
  console.log(JSON.stringify({ 단계: '임직원 자격 확인', email, ...view }, null, 2));
} catch (e) {
  console.error(`준비 중단: ${e.message}`);
  console.error('가입 후 중단되었다면 출력된 회원과 같은 비밀번호로 --existing을 붙여 재실행하세요.');
  process.exitCode = 1;
}
