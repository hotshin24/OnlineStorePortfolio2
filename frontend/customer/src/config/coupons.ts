/** 쿠폰함의 스위치 (IM-1358 A): 쿠폰을 주문에 쓰는 기능과 함께 켠다. 빌드할 때 NEXT_PUBLIC_COUPONS=on일 때만 보임 */
export const COUPONS_ENABLED = process.env.NEXT_PUBLIC_COUPONS === "on";
