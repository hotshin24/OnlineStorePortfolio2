import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { TEXT } from "../../../config/meetingText";
import { adminCall } from "../../../lib/api";
import { dateTime, num } from "../../../lib/format";
import { optionOf, type Metrics } from "../../../lib/meeting";
import { fetchPriceRequest, type PriceRequestDetail } from "../../../lib/prices";
import { can, useMe } from "../../../lib/session";
import type { Scenario, Simulation } from "../../../lib/simulator";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import styles from "./Compare.module.css";

// 대안 비교 (HACDS-1 A). 값은 모두 서버의 할인 계산(AI를 부르지 않는 조회)에서 온다. 어느 하나를 권하거나 판정하지 않고, 결정은 가격 결재 화면에서 사람이 한다.
const simulate = (no: string, rates: number[]) => adminCall<Simulation>(`/api/admin/stats/products/${encodeURIComponent(no)}/simulation?scenarios=${rates.map((r) => `${r}:0`).join(",")}`);
/** 회의실의 답에 아직 없는 것을 할인 계산에서 읽는다: 옵션마다의 재고와 그 합, 할인 한도. 볼 수 없으면 null */
export type StyleFacts = { options: { name: string; qty: number }[] | null; total: number | null; limit: number | null; /** 날마다의 판매와 이 화면이 읽은 때 */ daily: { date: string; salesAmt: number }[] | null; readAt: string | null };
export function useStyleFacts(no: string | undefined): StyleFacts {
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["compare", no, "facts"], queryFn: () => simulate(no!, [0]), enabled: !!no && can(me, "SYS_STAT_PRODUCT"), retry: false });
  const a = q.data?.actual, all = q.data?.scenarios[0]?.sellOut, total = a?.orderableQty ?? null;
  const options = all?.length && all.every((x) => x.qty !== null) ? all.map((x) => ({ name: optionOf(`${x.color} / ${x.size}`), qty: x.qty! })) : null;
  return { options: options && options.reduce((n, x) => n + x.qty, 0) === total ? options : null, total, limit: a?.discountLimitRt ?? null, daily: q.data?.daily?.length ? q.data.daily : null, readAt: q.data?.readAt ?? null };
}
const STATUS: Record<string, string> = { PENDING: "결재 대기", APPROVED: "승인", REJECTED: "반려", EXPIRED: "결재 기한 경과" };

/**
 * 다시 읽은 요청에서 이 상품의 할인율. 결재 대기가 아니면 견주지 않는다 (HX-53).
 * 저장한 요청은 고칠 수 없고 가격 행을 철회할 수만 있는데, 그때 이 할인율은 옛 값으로 남으므로 철회한 행이 있으면 모르는 것으로 둔다
 */
function rateNow(r: PriceRequestDetail, no: string): number | "CLOSED" | null {
  if (r.revokedAt || r.approvalStatusCd !== "PENDING") return "CLOSED";
  const l = (r.rows ?? []).filter((x) => x.styleNo === no), b = (r.approvalBasis ?? []).find((x) => String(x["스타일 ID"]) === String(l[0]?.styleId));
  const v = b && b["최대 할인율"] !== null && !l.some((x) => x.revokedAt) ? Number(b["최대 할인율"]) : NaN;
  return Number.isFinite(v) ? Math.round(v * 10) / 10 : null;
}

/** 상품과 요청이 정해진 회차의 끝에 늘 있다. 사람이 누를 때 펼치고 그때 조회한다 (질문의 글로 가르지 않는다) */
export function Compare({ m, unit, start }: { m: Metrics; unit: string; /** 이 회차에 돌아온 자료가 가격뿐이거나 가격과 재고뿐이면 펼친 채로 */ start: boolean }) {
  const [wanted, setOpen] = useState(start);
  // 요청과 재고를 모두 지금 다시 읽어 셈한다. 회의에서 본 할인율은 다를 때 알리는 데만 쓴다. 읽는 동안과 읽지 못한 때에는 표가 없다
  const { data: me } = useMe(), { ok: reads, q } = useRequest(m), fresh = reads && !q.error && q.isFetchedAfterMount && q.data ? rateNow(q.data, m.styleNo) : null, waiting = reads && !q.error && !q.isFetchedAfterMount;
  const known = typeof fresh === "number", open = wanted && known, rate = known && Number.isInteger(fresh) && fresh <= 90 ? fresh : null, allowed = can(me, "SYS_STAT_PRODUCT"), old = Number(m.discount), differs = known && fresh !== old && Math.ceil(fresh) !== old;
  // 한도를 먼저 알아야 가운데 안을 정할 수 있어 두 번 묻는다. 카드에는 한 번에 받은 값만 쓴다
  const first = useQuery({ queryKey: ["compare", m.styleNo, rate], queryFn: () => simulate(m.styleNo, [rate!, 0]), enabled: open && allowed && rate !== null, retry: false, staleTime: 0, refetchOnMount: "always" });
  const limit = first.data?.actual.discountLimitRt ?? null, mid = rate !== null && limit !== null && Number.isInteger(limit) && limit > 0 && limit < rate ? limit : null;
  const second = useQuery({ queryKey: ["compare", m.styleNo, rate, mid], queryFn: () => simulate(m.styleNo, [rate!, mid!, 0]), enabled: open && mid !== null, retry: false, staleTime: 0, refetchOnMount: "always" });
  if (!m.discount) return null;
  const v = mid !== null ? second.data : first.data, error = first.error ?? second.error;
  return (
    <li className={styles.item} style={{ order: open ? -1 : 2 }} data-open={open || undefined}><section className={styles.box} aria-labelledby="compare-h">
      <div className={styles.head}>
        <h2 id="compare-h">{TEXT.compare} <span>할인율은 정가 대비</span></h2>
        {allowed && known && <button type="button" className={page.search} aria-expanded={open} onClick={() => setOpen(!open)}>{open ? TEXT.compareClose : TEXT.compareOpen}</button>}
      </div>
      <p className={styles.note}>{fresh === "CLOSED" ? TEXT.compareClosed : !known && !waiting ? TEXT.compareUnknown : allowed ? TEXT.compareOnly : "대안의 금액은 상품 통계를 볼 수 있는 관리자에게만 보입니다."}</p>
      {open && differs && <p className={form.notice} role="note">{TEXT.rateChanged(old, fresh)}</p>}
      {!open ? null : rate === null ? <p>할인율이 정수가 아니어서 비교할 수 없습니다.</p> : error ? <p>{TEXT.notFound}</p> : !v ? <p>계산하는 중입니다.</p> : <Cards v={v} m={m} rate={rate} limit={limit} unit={unit} />}
      {open && <p className={styles.note}>{TEXT.compareNote}{v && ` 할인 요청은 ${new Date(q.dataUpdatedAt).toLocaleTimeString("sv-SE", { timeZone: "Asia/Seoul" })}, 재고와 가격은 ${v.readAt.slice(11, 19)}에 다시 조회했습니다.`}</p>}
      <Decide m={m} />
    </section></li>
  );
}

function Cards({ v, m, rate, limit, unit }: { v: Simulation; m: Metrics; rate: number; limit: number | null; unit: string }) {
  const list = v.actual.listPriceAmt, prices = v.scenarios[0]?.prices ?? [];
  if (!v.scenarios.length) return <p>최근 {v.days}일에 판매가 없어 비교할 수 없습니다.</p>;
  // 서버의 계산은 지금 판매가에서 깎는다. 판매가가 정가와 같을 때만 "정가 대비"와 같은 값이다
  if (list === null) return <p>정가를 볼 수 없어 정가 대비로 비교할 수 없습니다.</p>;
  if (!prices.length || prices.some((p) => p.currentAmt !== list)) return <p>지금 이미 할인 중인 상품이라 정가 대비로 비교할 수 없습니다.</p>;
  const all = v.scenarios.map((s) => { const l = s.sellOut ?? []; return { rt: s.discountRt, amt: l.length && l.every((x) => x.amt !== null) ? l.reduce((a, x) => a + x.amt!, 0) : null, over: s.prices.some((p) => p.overLimit) }; });
  const sum = v.scenarios[0].sellOut?.reduce((a, x) => a + (x.qty ?? 0), 0) ?? 0;
  return <div className={styles.pair}>{all.every((x) => x.amt !== null) && <div><p className={styles.assume}>{TEXT.assume(sum, unit)}</p><PlanMap l={all as Plan[]} limit={limit} rate={rate} /></div>}<ul className={styles.cards}>{v.scenarios.map((s) => <Card key={s.discountRt} s={s} m={m} rate={rate} limit={limit} unit={unit} />)}</ul></div>;
}

type Plan = { rt: number; amt: number; over: boolean };
/** 가로 자리가 할인율, 높이가 예상 판매 금액. 한도를 넘는 구간을 칠하고, 할인하지 않을 때와의 차이를 적는다. 자는 하나씩이고 0에서 시작한다 */
function PlanMap({ l, limit, rate }: { l: Plan[]; limit: number | null; rate: number }) {
  const top = Math.max(1, ...l.map((x) => x.amt)), none = l.find((x) => x.rt === 0), end = Math.min(100, Math.max(rate, limit ?? 0) + 12), W = 660, x = (v: number) => 74 + (v / end) * (W - 110), y = (v: number) => 268 - (v / top) * 196;
  // 그래프에는 만 원까지. 원까지의 값은 옆의 카드에 있다
  const won = (n: number) => { const m = Math.round(Math.abs(n) / 10_000), eok = Math.floor(m / 10_000), sign = n < 0 ? "-" : ""; return Math.abs(n) < 10_000 ? `${num(n)}원` : `${sign}${eok ? `${num(eok)}억${m % 10_000 ? " " : ""}` : ""}${m % 10_000 ? `${num(m % 10_000)}만` : ""} 원`; };
  // 두 막대가 가까우면(한도와 요청) 글이 겹친다: 폭을 좁히고 바깥쪽으로 민다
  const near = limit !== null && limit !== rate && x(Math.max(rate, limit)) - x(Math.min(rate, limit)) < 104, shift = (v: Plan) => (!near || v.rt === 0 ? 0 : v.rt === Math.min(rate, limit!) ? -1 : 1);
  return (
    <svg className={styles.map} viewBox={`0 0 ${W} 322`} role="img" aria-label={l.map((v) => `${v.rt}% 할인: 예상 판매 금액 ${num(v.amt)}원`).join(", ")}>
      {limit !== null && limit < end && <><rect className={styles.zone} x={x(limit)} y="14" width={W - x(limit)} height="254" rx="6" /><text className={styles.zoneText} x={W - 10} y="34" textAnchor="end">한도 초과</text><text className={styles.zoneText} x={x(limit) - 8} y="34" textAnchor="end">한도 {limit}%</text><line className={styles.limitLine} x1={x(limit)} x2={x(limit)} y1="14" y2={Math.max(48, y(l.find((v) => v.rt === limit)?.amt ?? 0) - 56)} /></>}
      {none && <line className={styles.refLine} x1={x(0)} x2={W} y1={y(none.amt)} y2={y(none.amt)} />}
      <line className={styles.baseLine} x1="14" x2={W} y1="268" y2="268" />
      {l.map((v) => { const c = x(v.rt), t = c + shift(v) * 34, anchor = shift(v) < 0 ? "end" : shift(v) > 0 ? "start" : "middle", tx = shift(v) ? c + shift(v) * -26 : t;
        return (
          <g key={v.rt} className={v.over ? styles.overBar : v.rt === 0 ? styles.noneBar : styles.okBar}>
            <rect x={c - 26} y={y(v.amt)} width="52" height={Math.max(2, 268 - y(v.amt))} rx="5" />
            <text className={styles.amt} x={tx} y={y(v.amt) - (none && v.rt ? 29 : 11)} textAnchor={anchor}>{won(v.amt)}</text>
            {none && v.rt > 0 && <text className={styles.diff} x={tx} y={y(v.amt) - 10} textAnchor={anchor}>{won(v.amt - none.amt)}</text>}
            <text className={styles.rtText} x={c} y="291" textAnchor="middle">{v.rt}%</text>
            <text x={tx} y="312" textAnchor={anchor}>{v.rt === 0 ? TEXT.noDiscount : v.rt === rate ? TEXT.asRequested : TEXT.inLimit}</text>
          </g>
        ); })}
    </svg>
  );
}

function Card({ s, m, rate, limit, unit }: { s: Scenario; m: Metrics; rate: number; limit: number | null; unit: string }) {
  const price = s.prices[0].newAmt, over = s.prices.some((p) => p.overLimit), unsure = limit === null || s.prices.some((p) => p.overLimit === null), all = s.sellOut ?? [], seen = all.length > 0 && all.every((x) => x.qty !== null && x.amt !== null);
  // 서버가 말하는 비교와 같은 모든 옵션의 합을 크게, 결론에 쓴 옵션을 작게. 수량도 이 계산이 읽은 것을 쓴다
  const option = m.stock && optionOf(m.stock.what), one = seen && option ? all.find((x) => optionOf(`${x.color} / ${x.size}`) === option) : undefined;
  const total = seen ? { qty: all.reduce((a, x) => a + x.qty!, 0), amt: all.reduce((a, x) => a + x.amt!, 0) } : null;
  return (
    <li className={over ? styles.over : ""}>
      <h3>{s.discountRt === 0 ? TEXT.noDiscount : `${s.discountRt === rate ? TEXT.asRequested : TEXT.inLimit} ${s.discountRt}%`}</h3>
      <dl>
        <dt>{TEXT.price}</dt><dd>{num(price)}원</dd>
        <dt>{TEXT.limit}</dt><dd>{s.discountRt === 0 ? "해당 없음" : over && limit !== null ? <b>한도 {limit}%를 {s.discountRt - limit}%p 초과</b> : unsure ? "확인하지 못함" : `한도 ${limit}% 이내`}</dd>
        <dt>{TEXT.sellOut}<small>{TEXT.sellOutNote}</small></dt>
        <dd>{total ? <>{num(total.amt)}원<small>모든 옵션 {num(total.qty)}{unit}</small></> : "재고를 볼 수 없음"}{one && total && all.length > 1 && <small> · {option} {num(one.qty!)}{unit}만 {num(one.amt!)}원</small>}</dd>
      </dl>
    </li>
  );
}

/** 요청의 지금 상태. 열 때마다, 돌아올 때마다 서버에서 다시 읽는다 */
function useRequest(m: Metrics) {
  const { data: me } = useMe(), ok = can(me, "PRD_PRICE_CHANGE") && !!m.requestNo;
  return { ok, q: useQuery({ queryKey: ["priceRequest", m.requestNo], queryFn: () => fetchPriceRequest(m.requestNo!), enabled: ok, retry: false, staleTime: 0, refetchOnMount: "always", refetchOnWindowFocus: "always" }) };
}

/** 사람의 결정으로 이어지는 자리. 결정하고 돌아오면 서버에서 요청을 다시 읽는다 */
function Decide({ m }: { m: Metrics }) {
  const { ok, q } = useRequest(m);
  if (!ok) return null;
  const r = q.data;
  return (
    <div className={styles.decide}>
      <p role="status">{TEXT.request}: <b>{q.error ? TEXT.notFound : !r ? "읽는 중" : r.revokedAt ? "철회" : (STATUS[String(r.approvalStatusCd)] ?? "확인하지 못함")}</b>{r?.approvalDecidedAt ? ` · ${dateTime(r.approvalDecidedAt)}` : ""} <span className={form.small}>{m.requestNo}</span></p>
      <Link to={`/products/price-changes/${m.requestNo}`}>{TEXT.decide}</Link>
    </div>
  );
}
