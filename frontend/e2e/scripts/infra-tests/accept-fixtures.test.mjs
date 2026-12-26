import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { stripTypeScriptTypes } from 'node:module';
const source = readFileSync(new URL('../../lib/acceptFixtures.ts', import.meta.url), 'utf8');
const compiled = stripTypeScriptTypes(source, { mode: 'transform', disableExperimentalWarning: true })
  .replace(/^import \{ ([^}]+) \} from "([^"]+)";$/gm, 'const {$1} = require("$2");')
  .replace(/^export /gm, '') + '\nreturn prepareAcceptFixtures;';
function harness(options = {}) {
  const env = { CI: 'true', BACKEND_URL: 'http://127.0.0.1:18080', E2E_DB_CONTAINER: 'unit', E2E_PREPARE_ACCEPT_FIXTURES: 'true', ...options.env };
  const calls = [], disposed = [];
  let memberNo = 0;
  const limited = [{ type: 'SINGLE', skuId: 10, styleNo: 'SINGLE' }, { type: 'SET', skuId: 20, styleNo: 'SET' }];
  const ctx = { dispose: async () => disposed.push('ctx'), get: async path => ({ ok: () => true, json: async () => path.includes('/employee') ? { employee: !options.badEmployee } : {
    perOrderLimitQty: 2, colors: [{ skus: [{ skuId: path.endsWith('SINGLE') ? 10 : 20, purchasable: true, soldOut: false, perOrderLimitQty: options.badLimit ? 3 : 2 }] }],
  } }) };
  const mocks = {
    '@playwright/test': { request: { newContext: async () => { calls.push('context'); return ctx; } } },
    'node:child_process': { execFileSync: (cmd, args) => {
      calls.push(args);
      if (options.badContainer && args[1] === '--check') throw Error('fresh label rejected');
      return JSON.stringify(options.missingSet ? limited.slice(0, 1) : limited);
    } },
    'node:path': { resolve: (...args) => args.join('/') },
    './env': { BACKEND: options.backend ?? env.BACKEND_URL, ADMIN_PASSWORD: 'unit-only' },
    './member': { H: {}, newMember: async () => ({ memberNo: `member${++memberNo}`, token: 'unit' }), buyableSku: async () => ({ skuId: 50 }), placeOrder: async (...args) => { calls.push(['order', args[1].memberNo, args[2]]); return 'ORDER-UNIT'; } },
    './admin': { Admin: { open: async () => ({ close: async () => disposed.push('admin'), call: async (method, path, data) => {
      calls.push([method, path, data]);
      if (path.endsWith('/options')) return { roles: [{ roleCd: 'SUPER_ADMIN', adminRoleId: 1 }] };
      if (method === 'POST') return { adminUserId: data.loginId.endsWith('.1') ? 101 : 102 };
      return { rows: [{}], coverage: { missingDates: path.endsWith('02') && !options.badCoverage ? ['2000-01-02'] : [] } };
    } }) } },
  };
  return { env, calls, disposed, run: new Function('require', '__dirname', 'process', compiled)(name => mocks[name], '/unit', { env }) };
}
test('새 DB 준비: 전용 관리자·별도 주문·두 상품과 기간을 worker에 전달', async () => {
  const h = harness(); await h.run();
  assert.equal(h.env.E2E_EMPLOYEE_MEMBER_NO_CHROMIUM, 'member1');
  const d = JSON.parse(h.env.E2E_SESSION_COVERAGE_DEMOS)['admin-chromium'];
  assert.equal(d.first.loginId, 'accept.session.1'); assert.equal(d.second.loginId, 'accept.session.2');
  assert.equal(d.orderNo, 'ORDER-UNIT');
  assert.deepEqual(h.calls[0].slice(1), ['--check']);
  assert.ok(h.calls.some(x => Array.isArray(x) && x[0] === 'order' && x[1] === 'member2'));
  assert.equal(JSON.parse(h.env.E2E_F007_LIMITED_SKUS).length, 2);
  assert.deepEqual(h.disposed, ['admin', 'admin', 'ctx']);
});
for (const [name, options, error] of [
  ['CI 밖', { env: { CI: 'false' } }, /새 로컬 DB/],
  ['원격 서버', { backend: 'https://example.invalid', env: { BACKEND_URL: 'https://example.invalid' } }, /로컬 백엔드/],
  ['새 DB 표식 없음', { badContainer: true }, /fresh label/],
  ['SET 자료 없음', { missingSet: true }, /SINGLE\/SET/],
  ['상품 한도 불일치', { badLimit: true }, /F007 상품 준비 실패/],
  ['임직원 갱신 실패', { badEmployee: true }, /임직원 자료 준비 실패/],
  ['누락일 자료 불일치', { badCoverage: true }, /집계\/누락/],
]) test(`준비 실패를 숨기지 않음: ${name}`, async () => {
  const h = harness(options); await assert.rejects(h.run, error);
  assert.equal(h.env.E2E_SESSION_COVERAGE_DEMOS, undefined);
  if (options.badContainer) assert.equal(h.calls.length, 1);
});
test('준비 옵션이 없으면 요청과 SQL을 실행하지 않음', async () => {
  const h = harness({ env: { E2E_PREPARE_ACCEPT_FIXTURES: '' } }); await h.run(); assert.deepEqual(h.calls, []);
});
