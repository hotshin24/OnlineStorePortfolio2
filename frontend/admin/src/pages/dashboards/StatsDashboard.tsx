import { channelComparison } from "../../lib/statReadability";
import { useState, type ReactNode } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Link, useSearchParams } from "react-router";
import { n, rows, sec, type Dashboard, type Row } from "../../lib/dashboards";
import { num, shortWon, won } from "../../lib/format";
import { changeRt, dayNm, daysOf, fetchSeasons, largeNm, periodOf, salesSteps, total, WEEKS, type Day, type Period } from "../../lib/management";
import { can, useMe } from "../../lib/session";
import { fetchProducts, fetchSalesResult, n0, SALES_SUM_KEYS } from "../../lib/stats";
import { HalfGauge } from "../../components/ui/HalfGauge";
import { ChartTable } from "../../components/ui/ChartTable";
import { ColorKpi } from "../../components/ui/ColorKpi";
import { CompareChart } from "../../components/ui/CompareChart";
import { DonutChart } from "../../components/ui/DonutChart";
import { OpenTables } from "../../components/ui/openTables";
import { Panel, PanelEmpty, PanelNote } from "../../components/ui/Panel";
import { RankTable } from "../../components/ui/RankTable";
import { Treemap, type TreeItem } from "../../components/ui/Treemap";
import { WaterfallChart } from "../../components/ui/WaterfallChart";
import { label, PAYMENT_METHOD, SALES_CHANNEL } from "../../config/codes";
import button from "../../components/ui/Button.module.css";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
import { StatSourceNotice } from "../stats/StatCoverage";
import { DashboardFrame } from "./DashboardFrame";
import d from "./Dashboards.module.css";
import s from "./StatsDashboard.module.css";

// 경영 통계 (통계 대시보드 다시 짓기, docs/관리자대시보드_고도화_2026-12-25.md 9~12장). 기간은 어제까지 끝난 7·28·91일이고 앞 기간은 바로 앞의 같은 일수라 요일이 맞는다.
// 숫자는 모두 서버가 준 날짜별 값의 합이다. 집계가 없는 날은 0으로 그리지 않고, 앞 기간이 0원이거나 음수면 견주지 않는다. 오늘은 어느 기간에도 넣지 않는다
const q2 = (o: Record<string, string>) => new URLSearchParams(o);
const signed = (v: number, f: (n: number) => string) => `${v > 0 ? "+" : v < 0 ? "−" : ""}${f(Math.abs(v))}`;
const md = (ymd: string) => `${Number(ymd.slice(5, 7))}/${Number(ymd.slice(8, 10))}`;

export function StatsDashboard() {
  const [sp, setSp] = useSearchParams();
  const weeks = WEEKS.find((w) => String(w) === sp.get("weeks")) ?? 4;
  const [open, setOpen] = useState(false);
  return (
    <OpenTables value={open}>
      <DashboardFrame name="stats" title="통계 대시보드" tools={
        <>
          <div className={s.periods} role="group" aria-label="기간">
            {WEEKS.map((w) => <button key={w} type="button" aria-pressed={w === weeks} onClick={() => setSp({ weeks: String(w) }, { replace: true })}>{w}주</button>)}
          </div>
          <button type="button" className={`${button.btn} ${button.line} ${button.small}`} aria-pressed={open} onClick={() => setOpen(!open)}>{open ? "표 모두 접기" : "표 모두 펼치기"}</button>
        </>
      }>
        {(data) => <Body data={data} weeks={weeks} />}
      </DashboardFrame>
    </OpenTables>
  );
}

function Body({ data, weeks }: { data: Dashboard; weeks: number }) {
  const { data: me } = useMe(), product = can(me, "SYS_STAT_PRODUCT");
  const today = data.baseAt.slice(0, 10), clock = data.baseAt.slice(11, 16), p = periodOf(today, weeks);
  // 새로 고침은 기준 시각이 바뀌며 함께 다시 읽는다. 같은 기간이면 앞 값을 두고, 다른 기간의 값은 보이지 않는다
  const sales = useQuery({ queryKey: ["mgmtSalesReport", p.prevFrom, p.to, data.baseAt], queryFn: () => fetchSalesResult(q2({ from: p.prevFrom, to: p.to })), staleTime: 60_000, refetchOnWindowFocus: false, placeholderData: (v, q) => (q?.queryKey[1] === p.prevFrom ? v : undefined) });
  const cats = useQuery({
    queryKey: ["mgmtCats", p.prevFrom, p.to, data.baseAt], enabled: product, staleTime: 60_000, refetchOnWindowFocus: false, placeholderData: (v, q) => (q?.queryKey[1] === p.prevFrom ? v : undefined),
    queryFn: async () => {
      const [now, prev] = await Promise.all([[p.from, p.to], [p.prevFrom, p.prevTo]].map(([from, to]) => fetchProducts(q2({ from, to, groupBy: "CATEGORY", limit: "500" }))));
      return { now, prev };
    },
  });
  const seasons = useQuery({ queryKey: ["mgmtSeasons", data.baseAt], queryFn: fetchSeasons, enabled: product, staleTime: 60_000, refetchOnWindowFocus: false, placeholderData: keepPreviousData });

  // 보일 시즌이 없으면 큰 빈칸을 두지 않고 한 줄로 적는다. 읽다가 실패한 것은 카드 안의 "다시 시도"가 맡는다
  const noSeason = seasons.data === null ? "시즌 자료를 불러올 수 없습니다." : seasons.data?.seasons.length === 0 ? "등록된 시즌이 없습니다." : null;
  const all = sales.data?.rows, now = all && daysOf(all, p.from, p.days, SALES_SUM_KEYS), prev = all && daysOf(all, p.prevFrom, p.days, SALES_SUM_KEYS);
  const t = now && total(now, SALES_SUM_KEYS), b = prev && total(prev, SALES_SUM_KEYS);
  const gone = now?.filter((x) => !x.row).length ?? 0, prevGone = prev?.filter((x) => !x.row).length ?? 0;
  const before = `앞 ${weeks}주`, todayBox = sec<Row>(data, "today")!;
  const vs = (a: number, c: number, none: string, f: (v: number) => string): ReactNode => {
    if (c <= 0) return none;
    if (prevGone > 0) return `${before}의 집계가 ${prevGone}일 없어 견주지 않음`;
    const rt = changeRt(a, c)!, r = Math.abs(rt).toFixed(1);
    return <><span aria-hidden="true">{r === "0.0" ? "" : rt > 0 ? "▲ " : "▼ "}</span>{r === "0.0" ? "거의 같음" : `${r}% ${rt > 0 ? "늘어남" : "줄어듦"}`} ({before} {f(c)})</>;
  };
  const cnt = t && n0(t.paidOrderCnt), prevCnt = n0(b?.paidOrderCnt), short = (v: number) => `${shortWon(v)}원`;
  const per = t && cnt ? Math.round(n0(t.paidAmt) / cnt) : undefined;

  return (
    <>
      <StatSourceNotice coverage={sales.data?.coverage} />
      <p className={form.notice} role="note">과거 매출은 일별 집계 기준이며 결제·환불 원장과의 대조가 진행 중입니다. 차이가 해소되기 전에는 결산 확정값으로 사용하지 마세요.</p>
      <section className={s.top} aria-label={`${weeks}주 요약`}>
        <ColorKpi showTable={false} label={`${weeks}주 매출 요약`} items={[
          { key: "net", name: `${weeks}주 순매출`, color: "purple", value: t && n0(t.netSalesAmt), format: shortWon, unit: "원", sub: t && b && vs(n0(t.netSalesAmt), n0(b.netSalesAmt), "비교할 매출 없음", short) },
          { key: "cnt", name: "결제 완료 주문", color: "blue", value: cnt, unit: "건", to: `/orders?paidFrom=${p.from}&paidTo=${p.to}&excludeTest=true`, sub: b && vs(cnt!, prevCnt, "비교할 주문 없음", (v) => `${num(v)}건`) },
          { key: "per", name: "주문당 결제 금액", color: "green", value: per, unit: "원", sub: t && (per === undefined ? "결제한 주문 없음" : vs(per, prevCnt > 0 ? Math.round(n0(b!.paidAmt) / prevCnt) : 0, "비교할 주문 없음", won)) },
          { key: "refund", name: "취소·환불", color: "orange", value: t && n0(t.refundTotalAmt), format: shortWon, unit: "원", sub: t && b && vs(n0(t.refundTotalAmt), n0(b.refundTotalAmt), `${before}에는 환불 없음`, short) },
        ]} />
        <p className={s.basis}>
          <span><b>{dayNm(p.from)} ~ {dayNm(p.to)}</b> (어제까지 끝난 {p.days}일)</span><span>{before} {dayNm(p.prevFrom)} ~ {dayNm(p.prevTo)}</span>
          <span>집계 기준 시각 {data.baseAt.slice(0, 10)} {clock}의 값. 이후 취소·반품에 따라 바뀔 수 있음</span><span>테스트 계정 제외</span>
        </p>
        {gone > 0 && <p className={form.notice} role="note">이 기간에 집계가 없는 날이 {gone}일 있습니다. 그 날은 합계에 들지 않았고 매출이 0원이라는 뜻이 아닙니다.</p>}
      </section>

      <div className={s.wide}>
        <Panel title="순매출 추이" sub={`${before}의 같은 요일과 견줌`} to={`/stats/sales?from=${p.from}&to=${p.to}`} link="매출 통계" q={sales}>
          {now && prev && ([...now, ...prev].every((x) => !x.row) ? <PanelEmpty>두 기간 모두 집계된 매출이 없습니다.</PanelEmpty> : (
            <Trend p={p} now={now} prev={prev} before={before} />
          ))}
        </Panel>
        <Panel title="판매 채널 구성" sub="같은 기간 순매출 · 비율" q={sales}>{all && <Channels all={all} p={p} before={before} prevGone={prevGone} />}</Panel>
      </div>

      <div className={s.wide}>
        <Panel title="순매출이 되기까지" sub={`${dayNm(p.from)} ~ ${dayNm(p.to)}`} q={sales}>{t && <Steps t={t} />}</Panel>
        <Today t={todayBox} today={today} clock={clock} />
      </div>

      {product && <div className={s.support}>
        <Panel title="관리 분류별 판매" sub="할인 전 금액 − 취소·반품. 위의 순매출과 다른 값" to={`/stats/products?groupBy=CATEGORY&from=${p.from}&to=${p.to}`} link="상품 판매 통계" q={cats}>
          {cats.data && <Categories p={p} now={cats.data.now} prev={cats.data.prev} before={before} productAmt={t && gone === 0 ? n0(t.productSalesAmt) : undefined} />}
        </Panel>
        {!noSeason && <Panel title="시즌별 판매" sub="전체 시즌 원자료 · 목표 달성률은 계산하지 않음" q={seasons}>{seasons.data && <details><summary>시즌 {seasons.data.seasons.length}개 펼치기</summary><SeasonList x={seasons.data} link={can(me, "PRD_MASTER")} /></details>}</Panel>}
      </div>}
      {product && noSeason && <Panel title="시즌 목표와 판매" sub={noSeason} className={s.line}>{null}</Panel>}

      {(rows(data.sections.cumulative).length > 0 || sec<Row>(data, "annual")) && <div className={s.wide}>
        {rows(data.sections.cumulative).length > 0 && <Panel title="이번 달 누적 순매출" sub="앞 달 같은 일자 누적과 비교 · 누락 이후는 미집계">
          <CompareChart title="월 누적 순매출" height={300} name="이번 달 누적" prevName="앞 달 같은 일자" format={won} tick={shortWon} points={rows(data.sections.cumulative).map((r) => ({ label: String(r.dt).slice(5), name: String(r.dt), value: typeof r.netSalesAmt === "number" ? r.netSalesAmt : null, prev: typeof r.prevNetSalesAmt === "number" ? r.prevNetSalesAmt : null }))} />
          <ChartTable label="월 누적 순매출 원자료"><thead><tr><th>날짜</th><th>이번 달 누적</th><th>앞 달 같은 일자 누적</th></tr></thead><tbody>{rows(data.sections.cumulative).map((r) => <tr key={String(r.dt)}><td>{String(r.dt)}</td><td>{typeof r.netSalesAmt === "number" ? won(r.netSalesAmt) : "미집계"}</td><td>{typeof r.prevNetSalesAmt === "number" ? won(r.prevNetSalesAmt) : "미집계"}</td></tr>)}</tbody></ChartTable>
        </Panel>}
        {sec<Row>(data, "annual") && <Annual annual={sec<Row>(data, "annual")!} />}
      </div>}
      <Ranks ranks={sec<Row>(data, "ranks")} today={today} />
      <More data={data} />
    </>
  );
}

function Annual({ annual }: { annual: Row }) {
  const value = typeof annual.netSalesAmt === "number" ? annual.netSalesAmt : null;
  const target = typeof annual.targetAmt === "number" && annual.targetAmt > 0 ? annual.targetAmt : undefined;
  return <Panel title={`${annual.year}년 누적 순매출`} sub="1월 1일~오늘 · 서버 일 집계">
    {value === null ? <PanelNote>연간 집계가 누락되어 누적 실적과 달성률을 표시하지 않습니다.</PanelNote> : target === undefined ? <p>{won(value)} · 연간 목표 미설정</p> : <HalfGauge label="연간 목표와 누적 실적" value={value} target={target} max={Math.max(target, value)} format={won} />}
    {target !== undefined && <PanelNote>{target === 470000000000 ? "연간 목표 4,700억 원 (발표용 기준)" : `서버 설정 연간 목표 ${won(target)}`}</PanelNote>}
  </Panel>;
}

function Trend({ p, now, prev, before }: { p: Period; now: Day[]; prev: Day[]; before: string }) {
  const amt = (x: Day) => (x.row ? n0(x.row.netSalesAmt) : null);
  return (
    <>
      <CompareChart title={`날짜별 순매출, ${dayNm(p.from)}부터 ${dayNm(p.to)}까지`} name="이 기간" prevName={before} format={won} tick={shortWon} height={300}
        points={now.map((x, i) => ({ label: md(x.date), name: dayNm(x.date), value: amt(x), prevName: dayNm(prev[i].date), prev: amt(prev[i]) }))} />
      <ChartTable label="날짜별 순매출">
        <thead><tr><th scope="col">날짜</th><th scope="col" className={table.num}>순매출</th><th scope="col">{before}</th><th scope="col" className={table.num}>{before} 순매출</th><th scope="col" className={table.num}>차이</th></tr></thead>
        <tbody>{now.map((x, i) => {
          const a = amt(x), c = amt(prev[i]);
          return <tr key={x.date}><td className={table.nowrap}><Link to={`/stats/sales?from=${x.date}&to=${x.date}`}>{x.date}</Link></td><td className={table.num}>{a === null ? "집계 없음" : won(a)}</td><td className={table.nowrap}>{prev[i].date}</td><td className={table.num}>{c === null ? "집계 없음" : won(c)}</td><td className={table.num}>{a === null || c === null ? "-" : signed(a - c, won)}</td></tr>;
        }).reverse()}</tbody>
      </ChartTable>
    </>
  );
}

/** 끝나지 않은 하루. 어제 하루가 아니라 어제의 같은 시각까지와 견준다 */
function Today({ t, today, clock }: { t: Row; today: string; clock: string }) {
  const y = n(t.yesterdaySameTimeAmt), v = n(t.netSalesAmt), rt = changeRt(v, y), diff = v - y, orders = `/orders?paidFrom=${today}&paidTo=${today}&excludeTest=true`;
  return (
    <Panel title="오늘의 순매출 현황" sub={<span className={s.running}>진행 중 · {clock}까지</span>} className={s.today}>
      <p className={s.big}><b>{won(v)}</b><small>{rt === null ? "비교할 매출 없음" : <><span aria-hidden="true">{diff > 0 ? "▲ " : diff < 0 ? "▼ " : ""}</span>{diff === 0 ? "같음" : `${won(Math.abs(diff))} ${diff > 0 ? "많음" : "적음"} (${Math.abs(rt).toFixed(1)}%)`}</>}</small><small>어제 {clock}까지 {won(y)}</small></p>
      <dl className={s.kv}>
        <div><dt>결제 금액</dt><dd>{won(n(t.paidAmt))}</dd></div><div><dt>환불 금액</dt><dd>{won(n(t.refundAmt))}</dd></div>
        <div><dt>결제 완료 주문</dt><dd><Link to={orders}>{num(n(t.paidCnt))}건</Link></dd></div><div><dt>취소·반품</dt><dd>{num(n(t.cancelReturnQty))}개</dd></div>
        <div><dt>출고 (창고 출발)</dt><dd>{num(n(t.shippedCnt))}건</dd></div><div><dt>배송 완료 (주문 상품)</dt><dd>{num(n(t.deliveredCnt))}건</dd></div>
      </dl>
    </Panel>
  );
}

function Steps({ t }: { t: Row }) {
  const { ok, steps } = salesSteps(t), zero = steps.filter((x) => x.value === 0 && !x.total).map((x) => x.name);
  if (steps.every((x) => x.value === 0)) return <PanelEmpty>조회된 집계에 결제와 환불이 없습니다. 집계가 빠진 날의 실적은 확인할 수 없습니다.</PanelEmpty>;
  return (
    <>
      {ok ? <WaterfallChart showTable={false} label="상품 판매가에서 순매출까지" format={won} steps={steps.filter((x) => x.value !== 0 || x.total)} />
        : <p className={form.notice} role="note">단계의 금액을 더한 값이 결제 금액이나 순매출과 맞지 않아 그림을 그리지 않았습니다. 아래 표는 서버의 값 그대로입니다.</p>}
      <PanelNote>{ok && zero.length > 0 && `${zero.join(", ")}: 이 기간 0원. `}취소·환불은 환불이 끝난 날로 셉니다. 이 기간의 주문이 아닌 환불도 들어 있습니다.</PanelNote>
      <ChartTable label="순매출이 되기까지"><thead><tr><th scope="col">단계</th><th scope="col" className={table.num}>금액</th></tr></thead><tbody>{steps.map((x) => <tr key={x.key}><td>{x.name}</td><td className={table.num}>{x.total ? won(x.value) : signed(x.value, won)}</td></tr>)}</tbody></ChartTable>
    </>
  );
}

/** 목표와 판매는 금액만. 기준이 같은지 확인되지 않아 나누거나 빼지 않는다 */
function SeasonList({ x, link }: { x: NonNullable<Awaited<ReturnType<typeof fetchSeasons>>>; link: boolean }) {
  const missing = [...new Set(x.seasons.map((v) => v.returnsMissingToDt).filter((v) => v !== null))].sort().at(-1);
  return (
    <>
      <ul className={s.seasons}>
        {x.seasons.map((v) => (
          <li key={v.seasonId}>
            {link ? <Link to={`/products/masters/seasons?id=${v.seasonId}`}>{v.seasonNm}</Link> : <b>{v.seasonNm}</b>}
            <dl><div><dt>목표 금액</dt><dd>{v.targetAmt !== null ? won(v.targetAmt) : x.targetVisible ? "목표 없음" : "볼 권한 없음"}</dd></div><div><dt>판매 금액</dt><dd>{v.actualAmt === null ? "판매 자료 없음" : won(v.actualAmt)}</dd></div></dl>
          </li>
        ))}
      </ul>
      <dl className={s.bases}><div><dt>목표</dt><dd>기준 미확정</dd></div><div><dt>판매</dt><dd>할인 전 금액 − 취소·반품{x.recordedFromDt && `, ${x.recordedFromDt}부터의 집계`}</dd></div></dl>
      {missing && <p className={form.notice} role="note">{dayNm(missing)}까지 반품 미반영. 판매 금액이 실제보다 클 수 있습니다.</p>}
      <PanelNote>두 금액의 기준이 같은지 정해지지 않아 견주지 않습니다.</PanelNote>
    </>
  );
}

function Categories({ p, now, prev, before, productAmt }: { p: Period; now: Row[]; prev: Row[]; before: string; productAmt?: number }) {
  const old = new Map(prev.map((r) => [String(r.keyId), n0(r.netAmt)])), to = `/stats/products?groupBy=CATEGORY&from=${p.from}&to=${p.to}`;
  if (now.length === 0) return <PanelEmpty>조회된 집계에 판매가 없습니다. 집계가 빠진 날의 실적은 확인할 수 없습니다.</PanelEmpty>;
  const change = (r: Row) => changeRt(n0(r.netAmt), old.get(String(r.keyId)) ?? 0);
  const text = (rt: number | null) => (rt === null ? "비교 없음" : `${rt >= 0 ? "▲" : "▼"} ${Math.abs(rt).toFixed(1)}%`);
  const list = now.filter((r) => n0(r.netAmt) > 0);
  const items: TreeItem[] = list.map((r) => { const rt = change(r); return { key: String(r.keyId), label: String(r.keyNm), group: largeNm(r.keyCd), value: n0(r.netAmt), note: text(rt), soft: rt !== null && rt < 0, to }; });
  // 같은 할인 전 금액의 집계 차이와 방향만 표시한다. 원인은 원장 대조로 확인한다.
  const sum = now.reduce((a, r) => a + n0(r.orderAmt), 0), off = productAmt === undefined || now.length >= 500 ? 0 : sum - productAmt, hidden = now.length - list.length;
  return (
    <>
      {off !== 0 && <p className={form.notice} role="note">상품 집계가 매출 집계의 상품 판매가보다 {won(Math.abs(off))} {off > 0 ? "큽니다" : "작습니다"}. 저장 집계와 주문 원장의 대조·재집계 확인이 필요합니다.</p>}
      {items.length > 0 && <Treemap showTable={false} label="관리 분류별 판매, 칸을 누르면 같은 기간의 상품 판매 통계" items={items} format={(v) => `${shortWon(v)}원`} />}
      <PanelNote>칸의 크기는 금액, 옅은 칸은 {before}보다 줄어든 분류. 줄어든 분류는 기타에 묶인 것까지 {items.filter((i) => i.soft).length}개. 작은 분류는 "기타"로 묶었고 표에는 모두 있습니다.{hidden > 0 && ` 0원이거나 취소·반품이 더 많은 분류 ${hidden}개는 표에만 있습니다.`}</PanelNote>
      <ChartTable label="관리 분류별 판매">
        <thead><tr><th scope="col">대분류</th><th scope="col">분류</th><th scope="col" className={table.num}>판매 금액</th><th scope="col" className={table.num}>{before}</th><th scope="col" className={table.num}>달라진 정도</th></tr></thead>
        <tbody>{[...now].sort((a, c) => n0(c.netAmt) - n0(a.netAmt)).map((r) => <tr key={String(r.keyId)}><td>{largeNm(r.keyCd)}</td><td>{String(r.keyNm)}</td><td className={table.num}>{won(n0(r.netAmt))}</td><td className={table.num}>{won(old.get(String(r.keyId)) ?? 0)}</td><td className={`${table.num} ${table.nowrap}`}>{text(change(r))}</td></tr>)}</tbody>
      </ChartTable>
    </>
  );
}

function Channels({ all, p, before, prevGone }: { all: Row[]; p: Period; before: string; prevGone: number }) {
  const list = SALES_CHANNEL.map(([cd, name]) => {
    const mine = all.filter((r) => r.salesChannelCd === cd), of = (from: string) => n0(total(daysOf(mine, from, p.days, ["netSalesAmt"]), ["netSalesAmt"]).netSalesAmt);
    return { cd, name, now: of(p.from), prev: of(p.prevFrom) };
  });
  const sum = list.reduce((a, r) => a + r.now, 0), share = sum > 0 && list.every((r) => r.now >= 0);
  if (list.every((r) => r.now === 0)) return <PanelEmpty>이 기간의 순매출이 없습니다.</PanelEmpty>;
  return (
    <ul className={s.channels}>
      {list.map((r) => {
        const comparison = channelComparison(r.now, r.prev);
        return (
          <li key={r.cd}>
            <Link to={`/stats/sales?channel=${r.cd}&from=${p.from}&to=${p.to}`}>{r.name}</Link><b>{won(r.now)}</b>
            {share && <span className={s.bar} aria-hidden="true"><i style={{ width: `${(r.now / sum) * 100}%` }} /></span>}
            <small>{before} 금액 {won(r.prev)} · {share && `${((r.now / sum) * 100).toFixed(1)}% · `}{prevGone > 0 ? `${before}의 집계가 ${prevGone}일 없어 견주지 않음` : comparison.kind === "none" ? "비교할 매출 없음" : comparison.kind === "small" ? "비교 기간 값이 작아 비율을 표시하지 않음" : `${before}보다 ${comparison.rate >= 0 ? "▲" : "▼"} ${Math.abs(comparison.rate).toFixed(1)}%`}</small>
          </li>
        );
      })}
    </ul>
  );
}

const style = (r: Row) => `/products/styles/${r.styleId}`, sku = (r: Row) => `${r.colorNm} / ${r.sizeNm}`;

function Ranks({ ranks, today }: { ranks?: Row; today: string }) {
  if (!ranks) return null;
  return (
    <div className={d.two}>
      <Panel title="오늘 많이 팔린 상품" sub="결제 완료 주문 상품 수량, 위 5개" to={`/stats/products?from=${today}&to=${today}&groupBy=SKU`} link="더 보기">
        <RankTable label="오늘 많이 팔린 상품" valueLabel="수량" format={(v) => `${num(v)}개`} empty="오늘 판매가 없습니다." extraLabel="금액 (할인 전)"
          rows={rows(ranks.todayTop).slice(0, 5).map((r, i) => ({ key: `t${i}`, name: String(r.styleNm), sub: sku(r), to: style(r), value: n(r.qty), extra: won(n(r.amt)) }))} />
      </Panel>
      <Panel title="취소·반품 비율이 높은 상품" sub={`${String(ranks.weekFrom)} ~ ${String(ranks.weekTo)} · 주문 수량 5개 이상`}>
        <RankTable label="취소·반품 비율이 높은 상품" valueLabel="비율" format={(v) => `${v.toFixed(1)}%`} empty="해당 상품이 없습니다." extraLabel="취소·반품 / 주문"
          rows={rows(ranks.weekCancelRate).map((r, i) => ({ key: `r${i}`, name: String(r.styleNm), sub: sku(r), to: style(r), value: n(r.cancelReturnRt), extra: `${num(n(r.cancelReturnQty))} / ${num(n(r.orderQty))}` }))} />
      </Panel>
    </div>
  );
}

/** 끝나지 않은 이번 주와 이번 달은 끝난 것과 선으로 잇지 않는다 */
function Long({ title, head, open, list, name }: { title: string; head: string; open: string; list: Row[]; name: (label: string) => string }) {
  const last = list.at(-1);
  if (!last) return null;
  return (
    <Panel title={title} sub="순매출">
      <CompareChart title={title} name="순매출" format={won} tick={shortWon} points={list.slice(0, -1).map((r) => ({ label: name(String(r.label)), name: String(r.label), value: n(r.netSalesAmt) }))} open={{ label: open, value: n(last.netSalesAmt), note: "진행 중" }} />
      <ChartTable label={title}><thead><tr><th scope="col">{head}</th><th scope="col" className={table.num}>순매출</th></tr></thead><tbody>{[...list].reverse().map((r) => <tr key={String(r.label)}><td className={table.nowrap}>{String(r.label)}{r === last && <span className={table.badge}>진행 중</span>}</td><td className={table.num}>{won(n(r.netSalesAmt))}</td></tr>)}</tbody></ChartTable>
    </Panel>
  );
}

/** 접어 둔 나머지. 고른 기간을 따르지 않는 값이라 따로 둔다 */
function More({ data }: { data: Dashboard }) {
  const [open, setOpen] = useState(false);
  const trend = sec<Row>(data, "trend")!, ranks = sec<Row>(data, "ranks"), methods = rows(trend.byMethod), week = rows(trend.weekly);
  return (
    <details className={s.more} onToggle={(e) => { if (e.target === e.currentTarget) setOpen(e.currentTarget.open); }}>
      <summary>더 보기: 최근 12주와 12개월, 결제 수단, 취소·반품 수량</summary>
      {open && (
        <div className={s.moreBody}>
          <div className={d.two}>
            <Long title="최근 12주" head="주 (월요일 ~ 일요일)" open="이번 주" list={week} name={(v) => md(v)} />
            <Long title="최근 12개월" head="월" open="이번 달" list={rows(trend.monthly)} name={(v) => v.slice(2)} />
          </div>
          <div className={d.two}>
            <Panel title="이번 달 결제 수단" sub="결제 금액, 오늘 포함">
              {methods.length === 0 ? <PanelEmpty>이번 달 결제가 없습니다.</PanelEmpty> : methods.length === 1 ? <p className={s.big}><b>{won(n(methods[0].amt))}</b><small>{label(PAYMENT_METHOD, methods[0].methodCd)} {num(n(methods[0].cnt))}건. 이번 달 결제는 모두 이 수단입니다.</small></p> : <DonutChart title="이번 달 결제 수단별 결제 금액" format={won} centerFormat={shortWon} parts={methods.map((r) => ({ label: label(PAYMENT_METHOD, r.methodCd), value: n(r.amt) }))} />}
            </Panel>
            {ranks && (
              <Panel title="취소·반품 수량이 많은 상품" sub={`${String(ranks.weekFrom)} ~ ${String(ranks.weekTo)}`}>
                <RankTable label="취소·반품 수량이 많은 상품" valueLabel="취소·반품" format={(v) => `${num(v)}개`} empty="취소·반품이 없습니다." extraLabel="주문 수량"
                  rows={rows(ranks.weekCancelQty).map((r, i) => ({ key: `q${i}`, name: String(r.styleNm), sub: sku(r), to: style(r), value: n(r.cancelReturnQty), extra: `${num(n(r.orderQty))}개` }))} />
              </Panel>
            )}
          </div>
        </div>
      )}
    </details>
  );
}
