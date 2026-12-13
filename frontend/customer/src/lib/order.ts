"use client";

import type { components } from "@/api/schema";
import { channelFromUserAgent } from "@/lib/channel";
import type { ApiError } from "@/lib/auth";
import { accessToken } from "@/components/layout/session";

// 회원 주문·결제 API 호출 (고객 07 체크아웃, 구현 IM-490~IM-494). 액세스 토큰은 메모리의 로그인 상태에서 읽는다 (IM-382 A).

export type Quote = components["schemas"]["Quote"];
export type OrderView = components["schemas"]["OrderView"];
export type PaymentView = components["schemas"]["PaymentView"];
export type OrderLine = { skuId: number; qty: number };
export type Address = components["schemas"]["Address"];

async function call<T>(path: string, init: RequestInit = {}, key?: string): Promise<T> {
  const token = accessToken();
  const res = await fetch(path, {
    ...init,
    credentials: "same-origin",
    headers: {
      "X-Sales-Channel": channelFromUserAgent(navigator.userAgent),
      ...(init.body ? { "Content-Type": "application/json" } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...(key ? { "Idempotency-Key": key } : {}),
    },
  });
  if (!res.ok) {
    let body: { code?: string; detail?: string; paymentAmt?: number } = {};
    try {
      body = await res.json();
    } catch {
      // 본문 없는 오류
    }
    throw { status: res.status, code: body.code, detail: body.detail, paymentAmt: body.paymentAmt } as ApiError & { paymentAmt?: number };
  }
  return (await res.json()) as T;
}

/** 주문서 금액 미리 보기 (IM-490 A): 저장 없이 주문 생성과 같은 계산 */
export function quote(lines: OrderLine[]): Promise<Quote> {
  return call("/api/members/orders/quote", { method: "POST", body: JSON.stringify({ orderEntryPath: "CART", items: lines }) });
}

/** 주문 생성: 요청 키가 같으면 같은 주문을 돌려준다 (IM-51 A). expectedPaymentAmt는 미리 보기 금액 (IM-50 A) */
export function createOrder(
  key: string,
  lines: OrderLine[],
  expectedPaymentAmt: number,
  address: Address,
  appliedTermsVer: string,
): Promise<OrderView> {
  return call(
    "/api/members/orders",
    {
      method: "POST",
      body: JSON.stringify({ orderEntryPath: "CART", items: lines, expectedPaymentAmt, address, appliedTermsVer }),
    },
    key,
  );
}

export function startPayment(key: string, orderNo: string, paymentMethodCd: "CARD" | "EASY_PAY", easyPayProviderCd: string | null) {
  return call<PaymentView>(
    `/api/members/orders/${encodeURIComponent(orderNo)}/payments`,
    { method: "POST", body: JSON.stringify({ paymentMethodCd, easyPayProviderCd }) },
    key,
  );
}

export function confirmPayment(paymentNo: string, paymentKey: string, amount: number) {
  return call<PaymentView>(`/api/members/payments/${encodeURIComponent(paymentNo)}/confirm`, {
    method: "POST",
    body: JSON.stringify({ paymentKey, amount }),
  });
}

export function failPayment(paymentNo: string, code: string, message: string) {
  return call<PaymentView>(`/api/members/payments/${encodeURIComponent(paymentNo)}/fail`, {
    method: "POST",
    body: JSON.stringify({ code, message }),
  });
}

export function getOrder(orderNo: string): Promise<OrderView> {
  return call(`/api/members/orders/${encodeURIComponent(orderNo)}`);
}

export type MyInfo = components["schemas"]["MyInfo"];

export function getMe(): Promise<MyInfo> {
  return call("/api/members/me");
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
