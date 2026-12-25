/** 찜 (IM-1560 A·1561 A). 빌드할 때 NEXT_PUBLIC_WISHLIST=on일 때만 보임 */
export const WISHLIST_ENABLED = process.env.NEXT_PUBLIC_WISHLIST === "on";
/** 재입고·발매 알림 (IM-1562 A·1563 A). 서버의 보내기(shop.member.product-alert.send-enabled)를 켜기 전에는 켜지 않는다: 신청만 되고 메시지가 나가지 않는다 */
export const ALERTS_ENABLED = process.env.NEXT_PUBLIC_PRODUCT_ALERTS === "on";
