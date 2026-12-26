import styles from "./CompareCharts.module.css";

// 워터폴 (새 공용, 경영 통계): 처음 값에서 더하고 빼며 마지막 값까지. 이름이 길고 값을 1원까지 적으므로 옆으로 눕혔다.
// 부호와 글자가 늘 있어 색만으로 읽지 않는다. 값이 맞는지는 부르는 쪽이 먼저 확인한다
export type WaterStep = { key: string; name: string; value: number; total?: boolean };

export function WaterfallChart({ label, steps, format }: { label: string; steps: WaterStep[]; format: (n: number) => string }) {
  const bars = steps.reduce<(WaterStep & { a: number; b: number; end: number })[]>((out, s) => {
    const from = s.total ? 0 : (out.at(-1)?.end ?? 0), end = from + s.value;
    return [...out, { ...s, end, a: Math.min(from, end), b: Math.max(from, end) }];
  }, []);
  const lo = Math.min(0, ...bars.map((b) => b.a)), hi = Math.max(1, ...bars.map((b) => b.b)), pct = (v: number) => ((v - lo) / (hi - lo)) * 100;
  return (
    <ol className={styles.steps} aria-label={label}>
      {bars.map((b) => (
        <li key={b.key} className={b.total ? styles.sum : undefined}>
          <span>{b.name}</span>
          <span className={styles.track} aria-hidden="true"><i className={b.total ? styles.total : b.value < 0 ? styles.minus : styles.plus} style={{ left: `min(${pct(b.a)}%, 100% - 3px)`, width: `max(3px, ${pct(b.b) - pct(b.a)}%)` }} /></span>
          <b>{b.total ? "" : b.value < 0 ? "−" : "+"}{b.total ? format(b.value) : format(Math.abs(b.value))}</b>
        </li>
      ))}
    </ol>
  );
}
