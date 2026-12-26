import type { Coverage } from "../../lib/stats";
import form from "../../components/ui/Form.module.css";

/** 집계 누락은 서버의 판정만 사용한다. 값이 0인 행을 누락으로 추정하지 않는다. */
export function StatCoverage({ coverage }: { coverage?: Coverage }) {
  if (!coverage) return null;
  const dates = [...new Set(coverage.missingDates)].sort();
  const groups: string[][] = [];
  for (const date of dates) {
    const last = groups.at(-1);
    const previous = last?.at(-1);
    if (previous && Date.parse(`${date}T00:00:00Z`) - Date.parse(`${previous}T00:00:00Z`) === 86_400_000) last!.push(date);
    else groups.push([date]);
  }
  const shown = groups.slice(0, 3);
  const more = dates.length - shown.reduce((n, group) => n + group.length, 0);
  const ranges = shown.map(group => group.length === 1 ? group[0].slice(5) : `${group[0].slice(5)}~${group.at(-1)!.slice(5)}`).join(", ");
  return <>
    <StatSourceNotice coverage={coverage} />
    {dates.length > 0 && <p className={form.notice} role="status">{dates.length}일({ranges}{more > 0 ? ` 외 ${more}일` : ""})의 집계가 없어 합계에 빠졌습니다.</p>}
    {coverage.liveDate && <p className={form.small}>{coverage.liveDate.slice(5)}은 집계 전 값입니다.</p>}
  </>;
}

/** 출처는 서버가 실제 저장 자료와 원장을 확인한 범위만 사용한다. */
export function StatSourceNotice({ coverage }: { coverage?: Coverage }) {
  const ranges = coverage?.statisticsOnlyRanges;
  if (!ranges?.length) return null;
  return <p className={form.notice} role="note">이 기간은 통계만 있는 가상 자료입니다. 주문·결제 원장과 대조한 매출이 아닙니다. ({ranges.map(r => `${r.from} ~ ${r.to}`).join(", ")})</p>;
}
