import { Link } from "react-router";
import { useChartWidth } from "./useChartWidth";
import styles from "./CompareCharts.module.css";

// 트리맵 (새 공용, 경영 통계와 재고). 칸의 크기가 값이다. 색은 하나이고, soft만 옅은 칸으로 가른다(뜻은 부르는 쪽이 글로 적음).
// 0과 음수는 크기로 그릴 수 없어 뺀다: 부르는 쪽이 몇 개를 뺐는지 적고 표에 모두 둔다. 좁은 칸은 글자를 빼지만 title과 읽기 도구의 이름에는 늘 있다
export type TreeItem = { key: string; label: string; value: number; group?: string; note?: string; to?: string; soft?: boolean };
type Box = { x: number; y: number; w: number; h: number };

/** 정사각형에 가깝게 나누기 (squarified). items는 큰 것부터 */
function layout<T extends { value: number }>(items: T[], box: Box): (T & Box)[] {
  const out: (T & Box)[] = [];
  let { x, y, w, h } = box, rest = items, sum = items.reduce((a, i) => a + i.value, 0);
  while (rest.length > 0 && w > 0 && h > 0) {
    const side = Math.min(w, h), k = (w * h) / sum;
    let n = 1, row = rest[0].value;
    const worst = (count: number, total: number) => { const t = (total * k) / side; return Math.max(...rest.slice(0, count).map((i) => { const l = (i.value * k) / t; return Math.max(l / t, t / l); })); };
    while (n < rest.length && worst(n + 1, row + rest[n].value) <= worst(n, row)) row += rest[n++].value;
    const t = (row * k) / side;
    let p = 0;
    for (const i of rest.slice(0, n)) {
      const l = (i.value * k) / t;
      out.push(w >= h ? { ...i, x, y: y + p, w: t, h: l } : { ...i, x: x + p, y, w: l, h: t });
      p += l;
    }
    if (w >= h) { x += t; w -= t; } else { y += t; h -= t; }
    rest = rest.slice(n);
    sum -= row;
  }
  return out;
}

export function Treemap({ label, items, format, height = 320 }: { label: string; items: TreeItem[]; format: (n: number) => string; height?: number }) {
  const { ref, width } = useChartWidth();
  const shown = items.filter((i) => i.value > 0).sort((a, b) => b.value - a.value);
  if (shown.length === 0) return null;
  const H = width < 480 ? height * 1.25 : height, HEAD = 22, groups = new Map<string, TreeItem[]>();
  for (const i of shown) groups.set(i.group ?? "", [...(groups.get(i.group ?? "") ?? []), i]);
  const sums = [...groups].map(([name, list]) => ({ name, list, value: list.reduce((a, i) => a + i.value, 0) })).sort((a, b) => b.value - a.value);
  const boxes = layout(sums, { x: 0, y: 0, w: width, h: H });
  return (
    <div ref={ref} className={styles.map} role="group" aria-label={label} style={{ height: H }}>
      {boxes.map((g) => {
        const head = g.name && g.h > HEAD * 2 && g.w > 44 ? HEAD : 0;
        return (
          <div key={g.name} style={{ position: "absolute", left: g.x, top: g.y, width: g.w, height: g.h }}>
            {head > 0 && <strong className={styles.groupName}>{g.name}</strong>}
            {layout(g.list, { x: 0, y: head, w: g.w, h: g.h - head }).map((i) => {
              const words = `${g.name ? `${g.name} ` : ""}${i.label} ${format(i.value)}${i.note ? ` ${i.note}` : ""}`;
              const at = { left: i.x + 1, top: i.y + 1, width: Math.max(1, i.w - 2), height: Math.max(1, i.h - 2) };
              // 칸에 들어가지 않는 글은 눈에만 숨긴다: 보이는 글과 읽어 주는 글의 차례가 같다
              const hide = (show: boolean) => (show ? undefined : styles.srOnly);
              const body = <>{g.name && <span className={styles.srOnly}>{g.name}</span>}<b className={hide(i.w > 44 && i.h > 26)}>{i.label}</b><span className={hide(i.w > 60 && i.h > 48)}>{format(i.value)}</span>{i.note && <span className={hide(i.w > 66 && i.h > 66)}>{i.note}</span>}</>;
              const cls = `${styles.leaf} ${i.soft ? styles.soft : ""}`;
              return i.to ? <Link key={i.key} to={i.to} className={cls} style={at} title={words}>{body}</Link> : <div key={i.key} className={cls} style={at} title={words}>{body}</div>;
            })}
          </div>
        );
      })}
    </div>
  );
}
