import { Link } from "react-router";
import { ScrollTable } from "./ScrollTable";
import table from "./Table.module.css";
import styles from "./RankTable.module.css";

// 순위 표 (새 공용, 관리자 33 IM-951~IM-953): 순위 · 이름(링크) · 부가 칸 · 값 · 막대(가장 큰 값 대비, --c-series-1).
export type RankRow = { key: string; name: string; sub?: string; to?: string; value: number; extra?: string };

export function RankTable({ rows, valueLabel, format, empty, extraLabel, label, max: fixedMax, showBars = true }: {
  rows: RankRow[]; valueLabel: string; format: (n: number) => string; empty: string; extraLabel?: string; label: string; max?: number; showBars?: boolean;
}) {
  // 막대 기준: max를 주면 그 값(예: 품절 임박 5개), 아니면 가장 큰 값
  const max = fixedMax ?? Math.max(1, ...rows.map((r) => r.value));
  return (
    <ScrollTable label={label} className={styles.full}>
      <table className={`${table.table} ${styles.rank}`} aria-label={label}>
        <thead>
          <tr>
            <th className={table.num}>순위</th>
            <th>이름</th>
            {extraLabel && <th>{extraLabel}</th>}
            <th className={table.num}>{valueLabel}</th>
            {showBars && <th aria-hidden="true" className={styles.barCol} />}
          </tr>
        </thead>
        <tbody>
          {rows.length === 0 && (
            <tr>
              <td colSpan={2 + (extraLabel ? 1 : 0) + 1 + (showBars ? 1 : 0)} className={table.empty}>{empty}</td>
            </tr>
          )}
          {rows.map((r, i) => (
            <tr key={r.key}>
              <td className={table.num}>{i + 1}</td>
              <td className={styles.name}>
                {r.to ? <Link to={r.to} title={r.name}>{r.name}</Link> : r.name}
                {r.sub && <div className={styles.sub}>{r.sub}</div>}
              </td>
              {extraLabel && <td className={table.nowrap}>{r.extra ?? "-"}</td>}
              <td className={`${table.num} ${table.nowrap}`}>{format(r.value)}</td>
              {showBars && <td className={styles.barCol} aria-hidden="true">
                <span className={styles.bar} style={{ width: `${Math.min(100, Math.round((r.value / max) * 100))}%` }} />
              </td>}
            </tr>
          ))}
        </tbody>
      </table>
    </ScrollTable>
  );
}
