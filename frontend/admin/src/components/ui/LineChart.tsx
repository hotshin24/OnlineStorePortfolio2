import { useState } from "react";
import styles from "./Chart.module.css";
import { useChartWidth } from "./useChartWidth";

// 꺾은선 그래프 (새 공용, 관리자 30 IM-945 C): 여러 값을 날짜 순으로. 세로축은 하나라 같은 단위만 함께 그린다 (원·건·명을 섞지 않음).
// 범례(2개 이상), 선 2px·점 8px, 마우스를 올리거나 초점을 두면 그날 세로선과 값 전부. 계열 색은 --c-series-n 순서 그대로.
export type LineSeries = { name: string; values: number[] };

const COLOR = (i: number) => `var(--c-series-${(i % 5) + 1})`;

/** 보기 좋은 눈금 간격 (1·2·5 × 10^n) */
function niceStep(span: number, n: number): number {
  const raw = span / n || 1;
  const p = 10 ** Math.floor(Math.log10(raw));
  const f = raw / p;
  return (f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10) * p;
}

export function LineChart({ title, labels, series, format, tick }: {
  title: string; labels: string[]; series: LineSeries[]; format: (n: number) => string; tick?: (n: number) => string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const { ref, width } = useChartWidth();
  if (labels.length === 0 || series.length === 0) return null;
  const W = width, H = 220, L = 64, R = 12, T = 12, B = 26;
  const all = series.flatMap((s) => s.values);
  const lo = Math.min(0, ...all), hi = Math.max(0, ...all);
  const step = niceStep(hi - lo || 1, 4);
  const min = Math.floor(lo / step) * step, max = Math.ceil(hi / step) * step || step;
  const y = (v: number) => T + ((max - v) / (max - min)) * (H - T - B);
  const x = (i: number) => L + (labels.length === 1 ? (W - L - R) / 2 : (i * (W - L - R)) / (labels.length - 1));
  const ticks: number[] = [];
  for (let v = min; v <= max + step / 2; v += step) ticks.push(v);
  const every = Math.ceil(labels.length / Math.max(2, Math.floor(W / 70)));
  const colW = (W - L - R) / Math.max(1, labels.length - 1);
  const shortTick = tick ?? format;
  return (
    <figure className={styles.chart}>
      <figcaption className={styles.caption}>
        {title}
        <span className={styles.value}>점이나 날짜에 마우스를 올리면 그날 값이 모두 보입니다</span>
      </figcaption>
      {series.length > 1 && (
        <ul className={styles.legend} aria-label="범례">
          {series.map((s, i) => <li key={s.name}><span className={styles.dot} style={{ background: COLOR(i) }} />{s.name}</li>)}
        </ul>
      )}
      <div ref={ref}>
      <svg viewBox={`0 0 ${W} ${H}`} width={W} height={H} className={styles.svg} role="img" aria-label={`${title}: ${series.map((s) => s.name).join(", ")}`}>
        {ticks.map((v) => (
          <g key={v}>
            <line x1={L} x2={W - R} y1={y(v)} y2={y(v)} className={v === 0 ? styles.axis : styles.grid} />
            <text x={L - 8} y={y(v) + 4} className={styles.yTick}>{shortTick(v)}</text>
          </g>
        ))}
        {labels.map((l, i) => i % every === 0 || i === labels.length - 1 ? <text key={l} x={x(i)} y={H - 6} className={styles.tick}>{l}</text> : null)}
        {hover !== null && <line x1={x(hover)} x2={x(hover)} y1={T} y2={H - B} className={styles.cross} />}
        {series.map((s, si) => (
          <g key={s.name}>
            <polyline className={styles.line} stroke={COLOR(si)} points={s.values.map((v, i) => `${x(i)},${y(v)}`).join(" ")} />
            {s.values.map((v, i) => (hover === i || labels.length <= 10) && (
              <circle key={i} cx={x(i)} cy={y(v)} r={hover === i ? 5 : 4} fill={COLOR(si)} className={styles.point} />
            ))}
          </g>
        ))}
        {labels.map((l, i) => (
          <rect key={l} x={x(i) - colW / 2} y={T} width={colW} height={H - T - B} className={styles.hit} tabIndex={0}
            aria-label={`${l}: ${series.map((s) => `${s.name} ${format(s.values[i])}`).join(", ")}`}
            onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} onFocus={() => setHover(i)} onBlur={() => setHover(null)} />
        ))}
      </svg>
      </div>
      {hover !== null && (
        <div className={styles.tip} aria-live="polite">
          <b>{labels[hover]}</b>
          {series.map((s, i) => (
            <span key={s.name} style={{ display: "contents" }}>
              <span className={styles.dot} style={{ background: COLOR(i) }} />
              <span>{s.name}</span>
              <span className={styles.tipValue}>{format(s.values[hover])}</span>
            </span>
          ))}
        </div>
      )}
    </figure>
  );
}
