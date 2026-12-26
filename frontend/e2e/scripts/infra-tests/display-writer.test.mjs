import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { stripTypeScriptTypes } from 'node:module';
const compiled = stripTypeScriptTypes(readFileSync(new URL('../../lib/displayWriter.ts', import.meta.url), 'utf8'), { mode: 'transform' }).replace(/^export /gm, '');
const module = {};
new Function('exports', compiled + '\nObject.assign(exports, { prepareDisplayWriter, assertDisplayWriter });')(module);
const keys = ['PRM_EXHIBITION', 'PRM_NOTICE', 'PRM_DISPLAY_PAGE', 'PRM_DISPLAY_CONTENT'].flatMap(menuCd => ['READ', 'WRITE'].map(permissionActionCd => ({ menuCd, permissionActionCd })));
function fixture({ prepared = false, missing = false, contaminated = false } = {}) {
  const permissions = keys.map((p, i) => ({ ...p, adminPermissionId: i + 101 }));
  let role = prepared || contaminated ? { adminRoleId: 88, roleCd: 'E2E_DISPLAY_WRITER', useYn: 'Y' } : null;
  let assigned = prepared;
  let ids = prepared ? permissions.map(p => p.adminPermissionId) : contaminated ? [999] : [];
  const writes = [];
  return { permissions, writes, call: async (method, path, data) => {
    if (method !== 'GET') writes.push({ method, path, data });
    if (method === 'GET' && path === '/api/admin/admin-users') return [{ adminUserId: 7, loginId: 'md.kim' }];
    if (method === 'GET' && path === '/api/admin/admin-permissions') return missing ? permissions.slice(1) : permissions;
    if (path === '/api/admin/admin-roles') {
      if (method === 'GET') return role ? [role] : [];
      role = { adminRoleId: 88, roleCd: data.roleCd, useYn: 'Y' }; return role;
    }
    if (method === 'GET' && path === '/api/admin/admin-roles/88') return { permissionIds: ids };
    if (method === 'PUT' && path === '/api/admin/admin-roles/88/permissions') { ids = data.permissionIds; return {}; }
    if (method === 'GET' && path === '/api/admin/admin-users/7') return { roles: assigned ? [{ roleCd: 'E2E_DISPLAY_WRITER', revokedAt: null }] : [] };
    if (method === 'POST' && path === '/api/admin/admin-users/7/roles') { assigned = true; return {}; }
    throw new Error(`예상하지 않은 API ${method} ${path}`);
  } };
}
test('전역 준비에서 MD에 전시 READ·WRITE 8개만 주고 두 번째 준비는 변경하지 않음', async () => {
  const f = fixture();
  await module.prepareDisplayWriter(f);
  assert.equal(f.writes.length, 3);
  assert.deepEqual(f.writes[1].data.permissionIds, f.permissions.map(p => p.adminPermissionId));
  assert.equal(f.writes[2].data.adminRoleId, 88);
  await module.prepareDisplayWriter(f);
  assert.equal(f.writes.length, 3);
  module.assertDisplayWriter({ superAdmin: false, permissions: keys.map(p => `${p.menuCd}:${p.permissionActionCd}`) });
});
test('권한 시드가 없으면 역할 변경 전에 명시적으로 실패', async () => {
  const f = fixture({ missing: true });
  await assert.rejects(module.prepareDisplayWriter(f), /권한 없음/);
  assert.equal(f.writes.length, 0);
});
test('전용 역할의 예상 밖 권한을 조용히 지우거나 인정하지 않음', async () => {
  const f = fixture({ contaminated: true });
  await assert.rejects(module.prepareDisplayWriter(f), /예상하지 않은 권한/);
  assert.equal(f.writes.length, 0);
});
test('최고 관리자 승격과 권한 누락을 준비 성공으로 보지 않음', () => {
  assert.throws(() => module.assertDisplayWriter({ superAdmin: true, permissions: keys.map(p => `${p.menuCd}:${p.permissionActionCd}`) }), /권한 불일치/);
  assert.throws(() => module.assertDisplayWriter({ superAdmin: false, permissions: [] }), /권한 불일치/);
  assert.throws(() => module.assertDisplayWriter({ superAdmin: false, permissions: [...keys.map(p => `${p.menuCd}:${p.permissionActionCd}`), 'PRM_EXHIBITION:APPROVE'] }), /권한 불일치/);
});
