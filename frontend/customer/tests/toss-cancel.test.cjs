const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const ts = require('typescript');
const path = require('node:path');
const root = path.resolve(__dirname, '../src');
function load(file, imports = {}, globals = {}) {
  const exports = {};
  const code = ts.transpileModule(fs.readFileSync(path.join(root, file), 'utf8'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX },
  }).outputText;
  vm.runInNewContext(code, { exports, require: id => {
    if (!(id in imports)) throw new Error(`Unexpected import: ${id}`);
    return imports[id];
  }, ...globals });
  return exports;
}
const payment = load('lib/payment.ts', { './lockRetry': load('lib/lockRetry.ts') }, { crypto: require('node:crypto').webcrypto });
for (const component of ['TossWindow', 'TossWidget']) {
  for (const code of ['USER_CANCEL', 'PAY_PROCESS_CANCELED', 'NETWORK_ERROR', null]) {
    test(`${component}: ${code} routes known cancellation only to failure API`, async () => {
      await exercise(component, code, false);
    });
  }
  test(`${component}: failed cancellation notification remains unresolved`, async () => {
    await exercise(component, 'USER_CANCEL', true);
  });
}
async function exercise(component, code, failNotification) {
  const failures = [], unresolved = [], errors = [], keys = [];
  let handle, refIndex = 0;
  const sdk = { requestPayment: async () => { throw code === null ? null : { code }; }, setAmount: async () => {} };
  const methods = { getSelectedPaymentMethod: () => ({ method: 'CARD' }) };
  const refs = component === 'TossWindow' ? [sdk, false, null, 1] : [sdk, methods, null, false, 1];
  const imports = {
    react: {
      useRef: () => ({ current: refs[refIndex++] }), useEffect: () => {},
      useState: initial => [typeof initial === 'boolean' ? true : initial, value => errors.push(value)],
      useImperativeHandle: (_, make) => { handle = make(); },
    },
    'react/jsx-runtime': { jsx: () => null, jsxs: () => null },
    '@/components/layout/session': { currentMember: () => 'member', memberEpoch: () => 1 },
    '@/lib/order': {
      startPayment: async key => { keys.push(key); return { paymentNo: 'P1', requestAmt: 1000 }; },
      failPayment: async (...args) => { failures.push(args); if (failNotification) throw Error('offline'); },
    },
    '@/lib/payment': payment,
    '@/lib/toss': { saveTossAttempt: () => {}, tossMethod: () => payment.PAY_METHODS[0] },
    '@/lib/tossWindow': { isSafari: () => false, tossUnavailable: () => null, tossWindowRequest: () => ({}) },
  };
  const module = load(`components/payment/${component}.tsx`, imports, {
    sessionStorage: { setItem() {}, removeItem() {} }, navigator: { userAgent: 'test' },
    location: { origin: 'https://example.test' }, crypto: require('node:crypto').webcrypto,
  });
  module[component]({ clientKey: 'test', amount: 1000, onReady() {}, onUnresolved: (...args) => unresolved.push(args) });
  const target = { orderNo: 'O1', amount: 1000, method: payment.PAY_METHODS[0], orderName: 'Order' };
  await handle.pay(target);
  const canceled = code === 'USER_CANCEL' || code === 'PAY_PROCESS_CANCELED';
  assert.equal(failures.length, canceled ? 1 : 0);
  assert.equal(unresolved.length, canceled && !failNotification ? 0 : 1);
  if (canceled) assert.equal(failures[0][1], 'PAY_PROCESS_CANCELED');
  if (canceled && !failNotification) {
    assert.ok(errors.includes('Payment canceled. You can try again.'));
    await handle.pay(target);
    assert.notEqual(keys[0], keys[1], 'retry must start a new payment attempt');
  }
}
for (const scenario of [
  { code: 'USER_CANCEL', status: 'FAILED', retry: true },
  { code: 'PAY_PROCESS_CANCELED', status: 'FAILED', retry: true },
  { code: 'USER_CANCEL', status: 'READY', notificationFailed: true, retry: false },
]) {
  test(`TossReturn: ${scenario.code}, ${scenario.status} preserves safe retry routing`, async () => {
    const failures = [], routes = [];
    const attempt = { paymentNo: 'P1', orderNo: 'O1', owner: 'member' };
    const windowHelpers = load('lib/tossWindow.ts');
    const module = load('components/payment/TossReturn.tsx', {
      react: { useEffect: effect => effect(), useState: initial => [initial, () => {}] },
      'react/jsx-runtime': { jsx: () => null, jsxs: () => null },
      'next/link': {},
      'next/navigation': {
        useRouter: () => ({ replace: route => routes.push(route) }),
        useSearchParams: () => new URLSearchParams({ code: scenario.code }),
      },
      '@/components/layout/session': { currentMember: () => 'member', useSession: () => ({ status: 'signedIn' }) },
      '@/lib/order': {
        failPayment: async (...args) => { failures.push(args); if (scenario.notificationFailed) throw Error('offline'); },
        getPayment: async () => ({ paymentStatusCd: scenario.status }),
      },
      '@/lib/payment': payment,
      '@/lib/toss': { readTossAttempt: () => attempt },
      '@/lib/tossWindow': windowHelpers,
      '@/components/ui/Form.module.css': { default: {} },
    }, { URLSearchParams });
    module.TossReturn({ success: false });
    await new Promise(resolve => setImmediate(resolve));
    assert.equal(failures[0][1], 'PAY_PROCESS_CANCELED');
    assert.equal(routes[0], scenario.retry ? '/checkout?retryOrder=O1&paymentCanceled=1' : payment.completeHref('O1', 'P1'));
  });
}
