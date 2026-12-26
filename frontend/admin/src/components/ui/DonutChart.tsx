import { BiDataTable } from "./BiDataTable";
import { useState } from "react";
import styles from "./Chart.module.css";

// 원(도넛) 그래프 (새 공용, 관리자 30 IM-946): 전체를 나눈 몫만. 조각은 큰 순 5개까지, 나머지는 "기타"(회색).
// 가운데 합계, 옆에 이름·값·몫(%) 표가 늘 있어 색만으로 읽지 않는다. 0 이하 값은 빼고 그린다.
export type Part = { label: string; value: number; color?: string };

const COLOR = (i: number) => `var(--c-series-${i + 1})`;
const MAX = 5;

/** centerFormat: 가운데 큰 글자용 짧은 표기(예: 348.9억원). 없으면 format */
export function DonutChart({ showTable = true, title, parts, format, centerFormat, totalLabel = "합계", change, comparisonLabel }: { showTable?: boolean;
  change?: number | null; comparisonLabel?: string; title: string; parts: Part[]; format: (n: number) => string; centerFormat?: (n: number) => string; totalLabel?: string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const pos = parts.filter((p) => p.value > 0).sort((a, b) => b.value - a.value);
  const top = pos.slice(0, MAX);
  const rest = pos.slice(MAX).reduce((a, p) => a + p.value, 0);
  const shown: (Part & { color: string })[] = [...top.map((p, i) => ({ ...p, color: p.color ?? COLOR(i) })),
    ...(rest > 0 ? [{ label: "기타", value: rest, color: "var(--c-series-other)" }] : [])];
  const total = shown.reduce((a, p) => a + p.value, 0);
  const R = 80, r = 50, C = 90;
  let angle = -Math.PI / 2;
  const arc = (v: number) => {
    const a0 = angle, a1 = angle + (v / total) * Math.PI * 2;
    angle = a1;
    const big = a1 - a0 > Math.PI ? 1 : 0;
    const p = (rad: number, a: number) => `${C + rad * Math.cos(a)} ${C + rad * Math.sin(a)}`;
    if (v >= total) return `M ${p(R, a0)} A ${R} ${R} 0 1 1 ${p(R, a0 + Math.PI)} A ${R} ${R} 0 1 1 ${p(R, a0)} M ${p(r, a0)} A ${r} ${r} 0 1 0 ${p(r, a0 + Math.PI)} A ${r} ${r} 0 1 0 ${p(r, a0)} Z`;
    return `M ${p(R, a0)} A ${R} ${R} 0 ${big} 1 ${p(R, a1)} L ${p(r, a1)} A ${r} ${r} 0 ${big} 0 ${p(r, a0)} Z`;
  };
  const pct = (v: number) => (total ? `${((v / total) * 100).toFixed(1)}%` : "-");
  return (
    <figure className={styles.chart}>
      <figcaption className={styles.caption}>{title}</figcaption>
      {(change !== undefined || comparisonLabel) && <p>{comparisonLabel ?? "비교 기준 미지정"}: {change == null ? "비교 자료 없음" : `${change > 0 ? "↑ +" : change < 0 ? "↓ " : "→ "}${change}%`}</p>}
      {total === 0 ? <p className={styles.value}>{parts.length ? "합계 0 (양수 자료 없음)" : "자료 없음"}</p> : (
        <div className={styles.donut}>
          <svg viewBox="0 0 180 180" className={styles.svg} role="img" aria-label={`${title}: ${shown.map((p) => `${p.label} ${pct(p.value)}`).join(", ")}`}>
            {shown.map((p, i) => (
              <path key={p.label} d={arc(p.value)} fill={p.color} fillRule="evenodd" tabIndex={0}
                className={`${styles.slice} ${hover !== null && hover !== i ? styles.dim : ""}`}
                onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} onFocus={() => setHover(i)} onBlur={() => setHover(null)}>
                <title>{`${p.label} ${format(p.value)} (${pct(p.value)})`}</title>
              </path>
            ))}
            <text x={C} y={C - 2} className={styles.center}>{(centerFormat ?? format)(hover === null || !shown[hover] ? total : shown[hover].value)}</text>
            {change !== undefined && <text x={C} y={C + 31} className={styles.centerSub}>{change == null ? "비교 없음" : `${change > 0 ? "↑ +" : change < 0 ? "↓ " : "→ "}${change}%`}</text>}
            <text x={C} y={C + 16} className={styles.centerSub}>{hover === null || !shown[hover] ? totalLabel : shown[hover].label}</text>
          </svg>
          <table className={styles.parts}>
            <tbody>
              {shown.map((p, i) => (
                <tr key={p.label} className={hover === i ? styles.on : undefined}>
                  <td><span className={styles.dot} style={{ background: p.color }} /> {p.label}</td>
                  <td>{format(p.value)}</td>
                  <td>{pct(p.value)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {showTable && <BiDataTable label={title} heads={["항목","값","비중"]} rows={parts.map(p=>[p.label,format(p.value),pct(p.value)])}/>}
    </figure>
  );
}
