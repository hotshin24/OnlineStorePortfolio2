"use client";

import { SEARCH_WORDS_MAX } from "@/config/search";
import { channelFromUserAgent } from "./channel";
import type { FeaturedCard, FeaturedPage } from "./displayTypes";
import { LIST_PAGE_SIZE, type Gender } from "./product";
import { ownedList } from "./ownedList";

// 상품 검색 (서버는 7번). 브라우저가 바로 부른다: 요청 한도를 접속한 고객마다 세야 해서 고객 앱 서버를 거치지 않는다.
export type SearchSort = "RELEVANCE" | "NEW" | "PRICE_ASC";
/** expandedTo: 동의어로 넓힌 말. suggestion: 결과가 없을 때 비슷한 말. ignored: 아는 상품이 없어 빼고 찾은 낱말 */
export type SearchPage = FeaturedPage & { expandedTo?: string | null; suggestion?: string | null; ignored?: string[] };

export const tidy = (q: string) => q.trim().replace(/\s+/g, " ");
/** 찾을 수 있는 길이: 한글이 하나라도 있으면 한 글자("울")부터, 영문과 숫자는 두 글자부터 */
export const longEnough = (q: string) => /[가-힣]/.test(q) || q.length >= 2;
export const searchHref = (q: string, gender?: Gender | null, sort?: SearchSort) =>
  `/search?${new URLSearchParams({ q, ...(gender ? { gender } : {}), ...(sort && sort !== "RELEVANCE" ? { sort } : {}) })}`;

async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
  const res = await fetch(`/api/search${path}`, { signal, headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } });
  if (!res.ok) throw Object.assign(new Error(String(res.status)), { status: res.status });
  return res.json() as Promise<T>;
}
export const searchQuery = (q: string, gender: Gender | null, sort: SearchSort) => new URLSearchParams({ q, sort, size: String(LIST_PAGE_SIZE), ...(gender ? { gender } : {}) });
export const searchProducts = (q: string, gender: Gender | null, sort: SearchSort, signal?: AbortSignal) => get<SearchPage>(`?${searchQuery(q, gender, sort)}`, signal);
/** 적는 동안의 상품 5개. 서버가 끄면(404) 엔터를 눌러 찾는 방식만 남는다: 다시 배포하지 않고 돌아갈 수 있다 */
export const previewProducts = (q: string, signal: AbortSignal) => get<{ items: FeaturedCard[] }>(`/preview?${new URLSearchParams({ q })}`, signal);

const words = ownedList<string>("monowave.searches", SEARCH_WORDS_MAX, (v) => (typeof v === "string" ? v : null), (v) => v);
export const addWord = words.add;
export const forgetWord = words.forget;
export const clearWords = words.clear;
export const useWords = words.useList;
