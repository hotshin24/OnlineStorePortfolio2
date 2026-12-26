/** 화면 표시만 제어한다. 원본 행과 합계는 바꾸지 않는다. */
export function chartValues(days: { date: string; live: boolean; total: Record<string, unknown> }[], key: string, liveDate?: string | null): (number | null)[] {
  return days.map(day => day.live || day.date === liveDate ? null : Number(day.total[key] ?? 0) || 0);
}

/** 채널 표시 규칙: 양수인 앞 금액이 이번 절대금액의 1/10 미만이면 비율 생략.
 * 회계·집계 기준이 아니며 0·음수 분모는 기존처럼 비교하지 않는다. */
export function channelComparison(now: number, previous: number): { kind: "none" } | { kind: "small" } | { kind: "rate"; rate: number } {
  if (previous <= 0) return { kind: "none" };
  if (previous < Math.abs(now) / 10) return { kind: "small" };
  return { kind: "rate", rate: ((now - previous) / previous) * 100 };
}
