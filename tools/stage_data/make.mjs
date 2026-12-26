// 발표 시연 자료 만들기 (4번, 2026-12-26). 관리자와 고객의 실제 API만 부른다. DB에 직접 쓰지 않고 날짜를 바꾸지 않는다.
// 다시 돌려도 늘어나지 않는다: 단계마다 지금 상태를 먼저 읽고 모자란 것만 채운다. 안내는 README.md
import fs from "node:fs"; import { randomUUID } from "node:crypto";
const arg = (n, d) => { const i = process.argv.indexOf(`--${n}`); return i < 0 ? d : process.argv[i + 1]; }, has = (n) => process.argv.includes(`--${n}`);
const GO = has("go"), OUT = arg("out"), STYLE = arg("style", "MW26FWSB103"), COLOR = arg("color", "Black Leather"), LEFT = Number(arg("left", 3)), FLOOR = Number(arg("others", 8)), RATE = Number(arg("rate", 60)), START = arg("start", "2027-01-04");
if (!OUT || !process.env.VC_BACKEND) { console.error("사용: VC_BACKEND=http://127.0.0.1:<포트> node make.mjs --out <저장소 밖 폴더> [--go] [--left 3] [--others 8] [--rate 60] [--refill] [--fast]"); process.exit(2); }
fs.mkdirSync(OUT, { recursive: true });
const { Session, admin, quickNotice } = await import("../ai_vc/api.mjs");
const PW = process.env.STAGE_PASSWORD || "Stage1234!", WHY = { "X-Access-Reason": "ORDER_DELIVERY" }, wait = (ms) => new Promise((r) => setTimeout(r, ms)), key = () => ({ "Idempotency-Key": randomUUID() });
const day = (n) => new Date(Date.now() + 9 * 3600_000 + n * 86400_000).toISOString().slice(0, 10), won = (n) => Number(n).toLocaleString("ko-KR");
const say = (...a) => { console.log(...a); fs.appendFileSync(`${OUT}/log.txt`, a.join(" ") + "\n"); };
const plan = (t) => { say(`${GO ? "[함]" : "[할 일]"} ${t}`); return GO; };
const a = await admin(`${OUT}/.root.json`), who = {};
if (!(await a.raw("GET", "/api/admin/auth/mfa/demo-code")).text.includes("code")) say("참고: 데모 인증번호 창구가 답하지 않음");

// ---------------------------------------------------------------- 읽기
const stock = async () => (await a.call("GET", `/api/admin/stocks?styleNo=${STYLE}&size=500`)).items.filter((r) => r.STYLE_NO === STYLE);
const byColor = (rows) => rows.reduce((m, r) => { const k = r.COLOR_DISPLAY_NM; (m[k] ??= { qty: 0, rows: [] }).qty += r.GENERAL_ORDERABLE_QTY; m[k].rows.push(r); return m; }, {});
/** 내일 아침에 볼 "최근 7일"(내일의 어제까지) = 오늘까지 7일. 오늘 것은 서버가 같은 셈으로 바로 셈한다 */
const rank = async () => (await a.call("GET", `/api/admin/stats/products?from=${day(-6)}&to=${day(0)}&groupBy=STYLE&limit=10`)).map((r) => ({ rank: r.rank, no: r.keyCd, qty: Number(r.orderQty), amt: Number(r.orderAmt) }));
const asks = async () => (await a.call("GET", "/api/admin/price-change-requests?status=ACTIVE&approvalStatusCd=PENDING&size=100")).items;
const orders = async () => (await a.call("GET", `/api/admin/orders?from=${day(0)}&to=${day(0)}&size=1`, undefined, WHY)).totalCnt;
const ship = async (no) => { const l = (await a.call("GET", `/api/admin/shipments?orderNo=${no}`, undefined, WHY)).items; if (!l.length) throw new Error(`출고 요청 없음 ${no}`); const id = l[0].SHIPMENT_REQUEST_ID; return { id, ...(await a.call("GET", `/api/admin/shipments/${id}`, undefined, WHY)) }; };
const facts = async () => ({ at: new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19), 오늘주문: await orders(), 재고: Object.fromEntries(Object.entries(byColor(await stock())).map(([k, v]) => [k, v.qty])), 순위: await rank(), 결재대기: (await asks()).length });
const show = (t, f) => say(`${t} ${f.at}\n  오늘 주문 ${f.오늘주문}건, 결재 대기 ${f.결재대기}건, ${STYLE} 주문 가능 재고 ${JSON.stringify(f.재고)}\n  최근 7일(${day(-6)}~${day(0)}) ${f.순위.slice(0, 3).map((r) => `${r.rank}위 ${r.no} ${won(r.amt)}원 ${r.qty}개`).join(" / ")}`);

// ---------------------------------------------------------------- 고객
const ITEMS = ["TERMS_OF_SERVICE", "PRIVACY_NOTICE", "ADVERTISING_SMS", "ADVERTISING_EMAIL", "ADVERTISING_PUSH", "NIGHT_ADVERTISING", "MARKETING_PRIVACY_COLLECTION", "BODY_INFORMATION", "ADVERTISING_PLATFORM_SHARE", "ANALYTICS_OVERSEAS_TRANSFER", "PRIVACY_USAGE_NOTICE", "REFUND_ACCOUNT_STORAGE"];
/** 가상 고객. 있으면 로그인, 없으면 데모 본인인증으로 가입. 테스트 계정으로 지정하지 않는다(판매 통계에서 빠지므로) */
async function customer(id) {
  if (who[id]) return who[id];
  const email = `${id}@monowave.test`, m = new Session(), login = () => m.raw("POST", "/api/members/login", { email, password: PW, deviceIdentifier: `stage-${id}` }); let r = await login();
  if (!r.ok) {
    if (r.status !== 401) throw new Error(`로그인 ${id}: ${r.status} ${r.body?.code}`);
    const s = await m.call("POST", "/api/members/identity-verifications", { method: "MOBILE_PHONE", purpose: "JOIN" }), tx = encodeURIComponent(s.transactionNo);
    await m.call("POST", `/api/members/identity-verifications/${tx}/demo-subject`, { subject: "NEW_PERSON" }); await m.call("POST", `/api/members/identity-verifications/${tx}/complete`);
    await m.call("POST", "/api/members/signup", { email, password: PW, nickname: null, consents: ITEMS.map((item) => ({ item, agreed: ["TERMS_OF_SERVICE", "PRIVACY_NOTICE", "PRIVACY_USAGE_NOTICE"].includes(item) })) });
    r = await login(); if (!r.ok) throw new Error(`가입 뒤 로그인 ${id}: ${r.status} ${r.body?.code}`);
  }
  m.token = r.body.accessToken; m.email = email; return who[id] = m;
}
const mine = async (m) => { const r = await m.call("GET", "/api/members/orders", undefined, auth(m)); return (Array.isArray(r) ? r : r.items ?? r.orders).map((o) => o.orderNo); };
const auth = (m) => ({ Authorization: `Bearer ${m.token}` });
/** 고객 화면과 같은 차례: 금액 보기 → 주문 → 가짜 결제사 결제 → 승인 */
async function buy(id, name, skuId, qty) {
  const m = await customer(id), items = [{ skuId, qty }], n = [...id].reduce((x, c) => x * 31 + c.charCodeAt(0) >>> 0, 7);
  const q = await m.call("POST", "/api/members/orders/quote", { orderEntryPath: "CART", items }, auth(m));
  const o = await m.call("POST", "/api/members/orders", { orderEntryPath: "CART", items, expectedPaymentAmt: q.paymentAmt, appliedTermsVer: q.appliedTermsVer, address: { recipientNm: name, recipientPhone: `0109${String(n % 10000000).padStart(7, "0")}`, postalCode: "06236", roadAddr: "서울 강남구 테헤란로 152", lotNumberAddr: "서울 강남구 역삼동 737", detailAddress: `${n % 30 + 3}층 ${id}`, deliveryPlaceCd: "DOOR", entranceAccessMethodCd: "FREE_ACCESS", legalDongCd: "1168010100" } }, { ...auth(m), ...key() });
  const p = await m.call("POST", `/api/members/orders/${o.orderNo}/payments`, { paymentMethodCd: "CARD", easyPayProviderCd: null }, { ...auth(m), ...key() });
  await m.call("POST", `/api/members/payments/${p.paymentNo}/confirm`, { paymentKey: `DEMO-${randomUUID()}`, amount: p.requestAmt }, auth(m)); return o.orderNo;
}

// ---------------------------------------------------------------- 창고
const job = async (cd) => { for (let i = 0; i < 40; i++) { const r = await a.raw("POST", `/api/admin/batch-jobs/${cd}/runs`, {}); if (r.ok) return; if (!/BATCH_JOB_RUNNING|BATCH_QUEUE/.test(r.text)) throw new Error(`배치 ${cd}: ${r.status} ${r.body?.code}`); await wait(500); } throw new Error(`배치 ${cd}가 시작되지 않음`); };
/** 주문 내용이 고객에게 전달된 뒤에만 작업 지시가 된다. 여러 주문을 함께 기다린다 */
async function delivered(nos) {
  let left = [...nos]; for (let i = 0; left.length; i++) {
    const next = []; for (const no of left) if (!JSON.stringify(await a.call("GET", `/api/admin/orders/${no}`, undefined, WHY)).includes('"CONTRACT_DOCUMENT_ISSUED_AT":"')) next.push(no);
    left = next; if (!left.length) return; if (i > 60) throw new Error(`주문 내용이 전달되지 않음 ${left}`);
    if (i === 0) say(`  주문 ${left.length}건의 내용이 전달되기를 기다림(몇 분)`); await job("SYS_NOTIFICATION_SEND"); await job("SYS_NOTIFICATION_RESULT_INQUIRY"); await wait(10_000);
  }
}
const live = (d) => d.waybills.filter((w) => w.SHIPMENT_WAYBILL_STATUS_CD !== "WAYBILL_CANCELED" && w.SHIPMENT_WAYBILL_STATUS_CD !== "INVOICE_CANCELED");
/** 포장 확인까지. 중간에 멈췄어도 이어서 한다 */
async function pack(no) {
  let d = await ship(no); const W = `/api/admin/shipment-requests/${d.id}`;
  if (!d.shipments.length) {
    const r = await a.raw("POST", `${W}/release`); if (r.ok ? !r.body.done : r.status !== 409) throw new Error(`작업 지시 막힘 ${no} ${r.body?.blockedReasonCd ?? r.body?.code}`);
    await a.call("POST", "/api/admin/shipments", { shipmentRequestIds: [d.id] }); d = await ship(no);
  }
  const s = d.shipments.at(-1);
  if (!live(d).length) { const it = d.items; await a.call("POST", `/api/admin/shipments/${s.SHIPMENT_ID}/waybills`, { lines: it.map((x) => ({ shipmentRequestItemId: x.SHIPMENT_REQUEST_ITEM_ID, qty: x.REQUEST_QTY, rowVer: x.ROW_VER })), boxSizeCd: "MEDIUM" }); d = await ship(no); }
  for (const w of live(d)) if (!w.PACK_VERIFIED_AT) await a.call("POST", `/api/admin/waybills/${w.SHIPMENT_WAYBILL_ID}/pack-verification`, { methodCd: "BARCODE_SCAN" });
  return ship(no);
}
async function arrive(no) {
  let d = await pack(no); const s = d.shipments.at(-1);
  if (!s.SHIPPED_AT) { const r = await a.call("POST", `/api/admin/shipments/${s.SHIPMENT_ID}/dispatch`); if (!r.done) throw new Error(`출발 막힘 ${no} ${r.blockedReasonCd}`); d = await ship(no); }
  await wait(1100); for (const w of live(d)) if (!w.DELIVERED_AT) await a.call("POST", `/api/admin/waybills/${w.SHIPMENT_WAYBILL_ID}/delivery`, { deliveredAt: new Date(Date.now() + 9 * 3600_000).toISOString().slice(0, 19), basisDesc: "시연 자료: 가상 배송 완료 확인" });
}

// ---------------------------------------------------------------- 만들기
const before = await facts(); show("■ 만들기 전", before); fs.writeFileSync(`${OUT}/before_${before.at.replace(/:/g, "")}.json`, JSON.stringify(before, null, 1));
if (GO && has("fast")) await quickNotice(a);   // 시험 서버만: 전달 확인 대기를 1분으로 줄인다(정책값 변경). 시연 서버에서는 쓰지 않는다
const made = { 판매: [], 출발: {}, 반품: {} };

say("\n① 재고: 실사로 찾은 수량을 더하고, 고객 주문으로 줄인다");
async function found(color, need) {   // 현장 발견 등록 → 실사 조정. 승인 기준(10) 이하만
  const rows = (await stock()).filter((r) => r.COLOR_DISPLAY_NM === color), r = rows.find((x) => x.WAREHOUSE_ID === 1) ?? rows[0], up = need - (byColor(rows)[color].qty - r.GENERAL_ORDERABLE_QTY) - (r.AVAILABLE_QTY - r.SAFETY_STOCK_QTY);
  if (up <= 0) return; if (up > 10) throw new Error(`${color}: 한 번에 ${up}개를 늘려야 함. 승인 기준을 넘으므로 사람이 정할 것`);
  if (!plan(`${color} 실사 조정 정상 +${up} (주문 가능 ${byColor(rows)[color].qty} → ${need})`)) return;
  const x = await a.call("POST", "/api/admin/stock-exceptions", { stockId: r.STOCK_ID, warehouseId: r.WAREHOUSE_ID, handlingCn: "시연 자료: 실사에서 더 찾음" });
  await a.call("POST", `/api/admin/stock-exceptions/${x.stockExceptionId}/stocktake-adjustment`, { normalDelta: up, defectiveDelta: 0, reasonCd: "FOUND", expectedNormalQty: r.NORMAL_QTY, expectedDefectiveQty: r.DEFECTIVE_QTY, noteCn: "시연 자료: 실사에서 더 찾음", requestedByAdminUserId: null });
}
let c = byColor(await stock()); if (!c[COLOR]) throw new Error(`${STYLE}에 ${COLOR}가 없음: ${Object.keys(c)}`);
for (const k of Object.keys(c)) if (k !== COLOR && c[k].qty < FLOOR) await found(k, FLOOR);   // 다른 색이 더 적으면 "가장 적은 옵션"이 바뀐다
if (c[COLOR].qty < LEFT) await found(COLOR, LEFT);
let n = 0; const sku = (k) => c[k].rows.sort((x, y) => y.GENERAL_ORDERABLE_QTY - x.GENERAL_ORDERABLE_QTY)[0].SKU_ID, NAMES = ["강도윤", "문서아", "오지훈", "신하은", "임준서", "한유나", "배시우", "윤채원"];
async function sell(k, qty, why) { const i = n++ % NAMES.length; if (!plan(`${STYLE} ${k} ${qty}개 주문·결제 (${NAMES[i]}, ${why})`)) return; made.판매.push(await buy(`stage.buyer${i + 1}`, NAMES[i], sku(k), qty)); c = byColor(await stock()); }
for (let left = c[COLOR].qty; left > LEFT;) { const q = Math.min(2, left - LEFT); await sell(COLOR, q, `${left} → ${left - q}`); left -= q; if (GO && c[COLOR].qty !== left) throw new Error(`주문 뒤 재고가 예상과 다름: ${c[COLOR].qty}, 예상 ${left}`); }

say("\n② 순위: 1위이고 2위보다 20% 넘게 앞서도록, 다른 색을 더 판다");
for (let i = 0; i < 12; i++) {
  const r = await rank(), me = r.find((x) => x.no === STYLE), top = r.filter((x) => x.no !== STYLE)[0]?.amt ?? 0; if (me && me.amt >= top * 1.2 && me.qty >= 5) { say(`  충분함: ${won(me.amt)}원 ${me.qty}개, 다음 상품 ${won(top)}원`); break; }
  const k = Object.keys(c).filter((x) => x !== COLOR).sort((x, y) => c[y].qty - c[x].qty)[0]; if (!k || c[k].qty - 2 < FLOOR) throw new Error("더 팔 재고가 없음. 1위를 만들지 못함");
  if (i === 11) throw new Error("주문 12건으로도 1위가 되지 않음"); await sell(k, 2, `지금 ${won(me?.amt ?? 0)}원, 다음 상품 ${won(top)}원`); if (!GO) { say("  (얼마나 더 팔지는 --go에서 주문마다 다시 셈함)"); break; }
}

say(`\n③ 가격 요청: ${RATE}% 할인, 한도를 넘어 결재를 기다림`);
const TITLE = `연말 특가 ${RATE}% (시연용 데모 자료)`; let ask = (await asks()).find((r) => JSON.stringify(r).includes(TITLE) && JSON.stringify(r).includes(STYLE));
if (ask) say("  이미 있음"); else if (plan(`${TITLE}, ${STYLE}, 적용 ${START}부터 7일, MD 계정으로`)) {
  const md = await admin(`${OUT}/.md.json`, "md.kim"), st = (await md.call("GET", `/api/admin/styles?keyword=${STYLE}&size=50`)).items.find((x) => x.STYLE_NO === STYLE), amount = st.LIST_PRICE_AMT * (100 - RATE) / 100;
  if (!Number.isInteger(amount) || amount % 10) throw new Error(`${RATE}%면 ${amount}원이라 할인율이 정수로 남지 않음`);
  const end = new Date(Date.parse(START) + 7 * 86400_000).toISOString().slice(0, 10);
  await md.call("POST", "/api/admin/price-change-requests", { title: TITLE, desc: "시연용 데모 자료", endChanges: [], lines: [{ priceRowTypeCd: "SALE_PRICE", styleId: st.STYLE_ID, styleColorId: null, skuId: null, amount, applyStartAt: `${START}T00:00:00`, applyEndAt: `${end}T00:00:00`, priceChangeReasonCd: "MARKDOWN" }], overlapChoices: {} });
  ask = (await asks()).find((r) => JSON.stringify(r).includes(TITLE));
}

say("\n④ 출발 장면: 서로 다른 고객과 상품 세 건을 포장 확인까지");
say("⑤ 반품 장면: 옷 두 벌씩 세 건을 배송 완료까지");
/** 상품 고르기: 시연 상품이 아니고, 이천에 넉넉하고, 서로 다른 스타일 */
const all = (await a.call("GET", "/api/admin/stocks?warehouseId=1&size=500")).items.filter((r) => r.STYLE_COMPOSITION_TYPE_CD === "SINGLE" && r.SKU_SALE_STATUS_CD === "ON_SALE" && r.GENERAL_ORDERABLE_QTY >= 8 && r.STYLE_NO !== STYLE), seen = new Set(), pick = (re) => all.filter((r) => re.test(r.STYLE_NO) && !seen.has(r.STYLE_NO));
const SCENES = [["출발", "연습", "stage.ship.practice", "이서윤", 1, /FW(KN|SW|TS)/], ["출발", "녹화", "stage.ship.film", "최도현", 1, /FW(PT|SK|SH)/], ["출발", "무대", "stage.ship.live", "정하린", 1, /FW(KN|SW|TS|SH)/],
  ["반품", "연습", "stage.back.practice", "조은우", 2, /FW(KN|JK|SW)/], ["반품", "녹화", "stage.back.film", "서지안", 2, /FW(KN|JK|SW)/], ["반품", "무대", "stage.back.live", "권이준", 2, /FW(KN|JK|SW)/]];
const todo = [];
for (const [kind, use, id, name, qty, re] of SCENES) {
  let no = null; const probe = new Session(), r = await probe.raw("POST", "/api/members/login", { email: `${id}@monowave.test`, password: PW, deviceIdentifier: `stage-${id}` });
  if (r.ok) { probe.token = r.body.accessToken; who[id] = probe; no = (await mine(probe))[0] ?? null; }
  if (no) { const d = await ship(no), used = kind === "출발" ? d.shipments.some((s) => s.SHIPPED_AT) : JSON.stringify(await a.call("GET", `/api/admin/orders/${no}`, undefined, WHY)).includes("CUSTOMER_WITHDRAWAL"); if (used) { say(`  ${kind} ${use}: ${no}는 이미 썼음${has("refill") ? ", 새로 만듦" : " (새로 만들려면 --refill)"}`); if (has("refill")) no = null; else { made[kind][use] = { no, used }; continue; } } }
  if (!no) {
    for (const s of pick(re).slice(0, 8)) { seen.add(s.STYLE_NO); if (!plan(`${kind} ${use}: ${name}, ${s.STYLE_NO} ${s.COLOR_DISPLAY_NM} ${s.SIZE_CD} ${qty}개`)) break; try { no = await buy(id, name, s.SKU_ID, qty); break; } catch (e) { say(`  ${s.STYLE_NO}: 살 수 없어 다음 상품으로 (${String(e.message).slice(0, 90)})`); } }
    if (GO && !no) throw new Error(`${kind} ${use}: 주문하지 못함`);
  }
  if (no) { todo.push([kind, use, no]); made[kind][use] = { no, 고객: `${id}@monowave.test` }; }
}
if (GO) {
  await delivered(todo.map((x) => x[2])); for (const [kind, use, no] of todo) { if (kind === "출발") await pack(no); else await arrive(no); const d = await ship(no); Object.assign(made[kind][use], { 출고요청: d.id }); }
}

// ---------------------------------------------------------------- 확인
if (!GO) { say("\n아무것도 만들지 않았습니다. 만들려면 같은 명령에 --go를 더하세요."); process.exit(0); }
const after = await facts(), bad = [], ok = (t, v) => { say(`  ${v ? "맞음" : "틀림"} ${t}`); if (!v) bad.push(t); }; show("\n■ 만든 뒤", after);
const q = after.재고, one = after.순위.find((r) => r.no === STYLE); ok(`${COLOR} 주문 가능 ${LEFT}개`, q[COLOR] === LEFT); ok(`${COLOR}가 가장 적음`, Object.entries(q).every(([k, v]) => k === COLOR || v > LEFT)); ok(`${STYLE} 1위, ${one?.qty}개`, one?.rank === 1 && one.qty >= 5);
const mine0 = (await asks()).filter((r) => JSON.stringify(r).includes(TITLE)); ok("시연 가격 요청이 하나", mine0.length === 1);
const no = ask?.requestNo ?? ask?.REQUEST_NO ?? JSON.stringify(ask).match(/PCR-\d{8}-\d{3}/)?.[0], det = await a.call("GET", `/api/admin/price-change-requests/${no}`); fs.writeFileSync(`${OUT}/price_request.json`, JSON.stringify(det, null, 1));
const nums = [...JSON.stringify(det).matchAll(/"([A-Za-z가-힣_ ]*(?:DiscountRt|LimitRt|할인율|한도))":"?([\d.]+)"?/g)].map((m) => [m[1], m[2]]); say(`  ${no}의 할인율과 한도: ${nums.map((x) => x.join(" ")).join(", ")}`); ok("할인율과 한도가 모두 정수", nums.length > 0 && nums.every((x) => Number.isInteger(Number(x[1]))));
for (const [use, x] of Object.entries(made.출발)) if (!x.used) { const d = await ship(x.no), s = d.shipments.at(-1); ok(`출발 ${use} ${x.no}: 출발 대기, 포장 확인됨`, s.SHIPMENT_STATUS_CD === "AWAITING_DISPATCH" && !s.SHIPPED_AT && live(d).every((w) => w.PACK_VERIFIED_AT)); }
for (const [use, x] of Object.entries(made.반품)) if (!x.used) { const d = await ship(x.no); ok(`반품 ${use} ${x.no}: 두 벌, 배송 완료`, d.items[0].REQUEST_QTY === 2 && live(d).every((w) => w.DELIVERED_AT)); }
fs.writeFileSync(`${OUT}/stage.json`, JSON.stringify({ 상품: STYLE, 색: COLOR, 요청: no, 할인율: RATE, 앞: before, 뒤: after, 만든것: made, 틀림: bad }, null, 1));
say(bad.length ? `\n틀린 것 ${bad.length}개: ${bad.join(", ")}` : `\n모두 맞음. 값과 주문번호: ${OUT}/stage.json`); process.exit(bad.length ? 1 : 0);
