import { useState } from "react";
import { Link } from "react-router";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num, shortWon, won } from "../../lib/format";
import { BarChart } from "../../components/ui/BarChart";
import { DonutChart } from "../../components/ui/DonutChart";
import { LineChart } from "../../components/ui/LineChart";
import { RankTable } from "../../components/ui/RankTable";
import { label, PAYMENT_METHOD } from "../../config/codes";
import tabs from "../../components/ui/LinkTabs.module.css";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

type Tab = "daily" | "weekly" | "monthly" | "method";
const TABS: [Tab, string][] = [["daily", "일별"], ["weekly", "주별"], ["monthly", "월별"], ["method", "결제 수단별"]];
const WEEKDAY = ["일", "월", "화", "수", "목", "금", "토"];

// 5. 통계 대시보드 = Today 리포트 (관리자 33 IM-953 B, 참고 이미지 "통계 대시보드")
export function StatsDashboard() {
  const [tab, setTab] = useState<Tab>("daily");
  return (
    <DashboardFrame name="stats" title="통계 대시보드 (Today 리포트)">
      {(data) => {
        const today = data.baseAt.slice(0, 10);
        const at = data.baseAt.slice(11, 16);
        const t = sec<Row>(data, "today")!;
        const trend = sec<Row>(data, "trend")!;
        const ranks = sec<Row>(data, "ranks");
        const style = (r: Row) => `/products/styles/${r.styleId}`;
        const daily = rows(trend.daily), weekly = rows(trend.weekly), monthly = rows(trend.monthly), methods = rows(trend.byMethod);
        const amtTable = (list: Row[], head: string, fmt: (r: Row) => string) => (
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th>{head}</th><th className={table.num}>순매출</th></tr></thead>
              <tbody>{[...list].reverse().map((r) => <tr key={String(r.label)}><td className={table.nowrap}>{fmt(r)}</td><td className={table.num}>{won(n(r.netSalesAmt))}</td></tr>)}</tbody>
            </table>
          </div>
        );
        const delta = n(t.deltaAmt);
        return (
          <>
            <div className={d.two}>
              <Section id="st-today" title="오늘의 순매출 현황" note={`${today} (${WEEKDAY[new Date(`${today}T00:00:00`).getDay()]}) · 기준 ${at} · 테스트 계정 제외`}>
                <div className={d.hero}>
                  <b>{won(n(t.netSalesAmt))}</b>
                  <small>
                    <span className={delta >= 0 ? d.markUp : d.markDown} aria-hidden="true">{delta >= 0 ? "▲" : "▼"}</span> {won(Math.abs(delta))} 어제 같은 시각({won(n(t.yesterdaySameTimeAmt))}) 대비
                  </small>
                </div>
                <dl className={d.kv}>
                  <div><dt>결제 금액</dt><dd><Link to="/stats/sales" className={d.numLink}>{won(n(t.paidAmt))}</Link></dd></div>
                  <div><dt>환불 금액</dt><dd>{won(n(t.refundAmt))}</dd></div>
                  <div><dt>결제 건수</dt><dd><Link to={`/orders?paidFrom=${today}&paidTo=${today}&excludeTest=true`} className={d.numLink}>{num(n(t.paidCnt))}건</Link></dd></div>
                  <div><dt>취소·반품 수</dt><dd>{num(n(t.cancelReturnQty))}개</dd></div>
                  <div><dt>출고 (창고 출발)</dt><dd>{num(n(t.shippedCnt))}건</dd></div>
                  <div><dt>배송 완료 (주문 상품)</dt><dd>{num(n(t.deliveredCnt))}건</dd></div>
                </dl>
              </Section>
              <Section id="st-trend" title="순매출 추이" link={<Link to="/stats/sales">매출 통계 ›</Link>}>
                <div className={tabs.tabs} role="tablist" aria-label="순매출 추이 단위">
                  {TABS.map(([k, lb]) => (
                    <button key={k} id={`st-tab-${k}`} type="button" role="tab" aria-selected={tab === k} aria-controls="st-panel"
                      className={`${tabs.tabButton} ${tab === k ? tabs.active : ""}`} onClick={() => setTab(k)}>{lb}</button>
                  ))}
                </div>
                <div id="st-panel" role="tabpanel" aria-labelledby={`st-tab-${tab}`} className={d.stack}>
                  {tab === "daily" && <>
                    <BarChart title="최근 7일 평균 · 어제 · 오늘 순매출" format={won} bars={daily.map((r) => ({ label: String(r.label), value: n(r.netSalesAmt) }))} />
                    {amtTable(daily, "구분", (r) => String(r.label))}
                  </>}
                  {tab === "weekly" && <>
                    <LineChart title="최근 12주 순매출 (월요일 시작)" labels={weekly.map((r) => String(r.label).slice(5))} format={won} tick={shortWon}
                      series={[{ name: "순매출", values: weekly.map((r) => n(r.netSalesAmt)) }]} />
                    {amtTable(weekly, "주 (월요일)", (r) => String(r.label))}
                  </>}
                  {tab === "monthly" && <>
                    <LineChart title="최근 12개월 순매출" labels={monthly.map((r) => String(r.label).slice(2))} format={won} tick={shortWon}
                      series={[{ name: "순매출", values: monthly.map((r) => n(r.netSalesAmt)) }]} />
                    {amtTable(monthly, "월", (r) => String(r.label))}
                  </>}
                  {tab === "method" && (methods.length === 0 ? <p className={d.cellSub}>이번 달 결제가 없습니다.</p> : <>
                    <DonutChart title="이번 달 결제 수단별 결제 금액" format={won} centerFormat={shortWon}
                      parts={methods.map((r) => ({ label: label(PAYMENT_METHOD, r.methodCd), value: n(r.amt) }))} />
                    <div className={table.wrap}>
                      <table className={table.table}>
                        <thead><tr><th>결제 수단</th><th className={table.num}>결제 금액</th><th className={table.num}>건수</th></tr></thead>
                        <tbody>{methods.map((r) => <tr key={String(r.methodCd)}><td>{label(PAYMENT_METHOD, r.methodCd)}</td><td className={table.num}>{won(n(r.amt))}</td><td className={table.num}>{num(n(r.cnt))}</td></tr>)}</tbody>
                      </table>
                    </div>
                  </>)}
                </div>
              </Section>
            </div>
            {ranks && (
              <>
                <div className={d.two}>
                  <Section id="st-top" title="오늘 상품 판매량 TOP 10" note="결제 완료 주문 상품 수량"
                    link={<Link to={`/stats/products?from=${today}&to=${today}&groupBy=SKU`}>더보기 ›</Link>}>
                    <RankTable label="오늘 상품 판매량 TOP 10" valueLabel="수량" format={(v) => `${num(v)}개`} empty="오늘 판매가 없습니다."
                      extraLabel="금액" rows={rows(ranks.todayTop).map((r, i) => ({ key: `t${i}`, name: String(r.styleNm), sub: `${r.colorNm} / ${r.sizeNm}`, to: style(r), value: n(r.qty), extra: won(n(r.amt)) }))} />
                  </Section>
                  <Section id="st-cq" title="주간 취소·반품 TOP 5 (수량)" note={`${String(ranks.weekFrom).slice(5)}~${String(ranks.weekTo).slice(5)}`}>
                    <RankTable label="주간 취소·반품 TOP 5 수량" valueLabel="취소·반품" format={(v) => `${num(v)}개`} empty="취소·반품이 없습니다."
                      extraLabel="주문 수량" rows={rows(ranks.weekCancelQty).map((r, i) => ({ key: `q${i}`, name: String(r.styleNm), sub: `${r.colorNm} / ${r.sizeNm}`, to: style(r), value: n(r.cancelReturnQty), extra: `${num(n(r.orderQty))}개` }))} />
                  </Section>
                </div>
                <div className={d.two}>
                  <Section id="st-cr" title="주간 취소·반품 TOP 5 (비율)" note="같은 7일 · 주문 수량 10개 이상">
                    <RankTable label="주간 취소·반품 TOP 5 비율" valueLabel="비율" format={(v) => `${v.toFixed(1)}%`} empty="해당 SKU가 없습니다."
                      extraLabel="취소·반품 / 주문" rows={rows(ranks.weekCancelRate).map((r, i) => ({ key: `r${i}`, name: String(r.styleNm), sub: `${r.colorNm} / ${r.sizeNm}`, to: style(r), value: n(r.cancelReturnRt), extra: `${num(n(r.cancelReturnQty))} / ${num(n(r.orderQty))}` }))} />
                  </Section>
                  <Section id="st-cat" title="관리 분류별 판매 TOP 5" note={`최근 7일 · 지난달(${String(ranks.lastMonth)})`}
                    link={<Link to="/stats/products?groupBy=CATEGORY">더보기 ›</Link>}>
                    <div className={d.stack}>
                      <RankTable label="주간 관리 분류별 판매 TOP 5" valueLabel="순매출 (최근 7일)" format={won} empty="최근 7일 판매가 없습니다."
                        rows={rows(ranks.weekCategory).map((r) => ({ key: `w${r.keyId}`, name: String(r.keyNm), value: n(r.netAmt) }))} />
                      <RankTable label="전월 관리 분류별 판매 TOP 5" valueLabel="순매출 (지난달)" format={won} empty="지난달 판매가 없습니다."
                        rows={rows(ranks.monthCategory).map((r) => ({ key: `m${r.keyId}`, name: String(r.keyNm), value: n(r.netAmt) }))} />
                    </div>
                  </Section>
                </div>
              </>
            )}
          </>
        );
      }}
    </DashboardFrame>
  );
}
