import { adminCall } from "./api";
import { DISCOUNT_KEYS, n0, type Row } from "./stats";

// 경영 통계의 기간과 계산 (docs/관리자대시보드_고도화_2026-12-25.md 11장). 금액은 서버가 준 날짜별 값을 더하고 뺄 뿐이다.
export const WEEKS = [1, 4, 13] as const;
export type Period = { days: number; from: string; to: string; prevFrom: string; prevTo: string };

/** "yyyy-MM-dd"에 날을 더함. 날짜 글자만 다루므로 브라우저의 시간대와 상관없다 */
export function addDays(ymd: string, n: number): string {
  return new Date(Date.parse(`${ymd}T00:00:00Z`) + n * 86_400_000).toISOString().slice(0, 10);
}

/** 어제까지 끝난 7·28·91일과 바로 앞의 같은 일수. today는 서버의 기준 시각(한국 시각)의 날짜 */
export function periodOf(today: string, weeks: number): Period {
  const days = weeks * 7;
  return { days, from: addDays(today, -days), to: addDays(today, -1), prevFrom: addDays(today, -2 * days), prevTo: addDays(today, -days - 1) };
}

export const dayNm = (ymd: string) => `${Number(ymd.slice(5, 7))}월 ${Number(ymd.slice(8, 10))}일`;

/** 앞보다 몇 % 달라졌나. 앞이 0이거나 음수면 뜻이 없어 null (0%, 100%, 무한대로 적지 않는다) */
export function changeRt(now: number, prev: number): number | null {
  return prev > 0 ? ((now - prev) / prev) * 100 : null;
}

export type Day = { date: string; row: Row | null };
/** 기간의 날마다 한 줄. 서버가 주지 않은 날은 0이 아니라 null(집계 없음) */
export function daysOf(rows: Row[], from: string, days: number, keys: readonly string[]): Day[] {
  const by = new Map<string, Row>();
  for (const r of rows) {
    const t = by.get(String(r.salesDt)) ?? {};
    for (const k of keys) t[k] = n0(t[k]) + n0(r[k]);
    by.set(String(r.salesDt), t);
  }
  return Array.from({ length: days }, (_, i) => { const date = addDays(from, i); return { date, row: by.get(date) ?? null }; });
}

export function total(days: Day[], keys: readonly string[]): Row {
  return Object.fromEntries(keys.map((k) => [k, days.reduce((a, d) => a + n0(d.row?.[k]), 0)]));
}

/** 순매출이 되기까지. 두 식이 1원까지 맞지 않으면 ok=false: 그림을 그리지 않는다 */
export type SalesStep = { key: string; name: string; value: number; total?: boolean };
export function salesSteps(t: Row): { ok: boolean; steps: SalesStep[] } {
  const minus = DISCOUNT_KEYS.map(([k, name]) => ({ key: k as string, name: `${name} 할인`, value: -n0(t[k]) }));
  const paid = n0(t.productSalesAmt) + minus.reduce((a, m) => a + m.value, 0) + n0(t.deliveryFeeAmt), refund = -n0(t.refundTotalAmt);
  return {
    ok: paid === n0(t.paidAmt) && n0(t.paidAmt) + refund === n0(t.netSalesAmt),
    steps: [
      { key: "productSalesAmt", name: "상품 판매가", value: n0(t.productSalesAmt), total: true }, ...minus, { key: "deliveryFeeAmt", name: "배송비", value: n0(t.deliveryFeeAmt) },
      { key: "paidAmt", name: "결제 금액", value: n0(t.paidAmt), total: true }, { key: "refundTotalAmt", name: "취소·환불", value: refund }, { key: "netSalesAmt", name: "순매출", value: n0(t.netSalesAmt), total: true },
    ],
  };
}

/** 시즌 목표와 판매 (18번, GET /api/admin/stats/seasons). 목표의 기준이 정해지지 않아 달성률과 차이는 서버도 화면도 만들지 않는다 */
export type Season = { seasonId: number; seasonCd: string; seasonNm: string; seasonStatusCd: string; targetAmt: number | null; /** null = 판매 자료가 한 줄도 없음. 0은 자료가 있고 합이 0 */ actualAmt: number | null; returnsMissingToDt: string | null };
export type Seasons = { readAt: string; recordedFromDt: string | null; recordedToDt: string | null; targetVisible: boolean; seasons: Season[] };
/** 이 조회가 없는 서버(404)는 null */
export const fetchSeasons = () => adminCall<Seasons>("/api/admin/stats/seasons?limit=4").catch((e: unknown) => { if ((e as { status?: number }).status === 404) return null; throw e; });

/** 관리 분류의 대분류 이름. 분류 줄에는 끝 분류의 이름만 있어 경로의 첫 칸으로 찾는다 (대분류 행은 화면에서 만들 수 없음) */
const LARGE: Record<string, string> = { OUTER: "아우터", TOP: "상의", BOTTOM: "하의", DRESS: "원피스·점프슈트", SHOES: "신발", BAG: "가방", ACC: "패션잡화" };
export const largeNm = (path: unknown) => { const cd = String(path ?? "").split("/")[0]; return LARGE[cd] ?? cd; };
