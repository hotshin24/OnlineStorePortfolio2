import type { ReactNode } from "react";
import { Link } from "react-router";
import { num } from "../../lib/format";
import styles from "./StageBars.module.css";

export type Stage = { key: string; name: string; count: number; note?: ReactNode; to?: string };

/** 단계 막대 (새 공용, 재고·물류). 지금 단계마다 머문 건수다. 앞 단계에서 뒤로 얼마나 갔는지가 아니므로 비율을 적지 않는다 */
export function StageBars({ label, stages, unit = "건", compact = false }: { label: string; stages: Stage[]; unit?: string; compact?: boolean }) {
  const max = Math.max(1, ...stages.map((s) => s.count));
  return (
    <ol className={`${styles.stages} ${compact ? styles.compact : ""}`} aria-label={label}>
      {stages.map((s, i) => {
        const body = (
          <>
            <span className={styles.name}><i aria-hidden="true">{i + 1}</i>{s.name}<b>{num(s.count)}{unit}</b></span>
            <span className={styles.track} aria-hidden="true"><span style={{ width: `${(s.count / max) * 100}%` }} /></span>
            {s.note && <small>{s.note}</small>}
          </>
        );
        return <li key={s.key}>{s.to ? <Link to={s.to}>{body}</Link> : <div>{body}</div>}</li>;
      })}
    </ol>
  );
}
