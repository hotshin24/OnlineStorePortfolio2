"use client";

import type { PayMethod } from "./payment";

export type TossWindowRequest = {
  method: "CARD";
  amount: { currency: "KRW"; value: number };
  orderId: string;
  orderName: string;
  successUrl: string;
  failUrl: string;
  card: { flowMode: "DEFAULT" | "DIRECT"; easyPay?: string };
};
export type TossPaymentWindow = { requestPayment(options: TossWindowRequest): Promise<void> };

const wallets: Record<string, string> = { TOSS_PAY: "TOSSPAY", NAVER_PAY: "NAVERPAY", SAMSUNG_PAY: "SAMSUNGPAY", APPLE_PAY: "APPLEPAY" };
export function isSafari(userAgent: string): boolean {
  return /Safari/i.test(userAgent) && !/Chrome|Chromium|CriOS|Edg|OPR|FxiOS|Android/i.test(userAgent);
}
export function tossUnavailable(code: string, safari: boolean): string | null {
  if (code === "KAKAO_PAY" || code === "PAYCO") return "Unavailable with the current Toss test payment setup. Choose another payment method.";
  if (code === "APPLE_PAY" && !safari) return "Available in Safari only";
  if (code !== "CARD" && !wallets[code]) return "This payment method is unavailable";
  return null;
}
/** Leave windowTarget unset: the SDK uses iframe on PC and self on mobile. */
export function tossWindowRequest(method: PayMethod, paymentNo: string, amount: number, name: string, origin: string): TossWindowRequest {
  const easyPay = wallets[method.code];
  if (method.code !== "CARD" && !easyPay) throw new Error("Unsupported test payment method");
  if (!Number.isSafeInteger(amount) || amount <= 0) throw new Error("Invalid payment amount");
  return {
    method: "CARD", amount: { currency: "KRW", value: amount }, orderId: paymentNo,
    orderName: name.slice(0, 100), successUrl: `${origin}/checkout/toss/success`, failUrl: `${origin}/checkout/toss/fail`,
    card: easyPay ? { flowMode: "DIRECT", easyPay } : { flowMode: "DEFAULT" },
  };
}
export function retryCheckoutHref(orderNo: string, canceled = false): string {
  return `/checkout?retryOrder=${encodeURIComponent(orderNo)}${canceled ? "&paymentCanceled=1" : ""}`;
}
