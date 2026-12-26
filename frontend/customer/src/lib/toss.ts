"use client";

import { confirmPayment, getPayment, memberCall } from "./order";
import type { PayMethod } from "./payment";
import type { TossPaymentWindow } from "./tossWindow";

export const TEST_PAYMENT_NOTICE = "TEST PAYMENT · No real money will be charged";
export type TossSelection = { method?: string; card?: { easyPay?: string }; code?: string };
export type AgreementWidget = Disposable & { on(event: "agreementStatusChange", callback: (status: { agreedRequiredTerms: boolean }) => void): void; getAgreementStatus(): { agreedRequiredTerms: boolean } };
type Disposable = { destroy(): Promise<void> };
export type MethodWidget = Disposable & { getSelectedPaymentMethod(): TossSelection };
export type TossWidgets = {
  setAmount(amount: { currency: "KRW"; value: number }): Promise<void>;
  renderPaymentMethods(options: { selector: string }): Promise<MethodWidget>;
  renderAgreement(options: { selector: string }): Promise<AgreementWidget>;
  requestPayment(options: { orderId: string; orderName: string; successUrl: string; failUrl: string; windowTarget: "self" }): Promise<void>;
};
declare global { interface Window { TossPayments?: (key: string) => { widgets(options: { customerKey: string }): TossWidgets; payment(options: { customerKey: string }): TossPaymentWindow } } }

export type PaymentConfig = { pg: "FAKE" } | { pg: "TOSS_TEST"; clientKey: string };
export async function paymentConfig(): Promise<PaymentConfig> {
  const value = await memberCall<{ pg: string; clientKey?: string }>("/api/members/payments/pg-config");
  if (value.pg === "FAKE") return { pg: "FAKE" };
  if (value.pg !== "TOSS_TEST" || !/^test_(?:gck|ck)_/.test(value.clientKey ?? "") || value.clientKey!.toLowerCase().includes("live")) throw new Error("Test payment configuration is unavailable");
  return { pg: "TOSS_TEST", clientKey: value.clientKey! };
}
export async function paymentPg(): Promise<"FAKE" | "TOSS_TEST"> {
  return (await paymentConfig()).pg;
}

let sdk: Promise<void> | undefined;
export function loadToss(): Promise<void> {
  if (window.TossPayments) return Promise.resolve();
  if (!sdk) sdk = new Promise<void>((resolve, reject) => {
    const script = document.createElement("script");
    const timer = window.setTimeout(() => failed(), 15000);
    function failed() { window.clearTimeout(timer); script.remove(); sdk = undefined; reject(new Error("Payment SDK unavailable")); }
    script.src = "https://js.tosspayments.com/v2/standard";
    script.onload = () => { window.clearTimeout(timer); if (window.TossPayments) resolve(); else failed(); };
    script.onerror = failed;
    document.head.appendChild(script);
  });
  return sdk;
}

/** Only card and the supported test wallets reach our payment-start API. */
export function tossMethod(selected: TossSelection): PayMethod | null {
  if (selected.method !== "CARD") return null;
  const easy = selected.card?.easyPay;
  if (!easy) return { code: "CARD", label: "Card", paymentMethodCd: "CARD", easyPayProviderCd: null };
  const providers: Record<string, string> = { TOSSPAY: "TOSS_PAY", NAVERPAY: "NAVER_PAY", SAMSUNGPAY: "SAMSUNG_PAY", APPLEPAY: "APPLE_PAY" };
  const provider = providers[easy];
  return provider ? { code: provider, label: easy, paymentMethodCd: "EASY_PAY", easyPayProviderCd: provider } : null;
}

export type TossAttempt = { paymentNo: string; orderNo: string; amount: number; owner: string; sent?: boolean; at: number };
const ATTEMPT = "monowave.toss.attempt";
export function saveTossAttempt(attempt: TossAttempt) { sessionStorage.setItem(ATTEMPT, JSON.stringify(attempt)); }
export function readTossAttempt(): TossAttempt | null {
  try {
    const v = JSON.parse(sessionStorage.getItem(ATTEMPT) ?? "null");
    return typeof v?.paymentNo === "string" && typeof v.orderNo === "string" && Number.isSafeInteger(v.amount) && typeof v.owner === "string" && Date.now() - v.at < 3600000 ? v : null;
  } catch { return null; }
}


const approvals = new Map<string, Promise<void>>();
/** One in-flight approval per tab; a reloaded page can only read a previously sent attempt. */
export function approveTossOnce(attempt: TossAttempt, paymentKey: string, isCurrent: () => boolean): Promise<void> {
  const active = approvals.get(attempt.paymentNo);
  if (active) return active;
  const task = (async () => {
    const view = await getPayment(attempt.paymentNo);
    if (!isCurrent()) throw new Error("Account changed");
    const current = readTossAttempt();
    if (current?.paymentNo !== attempt.paymentNo) throw new Error("Payment session changed");
    if (view.paymentStatusCd !== "READY" || current.sent) return;
    saveTossAttempt({ ...attempt, sent: true });
    await confirmPayment(attempt.paymentNo, paymentKey, attempt.amount);
  })();
  approvals.set(attempt.paymentNo, task);
  return task;
}
