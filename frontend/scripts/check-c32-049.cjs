// 실제 함수와 JSX를 실행하며 서버 응답 필드로 표시를 확인한다.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '..');
const ts = require(path.join(root, 'customer/node_modules/typescript'));
const React = require(path.join(root, 'customer/node_modules/react'));
const { renderToStaticMarkup } = require(path.join(root, 'customer/node_modules/react-dom/server'));
function load(file, extra = '', mocks = {}) {
  const js = ts.transpileModule(fs.readFileSync(path.join(root, file), 'utf8') + extra, { compilerOptions: { module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX } }).outputText;
  const exports = {};
  const req = (id) => {
    if (id in mocks) return mocks[id];
    if (id === 'react') return React;
    if (id === 'react/jsx-runtime') return require(path.join(root, 'customer/node_modules/react/jsx-runtime'));
    if (id.endsWith('.css')) return { default: {} };
    return new Proxy({ __esModule: true, default: () => null }, { get: (obj, key) => obj[key] ?? (() => null) });
  };
  new Function('require', 'exports', js)(req, exports);
  return exports;
}
const customer = load('customer/src/config/site.ts').mediaSrc;
const admin = load('admin/src/lib/products.ts').mediaSrc;
for (const fn of [customer, admin]) {
  for (const [input, expected] of [
    ['contents/52/photo.jpg', '/media/contents/52/photo.jpg'],
    ['/media/contents/52/photo.jpg', '/media/contents/52/photo.jpg'],
    ['/media/banners/hero.webp', '/media/banners/hero.webp'],
    ['https://example.com/a.jpg', 'https://example.com/a.jpg'],
    ['http://example.com/a.jpg', 'http://example.com/a.jpg'],
  ]) assert.equal(fn(input), expected);
}
for (const input of [null, undefined, '']) {
  assert.equal(customer(input), undefined);
  assert.equal(admin(input), '');
}
const { Card } = load('customer/src/components/wishlist/Wishlist.tsx', '\nexport { Card };', {
  '@/config/wishlist': { PRICE_DROP_ENABLED: true, ALERTS_ENABLED: false },
  '@/lib/day': load('customer/src/lib/day.ts'),
  '@/lib/format': load('customer/src/lib/format.ts'),
  '@/lib/product': { productHref: () => '/products/test' },
  '@/components/layout/ShellProvider': { useShell: () => ({ setBagOpen() {} }) },
});
const wish = { styleColorId: 1, styleNo: 'MW26FWSK105', styleNm: 'Test', colorDisplayNm: 'Black', preferredSkuId: null, sizes: [], saleState: 'ON_SALE', savedPriceAmt: 590000, droppedAmt: 59000, wishlistedAt: '2026-12-26T17:21:00' };
const render = (w) => renderToStaticMarkup(React.createElement(Card, { w, onRemoved() {} }));
assert.match(render(wish), /₩59,000 less than when you saved it/);
assert.match(render(wish), /Saved at ₩590,000 on Dec 26, 2026/);
for (const patch of [{ droppedAmt: 0 }, { droppedAmt: null }, { savedPriceAmt: null }, { wishlistedAt: null }]) {
  assert.doesNotMatch(render({ ...wish, ...patch }), /less than when you saved it/);
}
console.log('C32-049 회귀 시험 통과: 고객·관리자 미디어, 찜 인하 금액·날짜·미표시 조건');
