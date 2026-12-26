import { StageBars } from "../../components/ui/StageBars";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { useState } from "react";
import { Link } from "react-router";
import { SortHead, type SortDir } from "../../components/ui/SortHead";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { num, shortWon, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { LineChart } from "../../components/ui/LineChart";
import { TodoGrid, type TodoCell } from "../../components/ui/TodoGrid";
import table from "../../components/ui/Table.module.css";
import button from "../../components/ui/Button.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

// 1. 주문 대시보드 (관리자 33, 참고 이미지 "주문 대시보드"): 실시간 매출 현황 · 오늘의 할 일 · 오늘 처리한 일 · 최근 14일
export function OrdersDashboard() {
  const { data: me } = useMe();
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
        const line = (label: string, help: string, tv: number, tc: number, mv: number, mc: number, go: string, goToday: string, goMonth: string) => (
          <tr>
            <th scope="row" title={help}>{label}</th>
            <td className={table.num}><Link to={goToday} className={d.numLink}><span className={d.cellNum}>{won(tv)}</span></Link><span className={d.cellSub}>{num(tc)}건</span></td>
            <td className={table.num}><Link to={goMonth} className={d.numLink}><span className={d.cellNum}>{won(mv)}</span></Link><span className={d.cellSub}>{num(mc)}건</span></td>
            <td><Link to={goToday} className={`${button.btn} ${button.line} ${button.small}`}>{go}</Link></td>
          </tr>
        );
        const cells = (list: [string, string, string | undefined][], src: Row): TodoCell[] =>
          list.filter(([k]) => k in src).map(([key, label, to]) => ({ key, label, count: n(src[key]), to }));
        return (
          <>
            <KpiGrid colored label="오늘 주문 요약" items={[
              { key: "order", label: "오늘 주문 금액", value: n(t.orderAmt), format: won, sub: `${num(n(t.orderCnt))}건` },
              { key: "paid", label: "오늘 실결제", value: n(t.paidAmt), format: won, sub: `${num(n(t.paidCnt))}건` },
              ...(pay ? [{ key: "refund", label: "오늘 환불", value: n(t.refundAmt), format: won }] : []),
            ]} />
            <Section id="ord-sales" title="실시간 매출 현황" note={`오늘 0시~지금 · 이번 달 ${monthFrom.slice(5)}~지금`}>
              <div className={table.wrap}>
                <table className={table.table}>
                  <thead>
                    <tr><th>구분</th><th className={table.num}>오늘</th><th className={table.num}>이번 달</th><th>바로가기</th></tr>
                  </thead>
                  <tbody>
                    {line("총 주문 금액", "결제 만료 주문 빼고 주문한 금액", n(t.orderAmt), n(t.orderCnt), n(m.orderAmt), n(m.orderCnt), "주문 조회",
                      `/orders?from=${today}&to=${today}`, `/orders?from=${monthFrom}&to=${today}`)}
                    {line("총 실결제 금액", "결제 완료일 기준, 테스트 계정 제외 (매출 통계와 같은 기준)", n(t.paidAmt), n(t.paidCnt), n(m.paidAmt), n(m.paidCnt), "결제 조회",
                      `/orders?paidFrom=${today}&paidTo=${today}&excludeTest=true`, `/orders?paidFrom=${monthFrom}&paidTo=${today}&excludeTest=true`)}
                    {pay && line("총 환불 금액", "환불 완료 금액 (환불 완료일 기준)", n(t.refundAmt), n(t.refundRequestCompletedCnt), n(m.refundAmt), n(m.refundRequestCompletedCnt), "환불 조회",
                      `/refund-requests?status=COMPLETED&from=${today}&to=${today}`, `/refund-requests?status=COMPLETED&from=${monthFrom}&to=${today}`)}
                  </tbody>
                </table>
              </div>
            </Section>
            <Section id="ord-todo" title="오늘의 할 일" note={`지금 남은 건 · 주문은 최근 92일(${listFrom}부터)`}>
              <StageBars label="현재 주문 단계" stages={([ ["PAYMENT_PENDING", "결제 대기"], ["SHIPMENT_REQUESTED", "출고 준비"], ["SHIPPED", "배송 중"] ]).filter(([k]) => k in todo).map(([key, name]) => ({ key, name, count: n(todo[key]) }))} />
              <TodoGrid label="오늘의 할 일" cells={cells([
                ["PAYMENT_PENDING", "결제 대기", `/orders?status=PAYMENT_PENDING&from=${listFrom}&to=${today}`],
                ["SHIPMENT_REQUESTED", "출고 준비", `/orders?status=SHIPMENT_REQUESTED&from=${listFrom}&to=${today}`],
                ["HOLD", "보류 중", `/orders?holdOnly=true&from=${listFrom}&to=${today}`],
                ["RESALE_HOLD", "재판매 의심 보류", `/orders?resaleOnly=true&from=${listFrom}&to=${today}`],
                ["WAITING_STOCK", "재고 입고 대기", can(me, "DLV_SHIPMENT") ? "/shipments?status=WAITING_STOCK&openOnly=true" : undefined],
                ["SHIPPED", "배송 중", `/orders?status=SHIPPED&from=${listFrom}&to=${today}`],
                ["SUPPLY_DUE", "공급 기한 오늘·지남", "/orders/supply-deadlines"],
                ["REFUND_PROCESSING", "환불 처리 중", `/refund-requests?status=PROCESSING&from=${listFrom}&to=${today}`],
                ["REFUND_ON_HOLD", "환불 보류", `/refund-requests?status=ON_HOLD&from=${listFrom}&to=${today}`],
              ], todo)} />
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
            <Section id="ord-trend" title="최근 14일 주문·결제">
              <div className={d.stack}>
                <LineChart title="최근 14일 주문·결제 금액" labels={trend.map((r) => String(r.dt).slice(5))} format={won} tick={shortWon}
                  series={[
                    { name: "주문 금액", values: trend.map((r) => n(r.orderAmt)) },
                    { name: "실결제", values: trend.map((r) => n(r.paidAmt)) },
                    ...(pay ? [{ name: "환불", values: trend.map((r) => n(r.refundAmt)) }] : []),
                  ]} />
                <div className={table.wrap}>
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
                </div>
              </div>
            </Section>
          </>
        );
      }}
    </DashboardFrame>
  );
}
