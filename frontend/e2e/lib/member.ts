import { randomUUID } from "node:crypto";
import type { APIRequestContext, Page } from "@playwright/test";

// 회원 데이터 만들기 (IM-849 A): 테스트마다 새 회원·주문을 고객 앱 주소(/api → 백엔드)로 만든다.
// page.request를 쓰면 쿠키(SHOP_RT 리프레시)가 브라우저 컨텍스트에 남아 화면이 로그인 상태로 뜬다.

export const H = { "X-Sales-Channel": "PC" };

export const CONSENTS = [
  ["TERMS_OF_SERVICE", true], ["PRIVACY_NOTICE", true], ["ADVERTISING_SMS", false], ["ADVERTISING_EMAIL", false], ["ADVERTISING_PUSH", false],
  ["NIGHT_ADVERTISING", false], ["MARKETING_PRIVACY_COLLECTION", false], ["BODY_INFORMATION", false], ["ADVERTISING_PLATFORM_SHARE", false],
  ["ANALYTICS_OVERSEAS_TRANSFER", false], ["PRIVACY_USAGE_NOTICE", true], ["REFUND_ACCOUNT_STORAGE", false],
].map(([item, agreed]) => ({ item, agreed }));

export type Member = { email: string; password: string; memberNo: string; token: string };

// eslint-disable-next-line @typescript-eslint/no-explicit-any -- 테스트 준비용 응답은 필요한 칸만 읽는다
async function ok(r: Awaited<ReturnType<APIRequestContext["post"]>>, what: string): Promise<any> {
  if (!r.ok()) throw new Error(`${what}: ${r.status()} ${await r.text()}`);
  return r.status() === 204 ? undefined : r.json();
}

/** 데모 본인인증(새 사람) → 가입 → 로그인. 반환 토큰은 API 호출용 */
export async function newMember(rq: APIRequestContext, password = "Test1234!"): Promise<Member> {
  const email = `e2e-${randomUUID().slice(0, 12)}@monowave.test`;
  const s = await ok(await rq.post("/api/members/identity-verifications", { headers: H, data: { method: "MOBILE_PHONE", purpose: "JOIN" } }), "본인인증 시작");
  const tx = encodeURIComponent(s.transactionNo);
  await ok(await rq.post(`/api/members/identity-verifications/${tx}/demo-subject`, { headers: H, data: { subject: "NEW_PERSON" } }), "데모 대상");
  await ok(await rq.post(`/api/members/identity-verifications/${tx}/complete`, { headers: H }), "본인인증 완료");
  const j = await ok(await rq.post("/api/members/signup", { headers: H, data: { email, password, nickname: null, consents: CONSENTS } }), "가입");
  const token = await login(rq, email, password);
  return { email, password, memberNo: j.memberNo, token };
}

export async function login(rq: APIRequestContext, email: string, password: string): Promise<string> {
  const r = await ok(await rq.post("/api/members/login", { headers: H, data: { email, password, deviceIdentifier: `e2e-${randomUUID()}` } }), "로그인");
  return r.accessToken;
}

const auth = (m: Member) => ({ ...H, Authorization: `Bearer ${m.token}` });

/** 이천 출고 센터 재고가 넉넉한 구매 가능 SKU (상품 목록 → 상세) */
export async function buyableSku(rq: APIRequestContext, skip = 0): Promise<{ skuId: number; styleNo: string; name: string; sizeCd: string }> {
  const list = await ok(await rq.get("/api/products?size=40", { headers: H }), "상품 목록");
  const found: { skuId: number; styleNo: string; name: string; sizeCd: string }[] = [];
  for (const card of list.items) {
    const d = await ok(await rq.get(`/api/products/${card.styleNo}`, { headers: H }), "상품 상세");
    for (const c of (d.colors ?? []).slice(0, 1)) for (const k of c.skus ?? [])   // 상세가 처음 여는 컬러만 (화면에서 바로 고를 수 있게)
      if (k.purchasable && !k.soldOut && (k.remainingQty == null || k.remainingQty > 3)) found.push({ skuId: k.skuId, styleNo: card.styleNo, name: d.styleNm, sizeCd: k.sizeCd});
    if (found.length > skip + 5) break;
  }
  if (found.length <= skip) throw new Error("구매 가능 SKU 없음");
  return found[skip + Math.floor(Math.random() * 5) % (found.length - skip)];
}

/** 주문마다 다른 상세 주소 (배송지 해시가 상세 주소를 포함) */
export const uniqueDetail = () => `${Math.floor(Math.random() * 90) + 10}층 ${randomUUID().slice(0, 8)}호`;

export const ADDRESS = {
  recipientNm: "테스트", recipientPhone: "01012345678", postalCode: "06236", roadAddr: "서울 강남구 테헤란로 152", lotNumberAddr: "서울 강남구 역삼동 737",
  detailAddress: "10층", deliveryPlaceCd: "DOOR", entranceAccessMethodCd: "FREE_ACCESS", legalDongCd: "1168010100",
};

/** 주문 만들기(결제 전). pay면 데모 PG로 카드 결제 승인까지 */
export async function placeOrder(rq: APIRequestContext, m: Member, skuId: number | number[], pay = true, qty = 1): Promise<string> {
  const items = [skuId].flat().map((id) => ({ skuId: id, qty }));
  const q = await ok(await rq.post("/api/members/orders/quote", { headers: auth(m), data: { orderEntryPath: "CART", items } }), "미리 보기");
  const o = await ok(await rq.post("/api/members/orders", {
    headers: { ...auth(m), "Idempotency-Key": randomUUID() },
    // 상세 주소를 주문마다 다르게: 같은 배송지 7일 합계로 재판매 의심 자동 보류(IM-851)가 걸리지 않게
    data: { orderEntryPath: "CART", items, expectedPaymentAmt: q.paymentAmt, address: { ...ADDRESS, detailAddress: uniqueDetail() }, appliedTermsVer: q.appliedTermsVer },
  }), "주문 생성");
  if (!pay) return o.orderNo;
  const p = await ok(await rq.post(`/api/members/orders/${o.orderNo}/payments`, {
    headers: { ...auth(m), "Idempotency-Key": randomUUID() }, data: { paymentMethodCd: "CARD", easyPayProviderCd: null },
  }), "결제 시작");
  await ok(await rq.post(`/api/members/payments/${p.paymentNo}/confirm`, { headers: auth(m), data: { paymentKey: `DEMO-${randomUUID()}`, amount: p.requestAmt } }), "결제 승인");
  return o.orderNo;
}

/** 새 회원으로 로그인한 채 화면을 연다 (리프레시 쿠키가 브라우저 컨텍스트에 있음) */
export async function signedIn(page: Page): Promise<Member> {
  return newMember(page.request);
}

/** 고객 주문 전체 취소 (출고 전, OC-370 A) */
export async function cancelOrder(rq: APIRequestContext, m: Member, orderNo: string): Promise<void> {
  await ok(await rq.post(`/api/members/orders/${orderNo}/cancel`, { headers: auth(m) }), "주문 취소");
}
