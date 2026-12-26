import type { ReactNode } from "react";
import { Link } from "react-router";
import { num } from "../../lib/format";
import form from "./Form.module.css";
import styles from "./StackBars.module.css";

/** 색은 순위가 아니라 부분을 따른다. 이 차례(파랑, 노랑, 초록, 주황)는 이웃한 색이 색각 이상에서도 갈리는지 재 본 것이라 바꾸지 않는다 */
const COLOR = ["var(--c-series-1)", "var(--c-series-4)", "var(--c-series-3)", "var(--c-series-2)"];
export type StackPart = { name: string; value: number; color?: string; to?: string };
export type StackBar = { key: string; name: string; sub?: string; to?: string; parts: StackPart[] };

/** 누적 가로 막대 (새 공용, 재고·물류). 모든 줄이 한 눈금을 쓰고, 값은 색에 기대지 않게 막대 아래에 글자로 모두 적는다. 부분은 네 개까지 */
export function StackBars({ label, bars, unit = "", empty }: { label: string; bars: StackBar[]; unit?: string; empty: ReactNode }) {
  const total = (b: StackBar) => b.parts.reduce((a, p) => a + p.value, 0);
  const max = Math.max(1, ...bars.map(total));
  if (bars.length === 0) return <p className={styles.none}>{empty}</p>;
  return (
    <ul className={styles.bars} aria-label={label}>
      {bars.map((b) => (
        <li key={b.key}>
          <p className={styles.head}>{b.to ? <Link to={b.to}>{b.name}</Link> : b.name} {b.sub && <small>{b.sub}</small>}<b>{num(total(b))}{unit}</b></p>
          <div className={styles.track} aria-hidden="true">
            {b.parts.map((p, i) => p.value > 0 && <span key={p.name} title={`${p.name} ${num(p.value)}${unit}`} style={{ width: `${(p.value / max) * 100}%`, background: p.color ?? COLOR[i] }} />)}
          </div>
          <ul className={styles.parts}>
            {b.parts.map((p, i) => {
              const text = <>{p.name} <b>{num(p.value)}</b></>;
              return <li key={p.name}><i style={{ background: p.color ?? COLOR[i] }} aria-hidden="true" />{p.to ? <Link to={p.to}><span className={form.srOnly}>{b.name} </span>{text}</Link> : <span>{text}</span>}</li>;
            })}
          </ul>
        </li>
      ))}
    </ul>
  );
}
