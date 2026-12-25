/** 결제 수단 할인의 스위치 (결제수단할인-화면 A, IM-1367 A). PG 계약과 지원 범위를 확인할 때까지 켜지 않는다. NEXT_PUBLIC_PAYMENT_DISCOUNT=on일 때만 보임 */
export const PAYMENT_DISCOUNT = process.env.NEXT_PUBLIC_PAYMENT_DISCOUNT === "on";
