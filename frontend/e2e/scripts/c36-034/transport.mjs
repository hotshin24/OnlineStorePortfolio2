// 공개 데모 인증 계약만 사용. 저장된 로그인 상태·환경 파일은 읽거나 쓰지 않는다.
export function createClient({ fetcher = fetch, origin = 'http://127.0.0.1:8401' } = {}) {
  const cookies = new Map();
  return async (method, path, body) => {
    if (!path.startsWith('/api/') || path.includes('://') || path.includes('..')) throw Error('허용되지 않은 API 경로');
    const headers = { 'X-Sales-Channel': 'PC' };
    if (cookies.size) headers.Cookie = [...cookies].map(([k,v]) => `${k}=${v}`).join('; ');
    if (method !== 'GET' && cookies.has('SHOP_ADMIN_CSRF')) headers['X-CSRF-Token'] = decodeURIComponent(cookies.get('SHOP_ADMIN_CSRF'));
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    let r;
    try {
      r = await fetcher(origin + path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body), redirect: 'error', signal: AbortSignal.timeout(30000) });
    } catch { throw Error(`환경: ${method} ${path}: 연결 실패 또는 응답 유실`); }
    for (const value of r.headers.getSetCookie()) {
      const pair = value.split(';')[0], pos = pair.indexOf('=');
      const name = pair.slice(0,pos), content = pair.slice(pos+1);
      if (/max-age=0(?:;|$)/i.test(value) || !content) cookies.delete(name); else cookies.set(name,content);
    }
    if (!r.ok) throw Error(`API: ${method} ${path}: HTTP ${r.status}`);
    if (r.status === 204) return null;
    try { return await r.json(); } catch { throw Error(`환경: ${method} ${path}: JSON 응답 없음`); }
  };
}

export async function authenticate(q, loginId, { pause = ms => new Promise(r => setTimeout(r, ms)) } = {}) {
  await q('POST','/api/admin/auth/login',{ loginId, password: 'Admin1234!' });
  let code;
  // 기존 현장/공통 도구와 같은 데모 MFA 처리. 인증 재전송은 하지 않는다.
  for (let i=0; i<20 && !code; i++) {
    const value = await q('GET','/api/admin/auth/mfa/demo-code');
    if (/^\d{6}$/.test(value.code ?? '')) code = value.code;
    if (!code && i<19) await pause(300);
  }
  if (!code) throw Error('환경: 데모 MFA 코드 없음');
  await q('POST','/api/admin/auth/mfa',{code});
  const me = await q('GET','/api/admin/me');
  if (me.loginId !== loginId) throw Error('자료: 로그인한 관리자 불일치');
  return me;
}
