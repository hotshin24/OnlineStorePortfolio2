// 브라우저 없이 공용 사은품 선택·표시 경계를 확인한다.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { createRequire } = require('node:module');
const req = createRequire(path.resolve(__dirname, '../customer/package.json'));
const ts = req('typescript');
const React = req('react');
const { renderToStaticMarkup } = req('react-dom/server');
function readModule(file) {
  const source = fs.readFileSync(path.resolve(__dirname, '../shared', file), 'utf8');
  const js = ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX } }).outputText;
  const mod = { exports: {} };
  new Function('require', 'module', 'exports', js)(req, mod, mod.exports);
  return mod.exports;
}
const { validGiftReturn } = readModule('orderFreebies.ts');
for (const [v, max, expected] of [['', 2, false], ['0', 2, true], ['1', 2, true], ['2', 2, true], ['3', 2, false], ['-1', 2, false], ['1.5', 2, false], ['NaN', 2, false]]) {
  assert.equal(validGiftReturn(v, max), expected, `${v}/${max}`);
}
const { FreebieReturnChoice } = readModule('FreebieReturnChoice.tsx');
const gift = { name: 'Gift bag', qty: 3, statusCd: 'SHIPPED', waybills: [], unitValueAmt: 4000 };
const render = (value, g = gift) => renderToStaticMarkup(React.createElement(FreebieReturnChoice, { gift: g, max: 2, value, onChange() {} }));
assert.match(render(''), /Choose an option/);
assert.match(render('0'), /KRW 8,000/);
assert.match(render('1'), /KRW 4,000/);
assert.match(render('2'), /KRW 0/);
assert.doesNotMatch(render(''), /Send back 3/);
assert.match(render('', { ...gift, unitValueAmt: undefined }), /disabled/);
assert.match(render(''), /deducted from your refund/);
console.log('C32-065: 선택 경계 8건·표시 7건 통과');
