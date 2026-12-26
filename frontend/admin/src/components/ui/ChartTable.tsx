import { useContext, useState, type ReactNode } from "react";
import { OpenTables } from "./openTables";
import table from "./Table.module.css";
import styles from "./CompareCharts.module.css";

/** 그림 아래의 접힌 표 (새 공용, 경영 통계). 그림의 값은 모두 여기에도 있다 */
export function ChartTable({ label, summary = "표로 보기", children }: { label: string; summary?: string; children: ReactNode }) {
  const all = useContext(OpenTables);
  const [seen, setSeen] = useState(all), [open, setOpen] = useState(all);
  if (seen !== all) {
    setSeen(all);
    setOpen(all);
  }
  return (
    <details className={styles.fold} open={open} onToggle={(e) => setOpen(e.currentTarget.open)}>
      <summary>{summary}</summary>
      <div className={table.wrap} role="group" aria-label={label} tabIndex={0}><table className={table.table}>{children}</table></div>
    </details>
  );
}
