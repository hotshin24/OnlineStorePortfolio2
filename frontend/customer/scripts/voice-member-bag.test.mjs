import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { stripTypeScriptTypes } from 'node:module';
import vm from 'node:vm';

// 근거 C34-052 ①, 주문 2-2 A: 회원·비회원 모두 기존 2개에 1개 추가 후 취소하면 2개 보존.
const root = new URL('../src/', import.meta.url);
const revision = process.env.BAG_TEST_REV;
function source(path) {
  return revision ? execFileSync('git', ['show', `${revision}:frontend/customer/src/${path}`], { encoding: 'utf8' }) : readFileSync(new URL(path, root), 'utf8');
}
function js(text) {
  return stripTypeScriptTypes(text).replace(/^import .*;\s*$/gm, '').replace(/\bexport /g, '');
}
function setup(member, status = 'ready', rejectWrite = false) {
  const storage = new Map([['monowave.bag', JSON.stringify([{ skuId: 123, qty: member ? 9 : 2 }])]]);
  let serverQty = 2, done;
  const requests = [];
  const context = vm.createContext({
    MEMBER_CART: true, LOCK_RETRY: 'LOCK', LOCK_RETRY_TEXT: 'retry',
    accessToken: () => `x.${btoa(JSON.stringify({ sub: 'fixture' }))}.x`, atob,
    useEffect() {}, useSyncExternalStore() {},
    localStorage: { getItem: k => storage.get(k), setItem: (k, v) => storage.set(k, v), removeItem: k => storage.delete(k) },
    window: { dispatchEvent() {} }, Event,
    memberCall: async (path, options = {}) => {
      requests.push({ path, ...options });
      if (rejectWrite) throw { code: 'CART_QTY_EXCEEDED' };
      const body = JSON.parse(options.body ?? '{}');
      if (options.method === 'POST') serverQty += body.qty;
      if (options.method === 'PUT') serverQty = body.qty;
      if (options.method === 'DELETE') serverQty = 0;
      return { items: serverQty ? [{ cartId: 7, skuId: 123, qty: serverQty, changedAt: 'fixture', sku: null }] : [] };
    },
    offerRequest: { current: 0 }, repeatBag: { clear() {} }, setBagReceipts() {}, setOffer() {}, setDone: v => { done = v; },
  });
  vm.runInContext(js(source('components/layout/memberBag.ts')), context);
  vm.runInContext(js(source('components/layout/bag.ts')), context);
  vm.runInContext(js(source('lib/aiActions.ts')), context);
  vm.runInContext(`state = ${member ? JSON.stringify({ owner: 'fixture', status, lines: [{ cartId: 7, skuId: 123, qty: 2 }], busy: [], notice: '', error: '' }) : 'null'};`, context);
  const dock = source('components/ai/VoiceDock.tsx');
  const inBag = dock.match(/^const inBag = .*;$/m)?.[0];
  const undo = dock.slice(dock.indexOf('  function undo('), dock.indexOf('\n  const endButton'));
  vm.runInContext(js(`${inBag}\n${undo}\n globalThis.api = { inBag, addToBag, undo, addProblem };`), context);
  return { api: context.api, requests, qty: () => serverQty, done: () => done };
}
for (const member of [false, true]) {
  // 근거 C34-052 ①: 추가한 1개만 되돌리고 기존 2개 보존.
  test(`${member ? '회원' : '비회원'} 2 → 3 → 2 다시 읽기`, async () => {
    const s = setup(member);
    assert.equal(s.api.inBag(123), 2);
    assert.equal(await s.api.addToBag(123, 1), '');
    assert.equal(s.api.inBag(123), 3);
    s.api.undo({ skuId: 123, qty: 1 });
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(s.api.inBag(123), 2);
    if (member) assert.equal(s.qty(), 2);
  });
  // 근거 주문 2-2 A 및 C34-052 ③: 기존 수량을 포함한 한도, 초과 거절 뒤 불변.
  test(`${member ? '회원' : '비회원'} 한도 경계`, async () => {
    const s = setup(member);
    assert.equal(s.api.addProblem({ purchasable: true, perOrderLimitQty: 3 }, 1, s.api.inBag(123)), null);
    assert.equal(await s.api.addToBag(123, 1, 3), '');
    assert.equal(s.api.addProblem({ purchasable: true, perOrderLimitQty: 3 }, 1, s.api.inBag(123)), 'limit');
    assert.match(await s.api.addToBag(123, 1, 3), /up to 3/);
    assert.equal(s.api.inBag(123), 3);
  });
}
for (const status of ['loading', 'error']) {
  // 근거 C34-052 ②: 읽지 못한 회원 수량을 브라우저 수량/0으로 간주하지 않는다.
  test(`회원 ${status}: 조회/변경 차단`, async () => {
    const s = setup(true, status);
    assert.throws(() => s.api.inBag(123), /couldn't update/);
    await assert.rejects(s.api.addToBag(123, 1), /couldn't update/);
    assert.equal(s.requests.length, 0);
    assert.equal(s.qty(), 2);
  });
}
// 근거 C34-052 독립 실패 판정: 서버가 거절한 취소는 완료라고 안내할 수 없다.
test('회원 되돌리기 서버 거절: 성공 안내 금지', async () => {
  const s = setup(true, 'ready', true);
  s.api.undo({ skuId: 123, qty: 1 });
  await new Promise(resolve => setImmediate(resolve));
  assert.equal(s.qty(), 2);
  assert.notEqual(s.done()?.text, '담은 것을 되돌렸어요.');
});
