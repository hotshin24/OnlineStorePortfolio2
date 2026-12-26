const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { resolve } = require('node:path');
const vm = require('node:vm');
const ts = require('typescript');
const React = require('react');
const { renderToString } = require('react-dom/server');

function load(path, imports, globals = {}) {
  const exports = {};
  const code = ts.transpileModule(readFileSync(resolve(__dirname, path), 'utf8'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  }).outputText;
  vm.runInNewContext(code, { exports, require: (id) => {
    assert.ok(Object.hasOwn(imports, id), `Unexpected import: ${id}`);
    return imports[id];
  }, ...globals });
  return exports;
}
const deferred = () => {
  let resolve;
  const promise = new Promise((r) => { resolve = r; });
  return { promise, resolve };
};
const outfit = { pieces: [1, 2].map((id) => ({ included: true, skuId: id, styleNo: `S${id}`, inStock: true, part: 'TOP' })) };
function bagLib({ lines = [], member = true, add = async () => '', set = async () => '', remove = async () => '' } = {}) {
  return load('../src/lib/outfit.ts', {
    '@/components/layout/bag': { BAG_MAX_LINES: 50, BAG_MAX_QTY: 99, readBag: () => [], addToBag: add, setBagQty: set, removeFromBag: remove },
    '@/components/layout/memberBag': { usesMemberBag: () => member, readMemberBag: () => lines, setMemberQty: set, removeMember: remove },
    './order': { memberCall: () => { throw Error('Unexpected API call'); } },
  });
}

test('코디 담기 완료는 모든 서버 저장 응답 뒤에 알린다', async () => {
  const gate = deferred(), calls = [];
  const lib = bagLib({ add: async (id) => { calls.push(id); return id === 1 ? gate.promise : ''; } });
  let done = false;
  const pending = lib.addOutfit(outfit).then((value) => { done = true; return value; });
  await Promise.resolve();
  assert.equal(done, false);
  assert.deepEqual(calls, [1]);
  gate.resolve('');
  const result = await pending;
  assert.equal(result.map((r) => r.state).join(','), 'added,added');
  assert.deepEqual(calls, [1, 2]);
});

test('부분 저장 거절은 성공과 구분하고 남은 항목은 보내지 않는다', async () => {
  const calls = [];
  const lib = bagLib({ add: async (id) => { calls.push(id); return id === 2 ? 'Bag full' : ''; } });
  const result = await lib.addOutfit({ pieces: [...outfit.pieces, { ...outfit.pieces[0], skuId: 3 }] });
  assert.equal(result.map((r) => r.state).join(','), 'added,failed,ready');
  assert.equal(result[1].error, 'Bag full');
  assert.deepEqual(calls, [1, 2]);
});

test('회원 서버 장바구니 수량으로 주문 제한을 검사한다', async () => {
  let calls = 0;
  const lib = bagLib({ lines: [{ skuId: 1, qty: 99 }], add: async () => { calls++; return ''; } });
  const result = await lib.addOutfit(outfit);
  assert.equal(result[0].state, 'limit');
  assert.equal(calls, 0);
});

test('되돌리기는 서버 응답을 기다리고 실패한 SKU만 남긴다', async () => {
  const gate = deferred(), calls = [];
  const lib = bagLib({ lines: [{ skuId: 1, qty: 2 }, { skuId: 2, qty: 1 }],
    set: async (id, qty) => { calls.push([id, qty]); return gate.promise; }, remove: async () => 'Failed',
  });
  let done = false;
  const pending = lib.undoOutfit([1, 2]).then((value) => { done = true; return value; });
  await Promise.resolve();
  assert.equal(done, false);
  gate.resolve('');
  assert.equal((await pending).join(','), '2');
  assert.deepEqual(calls, [[1, 1]]);
});

test('예약판매 구조화 데이터는 구매 가능 SKU여도 재고 있음으로 알리지 않는다', () => {
  const lib = load('../src/lib/productJsonLd.ts', {
    '@/config/site': { mediaSrc: (s) => s }, '@/config/crawl': { siteUrl: 'https://example.test' },
    './product': { productHref: (s) => `/products/${s}` },
  });
  const p = { styleNo: 'S1', styleNm: 'Test', colors: [{ preorderYn: 'Y', skus: [{ purchasable: true, salePriceAmt: 100, sizeCd: 'M' }] }] };
  assert.equal(lib.productJsonLd(p).offers.availability, 'https://schema.org/OutOfStock');
  p.colors[0].preorderYn = 'N';
  assert.equal(lib.productJsonLd(p).offers.availability, 'https://schema.org/InStock');
});

test('AI 첫 렌더는 저장된 대화와 무관하게 같은 빈 HTML을 만든다', () => {
  let reads = 0;
  const lib = load('../../shared/aiRun.ts', { react: React }, {
    sessionStorage: { getItem: () => { reads++; return JSON.stringify([{ key: 'old', question: 'Saved question' }]); } },
  });
  function View() {
    const state = lib.useAiConversation({}, 'STYLIST', 'test');
    return React.createElement('p', null, String(state.turns.length));
  }
  assert.equal(renderToString(React.createElement(View)), '<p>0</p>');
  assert.equal(renderToString(React.createElement(View)), '<p>0</p>');
  assert.equal(reads, 0);
});

test('관리자 403은 서버 상세 글이 없어도 권한 요청 방법을 알린다', () => {
  const lib = load('../../admin/src/lib/errors.ts', { './api': { isApiError: (e) => !!e && typeof e.status === 'number' } });
  assert.match(lib.errorText({ status: 403 }), /권한이 없습니다/);
  assert.match(lib.errorText({ status: 403 }), /계정·권한 관리자/);
});
