import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { TEXT } from "../../../config/meetingText";
import { adminCall } from "../../../lib/api";
import { dateTime, num } from "../../../lib/format";
import { optionOf, type Metrics } from "../../../lib/meeting";
import { fetchPriceRequest } from "../../../lib/prices";
import { can, useMe } from "../../../lib/session";
import type { Scenario, Simulation } from "../../../lib/simulator";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import styles from "./Compare.module.css";

// 대안 비교 (HACDS-1 A). 값은 모두 서버의 할인 계산(AI를 부르지 않는 조회)에서 온다. 어느 하나를 권하거나 판정하지 않고, 결정은 가격 결재 화면에서 사람이 한다.
const simulate = (no: string, rates: number[]) => adminCall<Simulation>(`/api/admin/stats/products/${encodeURIComponent(no)}/simulation?scenarios=${rates.map((r) => `${r}:0`).join(",")}`);
/** 모든 옵션의 지금 주문 가능 재고. 상품 통계와 재고를 모두 볼 수 있을 때만 */
export function useTotalStock(no: string | undefined): number | null {
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["compare", no, "stock"], queryFn: () => simulate(no!, [0]), enabled: !!no && can(me, "SYS_STAT_PRODUCT"), retry: false });
  return q.data?.actual.orderableQty ?? null;
}
const STATUS: Record<string, string> = { PENDING: "결재 대기", APPROVED: "승인", REJECTED: "반려", EXPIRED: "결재 기한 경과" };

/** 상품과 요청이 정해진 회차의 끝에 늘 있다. 사람이 누를 때 펼치고 그때 조회한다 (질문의 글로 가르지 않는다) */
export function Compare({ m, unit }: { m: Metrics; unit: string }) {
  const [open, setOpen] = useState(false);
  const { data: me } = useMe(), rate = m.discount && /^\d{1,2}$/.test(m.discount) && Number(m.discount) <= 90 ? Number(m.discount) : null, allowed = can(me, "SYS_STAT_PRODUCT");
  // 한도를 먼저 알아야 가운데 안을 정할 수 있어 두 번 묻는다. 카드에는 한 번에 받은 값만 쓴다
  const first = useQuery({ queryKey: ["compare", m.styleNo, rate], queryFn: () => simulate(m.styleNo, [rate!, 0]), enabled: open && allowed && rate !== null, retry: false });
  const limit = first.data?.actual.discountLimitRt ?? null, mid = rate !== null && limit !== null && Number.isInteger(limit) && limit > 0 && limit < rate ? limit : null;
  const second = useQuery({ queryKey: ["compare", m.styleNo, rate, mid], queryFn: () => simulate(m.styleNo, [rate!, mid!, 0]), enabled: open && mid !== null, retry: false });
  if (!m.discount) return null;
  const v = mid !== null ? second.data : first.data, error = first.error ?? second.error;
  return (
    <section className={styles.box} aria-labelledby="compare-h">
      <div className={styles.head}>
        <h2 id="compare-h">{TEXT.compare} <span>할인율은 정가 대비</span></h2>
        {allowed && <button type="button" className={page.search} aria-expanded={open} onClick={() => setOpen(!open)}>{open ? TEXT.compareClose : TEXT.compareOpen}</button>}
      </div>
      <p className={styles.note}>{allowed ? TEXT.compareOnly : "대안의 금액은 상품 통계를 볼 수 있는 관리자에게만 보입니다."}</p>
      {!open ? null : rate === null ? <p>할인율이 정수가 아니어서 비교할 수 없습니다.</p> : error ? <p>{TEXT.notFound}</p> : !v ? <p>계산하는 중입니다.</p> : <Cards v={v} m={m} rate={rate} limit={limit} unit={unit} />}
      {open && <p className={styles.note}>{TEXT.compareNote}</p>}
      <Decide m={m} />
    </section>
  );
}

function Cards({ v, m, rate, limit, unit }: { v: Simulation; m: Metrics; rate: number; limit: number | null; unit: string }) {
  const list = v.actual.listPriceAmt, prices = v.scenarios[0]?.prices ?? [];
  if (!v.scenarios.length) return <p>최근 {v.days}일에 판매가 없어 비교할 수 없습니다.</p>;
  // 서버의 계산은 지금 판매가에서 깎는다. 판매가가 정가와 같을 때만 "정가 대비"와 같은 값이다
  if (list === null) return <p>정가를 볼 수 없어 정가 대비로 비교할 수 없습니다.</p>;
  if (!prices.length || prices.some((p) => p.currentAmt !== list)) return <p>지금 이미 할인 중인 상품이라 정가 대비로 비교할 수 없습니다.</p>;
  return <ul className={styles.cards}>{v.scenarios.map((s) => <Card key={s.discountRt} s={s} m={m} rate={rate} limit={limit} unit={unit} />)}</ul>;
}

function Card({ s, m, rate, limit, unit }: { s: Scenario; m: Metrics; rate: number; limit: number | null; unit: string }) {
  const price = s.prices[0].newAmt, over = s.prices.some((p) => p.overLimit), all = s.sellOut ?? [], seen = all.length > 0 && all.every((x) => x.qty !== null && x.amt !== null);
  // 결론과 같은 옵션을 크게, 전체를 작게. 수량도 이 계산이 읽은 것을 쓴다
  const option = m.stock && optionOf(m.stock.what), one = seen && option ? all.find((x) => optionOf(`${x.color} / ${x.size}`) === option) : undefined;
  const total = seen ? { qty: all.reduce((a, x) => a + x.qty!, 0), amt: all.reduce((a, x) => a + x.amt!, 0) } : null, main = one ?? total;
  return (
    <li className={over ? styles.over : ""}>
      <h3>{s.discountRt === 0 ? TEXT.noDiscount : `${s.discountRt === rate ? TEXT.asRequested : TEXT.inLimit} ${s.discountRt}%`}</h3>
      <p className={styles.rate}>{s.discountRt}<small>%</small></p>
      <dl>
        <dt>{TEXT.price}</dt><dd>{num(price)}원</dd>
        <dt>{TEXT.limit}</dt><dd>{s.discountRt === 0 ? "해당 없음" : limit === null ? "확인하지 못함" : over ? <b>한도 {limit}%를 {s.discountRt - limit}%p 초과</b> : `한도 ${limit}% 이내`}</dd>
        <dt>{TEXT.sellOut}<small>{TEXT.sellOutNote}</small></dt>
        <dd>{main ? <>{num(main.amt)}원<small>{one ? `${option} ${num(one.qty)}${unit}` : `모든 옵션 ${num(total!.qty)}${unit}`}</small></> : "재고를 볼 수 없음"}{one && total && all.length > 1 && <small>모든 옵션 {num(total.qty)}{unit}이면 {num(total.amt)}원</small>}</dd>
      </dl>
    </li>
  );
}

/** 사람의 결정으로 이어지는 자리. 결정하고 돌아오면 서버에서 요청을 다시 읽는다 */
function Decide({ m }: { m: Metrics }) {
  const { data: me } = useMe(), ok = can(me, "PRD_PRICE_CHANGE") && !!m.requestNo;
  const q = useQuery({ queryKey: ["priceRequest", m.requestNo], queryFn: () => fetchPriceRequest(m.requestNo!), enabled: ok, retry: false, staleTime: 0, refetchOnMount: "always", refetchOnWindowFocus: "always" });
  if (!ok) return null;
  const r = q.data;
  return (
    <div className={styles.decide}>
      <p role="status">{TEXT.request}: <b>{q.error ? TEXT.notFound : !r ? "읽는 중" : r.revokedAt ? "철회" : (STATUS[String(r.approvalStatusCd)] ?? "확인하지 못함")}</b>{r?.approvalDecidedAt ? ` · ${dateTime(r.approvalDecidedAt)}` : ""} <span className={form.small}>{m.requestNo}</span></p>
      <Link to={`/products/price-changes/${m.requestNo}`}>{TEXT.decide}</Link>
    </div>
  );
}
