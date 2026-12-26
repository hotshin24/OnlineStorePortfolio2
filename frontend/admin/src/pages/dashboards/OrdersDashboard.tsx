import { StageBars } from "../../components/ui/StageBars";
import { useQuery } from "@tanstack/react-query";
import { fetchSupplyDeadlines } from "../../lib/orders";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { useState } from "react";
import { Link } from "react-router";
import { SortHead, type SortDir } from "../../components/ui/SortHead";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num, shortWon, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { DailyTrend } from "./DailyTrend";
import { TodoGrid, type TodoCell } from "../../components/ui/TodoGrid";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

// 1. 주문 대시보드 (관리자 33, 참고 이미지 "주문 대시보드"): 실시간 매출 현황 · 오늘의 할 일 · 오늘 처리한 일 · 최근 14일
export function OrdersDashboard() {
  const { data: me } = useMe();
  const supply = useQuery({ queryKey: ["supplyDeadlines", "summary"], queryFn: () => fetchSupplyDeadlines(new URLSearchParams({ size: "1" })), enabled: can(me, "ORD_ORDER"), staleTime: 60_000 });
  const [dir, setDir] = useState<SortDir>("desc");   // 날짜는 최신이 위 (IM-935 B와 같음)
  return (
    <DashboardFrame name="orders" title="주문 대시보드">
      {(data) => {
        const today = data.baseAt.slice(0, 10);
        const sales = sec<Row>(data, "sales")!;
        const t = sales.today as Row, m = sales.month as Row;
        const monthFrom = String(sales.monthFrom);
        const listFrom = String(data.sections.listFrom);
        const todo = sec<Row>(data, "todo") ?? {};
        const done = sec<Row>(data, "done") ?? {};
        const trend = rows(data.sections.trend);
        const pay = "refundAmt" in t;
        const cells = (list: [string, string, string | undefined][], src: Row): TodoCell[] =>
          list.filter(([k]) => k in src).map(([key, label, to]) => ({ key, label, count: n(src[key]), to }));
        return (
          <>
            <KpiGrid showTable={false} colored label="오늘 주문 요약" items={[
              { key: "count", label: "오늘 주문", value: n(t.orderCnt), unit: "건", sub: `${today} · 진행 중` },
              { key: "order", label: "오늘 주문 금액", value: n(t.orderAmt), format: won, sub: `${num(n(t.orderCnt))}건 · 이번 달 ${won(n(m.orderAmt))} / ${num(n(m.orderCnt))}건`, to: `/orders?from=${monthFrom}&to=${today}` },
              { key: "paid", label: "오늘 실결제", value: n(t.paidAmt), format: won, sub: `${num(n(t.paidCnt))}건 · 이번 달 ${won(n(m.paidAmt))} / ${num(n(m.paidCnt))}건`, to: `/orders?paidFrom=${monthFrom}&paidTo=${today}&excludeTest=true` },
              ...(pay ? [{ key: "refund", label: "오늘 환불", value: n(t.refundAmt), format: won, sub: `이번 달 ${won(n(m.refundAmt))} / ${num(n(m.refundRequestCompletedCnt))}건`, to: `/refund-requests?status=COMPLETED&from=${monthFrom}&to=${today}` }] : []),
            ]} />
            <Section id="ord-flow" title="주문 단계 흐름" note="최근 92일 · 지금 각 단계에 머문 주문 수 (단계 간 전환율 아님)">
              <StageBars compact label="결제 대기 → 출고 준비 → 배송 중 → 배송 완료 → 구매 확정" stages={[
                ["PAYMENT_PENDING", "결제 대기"], ["PAID", "결제 완료"], ["SHIPMENT_REQUESTED", "출고 준비"],
                ["PARTIALLY_SHIPPED", "부분 출고"], ["SHIPPED", "배송 중"], ["DELIVERED", "배송 완료"], ["COMPLETED", "구매 확정"],
              ].flatMap(([key, name]) => {
                const flow = rows(sec<Row>(data, "stageFlow")?.orderCounts).find(r => r.statusCd === key);
                return flow ? [{ key, name, count: n(flow.orderCnt) }] : [];
              })} />
              {!sec<Row>(data, "stageFlow") && <p>단계별 주문 자료가 제공되지 않았습니다.</p>}
              <p className={d.cellSub}>취소·반품·결제 만료는 진행 단계에서 제외합니다. 오늘 처리한 건수와는 기준이 다릅니다.</p>
            </Section>
            <div className={d.stack}>
            <Section id="ord-trend" title="최근 14일 결제·환불" note="주문 금액과 건수는 표로 보기에서 확인">
              <div className={d.stack}>
                <DailyTrend title="주문 일별 추이" rows={trend} today={today} fields={[{ key: "paidAmt", name: "실결제" }, ...(pay ? [{ key: "refundAmt", name: "환불" }] : [])]} format={won} tick={shortWon} />
                <details><summary>표로 보기</summary><div className={table.wrap}>
                  <table className={table.table}>
                    <thead>
                      <tr>
                        <SortHead label="날짜" dir={dir} onToggle={() => setDir(dir === "asc" ? "desc" : "asc")} /><th className={table.num}>주문 금액</th><th className={table.num}>주문</th>
                        <th className={table.num}>실결제</th><th className={table.num}>결제</th>
                        {pay && <><th className={table.num}>환불</th><th className={table.num}>환불 건</th></>}
                      </tr>
                    </thead>
                    <tbody>
                      {(dir === "desc" ? [...trend].reverse() : trend).map((r) => (
                        <tr key={String(r.dt)}>
                          <td className={table.nowrap}>{String(r.dt)}{String(r.dt) === today && <span className={table.badge}>오늘</span>}</td>
                          <td className={table.num}>{won(n(r.orderAmt))}</td><td className={table.num}>{num(n(r.orderCnt))}</td>
                          <td className={table.num}>{won(n(r.paidAmt))}</td><td className={table.num}>{num(n(r.paidCnt))}</td>
                          {pay && <><td className={table.num}>{won(n(r.refundAmt))}</td><td className={table.num}>{num(n(r.refundRequestCompletedCnt))}</td></>}
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div></details>
              </div>
            </Section>

            </div>
            <div className={d.insights}>
              <Section id="ord-supply" title="공급 기한 구성" note="법정 공급 기한 · 결제 완료 + 3영업일" link={<Link to="/orders/supply-deadlines">기한 목록 ›</Link>}>
                {supply.data ? <TodoGrid label="공급 기한 · 급한 순" cells={[
                  { key: "late", label: "기한 지남 · 우선 처리", count: supply.data.overdueCnt, late: supply.data.overdueCnt > 0, to: "/orders/supply-deadlines" },
                  { key: "today", label: "오늘까지", count: supply.data.dueTodayCnt, to: "/orders/supply-deadlines" },
                  { key: "next", label: "다음 영업일 · 입고 대기", count: supply.data.upcomingCnt, to: "/orders/supply-deadlines" },
                ]} /> : <p>{supply.isError ? "공급 기한을 읽지 못했습니다." : "공급 기한을 불러오는 중입니다."}</p>}
              </Section>
            <Section id="ord-done" title="오늘 처리한 일" note="오늘 0시~지금">
              <TodoGrid label="오늘 처리한 일" cells={cells([
                ["PAID", "결제 완료", `/orders?paidFrom=${today}&paidTo=${today}`],
                ["SHIPPED", "출고 (창고 출발)", undefined],
                ["DELIVERED", "배송 완료 (주문 상품)", undefined],
                ["CONFIRMED", "구매 확정 (주문 상품)", undefined],
                ["CUSTOMER_CANCELED", "고객 취소 (주문 상품)", undefined],
                ["RETURNED", "청약철회 반품 확인 (주문 상품)", undefined],
                ["REFUND_COMPLETED", "환불 완료", `/refund-requests?status=COMPLETED&from=${today}&to=${today}`],
              ], done)} />
            </Section>
            </div>
            <Section id="ord-todo" title="오늘의 할 일" note={`지금 남은 건 · 주문은 최근 92일(${listFrom}부터)`}>
              <TodoGrid label="오늘의 할 일" cells={cells([
                ["PAYMENT_PENDING", "결제 대기", `/orders?status=PAYMENT_PENDING&from=${listFrom}&to=${today}`],
                ["SHIPMENT_REQUESTED", "출고 준비", `/orders?status=SHIPMENT_REQUESTED&from=${listFrom}&to=${today}`],
                ["HOLD", "보류 중", `/orders?holdOnly=true&from=${listFrom}&to=${today}`],
                ["RESALE_HOLD", "재판매 의심 보류", `/orders?resaleOnly=true&from=${listFrom}&to=${today}`],
                ["WAITING_STOCK", "재고 입고 대기", can(me, "DLV_SHIPMENT") ? "/shipments?status=WAITING_STOCK&openOnly=true" : undefined],
                ["SHIPPED", "배송 중", `/orders?status=SHIPPED&from=${listFrom}&to=${today}`],
                ["REFUND_PROCESSING", "환불 처리 중", `/refund-requests?status=PROCESSING&from=${listFrom}&to=${today}`],
                ["REFUND_ON_HOLD", "환불 보류", `/refund-requests?status=ON_HOLD&from=${listFrom}&to=${today}`],
              ], todo).sort((a, b) => {
                const priority = ["REFUND_ON_HOLD", "REFUND_PROCESSING", "HOLD", "WAITING_STOCK", "RESALE_HOLD", "SHIPMENT_REQUESTED", "PAYMENT_PENDING", "SHIPPED"];
                return priority.indexOf(a.key) - priority.indexOf(b.key);
              })} />
            </Section>


          </>
        );
      }}
    </DashboardFrame>
  );
}
