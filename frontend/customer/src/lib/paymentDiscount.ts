import type { Coupon } from "@/lib/coupons";
import { PAY_METHODS, type PayMethod } from "@/lib/payment";

// 결제 수단 할인 (16번 API계약_결제수단할인.md, PYC-254 A, PYC-255 A). 할인과 금액은 모두 서버가 정하고, 화면은 수단을 저절로 바꾸지 않는다.

/** 할인이 걸리는 수단. 비어 있는 칸은 아무거나 된다. 카드사는 고객이 고른 값이고, 실제 카드는 서버가 PG 승인 정보와 견준다 */
export type PayCondition = { methodCd: string | null; easyPayProviderCd: string | null; cardCompanyCd: string | null };
export type PaymentOffer = {
  condition: PayCondition;
  name: string;
  benefit: Coupon["benefit"];
  minPurchaseAmt: number;
  stateCd: "APPLIED" | "MIN_PURCHASE" | "BUDGET_EXHAUSTED" | "LESS_BENEFICIAL";
  /** 최소 금액까지 모자란 금액 */
  shortAmt: number | null;
  paymentAmt: number;
};
export type BetterPayment = { condition: PayCondition; name: string; paymentAmt: number; saveAmt: number };
/** 할인받은 주문의 조건 (주문 상세) */
export type OrderPayCondition = PayCondition & { discountNm: string; discountAmt: number };
/** 다른 카드로 낸 결제의 자동 취소. null이면 승인하지 않아 돈이 나가지 않았다 */
export type AutoCancel = "PROCESSING" | "CANCELED" | "FAILED" | "UNKNOWN" | null;
export const MISMATCH = "PAYMENT_METHOD_MISMATCH";

const CARDS: Record<string, string> = {
  SHINHAN: "Shinhan Card",
  SAMSUNG: "Samsung Card",
  KB_KOOKMIN: "KB Kookmin Card",
  HYUNDAI: "Hyundai Card",
  LOTTE: "Lotte Card",
  HANA: "Hana Card",
  WOORI: "Woori Card",
  BC: "BC Card",
  NH_NONGHYUP: "NH Nonghyup Card",
};

/** 고른 수단과 카드사("" = 고르지 않음)를 요청의 모양으로 */
export const choiceOf = (method: string, card: string): PayCondition => {
  const m = PAY_METHODS.find((x) => x.code === method)!;
  return { methodCd: m.paymentMethodCd, easyPayProviderCd: m.easyPayProviderCd, cardCompanyCd: m.code === "CARD" && card && card !== OTHER_CARD ? card : null };
};
/** 행사가 없는 카드 */
export const OTHER_CARD = "OTHER_CARD";

export function fits(c: PayCondition, m: PayMethod): boolean {
  return (c.methodCd === null || c.methodCd === m.paymentMethodCd) && (c.easyPayProviderCd === null || c.easyPayProviderCd === m.easyPayProviderCd) && (c.cardCompanyCd === null || m.code === "CARD");
}
/** 조건에 맞는 첫 수단과 카드사: 더 유리한 수단을 고를 때 */
export const pickOf = (c: PayCondition): { method: string; card: string } => ({ method: PAY_METHODS.find((m) => fits(c, m))?.code ?? "CARD", card: c.cardCompanyCd ?? "" });

/** "a Shinhan Card", "Kakao Pay", "a credit or debit card" */
export function payName(c: PayCondition, article = false): string {
  if (c.cardCompanyCd) {
    const card = CARDS[c.cardCompanyCd] ?? "selected card";
    return article ? `${/^[AEIOU]/.test(card) ? "an" : "a"} ${card}` : card;
  }
  if (c.easyPayProviderCd) return PAY_METHODS.find((m) => m.easyPayProviderCd === c.easyPayProviderCd)?.label ?? "this payment method";
  return c.methodCd === "CARD" ? (article ? "a credit or debit card" : "Credit or debit card") : "a mobile wallet";
}
