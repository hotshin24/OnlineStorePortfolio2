"use client";

import { call } from "@/lib/reviews";

// 취향 API (3차, 26번 가지 s26-taste의 MeTasteController). 서버가 준 순서(점수 높은 순) 그대로 보인다.
/** source: EXPLICIT(회원이 고름) | INFERRED(구매로 계산). returnExcludedOrderCnt: 우리 잘못이 아닌 까닭으로 반품해 빼고 센 주문 */
export type TasteItem = {
  dimension: string; // CATEGORY | COLOR_FAMILY
  target: { categoryId?: number; pathKey?: string; code?: string; name: string };
  source: string;
  score: number;
  orderCnt: number;
};
/** consentVersion: 켤 때 보일 글의 지금 버전. null이면 아직 켤 수 없다 */
export type Taste = { enabledAt: string | null; ruleVer: string | null; calculatedAt: string | null; consentVersion: string | null; items: TasteItem[] };
export type Interests = { categoryIds: number[]; colors: string[] };

const ME = "/api/members/me/taste";
export const getTaste = (): Promise<Taste> => call(ME);
export const saveInterests = (v: Interests): Promise<Taste> => call(`${ME}/interests`, { method: "PUT", body: JSON.stringify(v) });
/** termsVersion: 이 화면이 보여 준 글의 버전. 그사이 글이 바뀌었으면 409 TASTE_TERMS_CHANGED */
export const setPersonalized = (on: boolean, termsVersion: string | null): Promise<Taste> => call(`${ME}/personalized`, { method: "PUT", body: JSON.stringify({ on, termsVersion }) });
export const resetTaste = (): Promise<Taste> => call(`${ME}/reset`, { method: "POST" });
