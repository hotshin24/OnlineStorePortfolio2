/** 기획전 (IM-1564 A·1565 A)과 공지·유출 공지 띠 (IM-1566 A). 빌드할 때 =on일 때만 보임 */
export const EXHIBITIONS_ENABLED = process.env.NEXT_PUBLIC_EXHIBITIONS === "on";
export const NOTICES_ENABLED = process.env.NEXT_PUBLIC_NOTICES === "on";

/** 담당자가 고른 어울리는 상품 (PC-403 A, IM-1571 A) */
export const PAIRINGS_ENABLED = process.env.NEXT_PUBLIC_PAIRINGS === "on";

/** 담당자가 짜는 메인 (PM-199 A, IM-1576 A)과 전시 메뉴 (PM-401 A). 메뉴를 켜면 메뉴·목록·경로 표시·사이트맵이 모두 전시 메뉴를 읽는다 */
export const HOME_DISPLAY_ENABLED = process.env.NEXT_PUBLIC_HOME_DISPLAY === "on";
export const DISPLAY_MENU_ENABLED = process.env.NEXT_PUBLIC_DISPLAY_MENU === "on";
/** 목록 API에 경로를 넣는 이름 */
export const LIST_PATH_PARAM = DISPLAY_MENU_ENABLED ? "menu" : "category";

export const NOTICE_TYPE: Record<string, string> = {
  GENERAL: "Notice",
  EVENT_RESULT: "Event results",
  PII_BREACH: "Personal data incident",
  REVIEW_POLICY: "Review policy",
  TERMS_CHANGE: "Terms and policy changes",
};
