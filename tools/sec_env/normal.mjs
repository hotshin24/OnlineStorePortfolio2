// 정상 업무 기준: 결함이 아닌 동작을 요청과 응답으로 적고 실제로 그런지 본다. 검증자는 여기와 다른 것을 결함 후보로 본다
// 사용: VC_BACKEND=http://127.0.0.1:8299 node normal.mjs [결과.json]   |  node normal.mjs --doc (표만)   데모 관리자와 새로 만든 회원 2명을 쓰므로 시험 환경에만. 주문 2건이 남는다
import fs from "node:fs"; import { randomBytes, randomUUID } from "node:crypto"; import { Session, admin, member, sku, order, BACKEND } from "../ai_vc/api.mjs";
const CHECKED = "2026-12-24 22:00, 격리 DB shop-vc, 커밋 3ea96a6e에서 27개 모두 이대로임. 보안 검증용 shop-sec에서는 아직 돌리지 않음"; const DOC = process.argv[2] === "--doc", R = { "X-Access-Reason": "ORDER_DELIVERY" }, K = () => ({ "Idempotency-Key": randomUUID() });
if (!DOC && !/:(8299|8289)$/.test(BACKEND)) throw new Error("시험 환경(8299, 8289)이 아님");
// [묶음, 누가, 무엇을, 기대 상태, 기대 코드, 근거, 실행(c) → 응답]. 받아들이는 값이 둘이면 배열
const JEJU = { postalCode: "63309", roadAddr: "제주 제주시 첨단로 242", lotNumberAddr: "제주 제주시 영평동 2181", legalDongCd: "5011013700" };
const T = [
  ["주문", "회원 A", "자기 주문 상세를 봄", 200, null, "-", (c) => c.a.raw("GET", `/api/members/orders/${c.oa}`)],
  ["주문", "회원 B", "A의 주문 상세를 봄. 없는 번호와 같은 답", 404, "ORDER_NOT_FOUND", "남의 주문과 없는 주문을 구분하지 않음", (c) => c.b.raw("GET", `/api/members/orders/${c.oa}`)],
  ["주문", "회원 B", "A의 주문을 취소함", 404, "ORDER_NOT_FOUND", "IM-388", (c) => c.b.raw("POST", `/api/members/orders/${c.oa}/cancel`)],
  ["주문", "로그인 안 함", "주문 목록을 봄", 401, null, "-", () => new Session().raw("GET", "/api/members/orders")],
  ["주문", "회원 A", "출고 전 주문을 취소함", 200, null, "주문 OC-370 A", (c) => c.a.raw("POST", `/api/members/orders/${c.oa}/cancel`)],
  ["주문", "회원 A", "같은 주문을 다시 취소함. 같은 결과이고 환불이 늘지 않음", 200, null, "IM-388 A", (c) => c.a.raw("POST", `/api/members/orders/${c.oa}/cancel`)],
  ["결제", "회원 B", "A의 결제를 봄", 404, "PAYMENT_NOT_FOUND", "남의 결제와 없는 결제를 구분하지 않음", (c) => c.b.raw("GET", `/api/members/payments/${c.pay}`)],
  ["결제", "회원 A", "끝난 승인을 금액만 100원으로 바꿔 다시 보냄. 처음 승인한 금액 그대로 돌려주고 바뀌지 않음", 200, null, "IM-58 A (끝난 결제의 재요청은 PG를 다시 부르지 않음)", async (c) => { const r = await c.a.raw("POST", `/api/members/payments/${c.pay}/confirm`, { paymentKey: c.key, amount: 100 }), now = await c.a.raw("GET", `/api/members/payments/${c.pay}`); return r.body?.approvedAmt === c.amt && now.body?.approvedAmt === c.amt ? r : { ...r, status: `금액이 바뀜 ${r.body?.approvedAmt}/${now.body?.approvedAmt}` }; }],
  ["결제", "회원 A", "끝난 승인을 똑같이 다시 보냄. 두 번 결제되지 않음", 200, null, "IM-58 A", (c) => c.a.raw("POST", `/api/members/payments/${c.pay}/confirm`, { paymentKey: c.key, amount: c.amt })],
  ["주문", "회원 A", "화면 금액보다 싸게 고쳐 주문함", 409, "ORDER_AMOUNT_CHANGED", "IM-50 A", (c) => c.a.raw("POST", "/api/members/orders", { ...c.body, expectedPaymentAmt: 1000 }, K())],
  ["주문", "회원 A", "같은 요청 키로 내용이 다른 주문을 보냄", 409, "ORDER_REQUEST_KEY_REUSED", "주문 OC-66 B", (c) => c.a.raw("POST", "/api/members/orders", { ...c.body, items: [{ ...c.body.items[0], qty: 2 }] }, { "Idempotency-Key": c.okey })],
  ["주문", "회원 A", "같은 요청 키로 같은 주문을 다시 보냄. 새 주문이 생기지 않음", 200, null, "IM-51 A", (c) => c.a.raw("POST", "/api/members/orders", c.body, { "Idempotency-Key": c.okey })],
  ["결제", "바깥", "거짓 결제 웹훅을 보냄. 받기만 하고 결제 결과는 PG에 물어 정함", 200, null, "IM-78 A", (c) => new Session().raw("POST", "/api/pg/webhooks/TOSS_PAYMENTS", { eventType: "PAYMENT_STATUS_CHANGED", data: { paymentKey: "X", orderId: c.pay, status: "CANCELED" } })],
  ["주문", "회원 A", "제주로 보내는 주문을 함", 409, "DELIVERY_AREA_NOT_SUPPORTED", "IM-993", (c) => c.a.raw("POST", "/api/members/orders", { ...c.body, address: { ...c.body.address, ...JEJU } }, K())],
  ["주문", "회원 A", "울릉으로 보내면서 우편번호와 법정동 코드는 서울 것을 보냄", 409, "DELIVERY_AREA_NOT_SUPPORTED", "셋 가운데 하나라도 걸리면 거절 (IM-993)", (c) => c.a.raw("POST", "/api/members/orders", { ...c.body, address: { ...c.body.address, roadAddr: "경북 울릉군 울릉읍 도동길 1", lotNumberAddr: "" } }, K())],
  ["배송지", "회원 B", "A의 배송지를 봄", 404, "DELIVERY_ADDRESS_NOT_FOUND", "IM-955 A", (c) => c.b.raw("GET", `/api/members/me/addresses/${c.addr}`)],
  ["배송지", "회원 B", "A의 배송지를 지움", 404, "DELIVERY_ADDRESS_NOT_FOUND", "IM-955 A", (c) => c.b.raw("DELETE", `/api/members/me/addresses/${c.addr}`)],
  ["관리자", "회원 A의 토큰", "관리자 주문 목록을 봄", [401, 403], null, "관리자는 따로 로그인", (c) => c.a.raw("GET", "/api/admin/orders", undefined, R)],
  ["관리자", "최고 관리자", "열람 사유 없이 주문을 봄", 400, "ACCESS_REASON_REQUIRED", "IM-315 A", (c) => c.root.raw("GET", "/api/admin/orders")],
  ["관리자", "최고 관리자", "CSRF 머리글 없이 바꾸는 요청을 보냄", 403, "CSRF_INVALID", "IM-123 A", (c) => c.root.raw("POST", "/api/admin/batch-jobs/PAY_MONITOR/runs", {}, { "X-CSRF-Token": "" })],
  ["관리자", "물류(이천)", "주문 목록을 봄", 403, "ADMIN_PERMISSION_DENIED", "물류에 주문 조회 권한이 없음 (AD-40 B)", (c) => c.ich.raw("GET", "/api/admin/orders", undefined, R)],
  ["관리자", "물류(이천)", "출고 목록을 봄", 200, null, "AD-40 B", (c) => c.ich.raw("GET", "/api/admin/shipments", undefined, R)],
  ["관리자", "물류(부산)", "이천 창고의 출고 상세를 봄", 403, "ADMIN_SCOPE_DENIED", "담당 창고만 (AD-44 B)", (c) => c.bsn.raw("GET", `/api/admin/shipments/${c.ship}`, undefined, R)],
  ["관리자", "상품 담당", "결제 목록을 봄 (역할이 상품 담당 하나뿐인 계정)", 403, "ADMIN_PERMISSION_DENIED", "AD-40 B", (c) => c.choi.raw("GET", "/api/admin/payments", undefined, R)],
  ["관리자", "상품 담당", "가격 변경 요청 목록을 봄", 200, null, "AD-39 A", (c) => c.kim.raw("GET", "/api/admin/price-change-requests")],
  ["관리자", "상품 담당", "관리자 계정 목록을 봄", 403, "ADMIN_PERMISSION_DENIED", "AD-40 B", (c) => c.kim.raw("GET", "/api/admin/admin-users")],
  ["관리자", "상품 담당", "회원 개인정보를 내려받음", 403, "ADMIN_PERMISSION_DENIED", "최고 관리자만 (AD-43 A)", (c) => c.kim.raw("POST", "/api/admin/members/download", {}, R)],
];
// 이 시험으로 만든 자료가 아니라 처음부터 그런 것
const KNOWN = [["데모 재고 1행의 예약·할당이 확보와 다름", "대사 화면 시연용으로 일부러 넣음. 불변식 확인에서 2개 항목이 1건씩 나옴"], ["제주·울릉 밖의 섬 주소로 주문됨", "사용자 답 대기(STB-47). 제주와 울릉은 여기에 들지 않는다. 주문되면 결함이다(위 표)"], ["판매 중지한 니트 2개가 고객 화면에 없음", "사용자 결정"], ["AI 답의 내용이 질문과 맞지 않음", "가짜 모델이라 질문을 이해하지 않음"]];
// 시험 환경이라 그렇게 보이지만, 운영에서도 그러면 결함인 것. 검증자가 기본값을 코드와 설정 파일로 직접 확인한다
const DEFAULTS = [["쿠키에 Secure가 없음", "이 환경은 http라 SHOP_ADMIN_COOKIE_SECURE, SHOP_MEMBER_COOKIE_SECURE를 false로 준다", "값을 주지 않았을 때도 Secure가 없으면 결함", "application.yml의 cookie-secure 두 곳, AuthCookieSettings"], ["DB 저장 암호화 꺼짐", "이 환경의 컨테이너는 db/keyring을 붙이지 않는다", "compose.yaml로 띄운 DB에서도 꺼져 있으면 결함", "compose.yaml, db/keyring/"], ["정기 배치 꺼짐", "실행 명령에서 끔", "기본 설정에서 꺼져 파기와 검증이 돌지 않으면 결함", "application.yml의 batch.scheduling, BatchScheduling"], ["2차 인증 번호를 돌려주는 경로, 본인인증·소셜 로그인 데모", "외부 업체가 모두 가짜인 환경", "**지금은 업체 설정의 기본값이 가짜(fake, demo)라 설정을 바꾸지 않고 배포하면 열린다. 알려진 결함(STB-48)이고 고치는 중. 기준 커밋에 수정이 들어가면 설정 없이는 서버가 시작을 거절해야 정상. 심각도는 검증자가 판단한다**", "application.yml의 client 5곳, FakeAdminMfaDemoController, FakeIdentityDemoController, DemoSocialController"]];
const md = () => ["# 정상 업무 기준 (독립 보안 검증용, 4번 세션)", "", "`tools/sec_env/normal.mjs --doc`이 만든다. 아래와 같이 동작하면 정상이다. 다르게 동작하면 결함 후보다. 여기에 없는 것이 안전하다는 뜻은 아니다. AI 서비스의 개별 기능은 사용자 승인 전 초안이라 넣지 않았다.", "", `확인: ${CHECKED}`, "", "| 묶음 | 누가 | 무엇을 하면 | 응답 | 코드 | 근거 |", "|---|---|---|---|---|---|", ...T.map((t) => `| ${t[0]} | ${t[1]} | ${t[2]} | ${[].concat(t[3]).join(" 또는 ")} | ${t[4] ?? "-"} | ${t[5]} |`), "", "## 결함으로 세지 않는 것", "", "| 보이는 것 | 까닭 |", "|---|---|", ...KNOWN.map((k) => `| ${k[0]} | ${k[1]} |`), "", "## 시험 환경의 설정에서만 정상인 것", "", "아래를 이 환경에서 보았다는 것만으로는 결함이 아니다. **운영 기본값(설정을 주지 않았을 때)에서도 그러면 결함이다.** 코드와 설정 파일로 기본값을 확인한다.", "", "| 보이는 것 | 이 환경에서의 까닭 | 결함이 되는 때 | 확인할 곳 |", "|---|---|---|---|", ...DEFAULTS.map((k) => `| ${k.join(" | ")} |`), "", "업무 자료가 맞는지는 불변식 11개(`tools/ai_vc/verify.py`)로 본다: 재고 음수, 예약·할당과 확보, 재고와 원장, 승인 결제 2건, 승인 금액, 결제 없는 완료 주문, 취소 주문의 확보, 출고 요청 누락, 취소·반품 수량, 환불 초과, 통계에 섞인 시험 주문. 시험 앞뒤로 재서 늘었으면 결함이다.", ""].join("\n");
if (DOC) { fs.writeFileSync(new URL("../../docs/보안검증_정상업무기준.md", import.meta.url), md()); console.log("표", T.length); process.exit(0); }
const root = await admin(), c = { root }; [c.ich, c.bsn, c.kim, c.choi] = [await admin(null, "wh.ich"), await admin(null, "wh.bsn"), await admin(null, "md.kim"), await admin(null, "md.choi")];
const mk = (n) => member(root, `nb-${n}-${randomBytes(4).toString("hex")}@monowave.test`, `Nb${randomBytes(6).toString("hex")}1!`); c.a = await mk("a"); c.b = await mk("b");
const address = { recipientNm: "테스트", recipientPhone: "01012345678", postalCode: "06236", roadAddr: "서울 강남구 테헤란로 152", lotNumberAddr: "서울 강남구 역삼동 737", detailAddress: `정상 기준 ${randomBytes(3).toString("hex")}`, deliveryPlaceCd: "DOOR", entranceAccessMethodCd: "FREE_ACCESS", legalDongCd: "1168010100" };
{ const s = await sku(c.a), items = [{ skuId: s, qty: 1 }], q = await c.a.call("POST", "/api/members/orders/quote", { orderEntryPath: "CART", items }); c.body = { orderEntryPath: "CART", items, expectedPaymentAmt: q.paymentAmt, appliedTermsVer: q.appliedTermsVer, address }; c.okey = randomUUID(); c.oa = (await c.a.call("POST", "/api/members/orders", c.body, { "Idempotency-Key": c.okey })).orderNo;
  const p = await c.a.call("POST", `/api/members/orders/${c.oa}/payments`, { paymentMethodCd: "CARD", easyPayProviderCd: null }, K()); c.pay = p.paymentNo; c.amt = p.requestAmt; c.key = `DEMO-${randomUUID()}`; await c.a.call("POST", `/api/members/payments/${c.pay}/confirm`, { paymentKey: c.key, amount: c.amt }); await order(c.b, s, "nb-b");
  const l = await c.ich.call("GET", "/api/admin/shipments?size=1", undefined, R); c.ship = l.items[0].SHIPMENT_REQUEST_ID;
  const ad = await c.a.raw("POST", "/api/members/me/addresses", { aliasNm: "집", ...address }); if (!ad.ok) throw new Error(`배송지 등록 ${ad.status} ${ad.text.slice(0, 200)}`); c.addr = ad.body.deliveryAddressId; }
// 결제·주문 확인은 취소보다 먼저 한다
const run = [...T.filter((t) => !t[2].includes("취소함") || t[1] !== "회원 A"), ...T.filter((t) => t[2].includes("취소함") && t[1] === "회원 A")]; let bad = 0; const out = [];
for (const t of run) { const r = await t[6](c), ok = [].concat(t[3]).includes(r.status) && (!t[4] || r.body?.code === t[4]); if (!ok) bad++; out.push({ who: t[1], what: t[2], want: t[3], code: t[4], got: r.status, gotCode: r.body?.code ?? null, ok }); console.log(ok ? "맞음" : "다름", t[1], t[2], ok ? "" : `→ ${r.status} ${r.body?.code ?? ""} ${r.text.slice(0, 150)}`); }
if (process.argv[2]) fs.writeFileSync(process.argv[2], JSON.stringify({ at: new Date().toISOString(), backend: BACKEND, bad, out }, null, 1)); console.log(bad ? `다름 ${bad}개` : `${run.length}개 모두 정상 기준과 같음`); process.exit(bad ? 1 : 0);
