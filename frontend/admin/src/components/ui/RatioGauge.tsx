import { EmptyChart } from "./EmptyChart";
import { useId } from "react";
import styles from "../../pages/ai/center/Charts.module.css";

/** 분모가 확인된 사용률과 성공률. 분모가 없으면 그리지 않는다. */
export function RatioGauge({ used, reserved = 0, limit, label, description, status }: { used: number; reserved?: number; limit: number; label: string; description: string; status?: "DANGER" | "WARN" | "UNKNOWN" | null }) {
  const gradient = useId();
  if (!Number.isFinite(limit) || limit <= 0 || !Number.isFinite(used) || !Number.isFinite(reserved)) return <EmptyChart title={label} message="비율을 계산할 자료가 없습니다." />;
  const r = 70, half = Math.PI * r, of = (n: number) => (limit > 0 ? Math.max(0, Math.min(1, n / limit)) : 0), a = of(used), b = of(used + reserved), arc = `M 20 90 A ${r} ${r} 0 0 1 160 90`;
  const pct = limit > 0 ? `${(((used + reserved) / limit) * 100).toFixed(1)}%` : "-";
  return (
    <svg className={styles.gauge} viewBox="0 0 180 104" role="img" aria-label={`${label} ${pct}. ${description}`}>
      <defs><linearGradient id={gradient} x1="0" x2="1" y1="0" y2="0"><stop offset="0" className={styles.from} /><stop offset="1" className={styles.to} /></linearGradient></defs>
      <path d={arc} className={styles.gaugeBack} />
      {b > a && <path d={arc} className={styles.gaugeHold} strokeDasharray={`${b * half} ${half}`} />}
      {a > 0 && <path d={arc} className={styles.gaugeUsed} style={{ stroke: status === "DANGER" ? "var(--c-ink-2)" : status === "WARN" ? "var(--c-ink-4)" : status === "UNKNOWN" ? "#56606e" : `url(#${gradient})` }} strokeDasharray={`${a * half} ${half}`} />}
      <text x="90" y="76" className={styles.gaugeNum}>{pct}</text><text x="90" y="96" className={styles.donutSub}>{label}</text>
    </svg>
  );
}
