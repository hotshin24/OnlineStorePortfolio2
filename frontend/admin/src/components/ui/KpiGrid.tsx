import { ColorKpi, type ColorKpiItem } from "./ColorKpi";
import { Link } from "react-router";
import styles from "./KpiGrid.module.css";

// 숫자 칸 줄 (새 공용, 관리자 33 IM-951~IM-953): 이름 · 큰 숫자 + 단위 · 비교(▲▼ 기호와 숫자, 기호만 오르면 --c-series-3 · 내리면 --c-series-2, 색만으로 구분하지 않음) · 부가 숫자.
// to가 있으면 숫자를 누르면 그 조건 목록. value가 null이면 "외부 분석 도구"처럼 empty 글자를 보인다.
export type Kpi = { key: string; label: string; value: number | null; unit?: string; format?: (n: number) => string;
  delta?: number | null; deltaFormat?: (n: number) => string; deltaLabel?: string; sub?: string; to?: string; empty?: string; help?: string; color?: ColorKpiItem["color"] };

export function KpiGrid({ items, label, colored = false, showTable = true }: { showTable?: boolean; items: Kpi[]; label: string; colored?: boolean }) {
  if (colored) {
    const colors: ColorKpiItem["color"][] = ["purple", "blue", "green", "orange", "amber", "gray"];
    return <ColorKpi showTable={showTable} label={label} items={items.map((k, i) => ({ key: k.key, name: k.label, value: k.value ?? undefined, unit: k.unit, format: k.format, to: k.to, color: k.color ?? colors[i % colors.length],
      sub: [k.value === null ? k.empty : undefined, k.delta == null ? undefined : `${k.delta > 0 ? "증가" : k.delta < 0 ? "감소" : "같음"} ${(k.deltaFormat ?? ((v: number) => v.toLocaleString("ko-KR")))(Math.abs(k.delta))} ${k.deltaLabel ?? ""}`, k.sub, k.help].filter(Boolean).join(" · ") }))} />;
  }
  return (
    <ul className={styles.kpis} aria-label={label}>
      {items.map((k) => {
        const fmt = k.format ?? ((n: number) => n.toLocaleString("ko-KR"));
        const value = k.value === null ? (
          <span className={styles.empty}>{k.empty ?? "-"}</span>
        ) : (
          <>
            <b className={styles.num}>{fmt(k.value)}</b>
            {k.unit && <span className={styles.unit}>{k.unit}</span>}
          </>
        );
        return (
          <li key={k.key} className={styles.kpi}>
            <span className={styles.name} title={k.help}>{k.label}</span>
            {k.to && k.value !== null ? <Link to={k.to} className={styles.value}>{value}</Link> : <span className={styles.value}>{value}</span>}
            {k.delta !== undefined && k.delta !== null && (
              <small className={k.delta > 0 ? styles.up : k.delta < 0 ? styles.down : styles.flat}>
                <span className={styles.mark} aria-hidden="true">{k.delta > 0 ? "▲" : k.delta < 0 ? "▼" : "–"}</span>{" "}
                <span className={styles.srOnly}>{k.delta > 0 ? "증가 " : k.delta < 0 ? "감소 " : "같음 "}</span>
                {(k.deltaFormat ?? ((n: number) => Math.abs(n).toLocaleString("ko-KR")))(Math.abs(k.delta))}
                {k.deltaLabel && <span> {k.deltaLabel}</span>}
              </small>
            )}
            {k.sub && <small className={styles.sub}>{k.sub}</small>}
          </li>
        );
      })}
    </ul>
  );
}
