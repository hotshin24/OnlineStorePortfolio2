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

/** 데모 PG가 돌려주는 결제 키 (실제 PG는 결제창이 돌려준다) */
export function demoPaymentKey(): string {
  return `DEMO-${crypto.randomUUID()}`;
}

/** 사용자가 PG 창을 닫았을 때의 실패 코드 (토스 PAY_PROCESS_CANCELED, 결제 USER_ABORTED로 대응) */
export const USER_CANCEL_CODE = "PAY_PROCESS_CANCELED";
