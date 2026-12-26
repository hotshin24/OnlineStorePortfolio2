import { EmptyChart } from "./EmptyChart";
import { useId, useState, type KeyboardEvent } from "react";
import { niceStep } from "./chartScale";
import { useChartWidth } from "./useChartWidth";
import chart from "./Chart.module.css";
import styles from "./CompareCharts.module.css";

// 앞 기간이 겹치는 면 그래프 (새 공용, 경영 통계). 이 기간은 파란 면과 선, 앞 기간은 회색 점선이라 색을 못 가려도 모양으로 나뉜다.
// 아직 끝나지 않은 날은 open으로 따로 준다: 끝난 날과 선으로 잇지 않고 속이 빈 점으로 그린다(하루의 일부라 폭락처럼 보이지 않게).
// 값이 null이면 집계가 없는 날이라 0으로 그리지 않고 선을 끊는다. ←/→·Home/End로 날을 옮긴다
export type ComparePoint = { label: string; name?: string; value: number | null; prevName?: string; prev?: number | null };

const path = (vs: (number | null)[], x: (i: number) => number, y: (v: number) => number) =>
  vs.map((v, i) => (v === null ? "" : `${i > 0 && vs[i - 1] !== null ? "L" : "M"}${x(i)},${y(v)}`)).join("");

export function CompareChart({ title, points, name, prevName, open, atLeast, height = 260, format, tick, empty = "집계 없음" }: {
  height?: number; title: string; points: ComparePoint[]; name: string; prevName?: string; open?: { label: string; value: number; note: string }; /** 같은 단위의 다른 그래프와 눈금을 맞출 때 함께 볼 최댓값 */ atLeast?: number; format: (n: number) => string; tick: (n: number) => string; empty?: string;
}) {
  const [hover, setHover] = useState<number | null>(null);
  const { ref, width: W } = useChartWidth();
  const grad = useId();
  if (points.length === 0 || (!points.some((p) => p.value !== null || (prevName && p.prev != null)) && !open)) return <EmptyChart title={title} message={empty} />;
  const last = points.length - 1 + (open ? 1 : 0), at = hover === null ? null : Math.min(hover, last);
  const cur = points.map((p) => p.value), prev = points.map((p) => p.prev ?? null);
  const all = [...cur, ...(prevName ? prev : []), open?.value ?? null, atLeast ?? null].filter((v) => v !== null);
  const H = height, L = 58, R = 16, T = 26, B = 28;
  const lo = Math.min(0, ...all), hi = Math.max(0, ...all), step = niceStep(hi - lo || 1, 4);
  const min = Math.floor(lo / step) * step, max = Math.ceil(hi / step) * step || step;
  const gapW = (W - L - R) / Math.max(1, last), y = (v: number) => T + ((max - v) / (max - min)) * (H - T - B);
  // 91일이면 하루가 좁아 오늘의 점이 어제와 붙는다: 오늘 자리는 적어도 24px을 둔다
  const room = open ? Math.max(24, gapW) : 0, n = points.length - 1;
  const x = (i: number) => (i > n ? W - R : n === 0 ? L + (W - L - R - room) / 2 : L + (i * (W - L - R - room)) / n);
  const ticks: number[] = [];
  for (let v = min; v <= max + step / 2; v += step) ticks.push(v);
  const every = Math.ceil(points.length / Math.max(2, Math.floor((W - L) / 80)));
  // 뒤에서부터 every칸마다. 오늘 글자와 겹치지 않게 마지막 끝난 날의 글자는 오늘이 멀 때만
  const showTick = (i: number) => (i % every === 0 && (n - i >= every / 2 || i === n)) && !(open && W - R - x(i) < 52);
  const runs: number[][] = [];
  cur.forEach((v, i) => { if (v === null) return; if (i > 0 && cur[i - 1] !== null) runs[runs.length - 1].push(i); else runs.push([i]); });
  const peak = cur.reduce<number | null>((a, v, i) => (v !== null && v > 0 && (a === null || v > cur[a]!) ? i : a), null);
  const onKey = (e: KeyboardEvent) => {
    const to = { ArrowLeft: (at ?? last + 1) - 1, ArrowRight: (at ?? -1) + 1, Home: 0, End: last }[e.key];
    if (to === undefined) return;
    e.preventDefault();
    setHover(Math.max(0, Math.min(last, to)));
  };
  const p = at !== null && at <= n ? points[at] : null;
  return (
    <figure className={styles.figure}>
      <figcaption className={styles.srOnly}>{title}</figcaption>
      <ul className={chart.legend} aria-label="범례">
        <li><span className={styles.keyNow} />{name}</li>
        {prevName && <li><span className={styles.keyPrev} />{prevName}</li>}
        {open && <li><span className={styles.keyOpen} />{open.label} (진행 중)</li>}
      </ul>
      <div ref={ref}>
        <svg viewBox={`0 0 ${W} ${H}`} width={W} height={H} className={`${chart.svg} ${styles.svg}`} role="img" tabIndex={0} onKeyDown={onKey} onBlur={() => setHover(null)}
          aria-label={`${title}. 왼쪽·오른쪽 화살표로 값을 봅니다.`}>
          <defs><linearGradient id={grad} x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="var(--c-series-1)" stopOpacity="0.28" /><stop offset="1" stopColor="var(--c-series-1)" stopOpacity="0.02" /></linearGradient></defs>
          {ticks.map((v) => <g key={v}><line x1={L} x2={W - R} y1={y(v)} y2={y(v)} className={v === 0 ? chart.axis : chart.grid} /><text x={L - 8} y={y(v) + 4} className={chart.yTick}>{v === 0 ? "0" : tick(v)}</text></g>)}
          {points.map((q, i) => (showTick(i) ? <text key={i} x={x(i)} y={H - 8} className={chart.tick}>{q.label}</text> : null))}
          {runs.map((r) => (r.length > 1
            ? <path key={r[0]} fill={`url(#${grad})`} d={`M${x(r[0])},${y(0)}${r.map((i) => `L${x(i)},${y(cur[i]!)}`).join("")}L${x(r[r.length - 1])},${y(0)}Z`} />
            : <circle key={r[0]} cx={x(r[0])} cy={y(cur[r[0]]!)} r={4} className={styles.dotNow} />))}
          {prevName && <path d={path(prev, x, y)} className={styles.linePrev} />}
          <path d={path(cur, x, y)} className={styles.lineNow} />
          {peak !== null && points.length > 1 && <text x={Math.min(W - R - 24, Math.max(L + 24, x(peak)))} y={y(cur[peak]!) - 9} className={styles.peak}>{tick(cur[peak]!)}</text>}
          {open && (
            <g>
              <line x1={x(n + 1)} x2={x(n + 1)} y1={y(0)} y2={y(open.value)} className={styles.drop} />
              <circle cx={x(n + 1)} cy={y(open.value)} r={5} className={styles.hollow} />
              <text x={W - R} y={H - 8} className={styles.openTick}>{open.label}</text>
            </g>
          )}
          {at !== null && <line x1={x(at)} x2={x(at)} y1={T} y2={H - B} className={chart.cross} />}
          {p && p.value !== null && <circle cx={x(at!)} cy={y(p.value)} r={5} className={styles.dotNow} />}
          {p && prevName && p.prev != null && <circle cx={x(at!)} cy={y(p.prev)} r={4} className={styles.dotPrev} />}
          {Array.from({ length: last + 1 }, (_, i) => {
            const a = i === 0 ? L - 6 : (x(i - 1) + x(i)) / 2, b = i === last ? W : (x(i) + x(i + 1)) / 2;
            return <rect key={i} x={a} y={T} width={b - a} height={H - T - B} className={chart.hit} onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)} />;
          })}
        </svg>
      </div>
      {/* 읽어 주는 자리는 늘 두고 안만 바꾼다 */}
      <p className={styles.readout} aria-live="polite">
        {at === null ? <span>그래프에 마우스를 올리거나 ←/→를 누르면 그날의 값이 보입니다.</span>
          : p === null ? <><b>{open!.label}</b> {format(open!.value)} <span>{open!.note}. 앞 기간과 견주지 않습니다.</span></>
            : <><b>{p.name ?? p.label}</b> {p.value === null ? empty : format(p.value)}{prevName && <span>{p.prevName} {p.prev == null ? empty : format(p.prev)}</span>}</>}
      </p>
    </figure>
  );
}
