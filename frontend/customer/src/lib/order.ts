"use client";

import type { components } from "@/api/schema";
import { channelFromUserAgent } from "@/lib/channel";
import { once } from "@/lib/once";
import type { ApiError } from "@/lib/auth";
import { accessToken, withToken } from "@/components/layout/session";
import { currentOs } from "@/lib/attribution";

// 회원 주문·결제 API 호출 (고객 07 체크아웃, 구현 IM-490~IM-494). 액세스 토큰은 메모리의 로그인 상태에서 읽는다 (IM-382 A).

export type Quote = components["schemas"]["Quote"];
export type OrderView = components["schemas"]["OrderView"];
export type PaymentView = components["schemas"]["PaymentView"];
export type OrderLine = { skuId: number; qty: number };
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
    let body: { code?: string; detail?: string; paymentAmt?: number } = {};
    try {
      body = await res.json();
    } catch {
      // 본문 없는 오류
    }
    throw { status: res.status, code: body.code, detail: body.detail, paymentAmt: body.paymentAmt } as ApiError & { paymentAmt?: number };
  }
  return (res.status === 204 ? undefined : await res.json()) as T;
}

/** 주문서 금액 미리 보기 (IM-490 A): 저장 없이 주문 생성과 같은 계산 */
/** postalCode를 주면 배송할 수 있는 지역인지도 본다 (STB-47 A): 아니면 409 DELIVERY_AREA_NOT_SUPPORTED */
export function quote(lines: OrderLine[], postalCode?: string): Promise<Quote> {
  return memberCall("/api/members/orders/quote", { method: "POST", body: JSON.stringify({ orderEntryPath: "CART", items: lines, postalCode }) });
}

/** 주문 생성 (기기 OS도 함께, IM-910 A): 요청 키가 같으면 같은 주문을 돌려준다 (IM-51 A). expectedPaymentAmt는 미리 보기 금액 (IM-50 A) */
export function createOrder(
  key: string,
  lines: OrderLine[],
  expectedPaymentAmt: number,
  address: Address,
  appliedTermsVer: string,
  book: { deliveryAddressId?: number | null; saveAddress?: boolean; makeDefaultAddress?: boolean } = {},
): Promise<OrderView> {
  return memberCall(
    "/api/members/orders",
    {
      method: "POST",
      // 주소록 (구현 IM-956 A): 고른 배송지 ID(최근 사용 일시), 새 주소 저장·기본으로
      body: JSON.stringify({ orderEntryPath: "CART", items: lines, expectedPaymentAmt, address, appliedTermsVer, osCd: currentOs(), ...book }),
    },
    key,
  );
}

export function startPayment(key: string, orderNo: string, paymentMethodCd: "CARD" | "EASY_PAY", easyPayProviderCd: string | null) {
  return memberCall<PaymentView>(
    `/api/members/orders/${encodeURIComponent(orderNo)}/payments`,
    { method: "POST", body: JSON.stringify({ paymentMethodCd, easyPayProviderCd }) },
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
