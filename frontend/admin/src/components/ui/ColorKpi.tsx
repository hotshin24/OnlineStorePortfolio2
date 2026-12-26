import type { ReactNode } from "react";
import { Link } from "react-router";
import { num } from "../../lib/format";
import styles from "./ColorKpi.module.css";

/** color는 뜻이 아니라 구분이다: 뜻은 늘 이름에 적는다. value가 undefined면 읽지 못한 것이라 0이 아니라 "-"로 보인다 */
export type ColorKpiItem = { key: string; name: string; value: number | undefined; unit?: string; format?: (n: number) => string; sub?: ReactNode; icon?: ReactNode; to?: string; color: "purple" | "blue" | "green" | "orange" | "amber" | "gray" };

/** 색 KPI 카드 줄 (새 공용, AI Control Center) */
export function ColorKpi({ label, items }: { label: string; items: ColorKpiItem[] }) {
  return (
    <ul className={styles.kpi} aria-label={label}>
      {items.map((t) => {
        const body = <>{t.icon}<span>{t.name}</span><b>{t.value === undefined ? "-" : (t.format ?? num)(t.value)}<em>{t.value === undefined ? "" : (t.unit ?? "")}</em></b>{t.sub && <small>{t.sub}</small>}</>;
        return <li key={t.key} className={styles[t.color]}>{t.to ? <Link to={t.to}>{body}</Link> : <div>{body}</div>}</li>;
      })}
    </ul>
  );
}
