import { useLayoutEffect, useRef, type CSSProperties, type ReactNode, type RefObject } from "react";
import { faceOf, TEXT } from "../../../config/meetingText";
import { num, shortDateTime } from "../../../lib/format";
import { optionOf, type Meeting, type Metrics, type Ranking } from "../../../lib/meeting";
import type { StyleFacts } from "./Compare";
import { Icon } from "./Stage";
import styles from "./Kpi.module.css";

// 핵심 지표 (A안). 이번 회차에 돌아온 자료의 종류마다 카드 하나와 그 자료에 맞는 그래프 하나. 돌아오지 않은 종류는 카드도 없다.
// 수는 모두 서버가 조회하거나 계산한 값이다. 그러데이션은 장식이고 값의 뜻이 아니다. 그래프의 값은 글로도 적는다.

const calm = () => matchMedia("(prefers-reduced-motion: reduce)").matches;
const man = (n: number) => (Math.abs(n) >= 10_000 ? `${num(Math.round(n / 10_000))}만 원` : `${num(n)}원`);
type Before = { round: number; m?: Metrics };

/** 앞 회차와 달라진 값이 앞에 온다 */
function Card({ agentCd, name, value, unit, sub, before, children }: { agentCd: string; name: string; value: string; unit: string; sub: ReactNode; before?: { text: string; changed: boolean } | null; children?: ReactNode }) {
  return (
    <li className={styles.card} data-agent={agentCd} style={{ "--ink": faceOf(agentCd, "").ink, "--c": faceOf(agentCd, "").color, order: before?.changed ? 0 : 1 } as CSSProperties}>
      <div className={styles.top}>
        <h3>{name}</h3>
        <p className={styles.num} data-fly={agentCd}>{value}<small>{unit}</small></p>
        <p className={styles.sub} data-late>{sub}</p>
        {before && <p className={styles.before} data-late>{before.text}</p>}
      </div>
      {children && <div className={styles.chart} data-late>{children}</div>}
    </li>
  );
}

/** 할인율과 한도: 반원 하나가 0%에서 100% */
function Gauge({ rate, limit }: { rate: number; limit: number | null }) {
  const at = (v: number, r = 92) => { const a = Math.PI * (1 - Math.min(100, Math.max(0, v)) / 100); return `${(120 + r * Math.cos(a)).toFixed(1)} ${(112 - r * Math.sin(a)).toFixed(1)}`; };
  const arc = (a: number, b: number) => `M${at(a)}A92 92 0 0 1 ${at(b)}`, over = limit !== null && rate > limit, gap = limit === null ? 0 : Math.round(Math.abs(rate - limit) * 100) / 100;
  return (
    <>
      <svg viewBox="0 0 240 134" role="img" aria-label={`요청 할인율 ${rate}%, ${limit === null ? "한도 확인하지 못함" : `한도 ${limit}%`}`}>
        <path className={styles.rail} d={arc(0, 100)} />
        <path className={styles.fill} d={arc(0, over ? limit! : rate)} />
        {over && <path className={styles.over} d={arc(limit!, rate)} />}
        {limit !== null && <path className={styles.mark} d={`M${at(limit, 74)}L${at(limit, 110)}`} />}
        <text x="120" y="92" className={styles.big}>{rate}%</text>
        <text x="28" y="131">0%</text><text x="212" y="131">100%</text>
      </svg>
      <p className={styles.line}>{limit === null ? "이 상품의 한도는 확인하지 못했습니다" : over ? <><b className={styles.badText}>한도 {limit}%를 {gap}%p 초과</b></> : gap === 0 ? `한도 ${limit}%와 같음` : `한도 ${limit}%까지 ${gap}%p`}</p>
    </>
  );
}

/** 옵션이 전체에서 차지하는 몫. 조각은 넷까지, 나머지는 "그 밖의 옵션"으로 모은다 */
function StockRing({ options, hot, unit }: { options: { name: string; qty: number }[]; hot: string; unit: string }) {
  const all = options.reduce((a, x) => a + x.qty, 0), sorted = [...options].sort((a, b) => Number(b.name === hot) - Number(a.name === hot) || b.qty - a.qty);
  const show = sorted.length > 4 ? [...sorted.slice(0, 3), { name: `그 밖의 옵션 ${sorted.length - 3}개`, qty: sorted.slice(3).reduce((a, x) => a + x.qty, 0) }] : sorted, R = 54, C = 2 * Math.PI * R;
  let from = 0;
  return (
    <div className={styles.ring}>
      <svg viewBox="0 0 140 140" role="img" aria-label={`모든 옵션 ${all}${unit}: ${show.map((x) => `${x.name} ${x.qty}${unit}`).join(", ")}`}>
        <circle className={styles.rail2} cx="70" cy="70" r={R} />
        {all > 0 && show.map((x, i) => { const w = (x.qty / all) * C, o = from; from += w; return w > 0 && <circle key={x.name} className={styles[`slice${i}`]} cx="70" cy="70" r={R} strokeDasharray={`${Math.max(1, w - 3)} ${C}`} strokeDashoffset={-o} />; })}
        <text x="70" y="72" className={styles.big}>{num(all)}</text><text x="70" y="92">모든 옵션</text>
      </svg>
      <ul>{show.map((x, i) => <li key={x.name} className={x.name === hot ? styles.hot : ""}><i className={styles[`dot${i}`]} />{x.name} <b>{num(x.qty)}{unit}</b></li>)}</ul>
    </div>
  );
}

/** 날마다의 판매 금액. 회의가 물은 기간을 색으로, 그 앞은 회색으로. 값과 날짜는 서버의 집계 그대로이고 사이를 부드럽게 꾸미지 않는다 */
function Trend({ daily, dates, readAt }: { daily: NonNullable<StyleFacts["daily"]>; dates?: { from: string; to: string }; readAt: string | null }) {
  const n = daily.length, top = Math.max(1, ...daily.map((d) => d.salesAmt)), x = (i: number) => 6 + (i / Math.max(1, n - 1)) * 308, y = (v: number) => 92 - (v / top) * 76;
  const at = dates ? daily.findIndex((d) => d.date === dates.from) : -1, end = dates ? daily.findIndex((d) => d.date === dates.to) : -1, inside = at >= 0 && end >= at, best = daily.reduce((a, d) => (d.salesAmt > a.salesAmt ? d : a));
  const line = (a: number, b: number) => daily.slice(a, b + 1).map((d, i) => `${x(a + i).toFixed(1)} ${y(d.salesAmt).toFixed(1)}`).join("L"), area = (a: number, b: number) => `M${x(a).toFixed(1)} 92L${line(a, b)}L${x(b).toFixed(1)} 92Z`;
  const day = (s: string) => `${Number(s.slice(5, 7))}.${Number(s.slice(8, 10))}`, all = daily.reduce((a, d) => a + d.salesAmt, 0);
  if (n < 2 || all === 0) return null;
  return (
    <div className={styles.trend}>
      <svg viewBox="0 0 320 112" role="img" aria-label={`${day(daily[0].date)}부터 ${day(daily[n - 1].date)}까지 날마다의 판매 금액. 가장 큰 날은 ${day(best.date)} ${man(best.salesAmt)}`}>
        <defs><linearGradient id="trend-fill" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="var(--c)" stopOpacity=".55" /><stop offset="1" stopColor="var(--c)" stopOpacity=".06" /></linearGradient></defs>
        <path className={styles.areaOld} d={area(0, n - 1)} /><path className={styles.lineOld} d={`M${line(0, n - 1)}`} />
        {inside && <><path fill="url(#trend-fill)" d={area(at, end)} /><path className={styles.lineNow} d={`M${line(at, end)}`} /></>}
        <line className={styles.zero} x1="6" x2="314" y1="92" y2="92" />
        <circle className={styles.peak} cx={x(daily.indexOf(best))} cy={y(best.salesAmt)} r="4" />
        <text x="6" y="108" style={{ textAnchor: "start" }}>{day(daily[0].date)}</text>{inside && at > n / 5 && <text x={x(at)} y="108">{day(daily[at].date)}</text>}<text x="314" y="108" style={{ textAnchor: "end" }}>{day(daily[n - 1].date)}</text>
      </svg>
      <p>날마다의 판매 금액 · 가장 큰 날 {day(best.date)} {man(best.salesAmt)}{readAt && ` · ${readAt.slice(11, 16)}에 따로 조회`}</p>
    </div>
  );
}

/** 같은 조회의 앞 다섯 줄. 이 상품이 그 안에 없으면 그리지 않는다 (순위의 수는 위에 있다) */
function RankBars({ styleNo, from }: { styleNo: string; from: Ranking[] }) {
  const rows = from.find((x) => x.rows.some((r) => r.styleNo === styleNo))?.rows.slice(0, 5);
  if (!rows) return null;
  return <ol className={styles.bars}>{rows.map((r) => <li key={r.styleNo} className={r.styleNo === styleNo ? styles.hot : ""}><span>{r.rank}위 {r.name}</span><i style={{ "--w": `${(r.salesAmt / Math.max(1, ...rows.map((x) => x.salesAmt))) * 100}%` } as CSSProperties} /><b>{man(r.salesAmt)}</b></li>)}</ol>;
}

/** 검사 작업 하나가 칸 하나. 끝난 만큼 채운다 */
function CheckCells({ c }: { c: NonNullable<Meeting["systemCheck"]> }) {
  return (
    <>
      <div className={styles.cells} style={{ "--n": Math.min(60, c.jobCnt) } as CSSProperties} data-many={c.jobCnt > 14 || undefined} role="img" aria-label={`검사 작업 ${c.jobCnt}개 가운데 ${c.doneCnt}개 끝남`}>{Array.from({ length: Math.min(60, c.jobCnt) }, (_, i) => <i key={i} data-on={i < c.doneCnt || undefined} />)}</div>
      <p className={styles.line}>검사 작업 {c.jobCnt}개 가운데 <b>{c.doneCnt}개 끝남</b>{c.unverifiedCnt > 0 && <> · <b className={styles.badText}>확인하지 못한 검사 {c.unverifiedCnt}개</b></>}</p>
    </>
  );
}

/** 판매한 수와 남은 수. 둘 다 개수라 같은 자로 잰다 */
function Pace({ sold, period, left, at, option, unit }: { /** 남은 수를 조회한 때 */ at: string; sold: number; period: string; left: number; option: { name: string; qty: number }; unit: string }) {
  const max = Math.max(sold, left, 1), bar = (n: number, cls: string) => <i className={cls} style={{ "--w": `${(n / max) * 100}%` } as CSSProperties} />;
  return (
    <li className={`${styles.card} ${styles.wide}`} style={{ order: 1 }}>
      <h3>판매와 재고</h3>
      <dl className={styles.pace} data-late>
        <dt>{period} 판매</dt><dd>{bar(sold, styles.sold)}<b>{num(sold)}{unit}</b></dd>
        <dt>주문 가능 (모든 옵션{at})</dt><dd>{bar(left, styles.left)}<b>{num(left)}{unit}</b></dd>
        <dt>그중 {option.name}</dt><dd>{bar(option.qty, styles.left)}<b>{num(option.qty)}{unit}</b></dd>
      </dl>
    </li>
  );
}

/** 맡긴 부분의 자리. 값이 도착하면 이 자리에 카드가 들어선다 */
const Slot = ({ agentCd, ended }: { agentCd: string; ended: boolean }) => {
  const f = faceOf(agentCd, "");
  return <li className={styles.slot} style={{ "--ink": f.ink, "--c": f.color, order: 1 } as CSSProperties}><Icon name={f.icon} /><p>{f.target}<small>{ended ? TEXT.slotEnded : TEXT.slot}</small></p></li>;
};

const when = (at: string | null | undefined) => (at ? ` · ${shortDateTime(at)} 조회` : "");

export function Kpis({ m, at, facts, check, waiting, rankings, unit, before, spots, move, children }: { m?: Metrics; /** 끝난 회의의 값을 조회한 때. 회의를 열어 두거나 다시 열어도 그때의 값이라, "지금"이라고 하지 않는다 */ at?: string | null; facts: StyleFacts; rankings: Ranking[]; check: Meeting["systemCheck"]; /** 도는 동안 맡긴 에이전트. 끝나면 빈 목록 */ waiting: { cd: string; ended: boolean }[]; unit: string; before?: Before; spots: RefObject<Map<string, DOMRect>>; move: boolean; children?: ReactNode }) {
  const box = useRef<HTMLElement>(null), seen = useRef(new Set<string>());
  useLayoutEffect(() => {   // 줄에 도착한 수가 카드로 날아온다. 도는 것을 이 화면이 보았을 때, 카드마다 한 번만
    const fresh = [...(box.current?.querySelectorAll<HTMLElement>("[data-fly]") ?? [])].filter((n) => !seen.current.has(n.dataset.fly!));
    fresh.forEach((n) => seen.current.add(n.dataset.fly!));
    if (!move || calm()) return;
    fresh.forEach((n, i) => {
      const to = n.getBoundingClientRect(), from = spots.current.get(n.dataset.fly!), card = n.closest("li")!;
      card.animate([{ opacity: 0, transform: "translateY(24px) scale(.97)" }, { opacity: 1, transform: "none" }], { duration: 420, delay: i * 90, easing: "cubic-bezier(.2,.8,.2,1)", fill: "backwards" });
      card.querySelectorAll<HTMLElement>("[data-late]").forEach((x) => x.animate([{ opacity: 0 }, { opacity: 0, offset: 0.4 }, { opacity: 1 }], { duration: 900, delay: i * 90 }));
      if (!from || !to.height) return;
      n.style.transformOrigin = "0 0";
      n.animate([{ transform: `translate(${from.left - to.left}px, ${from.top - to.top}px) scale(.6)`, opacity: 0.3 }, { transform: "none", opacity: 1 }], { duration: 650, delay: i * 90, easing: "cubic-bezier(.2,.8,.2,1)", fill: "backwards" });
    });
  });
  const was = (now: string | undefined, old: string | undefined, u: string) => (before && now !== undefined && old !== undefined ? (now !== old ? { text: `${before.round}차 ${old}${u} → ${before.round + 1}차 ${now}${u}`, changed: true } : { text: `${before.round}차와 같음`, changed: false }) : null);
  const hot = m?.stock ? optionOf(m.stock.what) : "", same = before?.m?.stock && optionOf(before.m.stock.what) === hot ? before.m.stock.qty : undefined;
  const list = m?.options?.whole ? m.options.options : facts.options, total = m?.options?.totalQty ?? facts.total, sold = m?.rank ? Number(m.rank.qty.replace(/,/g, "")) : NaN;
  const late = !!at && m?.options?.totalQty == null && facts.total !== null && shortDateTime(facts.readAt) !== shortDateTime(at);   // 모든 옵션의 수를 회의가 아니라 이 화면이 따로 읽었음
  const asked = m && rankings.find((x) => x.rows.some((r) => r.styleNo === m.styleNo));
  const pace = !waiting.length && !m?.discount && m?.stock && m.rank && total !== null && Number.isFinite(sold);
  const have: Record<string, unknown> = { PRICE_REVIEW: m?.discount, SALES_ANALYST: m?.rank, OPERATIONS_ASSISTANT: m?.stock, DAILY_CHECK_EXPLAINER: check }, slot = (cd: string) => { const w = waiting.find((x) => x.cd === cd); return w && !have[cd] && <Slot agentCd={cd} ended={w.ended} />; };
  const cols = [m?.discount, m?.rank, m?.stock, check].filter(Boolean).length + waiting.filter((x) => !have[x.cd]).length + (pace ? 2 : 0);
  if (!m && !check && !waiting.length) return <>{children}</>;
  return (
    <section ref={box} className={styles.kpis} aria-label="핵심 지표">
      <ul style={{ "--cols": Math.min(4, Math.max(2, cols)) } as CSSProperties}>
        {slot("PRICE_REVIEW")}
        {m?.discount && <Card agentCd="PRICE_REVIEW" name={TEXT.discount} value={m.discount} unit="%" sub={TEXT.discountSub + when(at)} before={was(m.discount, before?.m?.discount, "%")}><Gauge rate={Number(m.discount)} limit={m.limit ?? facts.limit} /></Card>}
        {slot("SALES_ANALYST")}
        {m?.rank && <Card agentCd="SALES_ANALYST" name={TEXT.rank(m.rank.period)} value={m.rank.rank} unit="위" sub={TEXT.rankSub(m.rank.qty, unit, m.rank.dates)} before={was(m.rank.rank, before?.m?.rank?.rank, "위")}>{facts.daily && <Trend daily={facts.daily} dates={asked} readAt={facts.readAt} />}<RankBars styleNo={m.styleNo} from={rankings} /></Card>}
        {slot("OPERATIONS_ASSISTANT")}
        {m?.stock && <Card agentCd="OPERATIONS_ASSISTANT" name={TEXT.stockOf(hot)} value={m.stock.qty} unit={unit} sub={TEXT.stockSub(total === null ? null : `${num(total)}${unit}${late ? ` (${shortDateTime(facts.readAt)} 조회)` : ""}`, / 외 \d+개$/.test(m.stock.what)) + when(at)} before={was(m.stock.qty, same, unit)}>{list && list.some((x) => x.name === hot) && <StockRing options={list} hot={hot} unit={unit} />}</Card>}
        {slot("DAILY_CHECK_EXPLAINER")}
        {check && <Card agentCd="DAILY_CHECK_EXPLAINER" name={TEXT.checkName} value={String(check.violatedCnt)} unit="개" sub={(check.finished ? "매일 검증" : check.doneCnt < check.jobCnt ? "아직 끝나지 않은 검증이 있음" : "확인하지 못한 검사가 있음") + when(check.readAt ?? at)}><CheckCells c={check} /></Card>}
        {pace && m?.stock && m.rank && total !== null && <Pace sold={sold} period={m.rank.period.replace(/간$/, "")} left={total} at={when(late ? facts.readAt : at).replace(" · ", ", ")} option={{ name: hot, qty: Number(m.stock.qty) }} unit={unit} />}
        {children}
      </ul>
    </section>
  );
}
