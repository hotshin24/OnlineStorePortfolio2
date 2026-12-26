import { useState } from "react";
import { useChartWidth } from "../../../components/ui/useChartWidth";
import { num } from "../../../lib/format";
import { usd, type Daily } from "../../../lib/aiAdmin";
import styles from "./Charts.module.css";

// AI Control Center의 그래프. 값은 모두 서버가 준 것이고, 색을 빼도 무늬와 옆의 글로 읽힌다.
export type Part = { key: string; label: string; value: number; to?: string };
const GAP = 0.02, R = 62, C = 80, LEN = 2 * Math.PI * R;

/** 실행 결과: 다섯 상태를 나눠 보인다. 가운데는 접수한 실행 전체이고, 성공한 수가 아니다 */
export function StatusDonut({ parts, total }: { parts: Part[]; total: number }) {
  const shown = parts.filter((p) => p.value > 0);
  return (
    <svg className={styles.donut} viewBox="0 0 160 160" role="img" aria-label={`실행 결과. 전체 ${num(total)}건: ${parts.map((p) => `${p.label} ${num(p.value)}건`).join(", ")}`}>
      <defs>
        <pattern id="ct-part" width="6" height="6" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><rect width="6" height="6" className={styles.partBack} /><rect width="3" height="6" className={styles.partFront} /></pattern>
      </defs>
      <circle cx={C} cy={C} r={R} className={styles.ringBack} />
      {shown.map((p, i) => {
        const share = p.value / total, start = shown.slice(0, i).reduce((a, x) => a + x.value, 0) / total, gap = shown.length > 1 ? Math.min(GAP, share / 3) : 0;
        return <circle key={p.key} cx={C} cy={C} r={R} className={`${styles.ring} ${styles[p.key]}`} strokeDasharray={`${(share - gap) * LEN} ${LEN}`} strokeDashoffset={-start * LEN} transform={`rotate(-90 ${C} ${C})`} />;
      })}
      <text x={C} y={C - 2} className={styles.donutNum}>{num(total)}</text><text x={C} y={C + 18} className={styles.donutSub}>전체 실행</text>
    </svg>
  );
}

/** 하루 한도의 반원 게이지. 쓴 금액(실제와 추정)과 예약을 나눠 그린다 */
export function CostGauge({ used, reserved, limit }: { used: number; reserved: number; limit: number }) {
  const r = 70, half = Math.PI * r, of = (n: number) => (limit > 0 ? Math.max(0, Math.min(1, n / limit)) : 0), a = of(used), b = of(used + reserved), arc = `M 20 90 A ${r} ${r} 0 0 1 160 90`;
  const pct = limit > 0 ? `${(((used + reserved) / limit) * 100).toFixed(1)}%` : "-";
  return (
    <svg className={styles.gauge} viewBox="0 0 180 104" role="img" aria-label={`오늘 하루 한도 ${usd(limit)} 가운데 ${pct} 사용. 실제와 추정 ${usd(used)}, 예약 ${usd(reserved)}`}>
      <defs><linearGradient id="ct-gauge" x1="0" x2="1" y1="0" y2="0"><stop offset="0" className={styles.from} /><stop offset="1" className={styles.to} /></linearGradient></defs>
      <path d={arc} className={styles.gaugeBack} />
      {b > a && <path d={arc} className={styles.gaugeHold} strokeDasharray={`${b * half} ${half}`} />}
      {a > 0 && <path d={arc} className={styles.gaugeUsed} strokeDasharray={`${a * half} ${half}`} />}
      <text x="90" y="76" className={styles.gaugeNum}>{pct}</text><text x="90" y="96" className={styles.donutSub}>오늘 한도 사용률</text>
    </svg>
  );
}

export const Meter = ({ value, max, label }: { value: number; max: number; label: string }) => (
  <span className={styles.meter} role="img" aria-label={label}><i style={{ width: `${max > 0 ? Math.max(value > 0 ? 1 : 0, Math.min(100, (value / max) * 100)) : 0}%` }} /></span>
);

/** 아직 바뀔 수 있는 날의 표시. 완료된 날이면 null */
export const dayState = (d: Daily["days"][number], openDt: string | null) => (d.dt === openDt ? "집계 중" : d.real.activeCnt + d.fake.activeCnt > 0 ? "진행 중인 실행 포함" : null);
const day = (dt: string) => `${Number(dt.slice(5, 7))}/${Number(dt.slice(8))}`;
/** 일별 모델 호출 추이: 실제 모델과 테스트 모델을 쌓는다. 오늘과, 진행 중인 실행이 남은 날은 점선 테두리로 나눈다 */
export function CallTrend({ days, openDt }: { days: Daily["days"]; openDt: string | null }) {
  const [on, setOn] = useState<number | null>(null);
  const { ref: box, width: W } = useChartWidth();
  const H = W < 480 ? 230 : 330, L = 34, B = 26, T = 22, max = Math.max(1, ...days.map((d) => d.real.modelCallCnt + d.fake.modelCallCnt)), pow = 10 ** Math.floor(Math.log10(max));
  const top = [1, 2, 4, 5, 10].map((x) => x * pow).find((x) => x >= max)!, y = (n: number) => T + (H - T - B) * (1 - n / top), slot = (W - L) / days.length, w = Math.min(58, slot * 0.55);
  const pick = on === null ? null : days[on];
  return (
    <div ref={box}>
      <svg className={styles.trend} width={W} height={H} viewBox={`0 0 ${W} ${H}`} role="img" aria-label="일별 모델 호출 추이. 값은 아래 표에 있습니다">
        <defs>
          <linearGradient id="ct-real" x1="0" x2="0" y1="0" y2="1"><stop offset="0" className={styles.from} /><stop offset="1" className={styles.to} /></linearGradient>
          <pattern id="ct-fake" width="7" height="7" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><rect width="7" height="7" className={styles.fakeBack} /><rect width="3.500" height="7" className={styles.fakeFront} /></pattern>
        </defs>
        {[0, top / 2, top].map((n) => <g key={n}><line x1={L} x2={W} y1={y(n)} y2={y(n)} className={styles.grid} /><text x={L - 8} y={y(n) + 4} className={styles.axis} textAnchor="end">{num(n)}</text></g>)}
        {days.map((d, i) => {
          const x = L + slot * i + (slot - w) / 2, f = d.fake.modelCallCnt, r = d.real.modelCallCnt, sum = f + r, state = dayState(d, openDt);
          return (
            <g key={d.dt} onMouseEnter={() => setOn(i)} onMouseLeave={() => setOn(null)}>
              <rect x={L + slot * i} y={T} width={slot} height={H - T - B} className={on === i ? styles.hot : styles.hit} />
              {f > 0 && <rect x={x} y={y(f)} width={w} height={y(0) - y(f)} rx="3" fill="url(#ct-fake)" />}
              {r > 0 && <rect x={x} y={y(sum)} width={w} height={Math.max(1, y(f) - y(sum) - (f > 0 ? 2 : 0))} rx="3" fill="url(#ct-real)" />}
              {state && <rect x={x - 4} y={y(sum) - 4} width={w + 8} height={y(0) - y(sum) + 4} rx="5" className={styles.counting} />}
              <text x={x + w / 2} y={y(sum) - 8} className={styles.value}>{num(sum)}</text>
              <text x={x + w / 2} y={H - 8} className={d.dt === openDt ? styles.today : styles.axis} textAnchor="middle">{d.dt === openDt ? "오늘" : day(d.dt)}</text>
            </g>
          );
        })}
      </svg>
      <p className={styles.tip}>{pick ? `${day(pick.dt)}${dayState(pick, openDt) ? ` (${dayState(pick, openDt)})` : ""} · 실제 모델 ${num(pick.real.modelCallCnt)}회 · 테스트 모델 ${num(pick.fake.modelCallCnt)}회 · 재시도 ${num(pick.real.retryCnt + pick.fake.retryCnt)}회` : "막대에 마우스를 올리면 해당 일자의 내역이 표시됩니다."}</p>
    </div>
  );
}
