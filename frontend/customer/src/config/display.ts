/** 기획전 (IM-1564 A·1565 A)과 공지·유출 공지 띠 (IM-1566 A). 빌드할 때 =on일 때만 보임 */
export const EXHIBITIONS_ENABLED = process.env.NEXT_PUBLIC_EXHIBITIONS === "on";
export const NOTICES_ENABLED = process.env.NEXT_PUBLIC_NOTICES === "on";

export const NOTICE_TYPE: Record<string, string> = {
  GENERAL: "Notice",
  EVENT_RESULT: "Event results",
  PII_BREACH: "Personal data incident",
  REVIEW_POLICY: "Review policy",
  TERMS_CHANGE: "Terms and policy changes",
};
