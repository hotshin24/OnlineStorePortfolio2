import { EmptyChart } from "./EmptyChart";
import styles from "./Chart.module.css";

// 가로 막대 순위 (새 공용, 관리자 30 IM-946): 이름이 긴 항목의 크기 비교(상품 순위·할인 출처·유입 경로). 막대 끝에 값.
// 한 계열이라 범례 없음, 색은 --c-series-1. "기타" 줄은 회색. 음수는 0으로 그림(값 글자는 그대로).
export type HBar = { label: string; value: number; note?: string; other?: boolean };

export function HBarChart({ title, bars, format }: { title: string; bars: HBar[]; format: (n: number) => string }) {
  if (bars.length === 0) return <EmptyChart title={title} />;
  const max = Math.max(1, ...bars.map((b) => b.value));
  return (
    <figure className={styles.chart}>
      <figcaption className={styles.caption}>{title}</figcaption>
      <ul className={styles.hbars}>
        {bars.map((b) => (
          <li key={b.label}>
            <span className={styles.hName} title={b.label}>{b.label}</span>
            <span className={styles.hTrack}>
              <span className={styles.hBar} style={{ width: `${(Math.max(0, b.value) / max) * 100}%`, background: b.other ? "var(--c-series-other)" : "var(--c-series-1)" }} data-value={b.value} />
            </span>
            <span className={styles.hValue}>{format(b.value)}{b.note ? ` · ${b.note}` : ""}</span>
          </li>
        ))}
      </ul>
    </figure>
  );
}
