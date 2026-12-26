import { CompareChart } from "../../components/ui/CompareChart";
import { Link, useSearchParams } from "react-router";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num, shortWon, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { BarChart } from "../../components/ui/BarChart";
import { DonutChart } from "../../components/ui/DonutChart";
import { RatioGauge } from "../../components/ui/RatioGauge";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { RankTable } from "../../components/ui/RankTable";
import { Select } from "../../components/ui/Select";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

const DAYS = [["7", "최근 7일"], ["14", "최근 14일"], ["30", "최근 30일"]] as const;
const pct = (a: number, b: number) => (b === 0 ? null : Math.round(((a - b) * 1000) / b) / 10);

// 6. 애널리틱스 대시보드 (관리자 33 IM-953 B, 참고 이미지 "애널리틱스"): 기간 7·14·30일(주소 ?days=), 바로 앞 같은 길이와 비교.
// 방문·상세 조회·장바구니는 외부 분석 도구(선행결정 12)라 "외부 분석 도구" 칸으로 둔다.
export function AnalyticsDashboard() {
  const [sp, setSp] = useSearchParams();
  const days = DAYS.some(([v]) => v === sp.get("days")) ? Number(sp.get("days")) : 7;
  const { data: me } = useMe();
  const picker = (
    <span className={d.periodBar}>
      <Select ariaLabel="기간" size="small" value={String(days)} options={DAYS}
        onChange={(v) => setSp((p) => { const q = new URLSearchParams(p); q.set("days", v); return q; }, { replace: true })} />
      <small>비교 기간: 바로 앞 같은 길이</small>
    </span>
  );
  return (
    <DashboardFrame name="analytics" title="애널리틱스 대시보드" days={days} tools={picker}>
      {(data) => {
        const p = sec<Row>(data, "period")!;
        const s = sec<Row>(data, "sales")!;
        const trend = rows(s.trend);
        const utm = sec<Row>(data, "utm");
        const f = sec<Row>(data, "funnel")!;
        const cu = sec<Row>(data, "customer")!;
        const pr = sec<Row>(data, "products");
        const first = n(cu.first), repeat = n(cu.repeat), buyers = first + repeat;
        const pay = f.medianPaySeconds == null ? null : Math.round(n(f.medianPaySeconds) / 60);
        const src = (r: Row | null | undefined) => (r ? (r.sourceVal == null || r.sourceVal === "(direct)" ? "직접 유입 (direct)" : String(r.sourceVal)) : "-");
        const totalPct = pct(n(s.totalAmt), n(s.prevTotalAmt));
        const sources = utm ? rows(utm.sources) : [];

        return (
          <>
            <Section id="an-sales" title="매출 요약" note={`${String(p.from)}~${String(p.to)} · 앞 기간 ${String(p.prevFrom)}~${String(p.prevTo)} · 결제 완료일 기준 순매출`}
              link={can(me, "SYS_STAT_SALES") ? <Link to={`/stats/sales?from=${p.from}&to=${p.to}`}>매출 통계 ›</Link> : undefined}>
              <p className={d.cellSub}>과거 매출은 일별 집계 값입니다. 원장 대조가 끝나지 않아 결산 확정값으로 사용하지 마세요.</p>
              <div className={d.stack}>
                <KpiGrid colored label="매출 요약" items={[
                  { key: "amt", label: "총 매출 (순매출)", value: n(s.totalAmt), format: won, delta: n(s.totalAmt) - n(s.prevTotalAmt), deltaFormat: won,
                    deltaLabel: totalPct == null ? "앞 기간 대비" : `앞 기간 대비 ${totalPct}%` },
                  { key: "paid", label: "결제 완료 주문", value: n(s.paidOrderCnt), unit: "건" },
                  { key: "repeat", label: "재구매 고객", value: repeat, unit: "명", sub: "선택 기간 결제 회원" },
                  { key: "per", label: "구매당 매출", value: n(s.perOrderAmt), format: won, delta: n(s.perOrderAmt) - n(s.prevPerOrderAmt), deltaFormat: won,
                    deltaLabel: "앞 기간 대비", sub: `결제 완료 주문 ${num(n(s.paidOrderCnt))}건` },
                ]} />

                <div className={d.insights}>
                  <CompareChart height={300} title="일별 순매출" name="순매출" points={trend.map((r) => ({ label: String(r.dt).slice(5), value: typeof r.netSalesAmt === "number" ? r.netSalesAmt : null }))} format={won} tick={shortWon} />
                  <DonutChart title="첫 구매·재구매 고객 비율" totalLabel="구매자" format={(v) => `${num(v)}명`} parts={[{ label: "첫 구매", value: first }, { label: "재구매", value: repeat }]} />
                </div>
                <details><summary>표로 보기</summary><div className={table.wrap}>
                  <table className={table.table}>
                    <thead><tr><th>날짜</th><th className={table.num}>순매출</th><th className={table.num}>결제 완료 주문</th><th className={table.num}>구매당 매출</th></tr></thead>
                    <tbody>
                      {[...trend].reverse().map((r) => (
                        <tr key={String(r.dt)}>
                          <td className={table.nowrap}>{String(r.dt)}</td><td className={table.num}>{won(n(r.netSalesAmt))}</td>
                          <td className={table.num}>{num(n(r.paidOrderCnt))}</td>
                          <td className={table.num}>{n(r.paidOrderCnt) === 0 ? "-" : won(Math.floor(n(r.netSalesAmt) / n(r.paidOrderCnt)))}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div></details>
              </div>
            </Section>
            <Section id="an-orders" title="일별 결제 완료 주문" note="매출과 단위를 분리한 주문량 추이">
              <BarChart showValues title="일별 결제 완료 주문" format={(v) => `${num(v)}건`} bars={trend.map((r) => ({ label: String(r.dt).slice(5), value: n(r.paidOrderCnt) }))} />
            </Section>
            {utm && (
              <Section id="an-utm" title="유입 요약 (가입 기준)" note="이 기간 가입 회원의 가입 직전 출처입니다. 주문 기준 유입은 집계하지 않습니다."
                link={<Link to="/stats/members/attribution">유입 경로 통계 ›</Link>}>
                <div className={sources.length === 0 ? d.stack : d.two}>
                  {sources.length === 0 ? <p className={d.cellSub}>이 기간 가입이 없습니다.</p> : (
                    <DonutChart title="가입 유입 출처 (위 5 + 기타)" format={(v) => `${num(v)}명`} totalLabel="가입"
                      parts={sources.map((r) => ({ label: src(r), value: n(r.joinCnt) }))} />
                  )}
                  <ul className={d.ranks} aria-label="유입 출처 요약">
                    <li><span>가입 가장 많은 출처</span><b>{src(utm.bestJoin as Row)}</b><small>{utm.bestJoin ? `${num(n((utm.bestJoin as Row).joinCnt))}명` : ""}</small></li>
                    <li><span>첫 구매 가장 많은 출처</span><b>{src(utm.bestBuyer as Row)}</b><small>{utm.bestBuyer ? `${num(n((utm.bestBuyer as Row).buyerCnt))}명` : "기간 안 첫 구매 없음"}</small></li>
                    <li><span>첫 구매 전환 가장 높은 출처 (가입 3명 이상)</span><b>{src(utm.bestRate as Row)}</b><small>{utm.bestRate ? `${n((utm.bestRate as Row).buyerRt).toFixed(1)}%` : ""}</small></li>
                  </ul>
                </div>
              </Section>
            )}
            <div className={d.two}>
              <Section id="an-funnel" title="구매 퍼널" note="이 기간에 만든 주문">
                <div className={d.stack}>
                <div className={d.emptyBox}>
                  <p>방문 · 상세 조회 · 장바구니 기록은 외부 분석 도구에서 봅니다.</p>
                  <p className={d.cellSub}>DB에는 주문 작성 이후만 있어 퍼널을 그리지 않습니다.</p>
                </div>
                {n(f.orderCreatedCnt) > 0 ? <RatioGauge label="주문 결제 전환율" used={n(f.paidCnt)} limit={n(f.orderCreatedCnt)} description="작성 주문 중 결제 완료 비율" /> : <p className={d.cellSub}>작성된 주문이 없어 결제 전환율을 계산하지 않습니다.</p>}
                <dl className={d.kv}>
                  <div><dt>주문 작성</dt><dd>{num(n(f.orderCreatedCnt))}건</dd></div>
                  <div><dt>결제 완료</dt><dd>{num(n(f.paidCnt))}건</dd></div>
                  <div><dt>결제 전환율</dt><dd>{n(f.orderCreatedCnt) > 0 ? `${n(f.paidRt).toFixed(1)}%` : "계산할 주문 없음"}</dd></div>
                  <div><dt>결제까지 중앙값</dt><dd>{pay == null ? "-" : `${num(pay)}분`}</dd></div>
                </dl>
                </div>
              </Section>
              <Section id="an-customer" title="고객 비교" note="이 기간에 결제한 회원 · 그 전 결제 이력 유무">
                <div className={d.stack}>
                {buyers > 0 ? <DonutChart title="첫 구매자·재구매자 구성비" totalLabel="구매자" format={(v) => `${num(v)}명`} parts={[{ label: "첫 구매자", value: first }, { label: "재구매자", value: repeat }]} /> : <p className={d.cellSub}>이 기간에 결제한 회원이 없어 구매자 구성비를 계산하지 않습니다.</p>}
                <p className={d.cellSub}>앞 기간: 첫 구매자 {num(n(cu.prevFirst))}명 · 재구매자 {num(n(cu.prevRepeat))}명</p>
                <div className={d.emptyBox}><p>첫 방문자 vs 재방문자: 외부 분석 도구</p></div>
                </div>
              </Section>
            </div>
            {pr && (
              <div className={d.two}>
                <Section id="an-top" title="매출 높은 상품 TOP 3" note="상품 판매 일 집계 · 순판매 금액 · 수량은 환불 차감 전 주문 수량">
                  <RankTable label="매출 높은 상품 TOP 3" valueLabel="순매출" format={won} empty="조회 기간에 결제된 주문이 없습니다." extraLabel="수량"
                    rows={rows(pr.top).map((r) => ({ key: String(r.keyId), name: String(r.keyNm), to: `/products/styles/${r.keyId}`, value: n(r.netAmt), extra: `${num(n(r.orderQty))}개` }))} />
                </Section>
                <Section id="an-rise" title="매출 급상승 상품 TOP 3" note="앞 기간 대비 증가액">
                  <RankTable label="매출 급상승 상품 TOP 3" valueLabel="증가" format={won} empty="조회 기간에 결제된 주문이 없습니다." extraLabel="앞 기간 → 이 기간"
                    rows={rows(pr.rising).map((r) => ({ key: String(r.keyId), name: String(r.keyNm), sub: n(r.prevNetAmt) === 0 ? "새로 팔림" : undefined,
                      to: `/products/styles/${r.keyId}`, value: n(r.increaseAmt), extra: `${shortWon(n(r.prevNetAmt))} → ${shortWon(n(r.netAmt))}` }))} />
                </Section>
              </div>
            )}
          </>
        );
      }}
    </DashboardFrame>
  );
}
