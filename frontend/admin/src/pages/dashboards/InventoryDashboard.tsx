import { Link } from "react-router";
import { n, rows, sec, type Row } from "../../lib/dashboards";
import { date, num, shortDateTime } from "../../lib/format";
import type { ShipCutoff } from "../../lib/shipments";
import { LineChart } from "../../components/ui/LineChart";
import { TodoGrid, type TodoCell } from "../../components/ui/TodoGrid";
import { label, RECON_OUTCOME, RECON_RUN_STATUS, RECON_TYPE_P1 } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame, Section } from "./DashboardFrame";
import d from "./Dashboards.module.css";

// 7. 재고·물류 대시보드 (관리자 33 IM-952 B): 창고별 재고 · 처리할 일 · 최근 14일 출고·배송 완료 · 최근 재고 대사. 담당 창고만
export function InventoryDashboard() {
  return (
    <DashboardFrame name="inventory" title="재고·물류 대시보드">
      {(data) => {
        const stocks = data.sections.stocks === undefined ? undefined : rows(data.sections.stocks);
        const todo = sec<Row>(data, "todo") ?? {};
        const hours = sec<Row>(data, "stallHours");
        const cutoff = sec<ShipCutoff>(data, "shipCutoff");
        const soon = data.sections.dueSoonHours;
        const trend = data.sections.trend === undefined ? undefined : rows(data.sections.trend);
        const recon = data.sections.recon === undefined ? undefined : rows(data.sections.recon);
        const cells: TodoCell[] = ([
          ["SHIPMENT_READY", "작업 지시 전 출고 요청", "/shipments?status=READY&openOnly=true"],
          ["SHIPMENT_WAREHOUSE_WORKING", "창고 작업 중", "/shipments?status=WAREHOUSE_WORKING&openOnly=true"],
          ["CUTOFF_MISSED", `당일 출고 마감 넘김${cutoff ? ` (${cutoff.time})` : ""}`, "/shipments?cutoffMissed=true"],
          ["DUE_SOON", `출고 기한 임박${soon === undefined ? "" : ` (${n(soon)}시간)`}`, "/shipments?dueSoon=true"],
          ["DISPATCH_STALLED", `출발 대기 정체 (${n(hours?.dispatch)}시간)`, "/shipments?dispatchStalled=true"],
          ["MISSING_OPEN", "못 받은 수량 처리 대기", "/shipments?missingOpen=true"],
          ["CANCEL_STALLED", `취소 확인 지연 (${n(hours?.cancel)}시간)`, "/shipments?cancelStalled=true"],
          ["EXCEPTION_CHECKING", "확인 중 재고 예외", "/stock-exceptions?status=CHECKING"],
          ["TRANSFER_PLANNED", "출발 전 창고 이동", "/stock-transfers?status=PLANNED"],
          ["TRANSFER_OVERDUE", "도착 기한 지난 이동", "/stock-transfers?overdue=true"],
          ["TRANSFER_LOSS_PENDING", "분실 정리 대기", "/stock-transfers?lossPending=true"],
        ] as [string, string, string][]).filter(([k]) => k in todo).map(([key, lb, to]) => ({
          key, label: lb, count: n(todo[key]), to,
          text: key !== "CUTOFF_MISSED" || !cutoff || cutoff.passed ? undefined : cutoff.shipmentWorkDay ? "마감 전" : "출고 쉬는 날",
        }));
        return (
          <>
            {stocks && (
              <Section id="inv-stock" title="재고 현황" note="담당 창고 · 판매 상품 현재고" link={<Link to="/stocks">재고 목록 ›</Link>}>
                <div className={table.wrap}>
                  <table className={table.table}>
                    <thead>
                      <tr><th>창고</th><th className={table.num}>정상</th><th className={table.num}>판매 가능</th><th className={table.num}>예약</th>
                        <th className={table.num}>할당</th><th className={table.num}>불량</th><th className={table.num}>보류</th>
                        <th className={table.num}>품절 SKU</th><th className={table.num}>판매 가능 0</th><th className={table.num}>품절 임박 (1~5)</th></tr>
                    </thead>
                    <tbody>
                      {stocks.length === 0 && <tr><td colSpan={10} className={table.empty}>담당 창고가 없습니다.</td></tr>}
                      {stocks.map((r) => {
                        const w = `/stocks?warehouseId=${r.warehouseId}`;
                        return (
                          <tr key={String(r.warehouseId)}>
                            <td className={table.nowrap}><Link to={w}>{String(r.warehouseNm)}</Link> <span className={d.cellSub}>{String(r.warehouseCd)}</span></td>
                            <td className={table.num}>{num(n(r.normal))}</td><td className={table.num}>{num(n(r.available))}</td>
                            <td className={table.num}>{num(n(r.reserved))}</td><td className={table.num}>{num(n(r.allocated))}</td>
                            <td className={table.num}><Link to={`${w}&defective=true`}>{num(n(r.defective))}</Link></td>
                            <td className={table.num}><Link to={`${w}&hold=true`}>{num(n(r.hold))}</Link></td>
                            <td className={table.num}><Link to={`${w}&soldOut=true`}>{num(n(r.soldOut))}</Link></td>
                            <td className={table.num}><Link to={`${w}&availableZero=true`}>{num(n(r.availableZero))}</Link></td>
                            <td className={table.num}>{num(n(r.low))}</td>
                          </tr>
                        );
                      })}
                    </tbody>
                    {stocks.length > 1 && (
                      <tfoot>
                        <tr>
                          <td>합계</td>
                          {(["normal", "available", "reserved", "allocated", "defective", "hold", "soldOut", "availableZero", "low"] as const).map((k) => (
                            <td key={k} className={table.num}>{num(stocks.reduce((a, r) => a + n(r[k]), 0))}</td>
                          ))}
                        </tr>
                      </tfoot>
                    )}
                  </table>
                </div>
              </Section>
            )}
            <Section id="inv-todo" title="처리할 일" note="지금 남은 건 · 담당 창고">
              <TodoGrid label="재고·물류 처리할 일" cells={cells} />
            </Section>
            <div className={d.two}>
              {trend && (
                <Section id="inv-trend" title="최근 14일 출고·배송 완료">
                  <LineChart title="최근 14일 창고 출발·배송 완료" labels={trend.map((r) => String(r.dt).slice(5))} format={(v) => `${num(v)}건`}
                    series={[{ name: "창고 출발 (출고)", values: trend.map((r) => n(r.shippedCnt)) }, { name: "배송 완료 (운송장)", values: trend.map((r) => n(r.deliveredCnt)) }]} />
                  <div className={`${table.wrap} ${d.gapTop}`}>
                    <table className={table.table}>
                      <thead><tr><th>날짜</th><th className={table.num}>창고 출발</th><th className={table.num}>배송 완료</th></tr></thead>
                      <tbody>{[...trend].reverse().slice(0, 7).map((r) => (
                        <tr key={String(r.dt)}><td className={table.nowrap}>{String(r.dt)}</td><td className={table.num}>{num(n(r.shippedCnt))}</td><td className={table.num}>{num(n(r.deliveredCnt))}</td></tr>
                      ))}</tbody>
                    </table>
                  </div>
                </Section>
              )}
              {recon && (
                <Section id="inv-recon" title="최근 대사 실행" note="최근 30일 · 5건" link={<Link to="/stock-recon-runs">대사 실행 ›</Link>}>
                  <div className={table.wrap}>
                    <table className={table.table}>
                      <thead><tr><th>실행 일시</th><th>대사 유형</th><th>기준일</th><th>결과</th><th className={table.num}>차이</th><th className={table.num}>새 예외</th></tr></thead>
                      <tbody>
                        {recon.length === 0 && <tr><td colSpan={6} className={table.empty}>최근 대사 실행이 없습니다.</td></tr>}
                        {recon.map((r) => (
                          <tr key={String(r.reconciliationRunId)}>
                            <td className={table.nowrap}>{shortDateTime(r.startedAt)}</td>
                            <td>{label(RECON_TYPE_P1, r.typeCd)}</td>
                            <td className={table.nowrap}>{date(r.reconciliationDt)}</td>
                            <td className={table.nowrap}>{r.outcomeCd
                              ? <span className={r.outcomeCd === "MATCHED" ? table.badge : table.badgeStrong}>{label(RECON_OUTCOME, r.outcomeCd)}</span>
                              : label(RECON_RUN_STATUS, r.statusCd)}</td>
                            <td className={table.num}>{num(n(r.differenceCnt))}</td>
                            <td className={table.num}>{n(r.newExceptionCnt) > 0 ? <Link to="/stock-exceptions?status=CHECKING">{num(n(r.newExceptionCnt))}</Link> : "0"}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </Section>
              )}
            </div>
          </>
        );
      }}
    </DashboardFrame>
  );
}
