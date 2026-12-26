import { BiDataTable } from "./BiDataTable";
import { biValue } from "./biValue";
import type { ReactNode } from "react";
import { Link } from "react-router";
import { num } from "../../lib/format";
import styles from "./ColorKpi.module.css";

/** color는 뜻이 아니라 구분이다: 뜻은 늘 이름에 적는다. value가 undefined면 읽지 못한 것이라 0이 아니라 "-"로 보인다 */
export type ColorKpiItem = { key: string; name: string; value: number | undefined; unit?: string; format?: (n: number) => string; sub?: ReactNode; icon?: ReactNode; to?: string; trend?: (number | null)[]; change?: number | null; comparisonLabel?: string; color: "purple" | "blue" | "green" | "orange" | "amber" | "gray" };

/** 색 KPI 카드 줄 (새 공용, AI Control Center) */
export function ColorKpi({ showTable = true, label, items }: { showTable?: boolean; label: string; items: ColorKpiItem[] }) {
  return (
    <><ul className={styles.kpi} aria-label={label}>
      {items.map((t) => {
        const body = <>{t.icon}<span>{t.name}</span><b>{t.value === undefined ? "-" : (t.format ?? num)(t.value)}<em>{t.value === undefined ? "" : (t.unit ?? "")}</em></b>{t.sub && <small>{t.sub}</small>}{(t.change !== undefined || t.comparisonLabel) && <small>{t.comparisonLabel ?? "비교 기준 미지정"}: {t.change == null ? "비교 자료 없음" : `${t.change > 0 ? "↑ +" : t.change < 0 ? "↓ " : "→ "}${t.change}%`}</small>}{t.trend && <svg className={styles.spark} viewBox="0 0 120 30" role="img" aria-label={`추세: ${t.trend.map(v=>biValue(v)).join(", ")}`}><path d={t.trend.map((v,i,a)=>v==null?"":`${i===0||a[i-1]==null?"M":"L"}${i*120/Math.max(1,a.length-1)},${27-24*(v-Math.min(...a.filter((n):n is number=>n!=null)))/Math.max(1,Math.max(...a.filter((n):n is number=>n!=null))-Math.min(...a.filter((n):n is number=>n!=null)))}`).join(" ")} fill="none" stroke="currentColor" strokeWidth="2"/></svg>}</>;
        return <li key={t.key} className={styles[t.color]}>{t.to ? <Link to={t.to}>{body}</Link> : <div>{body}</div>}</li>;
      })}
    </ul>{showTable && <BiDataTable label={label} heads={["지표","값","비교 기준","증감률","추세"]} rows={items.map(t=>[t.name,biValue(t.value,t.format),t.comparisonLabel,biValue(t.change),t.trend?.map(v=>biValue(v)).join(", ")])}/>}</>
  );
}
