import { useSearchParams } from "react-router";
import { adminCall } from "./api";

// 관리자 17 통계 API (구현 IM-212~IM-224, 화면 IM-739~IM-745). 개인정보가 없어 열람 사유·접속 기록 없음
export type Row = Record<string, unknown>;
export type Card = { netSalesAmt?: number; paidOrderCnt?: number; paidAmt?: number; joinCnt?: number };
export type Summary = { today: string; sales?: { today: Card; yesterday: Card }; members?: { today: Card; yesterday: Card } };

export const fetchSummary = () => adminCall<Summary>("/api/admin/stats/summary");
export type Coverage = { missingDates: string[]; liveDate: string | null; statisticsOnlyRanges?: { from: string; to: string }[] };
export type StatResult = { rows: Row[]; coverage?: Coverage; lateDates?: { statDt: string; createdDt: string }[] };
/** 이전 배열 응답도 받아 새 메타데이터가 없으면 기존 표시를 유지한다. */
async function fetchStat(path: string, q: URLSearchParams): Promise<StatResult> {
  const data = await adminCall<Row[] | StatResult>(`${path}?${q}`);
  return Array.isArray(data) ? { rows: data } : data;
}
export const fetchSalesResult = (q: URLSearchParams) => fetchStat("/api/admin/stats/sales", q);
export const fetchSales = async (q: URLSearchParams) => (await fetchSalesResult(q)).rows;
export const fetchMembersResult = (q: URLSearchParams) => fetchStat("/api/admin/stats/members", q);
export const fetchMembers = async (q: URLSearchParams) => (await fetchMembersResult(q)).rows;
/** 가입 유입 경로 (관리자 20, 백엔드 IM-761 A): basis JOIN|FIRST_VISIT, groupBy SOURCE|SOURCE_MEDIUM|CAMPAIGN, 기간 최대 3개월 */
export const fetchAttribution = (q: URLSearchParams) => adminCall<Row[]>(`/api/admin/stats/members/attribution?${q}`);
export const fetchProductsResult = (q: URLSearchParams) => fetchStat("/api/admin/stats/products", q);
export const fetchProducts = async (q: URLSearchParams) => (await fetchProductsResult(q)).rows;

const ymd = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
/** 기본 기간: 이번 달 1일 ~ 오늘 */
export function thisMonth(): { from: string; to: string } {
  const n = new Date();
  return { from: ymd(new Date(n.getFullYear(), n.getMonth(), 1)), to: ymd(n) };
}

export const n0 = (v: unknown) => (typeof v === "number" ? v : Number(v ?? 0) || 0);

/** 매출 할인 5개 */
export const DISCOUNT_KEYS = [
  ["gradeDiscountAmt", "등급"], ["couponDiscountAmt", "쿠폰"], ["promotionDiscountAmt", "프로모션"],
  ["employeeDiscountAmt", "임직원"], ["paymentMethodDiscountAmt", "결제 수단"],
] as const;
export const SALES_SUM_KEYS = [
  "paidOrderCnt", "paidItemQty", "productSalesAmt", ...DISCOUNT_KEYS.map(([k]) => k), "deliveryFeeAmt", "paidAmt", "pgPaidAmt",
  "depositUsedAmt", "pointUsedAmt", "refundTotalAmt", "refundRequestCompletedCnt", "netSalesAmt", "guestPaidOrderCnt", "guestNetSalesAmt",
] as const;
export const MEMBER_SUM_KEYS = ["joinCnt", "withdrawalConfirmedCnt", "dormantConvertedCnt", "dormantReleasedCnt"] as const;

/** 같은 날짜 행 합계 (채널 전체, IM-740 A). 행은 날짜 순 */
export function byDate(rows: Row[], dateKey: string, keys: readonly string[]): { date: string; total: Row; channels: Row[]; live: boolean }[] {
  const m = new Map<string, { date: string; total: Row; channels: Row[]; live: boolean }>();
  for (const r of rows) {
    const d = String(r[dateKey]);
    const g = m.get(d) ?? { date: d, total: {}, channels: [], live: false };
    for (const k of keys) g.total[k] = n0(g.total[k]) + n0(r[k]);
    g.channels.push(r);
    g.live = g.live || r.live === true;
    m.set(d, g);
  }
  return [...m.values()].sort((a, b) => a.date.localeCompare(b.date));
}

export function sum(rows: Row[], keys: readonly string[]): Row {
  const t: Row = {};
  for (const r of rows) for (const k of keys) t[k] = n0(t[k]) + n0(r[k]);
  return t;
}

/** 주소의 조건(없으면 기본값)을 API 조건으로 */
export function useStatQuery(keys: string[], defaults: Record<string, string>): URLSearchParams {
  const [sp] = useSearchParams();
  const q = new URLSearchParams();
  for (const k of keys) {
    const x = sp.get(k) ?? defaults[k];
    if (x) q.set(k, x);
  }
  return q;
}
