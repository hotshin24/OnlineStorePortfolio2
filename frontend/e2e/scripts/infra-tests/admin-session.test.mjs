// 실제 관리자 공통 도구를 불러오되 HTTP·인증 파일은 메모리 대역으로 격리한다.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire, stripTypeScriptTypes } from 'node:module';
const require = createRequire(import.meta.url);
const source = readFileSync(new URL('../../lib/admin.ts', import.meta.url), 'utf8');
const compiled = stripTypeScriptTypes(source, { mode: 'transform', disableExperimentalWarning: true })
  .replace(/^import \{ ([^}]+) \} from "([^"]+)";$/gm, 'const {$1} = require("$2");')
  .replace(/^export /gm, '') + '\nObject.assign(exports, { Admin, assertAdminPersona });';
const env = { ADMIN_STATE: '/memory/admin.json', MD_STATE: '/memory/md.json', QA_STATE: '/memory/qa.json', SECOND_STATE: '/memory/second.json', BACKEND: 'http://unused.invalid', ADMIN_PASSWORD: 'unused' };
const actors = [
  ['admin.root', env.ADMIN_STATE, true, []],
  ['md.kim', env.MD_STATE, false, ['PRD_STYLE:WRITE', 'CLM_INQUIRY:READ']],
  ['qa.park', env.QA_STATE, false, []],
  ['admin.second', env.SECOND_STATE, true, []],
  ['plan.lee', '/memory/as-plan.lee.json', false, []],
];
function load(saved, me) {
  const calls = [], disposed = [];
  const exports = {};
  const mocks = {
    'node:fs': { existsSync: file => file === saved },
    './env': env,
    '@playwright/test': { request: { newContext: async options => {
      calls.push(options);
      assert.equal(options?.storageState, saved, '저장 세션을 쓰고 인증번호를 다시 요청하지 않아야 한다');
      return {
        get: async url => { assert.equal(url, `${env.BACKEND}/api/admin/me`); return { ok: () => true, json: async () => me }; },
        post: async () => { throw new Error('저장 세션이 유효한데 재로그인함'); },
        dispose: async () => disposed.push(true),
      };
    } } },
  };
  new Function('require', 'exports', compiled)(name => mocks[name] ?? require(name), exports);
  return { ...exports, calls, disposed };
}
for (const [loginId, file, superAdmin, permissions] of actors) test(`${loginId}: 준비된 세션 재사용, MFA 재요청 없음`, async () => {
  const h = load(file, { loginId, superAdmin, permissions });
  const actor = await h.Admin.as(loginId);
  assert.equal(h.calls.length, 1);
  await actor.close();
  assert.equal(h.disposed.length, 1);
});
for (const [name, patch] of [
  ['다른 계정', { loginId: 'other.actor' }],
  ['최고 관리자 오염', { superAdmin: true }],
  ['금지 권한', { permissions: ['CLM_INQUIRY:READ'] }],
]) test(`저장 세션 거부: ${name}`, async () => {
  const h = load('/memory/as-plan.lee.json', { loginId: 'plan.lee', superAdmin: false, permissions: [], ...patch });
  await assert.rejects(h.Admin.as('plan.lee'), /시험 세션/);
  assert.equal(h.calls.length, 1);
  assert.equal(h.disposed.length, 1);
});
test('MD 필수 권한이 사라지면 저장 세션을 거부한다', async () => {
  const h = load(env.MD_STATE, { loginId: 'md.kim', superAdmin: false, permissions: [] });
  await assert.rejects(h.Admin.as('md.kim'), /시험 세션 권한 불일치/);
});
