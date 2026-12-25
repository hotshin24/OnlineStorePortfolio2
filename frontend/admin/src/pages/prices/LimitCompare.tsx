import styles from "./LimitCompare.module.css";

/** 상품 하나의 요청 할인율과 그 상품의 적용 한도. 값은 요청에 저장된 결재 근거 그대로이고, 넘었는지는 서버의 판정이다 */
export type LimitRow = { styleNo: string; rate: number; limit: number; over: boolean };
const n = (v: number) => String(Math.round(v * 100) / 100);
/** 비율끼리의 차이라 %가 아니라 %p */
const gap = (r: LimitRow) => {
  const d = Math.round(Math.abs(r.rate - r.limit) * 100) / 100;
  if (r.over) return d === 0 ? "한도 초과 (0.01%p 미만)" : `${d}%p 초과`;
  return d === 0 ? "한도와 같음" : `한도까지 ${d}%p`;
};

function Bar({ r }: { r: LimitRow }) {
  const at = (v: number) => `${Math.min(100, Math.max(0, v))}%`, inside = Math.min(r.rate, r.limit);
  return (
    <div className={styles.track} aria-hidden="true">
      <span className={styles.fill} style={{ width: at(inside) }} />
      {r.over && r.rate > r.limit && <span className={styles.over} style={{ left: at(r.limit), width: at(r.rate - r.limit) }} />}
      <span className={styles.limit} style={{ left: at(r.limit) }} />
    </div>
  );
}

/** 요청 할인율, 적용 한도, 넘은 폭을 나란히 (가격결재-1 A). 상품이 여럿이면 같은 상품의 할인율과 한도끼리 견준다. 넘은 폭이 큰 것부터 */
export function LimitCompare({ rows, missing = [] }: { rows: LimitRow[]; /** 할인율이나 한도가 근거에 없는 상품. 말없이 빼지 않는다 */ missing?: string[] }) {
  const lost = missing.length > 0 && <p className={styles.note}>결재 근거에 할인율이나 한도가 없어 비교하지 못한 상품: {missing.slice(0, 5).join(", ")}{missing.length > 5 && ` 외 ${missing.length - 5}개`}</p>;
  const [first, ...rest] = [...rows].sort((a, b) => Number(b.over) - Number(a.over) || b.rate - b.limit - (a.rate - a.limit)), more = rest.slice(0, 4);
  if (!first) return lost ? <section className={styles.box} aria-labelledby="sec-limit"><h2 id="sec-limit">할인율과 한도</h2>{lost}</section> : null;
  return (
    <section className={styles.box} aria-labelledby="sec-limit">
      <h2 id="sec-limit">할인율과 한도 <span>{first.styleNo}{rows.length > 1 && ` · 상품 ${rows.length}개 가운데 한도를 가장 많이 ${first.over ? "넘은" : "쓴"} 것`}</span></h2>
      <dl className={styles.nums}>
        <div><dt>요청 할인율</dt><dd>{n(first.rate)}<small>%</small></dd></div>
        <div><dt>적용 한도</dt><dd>{n(first.limit)}<small>%</small></dd></div>
        <div className={first.over ? styles.bad : ""}><dt>{first.over ? "한도를 넘은 폭" : "한도와의 차이"}</dt><dd>{first.over && first.rate - first.limit < 0.005 ? "0.01%p 미만" : <>{n(Math.abs(first.rate - first.limit))}<small>%p</small></>}</dd></div>
      </dl>
      <Bar r={first} />
      <p className={styles.scale} aria-hidden="true"><span>0%</span><span className={styles.limitName} style={{ left: `${Math.min(92, Math.max(8, first.limit))}%` }}>한도 {n(first.limit)}%</span><span>100%</span></p>
      {more.length > 0 && (
        <ul className={styles.rest} aria-label="다른 상품">
          {more.map((r) => <li key={r.styleNo}><span>{r.styleNo}</span><span>요청 {n(r.rate)}% · 한도 {n(r.limit)}%</span><Bar r={r} /><b className={r.over ? styles.badText : ""}>{gap(r)}</b></li>)}
        </ul>
      )}
      {rest.length > more.length && <p className={styles.note}>나머지 {rest.length - more.length}개는 아래 결재 근거 표에 있습니다.</p>}
      {lost}
    </section>
  );
}
