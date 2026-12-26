"use client";

// PG 어댑터 자리 (구현 IM-492 A). 지금 PG는 가짜 구현(IM-54 A)이라 화면 안 데모 PG 창에서 결제·취소를 누른다.
// 실제 PG(토스 결제창)를 계약하면 PaymentDialog의 데모 창 자리만 PG SDK 호출로 바꾸고, 시작·승인·실패 API는 그대로 쓴다.

export type PayMethod = { code: string; label: string; paymentMethodCd: "CARD" | "EASY_PAY"; easyPayProviderCd: string | null };

/** 1차 결제 수단: 카드·간편결제 (IM-55 A, 결제 시작 API의 값) */
export const PAY_METHODS: PayMethod[] = [
  { code: "CARD", label: "Credit or debit card", paymentMethodCd: "CARD", easyPayProviderCd: null },
  { code: "NAVER_PAY", label: "Naver Pay", paymentMethodCd: "EASY_PAY", easyPayProviderCd: "NAVER_PAY" },
  { code: "KAKAO_PAY", label: "Kakao Pay", paymentMethodCd: "EASY_PAY", easyPayProviderCd: "KAKAO_PAY" },
  { code: "TOSS_PAY", label: "Toss Pay", paymentMethodCd: "EASY_PAY", easyPayProviderCd: "TOSS_PAY" },
  { code: "PAYCO", label: "PAYCO", paymentMethodCd: "EASY_PAY", easyPayProviderCd: "PAYCO" },
  { code: "SAMSUNG_PAY", label: "Samsung Pay", paymentMethodCd: "EASY_PAY", easyPayProviderCd: "SAMSUNG_PAY" },
  { code: "APPLE_PAY", label: "Apple Pay", paymentMethodCd: "EASY_PAY", easyPayProviderCd: "APPLE_PAY" },
];

/** 잠금 충돌로 처리하지 못함 (409, 서버가 이미 3번 시도). 고객이 다시 누른다 (구현 IM-1005 A) */
export { LOCK_RETRY, LOCK_RETRY_TEXT } from "./lockRetry";

/** 완료 쪽 주소. paymentNo를 주면 결과를 아직 모르는 결제라 그 쪽이 이어서 확인한다 (IM-1007 A) */
export function completeHref(orderNo: string, paymentNo?: string): string {
  return `/checkout/complete?order=${encodeURIComponent(orderNo)}${paymentNo ? `&payment=${encodeURIComponent(paymentNo)}` : ""}`;
}

/** 결제 시작 요청 키 (STB-37): 같은 주문·같은 수단이면 시작이 성공할 때까지 같은 키로 보낸다. 응답만 끊겨도 결제 시도가 하나 더 생기지 않는다.
 *  수단을 바꾸면 새 키 — 같은 키면 서버가 앞 수단의 결제를 돌려준다. 시작이 성공하면 쓰는 쪽이 null로 비운다. */
export type StartKey = { target: string; key: string } | null;
export function startKeyFor(prev: StartKey, orderNo: string, methodCode: string): NonNullable<StartKey> {
  const target = `${orderNo}|${methodCode}`;
  return prev?.target === target ? prev : { target, key: crypto.randomUUID() };
}

/** 데모 PG가 돌려주는 결제 키 (실제 PG는 결제창이 돌려준다) */
export function demoPaymentKey(): string {
  return `DEMO-${crypto.randomUUID()}`;
}

/** 사용자가 PG 창을 닫았을 때의 실패 코드 (토스 PAY_PROCESS_CANCELED, 결제 USER_ABORTED로 대응) */
export const USER_CANCEL_CODE = "PAY_PROCESS_CANCELED";

/** SDK 취소와 리다이렉트 취소를 서버 실패 코드 하나로 정규화한다. */
export function isPaymentCanceled(code: unknown): boolean {
  return code === "USER_CANCEL" || code === USER_CANCEL_CODE;
}
