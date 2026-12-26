import { EmptyChart } from "./EmptyChart";
import { useState } from "react";
import styles from "./BarChart.module.css";
import { useChartWidth } from "./useChartWidth";

// 막대 그래프 (공용, 관리자 17 IM-741 A, 관리자 30 IM-946 막대 색 --c-series-1·끝 둥글게): SVG 직접, 라이브러리 없음. 막대에 마우스를 올리거나 초점을 두면 값이 보인다.
// 값이 음수일 수 있음(취소가 결제보다 많은 날의 순매출). 0 기준선 위아래로 그린다.
export type Bar = { label: string; value: number; note?: string };

export function BarChart({ bars, title, format, showValues = false, wrapLabels = false }: { bars: Bar[]; title: string; format: (n: number) => string; showValues?: boolean; wrapLabels?: boolean }) {
  const [hover, setHover] = useState<number | null>(null);
  const { ref, width } = useChartWidth();
  if (bars.length === 0) return <EmptyChart title={title} />;
  const W = showValues ? Math.max(width, bars.length * (wrapLabels ? 88 : 48) + 80) : width, H = wrapLabels ? 200 : 180, PAD = 24;
  const left = showValues ? 64 : PAD;
  const min = Math.min(0, ...bars.map((b) => b.value));
  const rawMax = Math.max(0, ...bars.map((b) => b.value));
  const max = showValues ? Math.max(4, Math.ceil(rawMax / 4) * 4) : rawMax || (min < 0 ? 0 : 1);   // 모두 0이면 기준선을 아래에
  const span = max - min || 1;
  const bottom = wrapLabels ? 44 : PAD;
  const y = (v: number) => PAD + ((max - v) / span) * (H - PAD - bottom);
  const step = (W - left - PAD) / bars.length;
  const bw = Math.max(2, Math.min(48, step * 0.7));
  const shown = hover === null ? null : bars[hover];
  const every = Math.ceil(bars.length / Math.max(2, Math.floor(W / 60)));
  return (
    <figure className={styles.chart}>
      <figcaption className={styles.caption}>
        {title}
        <span className={styles.value} aria-live="polite">{shown ? `${shown.label} · ${format(shown.value)}${shown.note ? ` · ${shown.note}` : ""}` : "막대에 마우스를 올리면 값이 보입니다"}</span>
      </figcaption>
      {showValues && <p className={styles.value}>세로 눈금과 막대 위에 값을 표시합니다. 좌우로 밀어 모든 항목을 확인하세요.</p>}
      <div ref={ref} className={showValues ? styles.scroll : undefined} tabIndex={showValues ? 0 : undefined} role={showValues ? "group" : undefined} aria-label={showValues ? `${title} 전체 날짜` : undefined}>
      <svg viewBox={`0 0 ${W} ${H}`} width={W} height={H} className={showValues ? `${styles.svg} ${styles.withValues}` : styles.svg} role="img" aria-label={title}>
        {showValues && [0, 1, 2, 3, 4].map((i) => {
          const v = min + (span * i) / 4;
          return <g key={i}><line x1={left} x2={W - PAD} y1={y(v)} y2={y(v)} className={styles.axis} />
            <text x={left - 8} y={y(v) + 4} className={styles.yTick}>{format(v)}</text></g>;
        })}
        <line x1={left} x2={W - PAD} y1={y(0)} y2={y(0)} className={styles.axis} />
        {bars.map((b, i) => {
          const top = Math.min(y(b.value), y(0));
          const h = Math.max(1, Math.abs(y(b.value) - y(0)));
          return (
            <g key={b.label}>
              <rect x={left + i * step + (step - bw) / 2} y={top} width={bw} height={h} rx={Math.min(4, bw / 2)} tabIndex={0}
                className={`${styles.bar} ${i === hover ? styles.on : ""} ${b.value < 0 ? styles.neg : ""}`}
                onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} onFocus={() => setHover(i)} onBlur={() => setHover(null)}>
                <title>{`${b.label} ${format(b.value)}`}</title>
              </rect>
              {showValues && <text x={left + i * step + step / 2} y={b.value < 0 ? y(b.value) + 14 : top - 6} className={styles.tick}>{format(b.value)}</text>}
              {(showValues || i % every === 0) && <text x={left + i * step + step / 2} y={H - (wrapLabels ? 24 : 4)} className={styles.tick}>{wrapLabels ? b.label.split("\n").map((line, j) => <tspan key={j} x={left + i * step + step / 2} dy={j === 0 ? 0 : 15}>{line}</tspan>) : b.label}</text>}
            </g>
          );
        })}
      </svg>
      </div>
    </figure>
  );
}
