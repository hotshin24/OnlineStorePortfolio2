import { EmptyChart } from "./EmptyChart";
import { useState, type KeyboardEvent } from "react";
import styles from "./Chart.module.css";
import { niceStep } from "./chartScale";
import { useChartWidth } from "./useChartWidth";

// 꺾은선 그래프 (새 공용, 관리자 30 IM-945 C): 여러 값을 날짜 순으로. 세로축은 하나라 같은 단위만 함께 그린다 (원·건·명을 섞지 않음).
// 범례(2개 이상), 선 2px·점 8px, 마우스를 올리면 그날 세로선과 값 전부. 키보드는 그래프 하나에 초점을 두고 ←/→·Home/End로 옮긴다(칸마다 Tab을 누르지 않게). 계열 색은 --c-series-n 순서 그대로.
// 값이 null이면 "재지 못함·자료 없음": 0으로 그리지 않고 그 칸에서 선을 끊는다. 앞뒤가 모두 빈 값 하나는 점으로 보인다 (13번 관제 화면).
export type LineSeries = { name: string; values: (number | null)[] };

/** 이어진 값끼리 나눈 자리 번호 */
function runs(values: (number | null)[]): number[][] {
  const out: number[][] = [];
  values.forEach((v, i) => {
    if (v === null) return;
    if (i > 0 && values[i - 1] !== null) out[out.length - 1].push(i);
    else out.push([i]);
  });
  return out;
}

const COLOR = (i: number) => `var(--c-series-${(i % 5) + 1})`;

export function LineChart({ title, labels, series, format, tick, bars, empty = "자료 없음", height = 220, hint = "날짜를 터치하거나 마우스를 올리면 값이 보입니다. 키보드는 ←/→로 이동합니다" }: {
  height?: number; bars?: LineSeries; title: string; labels: string[]; series: LineSeries[]; format: (n: number) => string; tick?: (n: number) => string; empty?: string; hint?: string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const { ref, width } = useChartWidth();
  if (labels.length === 0 || series.length === 0) return <EmptyChart title={title} message={empty} />;
  if (series.every((s) => s.values.every((v) => v === null)))
    return <figure className={styles.chart}><figcaption className={styles.caption}>{title}</figcaption><p className={styles.value}>{empty}</p></figure>;
  const n = labels.length;
  const at = hover === null ? null : Math.min(hover, n - 1);   // 다시 읽어 칸이 줄어도 범위 안
  const onKey = (e: KeyboardEvent) => {
    const to = { ArrowLeft: (at ?? n) - 1, ArrowRight: (at ?? -1) + 1, Home: 0, End: n - 1 }[e.key];
    if (to === undefined) return;
    e.preventDefault();
    setHover(Math.max(0, Math.min(n - 1, to)));
  };
  const W = width, H = height, L = 64, R = 12, T = 12, B = 26;
  const all = [...series, ...(bars ? [bars] : [])].flatMap((s) => s.values).filter((v) => v !== null);
  const lo = Math.min(0, ...all), hi = Math.max(0, ...all);
  const step = niceStep(hi - lo || 1, 4);
  const min = Math.floor(lo / step) * step, max = Math.ceil(hi / step) * step || step;
  const y = (v: number) => T + ((max - v) / (max - min)) * (H - T - B);
  const x = (i: number) => L + (labels.length === 1 ? (W - L - R) / 2 : (i * (W - L - R)) / (labels.length - 1));
  const ticks: number[] = [];
  for (let v = min; v <= max + step / 2; v += step) ticks.push(v);
  // 실제 표시 폭과 글자 길이로 간격을 정하고 마지막 눈금과 가까운 눈금은 생략한다.
  const labelGap = Math.max(56, ...labels.map((label) => label.length * 7 + 16));
  const every = Math.max(1, Math.ceil(labelGap / Math.max(1, (W - L - R) / Math.max(1, n - 1))));
  const colW = (W - L - R) / Math.max(1, labels.length - 1);
  const shortTick = tick ?? format;
  const shown = (v: number | null) => (v === null ? empty : format(v));
  return (
    <figure className={styles.chart}>
      <figcaption className={styles.caption}>
        {title}
        <span className={styles.value}>{hint}</span>
      </figcaption>
      {(series.length > 1 || bars) && (
        <ul className={styles.legend} aria-label="범례">
          {[...series, ...(bars ? [bars] : [])].map((s, i) => <li key={s.name}><span className={styles.dot} style={{ background: COLOR(i) }} />{s.name}</li>)}
        </ul>
      )}
      <div ref={ref}>
      <svg viewBox={`0 0 ${W} ${H}`} width={W} height={H} className={styles.svg} role="img" tabIndex={0} onKeyDown={onKey} onBlur={() => setHover(null)}
        aria-label={`${title}: ${series.map((s) => s.name).join(", ")}. 왼쪽·오른쪽 화살표로 값을 봅니다.`}>
        {ticks.map((v) => (
          <g key={v}>
            <line x1={L} x2={W - R} y1={y(v)} y2={y(v)} className={v === 0 ? styles.axis : styles.grid} />
            <text x={L - 8} y={y(v) + 4} className={styles.yTick}>{shortTick(v)}</text>
          </g>
        ))}
        {labels.map((l, i) => (i === n - 1 || (i % every === 0 && (n === 1 || x(n - 1) - x(i) >= labelGap))) ? <text key={i} x={x(i)} y={H - 6} className={styles.tick} style={{ textAnchor: n === 1 ? "middle" : i === n - 1 ? "end" : i === 0 ? "start" : "middle" }}>{l}</text> : null)}
        {at !== null && <line x1={x(at)} x2={x(at)} y1={T} y2={H - B} className={styles.cross} />}
        {bars && bars.values.map((v, i) => v !== null && <rect key={`bar-${i}`} x={x(i) - Math.min(16, colW * .6) / 2} y={Math.min(y(v), y(0))} width={Math.min(16, colW * .6)} height={Math.abs(y(v) - y(0))} fill={COLOR(series.length)}><title>{labels[i]} · {bars.name} {format(v)}</title></rect>)}
        {series.map((s, si) => (
          <g key={s.name}>
            {runs(s.values).map((at) => at.length > 1
              ? <polyline key={at[0]} className={styles.line} stroke={COLOR(si)} points={at.map((i) => `${x(i)},${y(s.values[i]!)}`).join(" ")} />
              : <circle key={at[0]} cx={x(at[0])} cy={y(s.values[at[0]]!)} r={4} fill={COLOR(si)} className={styles.point} />)}
            {s.values.map((v, i) => v !== null && (at === i || labels.length <= 10) && (
              <circle key={i} cx={x(i)} cy={y(v)} r={at === i ? 5 : 4} fill={COLOR(si)} className={styles.point} />
            ))}
          </g>
        ))}
        {labels.map((_, i) => (
          <rect key={i} x={x(i) - colW / 2} y={T} width={colW} height={H - T - B} className={styles.hit}
            onPointerDown={() => setHover(i)} onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} />
        ))}
      </svg>
      </div>
      {/* 읽어 주는 자리는 늘 두고 안만 바꾼다: 함께 생기면 화면 읽기 도구가 첫 값을 놓친다 */}
      <div className={at === null ? undefined : styles.tip} aria-live="polite">
        {at !== null && (
          <>
            <b>{labels[at]}</b>
            {[...series, ...(bars ? [bars] : [])].map((s, i) => (
              <span key={s.name} style={{ display: "contents" }}>
                <span className={styles.dot} style={{ background: COLOR(i) }} />
                <span>{s.name}</span>
                <span className={styles.tipValue}>{shown(s.values[at])}</span>
              </span>
            ))}
          </>
        )}
      </div>
    </figure>
  );
}
