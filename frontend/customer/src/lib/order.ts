"use client";

import type { FreebieResponse } from "./orderFreebies";

import type { components } from "@/api/schema";
import { channelFromUserAgent } from "@/lib/channel";
import { once } from "@/lib/once";
import type { ApiError } from "@/lib/auth";
import { accessToken, withToken } from "@/components/layout/session";
import { currentOs } from "@/lib/attribution";
import type { OrderCoupon } from "@/lib/coupons";
import type { AutoCancel, BetterPayment, OrderPayCondition, PayCondition, PaymentOffer } from "@/lib/paymentDiscount";

// 회원 주문·결제 API 호출 (고객 07 체크아웃, 구현 IM-490~IM-494). 액세스 토큰은 메모리의 로그인 상태에서 읽는다 (IM-382 A).

// 할인 칸 (2차, 16번 API계약_주문할인.md). 서버에 이 기능이 없으면 칸도 없다
type Discounts = { promotionDiscountAmt?: number; couponDiscountAmt?: number; pointUsedAmt?: number; depositUsedAmt?: number; employeeDiscountAmt?: number };
export type Quote = Omit<components["schemas"]["Quote"], "lines"> &
  Discounts & FreebieResponse & {
    lines?: (components["schemas"]["QuoteLine"] & { promotionDiscountAmt?: number; promotionNm?: string | null })[];
    /** 서버가 정한 잔액·상품 금액·최소 결제액 반영 사용 한도 */
    maxPointUseAmt?: number;
    /** 결제 수단 할인 (2차). 합계 promotionDiscountAmt에 이미 들어 있다 (상품 줄에는 따로) */
    paymentMethodDiscountAmt?: number;
    paymentMethodDiscountNm?: string | null;
    paymentOffers?: PaymentOffer[];
    betterPayment?: BetterPayment | null;
    /** 고른 쿠폰 가운데 쓰지 못한 것: 쿠폰 번호 → 까닭. 비어 있지 않으면 주문이 거절된다 */
    unusedCoupons?: Record<string, string>;
    availableCoupons?: OrderCoupon[];
  };
type RawView = components["schemas"]["OrderView"];
export type OrderView = Omit<RawView, "items"> &
  Discounts & FreebieResponse & {
    /** 구매를 확정하면 받을 적립금 (2차, 서버에 부탁함). 없으면 안내도 없다 */
    expectedPointAmt?: number;
    /** 결제 수단 할인을 받은 주문이 낼 수 있는 수단. 받지 않았으면 null */
    paymentCondition?: OrderPayCondition | null;
    /** 취소하고 있는 앞 결제 (다른 카드로 냄) */
    cancelingPaymentNo?: string | null;
    items?: (NonNullable<RawView["items"]>[number] & { itemPromotionDiscountAmt?: number; promotionNm?: string | null })[] };
export type PaymentView = components["schemas"]["PaymentView"] & { autoCancelStatusCd?: AutoCancel; payAgain?: boolean };
/** 합계의 세일 할인: 서버의 프로모션 할인 합계에서 따로 보이는 결제 수단 할인을 뺀다 */
export const saleOnly = (promotion?: number, paymentMethod?: number) => (promotion ?? 0) - (paymentMethod ?? 0);
export type OrderLine = { skuId: number; qty: number };
/** 고객이 고른 쿠폰: 상품(SKU)마다 한 장, 장바구니 한 장, 배송비 한 장 (IM-1363 A) */
export type CouponPicks = { items: Record<number, number>; cart: number | null; delivery: number | null };
export const NO_COUPONS: CouponPicks = { items: {}, cart: null, delivery: null };
export const pickedIds = (p: CouponPicks) => [...Object.values(p.items), p.cart, p.delivery].filter((x): x is number => x != null);

/** 고른 것만 요청에 넣는다: 고르지 않으면 쿠폰이 생기기 전과 같은 본문이다 */
function withCoupons(lines: OrderLine[], p: CouponPicks) {
  return {
    items: lines.map((l) => (p.items[l.skuId] == null ? l : { ...l, memberCouponId: p.items[l.skuId] })),
    ...(p.cart == null ? {} : { cartMemberCouponId: p.cart }),
    ...(p.delivery == null ? {} : { deliveryFeeMemberCouponId: p.delivery }),
  };
}
export type Address = components["schemas"]["Address"];

/** 회원 API 호출: 판매 채널·액세스 토큰·요청 키 머리글, 오류는 ApiError로 던진다. 204는 undefined */
export function memberCall<T>(path: string, init: RequestInit = {}, key?: string): Promise<T> {
  return once(path, init, () => send<T>(path, init, key), accessToken() ?? "");
}

async function send<T>(path: string, init: RequestInit, key?: string): Promise<T> {
  const res = await withToken((token) => fetch(path, {
    ...init,
    credentials: "same-origin",
    headers: {
      "X-Sales-Channel": channelFromUserAgent(navigator.userAgent),
      ...(init.body ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(key ? { "Idempotency-Key": key } : {}),
    },
  }));
  if (!res.ok) {
    let body: { code?: string; detail?: string; paymentAmt?: number; paymentNo?: string } = {};
    try {
      body = await res.json();
    } catch {
      // 본문 없는 오류
    }
    throw { status: res.status, code: body.code, detail: body.detail, paymentAmt: body.paymentAmt, paymentNo: body.paymentNo } as ApiError & { paymentAmt?: number; paymentNo?: string };
  }
  return (res.status === 204 ? undefined : await res.json()) as T;
}

/** 주문서 금액 미리 보기 (IM-490 A): 저장 없이 주문 생성과 같은 계산 */
/** postalCode를 주면 배송할 수 있는 지역인지도 본다 (STB-47 A): 아니면 409 DELIVERY_AREA_NOT_SUPPORTED */
export function quote(lines: OrderLine[], postalCode?: string, coupons: CouponPicks = NO_COUPONS, payment?: PayCondition, pointUseAmt?: number): Promise<Quote> {
  return memberCall("/api/members/orders/quote", { method: "POST", body: JSON.stringify({ orderEntryPath: "CART", ...withCoupons(lines, coupons), postalCode, payment, pointUseAmt }) });
}

/** 주문 생성 (기기 OS도 함께, IM-910 A): 요청 키가 같으면 같은 주문을 돌려준다 (IM-51 A). expectedPaymentAmt는 미리 보기 금액 (IM-50 A) */
export async function createOrder(
  key: string,
  lines: OrderLine[],
  expectedPaymentAmt: number,
  address: Address,
  appliedTermsVer: string,
  coupons: CouponPicks,
  book: { deliveryAddressId?: number | null; saveAddress?: boolean; makeDefaultAddress?: boolean } = {},
  payment?: PayCondition,
  pointUseAmt?: number,
): Promise<OrderView & { freebieNotice?: string | null }> {
  const result = await memberCall<OrderView & { freebieNotice?: string | null }>(
    "/api/members/orders",
    {
      method: "POST",
      // 주소록 (구현 IM-956 A): 고른 배송지 ID(최근 사용 일시), 새 주소 저장·기본으로
      body: JSON.stringify({ orderEntryPath: "CART", ...withCoupons(lines, coupons), expectedPaymentAmt, address, appliedTermsVer, osCd: currentOs(), ...book, payment, pointUseAmt }),
    },
    key,
  );
  // 생성 응답에만 있는 안내. 저장소 제한이 주문 성공을 실패로 바꾸면 안 된다.
  if (result.orderNo && result.freebieNotice) {
    try { sessionStorage.setItem(`monowave.freebie-notice:${result.orderNo}`, result.freebieNotice); } catch { /* 안내 저장만 생략 */ }
  }
  return result;
}

/** expectedPaymentAmt: 화면이 보인 금액. 주문의 금액과 다르면 서버가 결제를 시작하지 않는다 (IM-1367 A의 조건) */
export function startPayment(key: string, orderNo: string, paymentMethodCd: "CARD" | "EASY_PAY", easyPayProviderCd: string | null, expectedPaymentAmt?: number) {
  return memberCall<PaymentView>(
    `/api/members/orders/${encodeURIComponent(orderNo)}/payments`,
    { method: "POST", body: JSON.stringify({ paymentMethodCd, easyPayProviderCd, expectedPaymentAmt }) },
    key,
  );
}

export function confirmPayment(paymentNo: string, paymentKey: string, amount: number) {
  return memberCall<PaymentView>(`/api/members/payments/${encodeURIComponent(paymentNo)}/confirm`, {
    method: "POST",
    body: JSON.stringify({ paymentKey, amount }),
  });
}

/** 결제 상태 조회. 승인 결과를 못 받았을 때 PG를 다시 부르지 않고 이것으로만 확인한다 (구현 IM-1006 A) */
export function getPayment(paymentNo: string): Promise<PaymentView> {
  return memberCall(`/api/members/payments/${encodeURIComponent(paymentNo)}`);
}

export function failPayment(paymentNo: string, code: string, message: string) {
  return memberCall<PaymentView>(`/api/members/payments/${encodeURIComponent(paymentNo)}/fail`, {
    method: "POST",
    body: JSON.stringify({ code, message }),
  });
}

export function getOrder(orderNo: string): Promise<OrderView> {
  return memberCall(`/api/members/orders/${encodeURIComponent(orderNo)}`);
}

/** 로그인 없는 주문 조회 (고객 16, IM-954 A): 상태와 송장만. 하나라도 틀리면 404, 여러 번 틀리면 429 */
export type OrderLookup = components["schemas"]["OrderLookupResult"];
export function lookupOrder(body: { orderNo: string; postalCode: string; email: string }): Promise<OrderLookup> {
  return memberCall("/api/orders/lookup", { method: "POST", body: JSON.stringify(body) });
}

export type OrderSummary = components["schemas"]["OrderSummary"];

/** 주문 목록: 주문 일자 from~to(포함). 비우면 서버 기본 최근 3개월 (CM-45 A) */
export function listOrders(from: string, to: string): Promise<OrderSummary[]> {
  return memberCall(`/api/members/orders?from=${from}&to=${to}`);
}

/** 고객 출고 전 주문 전체 취소 (OC-370 A). 응답은 주문 상세 */
export function cancelOrder(orderNo: string): Promise<OrderView> {
  return memberCall(`/api/members/orders/${encodeURIComponent(orderNo)}/cancel`, { method: "POST" });
}

/** 고객 구매 확정 (IM-112 A). 응답은 주문 상세 */
export function confirmPurchase(orderNo: string, orderItemNo: string): Promise<OrderView> {
  return memberCall(
    `/api/members/orders/${encodeURIComponent(orderNo)}/items/${encodeURIComponent(orderItemNo)}/purchase-confirmation`,
    { method: "POST" },
  );
}

export type MyInfo = components["schemas"]["MyInfo"];

export function getMe(): Promise<MyInfo> {
  return memberCall("/api/members/me");
}

/** 결제를 마친 주문의 SKU 줄: 완료 쪽이 장바구니에서 뺀다 (주문 OC-367 A, IM-493 A) */
const PLACED = "monowave.placed.";
export function rememberPlaced(orderNo: string, skuIds: number[]) {
  sessionStorage.setItem(PLACED + orderNo, JSON.stringify(skuIds));
}
export function takePlaced(orderNo: string): number[] {
  const v = sessionStorage.getItem(PLACED + orderNo);
  sessionStorage.removeItem(PLACED + orderNo);
  try {
    return v ? (JSON.parse(v) as number[]) : [];
  } catch {
    return [];
  }
}
