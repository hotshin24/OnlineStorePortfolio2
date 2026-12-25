"use client";

import { call } from "@/lib/reviews";

// 취향 API (3차). 모양은 docs/db/2-4차구현/29번_콘텐츠_찜가격_어울리는상품_취향_고객화면.md 4장.
export type Interests = { categories: string[]; sizes: Partial<Record<string, string | null>> };
/** months: 점수를 셈한 기간. orderCount: 그 분류에서 산 주문 수(반품한 것 빼고). 회사 귀책 반품은 점수를 낮추지 않는다 */
export type TasteScore = { category: string; score: number; orderCount: number; months: number };
export type Taste = { interests: Interests; sizeOptions: Record<string, string[]>; personalized: boolean; scores: TasteScore[]; calculatedAt: string | null; policyVersion: string | null };

const ME = "/api/members/me/taste";
export const getTaste = (): Promise<Taste> => call(ME);
export const saveInterests = (v: Interests): Promise<void> => call(`${ME}/interests`, { method: "PUT", body: JSON.stringify(v) });
export const setPersonalized = (on: boolean): Promise<void> => call(`${ME}/personalized`, { method: "PUT", body: JSON.stringify({ on }) });
export const resetTaste = (): Promise<void> => call(`${ME}/reset`, { method: "POST" });
