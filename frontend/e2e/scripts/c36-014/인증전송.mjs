import {createRequire} from 'node:module';
import {resolve} from 'node:path';
import {chmodSync} from 'node:fs';

const origin = 'http://127.0.0.1:8401';
// 실제 로그인 파일은 실행자만 지정한다. 브라우저·로그인·유료 호출 없음.
export function createTransport({env = process.env, contextFactory, persist = async (ctx, file) => {
  await ctx.storageState({path:file});
  chmodSync(file, 0o600);
}}) {
  return async (role, method, url, body) => {
    const keys = {writer:'PREP_WRITER_STATE', approver:'PREP_APPROVER_STATE', member:'PREP_MEMBER_STATE'};
    const key = keys[role];
    if (!key || !env[key]) throw new Error('역할별 PREP_*_STATE 경로가 필요합니다.');
    let target;
    try { target = new URL(url); } catch { throw new Error('정식 API URL이 필요합니다.'); }
    if (target.origin !== origin || target.username || target.password || target.hash || !target.pathname.startsWith('/api/'))
      throw new Error('8401 정식 API만 허용합니다.');
    if (!['GET','POST','PUT','PATCH','DELETE'].includes(method)) throw new Error('지원하지 않는 HTTP 동작');
    if ((role === 'member') !== target.pathname.startsWith('/api/members/')) throw new Error('역할과 API 경로 불일치');
    const file = resolve(env[key]);
    let ctx;
    try {
      ctx = await contextFactory({storageState:file});
      const headers = role === 'member' ? {'X-Sales-Channel':'PC'} : {};
      if (role === 'member') {
        const refresh = await ctx.post(origin+'/api/members/token/refresh', {
          headers, data:{}, maxRedirects:0,
        });
        if (!refresh.ok()) throw new Error('refresh');
        // 회전된 쿠키는 실행자가 지정한 원래 파일에 보존한다. 토큰은 메모리에만 둔다.
        await persist(ctx, file);
        const token = (await refresh.json()).accessToken;
        if (typeof token !== 'string' || !token) throw new Error('token');
        headers.Authorization = `Bearer ${token}`;
      } else if (method !== 'GET') {
        const state = await ctx.storageState();
        const csrf = state.cookies.find(c => c.name === 'SHOP_ADMIN_CSRF' &&
          (c.domain === target.hostname || c.domain === '.'+target.hostname));
        if (!csrf) throw new Error('csrf');
        headers['X-CSRF-Token'] = decodeURIComponent(csrf.value);
      }
      const response = await ctx.fetch(url, {method, headers, data:body, maxRedirects:0});
      const status = response.status();
      const result = status === 204 ? undefined : await response.json().catch(() => undefined);
      return {status, body:result};
    } catch {
      // 라이브러리 예외에는 쿠키·헤더·본문이 섞일 수 있다.
      throw new Error('인증 전송 실패: 상태 만료·CSRF·파일 경로·연결을 실행자가 비공개로 확인하세요.');
    } finally {
      if (ctx) await ctx.dispose().catch(() => {});
    }
  };
}

export async function request(...args) {
  const require = createRequire(new URL('../../../package.json', import.meta.url));
  const {request: api} = require('@playwright/test');
  return createTransport({contextFactory: options => api.newContext(options)})(...args);
}
