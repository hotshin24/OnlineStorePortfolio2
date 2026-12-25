// 격리 백엔드(8289) 호출 공용. 관리자 세션은 데모 2차 인증 번호로 한 번 열어 파일에 둔다(다시 보내기 60초 간격)
import fs from "node:fs"; import { randomUUID } from "node:crypto";
export const PORTS = { backend: 8289, customer: 3289 }; export const BACKEND = process.env.VC_BACKEND || `http://127.0.0.1:${PORTS.backend}`;
if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(BACKEND)) throw new Error("격리 백엔드 주소가 아님");
const H = { "X-Sales-Channel": "PC", "content-type": "application/json" }, uid = () => randomUUID();
export class Session {
  jar = {}; token = null;
  async raw(method, p, body, headers = {}) {
    const r = await fetch(BACKEND + p, { method, redirect: "manual", headers: { ...H, ...(Object.keys(this.jar).length ? { cookie: Object.entries(this.jar).map(([k, v]) => `${k}=${v}`).join("; ") } : {}), ...(this.jar.SHOP_ADMIN_CSRF && method !== "GET" ? { "X-CSRF-Token": decodeURIComponent(this.jar.SHOP_ADMIN_CSRF) } : {}), ...(this.token ? { Authorization: `Bearer ${this.token}` } : {}), ...headers }, body: body === undefined ? undefined : JSON.stringify(body) });
    for (const c of r.headers.getSetCookie()) { const [kv] = c.split(";"), i = kv.indexOf("="); if (/max-age=0/i.test(c)) delete this.jar[kv.slice(0, i)]; else this.jar[kv.slice(0, i)] = kv.slice(i + 1); }
    const t = await r.text(); let j = null; try { j = t ? JSON.parse(t) : null; } catch { /* 본문이 JSON이 아님 */ } return { status: r.status, ok: r.ok, body: j, text: t };
  }
  async call(method, p, body, headers) { const r = await this.raw(method, p, body, headers); if (!r.ok) throw new Error(`${method} ${p}: ${r.status} ${r.body?.code ?? ""} ${r.body?.detail ?? ""}`); return r.body; }
}
const REASON = { "X-Access-Reason": "ORDER_DELIVERY" }, wait = (ms) => new Promise((x) => setTimeout(x, ms));
export async function admin(file, loginId = "admin.root") {
  const s = new Session(); if (file && fs.existsSync(file)) { s.jar = JSON.parse(fs.readFileSync(file, "utf8")); if ((await s.raw("GET", "/api/admin/me")).ok) return s; s.jar = {}; }
  await s.call("POST", "/api/admin/auth/login", { loginId, password: process.env.VC_ADMIN_PASSWORD || "Admin1234!" }); let code = "";   // 데모 관리자 비밀번호(frontend/e2e/lib/env.ts와 같음)
  for (let i = 0; i < 20 && !code; i++) { await wait(300); const c = await s.raw("GET", "/api/admin/auth/mfa/demo-code"); if (c.ok) code = c.body?.code ?? ""; }
  await s.call("POST", "/api/admin/auth/mfa", { code }); if (file) fs.writeFileSync(file, JSON.stringify(s.jar), { mode: 0o600 }); return s;
}
/** 주문하기 전에 테스트 계정으로 지정하고, 실제로 지정됐는지 다시 읽어 확인한다 */
export async function designate(a, memberNo) {
  const r = await a.call("PUT", `/api/admin/members/${memberNo}/test-account`, { testAccount: true, reason: "AI 가상 고객 시험" }); if (r.testAccount !== true) throw new Error("테스트 계정으로 지정되지 않음");
}
const CONSENTS = ["TERMS_OF_SERVICE", "PRIVACY_NOTICE", "ADVERTISING_SMS", "ADVERTISING_EMAIL", "ADVERTISING_PUSH", "NIGHT_ADVERTISING", "MARKETING_PRIVACY_COLLECTION", "BODY_INFORMATION", "ADVERTISING_PLATFORM_SHARE", "ANALYTICS_OVERSEAS_TRANSFER", "PRIVACY_USAGE_NOTICE", "REFUND_ACCOUNT_STORAGE"].map((item) => ({ item, agreed: ["TERMS_OF_SERVICE", "PRIVACY_NOTICE", "PRIVACY_USAGE_NOTICE"].includes(item) }));
/** 시작 조건용 회원 (S07 등). 시험 고객이 스스로 가입하는 S05에는 쓰지 않는다 */
export async function member(a, email, password) {
  const m = new Session(), s = await m.call("POST", "/api/members/identity-verifications", { method: "MOBILE_PHONE", purpose: "JOIN" }), tx = encodeURIComponent(s.transactionNo);
  await m.call("POST", `/api/members/identity-verifications/${tx}/demo-subject`, { subject: "NEW_PERSON" }); await m.call("POST", `/api/members/identity-verifications/${tx}/complete`);
  const j = await m.call("POST", "/api/members/signup", { email, password, nickname: null, consents: CONSENTS }); await designate(a, j.memberNo);
  m.token = (await m.call("POST", "/api/members/login", { email, password, deviceIdentifier: `vc-${uid()}` })).accessToken; m.memberNo = j.memberNo; return m;
}
export async function sku(m) {
  for (const c of (await m.call("GET", "/api/products?size=40")).items) for (const k of (await m.call("GET", `/api/products/${c.styleNo}`)).colors?.[0]?.skus ?? []) if (k.purchasable && !k.soldOut && k.remainingQty == null) return k.skuId; throw new Error("살 수 있는 상품이 없음");
}
export async function order(m, skuId, run) {
  const items = [{ skuId, qty: 1 }], q = await m.call("POST", "/api/members/orders/quote", { orderEntryPath: "CART", items });
  const o = await m.call("POST", "/api/members/orders", { orderEntryPath: "CART", items, expectedPaymentAmt: q.paymentAmt, appliedTermsVer: q.appliedTermsVer, address: { recipientNm: "테스트", recipientPhone: "01012345678", postalCode: "06236", roadAddr: "서울 강남구 테헤란로 152", lotNumberAddr: "서울 강남구 역삼동 737", detailAddress: `시험 ${run}`, deliveryPlaceCd: "DOOR", entranceAccessMethodCd: "FREE_ACCESS", legalDongCd: "1168010100" } }, { "Idempotency-Key": uid() });
  const p = await m.call("POST", `/api/members/orders/${o.orderNo}/payments`, { paymentMethodCd: "CARD", easyPayProviderCd: null }, { "Idempotency-Key": uid() }); await m.call("POST", `/api/members/payments/${p.paymentNo}/confirm`, { paymentKey: `DEMO-${uid()}`, amount: p.requestAmt }); return o.orderNo;
}
const job = async (a, cd) => { for (let i = 0; i < 20; i++) { const r = await a.raw("POST", `/api/admin/batch-jobs/${cd}/runs`, {}); if (r.ok) return; if (!/BATCH_JOB_RUNNING|BATCH_QUEUE/.test(r.text)) throw new Error(`배치 ${cd}: ${r.status} ${r.body?.code}`); await wait(500); } throw new Error(`배치 ${cd}가 끝나지 않음`); };
const reqOf = async (a, no) => { const p = await a.call("GET", `/api/admin/shipments?orderNo=${no}`, undefined, REASON); if (!p.items.length) throw new Error(`출고 요청 없음 ${no}`); return p.items[0].SHIPMENT_REQUEST_ID; };
/** 알림 결과 조회 대기를 1분(허용 최소)으로. 계약 서면이 교부돼야 작업 지시가 된다. 시험 DB에서만 */
export async function quickNotice(a) { const g = await a.call("GET", "/api/admin/codes/groups/NOTIFICATION_POLICY"), v = g.values.find((x) => x.codeCd === "RESULT_INQUIRY_WAIT"); if (v.attr1Val !== "1") await a.call("PUT", `/api/admin/codes/policies/${v.codeId}`, { value: "1", rowVer: v.rowVer, reason: "시험 DB 준비: 계약 서면을 1분 뒤 확인" }); }
/** 출고: 계약 서면 → 작업 지시 → 출고 생성 → 송장·포장 확인 → 출발 (frontend/e2e/lib/admin.ts와 같은 차례) */
export async function ship(a, no) {
  for (let i = 0; ; i++) { await job(a, "SYS_NOTIFICATION_SEND"); await job(a, "SYS_NOTIFICATION_RESULT_INQUIRY"); if (JSON.stringify(await a.call("GET", `/api/admin/orders/${no}`, undefined, REASON)).includes('"CONTRACT_DOCUMENT_ISSUED_AT":"')) break; if (i >= 80) throw new Error("계약 서면이 교부되지 않음"); await wait(5000); }
  const req = await reqOf(a, no), rel = await a.call("POST", `/api/admin/shipment-requests/${req}/release`); if (!rel.done) throw new Error(`작업 지시 막힘 ${rel.blockedReasonCd}`);
  const s = await a.call("POST", "/api/admin/shipments", { shipmentRequestIds: [req] }), d = await a.call("GET", `/api/admin/shipments/${req}`, undefined, REASON);
  for (const it of d.items) { const w = await a.call("POST", `/api/admin/shipments/${s.shipmentId}/waybills`, { lines: [{ shipmentRequestItemId: it.SHIPMENT_REQUEST_ITEM_ID, qty: it.REQUEST_QTY }], boxSizeCd: "MEDIUM" }); await a.call("POST", `/api/admin/waybills/${w.waybillId}/pack-verification`, { methodCd: "BARCODE_SCAN" }); }
  const r = await a.call("POST", `/api/admin/shipments/${s.shipmentId}/dispatch`); if (!r.done) throw new Error(`출발 막힘 ${r.blockedReasonCd}`);
}
export async function deliver(a, no) {
  const d = await a.call("GET", `/api/admin/shipments/${await reqOf(a, no)}`, undefined, REASON); await wait(1100); const now = new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19);
  for (const w of d.waybills.filter((x) => x.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_CANCELED")) await a.call("POST", `/api/admin/waybills/${w.SHIPMENT_WAYBILL_ID}/delivery`, { deliveredAt: now, basisDesc: "가상 고객 시험 배송 완료" });
}
