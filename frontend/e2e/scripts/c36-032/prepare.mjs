import { createRequire } from 'node:module';
import { writeFileSync, existsSync } from 'node:fs';
const require = createRequire(import.meta.url);
const { request } = require('@playwright/test');
const env = process.env;
const output = env.C36_OUTPUT;
const journal = { task: 'C36-032', startedAt: new Date().toISOString(), changes: [], blockers: [], fixtures: {} };
let ctx;
let approver;
function save() { writeFileSync(output, JSON.stringify(journal, null, 2), { mode: 0o600 }); }
function need(value, message) { if (!value) throw new Error(message); }
async function api(method, path, data) {
  const cookie = (await ctx.storageState()).cookies.find(c => c.name === 'SHOP_ADMIN_CSRF');
  const r = await ctx.fetch(path, { method, data, headers: cookie ? { 'X-CSRF-Token': decodeURIComponent(cookie.value) } : {} });
  need(r.ok(), `${method} ${path}: HTTP ${r.status()}`); // 응답 본문에는 개인정보가 있을 수 있다.
  return r.status() === 204 ? null : await r.json();
}
async function change(method, path, body, rollback) {
  const entry = { method, path, body, rollback, status: 'pending' };
  journal.changes.push(entry); save(); // 서버 호출 전에도 복구 정보를 남긴다.
  const result = await api(method, path, body);
  Object.assign(entry, { status: 'applied', result }); save();
  return result;
}
try {
  need(process.argv.length === 2, '인자는 받지 않습니다. 환경 변수를 사용하세요.');
  need(output && !existsSync(output), 'C36_OUTPUT은 아직 없는 파일이어야 합니다.');
  need(env.C36_TARGET_DB === 'shop_full', 'C36_TARGET_DB=shop_full 확인 필요');
  need(env.BACKEND_URL && env.C36_ADMIN_LOGIN && env.C36_ADMIN_PASSWORD, 'BACKEND_URL/C36_ADMIN_LOGIN/C36_ADMIN_PASSWORD 필요');
  const url = new URL(env.BACKEND_URL);
  need(!url.username && !url.password && !url.search && !url.hash, 'URL에 인증 정보를 넣지 마세요.');
  journal.origin = url.origin; save();
  async function authenticate(loginId, password) {
    ctx = await request.newContext({ baseURL: url.origin });
    await api('POST', '/api/admin/auth/login', { loginId, password });
    let code;
    for (let i = 0; i < 20 && !code; i++) {
      const r = await ctx.get('/api/admin/auth/mfa/demo-code');
      if (r.ok()) code = (await r.json()).code;
      if (!code) await new Promise(resolve => setTimeout(resolve, 300));
    }
    need(code, '데모 MFA 코드 없음');
    await api('POST', '/api/admin/auth/mfa', { code });
    return ctx;
  }
  need(env.C36_APPROVER_LOGIN && env.C36_APPROVER_PASSWORD && env.C36_APPROVER_LOGIN !== env.C36_ADMIN_LOGIN, '서로 다른 승인 관리자 환경 변수 C36_APPROVER_LOGIN/PASSWORD 필요');
  approver = await authenticate(env.C36_APPROVER_LOGIN, env.C36_APPROVER_PASSWORD);
  await authenticate(env.C36_ADMIN_LOGIN, env.C36_ADMIN_PASSWORD);
  // 자동 선택 대신 검수 담당이 지정한 세 SKU만 다룬다. 가격·정책은 변경하지 않는다.
  const selected = JSON.parse(env.C36_SKUS || '[]');
  need(selected.length === 3 && ['SINGLE', 'SET', 'F061'].every(t => selected.some(x => x.type === t)), 'C36_SKUS에 SINGLE/SET/F061 지정 필요');
  for (const item of selected) {
    need([item.styleId, item.skuId, item.warehouseId].every(n => Number.isSafeInteger(n) && n > 0), '양의 정수 ID 필요');
    const d = await api('GET', `/api/admin/styles/${item.styleId}`);
    const sku = d.colors.flatMap(c => c.SKUS).find(k => k.SKU_ID === item.skuId);
    need(sku && d.style.REGISTRATION_STATUS_CD === 'APPROVED' && !d.pendingRevision, '승인 상품·SKU 확인 또는 기존 수정 검수 충돌');
    if (item.type !== 'F061') {
      need(d.style.STYLE_COMPOSITION_TYPE_CD === item.type, '단품/세트 구분 불일치');
      // SKU 한도가 이미 더 엄격하면 상품 한도만 바꿔서는 유효 한도 2가 되지 않는다.
      need(sku.PER_ORDER_LIMIT_QTY == null || sku.PER_ORDER_LIMIT_QTY >= 2, 'SKU 한도 2 미만: 담당자 확인 필요');
      if (d.saleDetail.PER_ORDER_LIMIT_QTY !== 2) {
        const path = `/api/admin/styles/${item.styleId}/revision`;
        await change('PUT', path, { saleDetail: { PER_ORDER_LIMIT_QTY: 2 }, saleDetailRowVersionNo: d.saleDetail.ROW_VER },
          { path, method: 'PUT', saleDetail: { PER_ORDER_LIMIT_QTY: d.saleDetail.PER_ORDER_LIMIT_QTY }, instruction: '최신 saleDetail.ROW_VER로 수정 요청 후 /revision/approve. pending이면 /revision/reject로 반려 후 상태 확인' });
        const requester = ctx; ctx = approver;
        try { await change('POST', `${path}/approve`, { comment: 'C36-032 검수 자료 구매 한도' }, { instruction: '앞 수정 요청의 원래 값으로 새 검수·승인' }); } finally { ctx = requester; }
      }
    } else need(d.style.CURRENT_SALE_PRICE_AMT > 0 && d.style.CURRENT_SALE_PRICE_AMT <= 100000, 'F061 판매가 10만 원 이하 상품 필요');
    const stocks = await api('GET', `/api/admin/stocks?warehouseId=${item.warehouseId}&keyword=${encodeURIComponent(d.style.STYLE_NO)}&size=500`);
    const stock = stocks.items.find(s => s.SKU_ID === item.skuId);
    need(stock && Number.isFinite(stock.AVAILABLE_QTY), '지정 출고센터 재고 행/가용 수량 없음');
    if (stock.AVAILABLE_QTY < 5) {
      const added = 5 - stock.AVAILABLE_QTY;
      const result = await change('POST', '/api/admin/opening-stocks', { warehouseId: item.warehouseId, items: [{ skuId: item.skuId, normalQty: added, defectiveQty: 0 }], businessDt: new Date().toLocaleDateString('en-CA', { timeZone: 'Asia/Seoul' }), reasonNoteCn: 'C36-032 검수 자료' },
        { method: 'POST', path: '/api/admin/opening-stocks/{stockLedgerIds[0]}/correction', body: { normalQty: 0, defectiveQty: 0, reasonNoteCn: 'C36-032 추가분 되돌림' }, before: { normalQty: stock.NORMAL_QTY, availableQty: stock.AVAILABLE_QTY }, instruction: '시험 주문 정리 뒤 실행. 소비된 재고가 있으면 담당자 확인' });
      need(result.stockLedgerIds?.length === 1, '기초 재고 원장 ID 확인 필요');
    }
    const verified = await api('GET', `/api/admin/styles/${item.styleId}`);
    if (item.type !== 'F061') need(verified.saleDetail.PER_ORDER_LIMIT_QTY === 2, '상품 한도 반영 실패');
    const after = await api('GET', `/api/admin/stocks?warehouseId=${item.warehouseId}&keyword=${encodeURIComponent(d.style.STYLE_NO)}&size=500`);
    need(after.items.some(s => s.SKU_ID === item.skuId && s.AVAILABLE_QTY >= 5), '센터 가용 재고 확인 실패');
    journal.fixtures[item.type] = { ...item, styleNo: d.style.STYLE_NO, sizeCd: sku.SIZE_CD, limit: item.type === 'F061' ? undefined : 2 }; save();
  }
  // 기존 전용 계정은 이 도구에서 로그인하지 않아 시험의 MFA 제한을 건드리지 않는다.
  journal.blockers.push('전용 세션: 관리자 생성 API는 임시 비밀번호를 통지하고 PENDING으로 생성함. 관리자 API만으로 알려진 비밀번호의 ACTIVE 계정·결제 주문을 생성하는 계약 없음. 별도 준비된 E2E_SESSION_COVERAGE_DEMOS 필요.');
  journal.status = 'partial'; save(); process.exitCode = 2;
} catch (error) {
  journal.blockers.push(error.message); journal.status = 'failed';
  if (output && journal.origin) save();
  console.error(error.message); process.exitCode = 1;
} finally { if (ctx) await ctx.dispose(); if (approver) await approver.dispose(); }
