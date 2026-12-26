/** 최근 본 상품 (IM-1577 B, C-403 A). 빌드할 때 NEXT_PUBLIC_RECENT=on일 때만. 이 브라우저에만 두고 서버에 저장하지 않는다 */
export const RECENT_ENABLED = process.env.NEXT_PUBLIC_RECENT === "on";
export const RECENT_MAX = 30;
export const RECENT_ON_DETAIL = 12;
