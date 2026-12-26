import test from 'node:test';
import assert from 'node:assert/strict';
import { prepare } from './fixtures.mjs';

test('자료가 없으면 전 항목 차단이며 뒤 항목도 조회한다', async () => {
  const journal = { fixtures: {}, changes: [] }; const calls = [];
  await prepare({ journal, plan: {}, env: {}, save() {}, q: async (_, method, path) => {
    calls.push(path);
    if (path.includes('/employee')) return { open: false };
    if (path.includes('/payment-exceptions')) return { payments: [], cancels: [] };
    throw new Error('예상하지 않은 호출');
  } });
  assert.equal(journal.status, 'partial');
  assert.equal(Object.keys(journal.fixtures).length, 7);
  assert.ok(Object.values(journal.fixtures).every(x => x.status === 'blocked'));
  assert.deepEqual(calls, ['/api/members/me/employee', '/api/admin/payment-exceptions']);
});

test('기존 자료 재사용은 쓰기 없고 링크 토큰은 결과에 남지 않는다', async () => {
  const journal = { fixtures: {}, changes: [] };
  const plan = { session1: { roleCd: 'OPS' }, session2: { roleCd: 'OPS' },
    scope: { roleCd: 'OPS', warehouseId: 1, brandId: 1, outsideWarehouseId: 2, outsideBrandId: 2 },
    reviewStyleId: 3, rejectedStyleId: 5, revisionStyleId: 6, paymentNos: ['TEST-PAY'], unsubscribeSendId: 4 };
  await prepare({ journal, plan, env: {}, save() {}, q: async (_, method, path) => {
    assert.equal(method, 'GET');
    if (path.endsWith('/options')) return { roles: [{ roleCd: 'OPS', adminRoleId: 1 }],
      warehouses: [{ warehouseId: 1 }, { warehouseId: 2 }], brands: [{ brandId: 1 }, { brandId: 2 }] };
    if (path.includes('?q=')) return [{ loginId: path.split('?q=')[1].split('&')[0], adminUserId: path.includes('.scope') ? 2 : 1 }];
    if (path.includes('/admin-users/')) return { adminUserStatusCd: 'ACTIVE', roles: [{ adminRoleId: 1 }],
      scopes: ['WAREHOUSE', 'BRAND'].map(scopeTypeCd => ({ scopeTypeCd, allTargetYn: path.endsWith('/2') ? 'N' : 'Y', warehouseId: 1, brandId: 1 })) };
    if (path.includes('/employee')) return { open: true, termsVer: 'v1', employee: true, reviewing: false };
    if (path.includes('/styles/')) return { style: path.endsWith('/5') ? { REGISTRATION_STATUS_CD: 'REJECTED', STYLE_NO: 'MW27SSKN003' } :
      path.endsWith('/6') ? { REGISTRATION_STATUS_CD: 'MODIFICATION_REQUESTED', STYLE_NO: 'MW26FWJK104' } :
      { REGISTRATION_STATUS_CD: 'REVIEW_REQUESTED', STYLE_NO: 'MW27SSKN002' } };
    if (path.includes('/payment-exceptions')) return { payments: [{ PAYMENT_NO: 'TEST-PAY' }], cancels: [] };
    if (path.includes('/notification-sends/')) return { attempts: [{ TEMPLATE_VARIABLE_JSON: '{"수신거부링크":"https://example.invalid/unsubscribe?token=SECRET"}' }] };
    throw new Error('예상하지 않은 호출');
  } });
  assert.equal(journal.status, 'prepared'); assert.equal(journal.changes.length, 0);
  assert.ok(!JSON.stringify(journal).includes('SECRET'));
});

test('심사 요청 응답 유실은 pending 원장 보존 후 나머지 항목 계속', async () => {
  const journal = { fixtures: {}, changes: [] }; let savedPending = false;
  await prepare({ journal, plan: { reviewStyleId: 3 }, env: {},
    save() { if (journal.changes.some(c => c.status === 'pending')) savedPending = true; },
    q: async (_, method, path) => {
      if (method === 'POST') throw new Error('POST 응답 유실');
      if (path.includes('/styles/')) return { style: { STYLE_NO: 'MW27SSKN002', REGISTRATION_STATUS_CD: 'DRAFT', STYLE_STAGE_CD: 'SALES_REGISTRATION', ROW_VER: 4 } };
      if (path.includes('/employee')) return { open: false };
      return { payments: [], cancels: [] };
    } });
  assert.ok(savedPending); assert.equal(journal.changes[0].status, 'pending');
  assert.equal(journal.fixtures.F075.status, 'blocked'); assert.equal(journal.status, 'partial');
});
