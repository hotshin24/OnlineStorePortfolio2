/** 찜 (IM-1560 A·1561 A). 빌드할 때 NEXT_PUBLIC_WISHLIST=on일 때만 보임 */
export const WISHLIST_ENABLED = process.env.NEXT_PUBLIC_WISHLIST === "on";
/** 찜한 뒤 내린 금액 (C-406 조건부 A, IM-1570 A). 가격 인하 알림의 신청과 철회도 여기서 한다. 실제로 보낼지는 서버가 정하고(지금은 보내지 않음) 화면은 그 사실을 적는다 */
export const PRICE_DROP_ENABLED = process.env.NEXT_PUBLIC_PRICE_DROP === "on";
/** 재입고·발매 알림 (IM-1562 A·1563 A). 서버의 보내기(shop.member.product-alert.send-enabled)를 켜기 전에는 켜지 않는다: 신청만 되고 메시지가 나가지 않는다 */
export const ALERTS_ENABLED = process.env.NEXT_PUBLIC_PRODUCT_ALERTS === "on";
