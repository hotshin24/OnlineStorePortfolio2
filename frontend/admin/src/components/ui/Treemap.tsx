import { BiDataTable } from "./BiDataTable";
import { EmptyChart } from "./EmptyChart";
import { Link } from "react-router";
import { useChartWidth } from "./useChartWidth";
import styles from "./CompareCharts.module.css";

// 트리맵 (새 공용, 경영 통계와 재고). 칸의 크기가 값이다. 색은 하나이고, soft만 옅은 칸으로 가른다(뜻은 부르는 쪽이 글로 적음).
// 0과 음수는 크기로 그릴 수 없어 뺀다: 부르는 쪽이 몇 개를 뺐는지 적고 표에 모두 둔다. 이름이 들어가지 않는 작은 칸은 "기타 n개"로 합친다(무엇인지는 title에). 표에는 모두 있어야 한다
export type TreeItem = { key: string; label: string; value: number; group?: string; note?: string; to?: string; soft?: boolean; change?: number | null };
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

type Leaf = TreeItem & { group: string; of: TreeItem[] };
type Placed = { name: string; box: Box; head: number; leaves: (Leaf & Box)[] };
const HEAD = 22, OTHER = "기타";
/** 이름과 둘째 줄(달라진 정도, 없으면 값)이 보이는 가장 작은 칸 */
const fits = (b: Box) => b.w > 66 && b.h > 46;

function place(items: Leaf[], W: number, H: number): Placed[] {
  const groups = new Map<string, Leaf[]>();
  for (const i of items) groups.set(i.group, [...(groups.get(i.group) ?? []), i]);
  const sums = [...groups].map(([name, l]) => ({ name, list: [...l].sort((a, b) => b.value - a.value), value: l.reduce((a, i) => a + i.value, 0) })).sort((a, b) => b.value - a.value);
  return layout(sums, { x: 0, y: 0, w: W, h: H }).map((g) => {
    const head = g.name && g.h > HEAD * 2 && g.w > 44 ? HEAD : 0;
    return { name: g.name, box: { x: g.x, y: g.y, w: g.w, h: g.h }, head, leaves: layout(g.list, { x: 0, y: head, w: g.w, h: g.h - head }) };
  });
}

/** 글이 들어가지 않는 칸은 같은 묶음 안에서, 묶음에 저 혼자면 묶음 밖에서 가장 작은 것과 "기타 n개"로 합친다. 한 번에 한 칸씩 줄어 반드시 끝난다 */
function fold(items: TreeItem[], W: number, H: number): Placed[] {
  let cur: Leaf[] = items.map((i) => ({ ...i, group: i.group ?? "", of: [i] }));
  for (;;) {
    const placed = place(cur, W, H), small = placed.flatMap((g) => g.leaves).filter((l) => !fits(l)).sort((a, b) => a.value - b.value)[0];
    if (!small || cur.length === 1) return placed;
    const rest = cur.filter((l) => l.key !== small.key).sort((a, b) => a.value - b.value), mates = rest.filter((l) => l.group === small.group);
    const mate = mates.find((l) => l.of.length > 1) ?? mates[0] ?? rest.find((l) => l.group === OTHER) ?? rest[0], of = [...mate.of, ...small.of];
    cur = [...rest.filter((l) => l.key !== mate.key), {
      key: `other-${of[0].key}`, label: `기타 ${of.length}개`, group: mate.group === small.group ? small.group : OTHER, value: mate.value + small.value, change: undefined, of, to: of.every((x) => x.to === of[0].to) ? of[0].to : undefined,
    }];
  }
}

export function Treemap({ showTable = true, label, items, format, height = 320 }: { showTable?: boolean; label: string; items: TreeItem[]; format: (n: number) => string; height?: number }) {
  const { ref, width } = useChartWidth();
  const shown = items.filter((i) => i.value > 0);
  if (shown.length === 0) return <><EmptyChart title={items.length ? `${label}: 모두 0 이하` : label} />{showTable && <BiDataTable label={label} heads={["이름","값","증감"]} rows={items.map(i=>[i.label,format(i.value),i.change==null?"비교 없음":`${i.change}%`])}/>}</>;
  const H = width < 480 ? height * 1.25 : height;
  return (
    <><div ref={ref} className={styles.map} role="group" aria-label={label} style={{ height: H }}>
      {fold(shown, width, H).map((g) => (
        <div key={g.name} style={{ position: "absolute", left: g.box.x, top: g.box.y, width: g.box.w, height: g.box.h }}>
          {g.head > 0 && <strong className={styles.groupName}>{g.name}</strong>}
          {g.leaves.map((i) => {
            const at = { background: i.change === undefined ? "var(--c-series-1)" : i.change === null ? "var(--c-bi-neutral)" : i.change > 0 ? "var(--c-bi-up)" : i.change < 0 ? "var(--c-bi-down)" : "var(--c-bi-neutral)", color: "var(--c-bi-on)", left: i.x + 1, top: i.y + 1, width: Math.max(1, i.w - 2), height: Math.max(1, i.h - 2) }, cls = `${styles.leaf} ${i.soft ? styles.soft : ""}`;
            const words = i.of.length > 1 ? `${i.of.map((x) => x.label).join(", ")} 합계 ${format(i.value)}` : `${g.name ? `${g.name} ` : ""}${i.label} ${format(i.value)}${i.note ? ` ${i.note}` : ""}${i.change == null ? " 비교 없음" : ` 증감 ${i.change}%`}`;
            // 둘째 줄은 달라진 정도(옅은 칸의 까닭), 셋째 줄이 값. 들어가지 않는 셋째 줄은 눈에만 숨긴다
            const body = <>{g.name && <span className={styles.srOnly}>{g.name}</span>}<b>{i.label}</b>{i.change != null && <span>{i.change > 0 ? "↑ +" : i.change < 0 ? "↓ " : "→ "}{i.change}%</span>}{i.note && <span>{i.note}</span>}<span className={i.note && i.h <= 66 ? styles.srOnly : undefined}>{format(i.value)}</span></>;
            return i.to ? <Link key={i.key} to={i.to} className={cls} style={at} title={words}>{body}</Link> : <div key={i.key} tabIndex={0} className={cls} style={at} title={words}>{body}</div>;
          })}
        </div>
      ))}
    </div>{showTable && <BiDataTable label={label} heads={["이름","값","증감"]} rows={items.map(i=>[i.label,format(i.value),i.change==null?"비교 없음":`${i.change}%`])}/>}</>
  );
}
