import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { fetchDashboard, n, rows, sec, type Dashboard, type Row } from "../../lib/dashboards";
import { date, num, shortDateTime } from "../../lib/format";
import type { ShipCutoff } from "../../lib/shipments";
import { CompareChart } from "../../components/ui/CompareChart";
import { ColorKpi, type ColorKpiItem } from "../../components/ui/ColorKpi";
import { Loading } from "../../components/ui/Loading";
import { Panel, PanelEmpty, PanelFailed, PanelNote } from "../../components/ui/Panel";
import { RankTable } from "../../components/ui/RankTable";
import { StackBars } from "../../components/ui/StackBars";
import { StageBars, type Stage } from "../../components/ui/StageBars";
import { Treemap } from "../../components/ui/Treemap";
import { TodoGrid, type TodoCell } from "../../components/ui/TodoGrid";
import { label, RECON_OUTCOME, RECON_RUN_STATUS, RECON_TYPE_P1 } from "../../config/codes";
import tabs from "../../components/ui/LinkTabs.module.css";
import table from "../../components/ui/Table.module.css";
import { DashboardFrame } from "./DashboardFrame";
import d from "./Dashboards.module.css";
import s from "./Inventory.module.css";

// 7. 재고·물류 대시보드 (관리자 33 IM-952 B, 고도화 26일 30번). 그래프에서 위험을 보고, 누르면 같은 조건의 목록으로 간다. 모두 담당 창고만.
// 재고에는 지난날의 기록이 없어 기간 비교와 추세를 만들지 않는다. 기간은 출고에만 있다.
// 서버가 주지 않는 칸은 0이 아니라 "제공하지 않습니다"로 보인다
const NONE = "이 서버에서는 제공하지 않는 자료입니다. 0을 뜻하지 않습니다.";

export function InventoryDashboard() {
  return <DashboardFrame name="inventory" title="재고·물류 대시보드">{(data) => <Body data={data} />}</DashboardFrame>;
}

function Body({ data }: { data: Dashboard }) {
  const { sections } = data;
  const stocks = sections.stocks === undefined ? undefined : rows(sections.stocks);
  const recon = sections.recon === undefined ? undefined : rows(sections.recon);
  const todo = sec<Row>(data, "todo") ?? {};
  const hours = sec<Row>(data, "stallHours");
  const cutoff = sec<ShipCutoff>(data, "shipCutoff");
  const soon = sections.dueSoonHours;
  const ships = "SHIPMENT_READY" in todo;   // 출고 조회 권한이 있으면 늘 온다
  const sum = (k: string) => (stocks ?? []).reduce((a, r) => a + n(r[k]), 0);
  const count = (k: string) => (k in todo ? n(todo[k]) : undefined);
  // 위의 카드와 단계에 이미 있는 것(작업 지시 전, 작업 중, 기한 지남과 임박)은 여기에 다시 적지 않는다
  const cells: TodoCell[] = ([
    ["CUTOFF_MISSED", `당일 출고 마감 넘김${cutoff ? ` (${cutoff.time})` : ""}`, "/shipments?cutoffMissed=true"],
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
  const kpis: ColorKpiItem[] = [
    ...(stocks ? [
      { key: "available", color: "blue", name: "판매 가능 합계", value: sum("available"), unit: "개", sub: "정상 − 예약 − 할당", to: "/stocks" },
      { key: "soldOut", color: "gray", name: "품절", value: sum("soldOut"), unit: "건", sub: "창고마다 따로 셈", to: "/stocks?soldOut=true" },
      { key: "low", color: "amber", name: "품절 임박", value: sum("low"), unit: "건", sub: "안전 재고를 빼고 1~5개" },
    ] as const : []),
    ...(ships ? [
      { key: "overdue", color: "orange", name: "출고 기한 지남", value: count("OVERDUE"), unit: "건", sub: "OVERDUE" in todo ? "아직 나가지 않은 요청" : "제공하지 않는 서버", to: "OVERDUE" in todo ? "/shipments?overdue=true" : undefined },
      { key: "dueSoon", color: "purple", name: `출고 기한 임박${soon === undefined ? "" : ` (${n(soon)}시간)`}`, value: count("DUE_SOON"), unit: "건", sub: soon === undefined ? undefined : `${n(soon)}시간 안`, to: "/shipments?dueSoon=true" },
    ] as const : []),
  ];
  return (
    <>
      <div className={s.kpis}><ColorKpi label="재고와 출고의 지금" items={kpis} /></div>
      <p className={s.basis}>{data.baseAt.replace("T", " ").slice(0, 16)}에 센 지금의 수입니다. 내가 맡은 창고만 셉니다.</p>
      <div className={s.grid}>
        {stocks && (
          <Panel title="창고별 재고" sub="정상 수량을 셋으로 나누고 불량을 더함" to="/stocks" link="재고 목록">
            <StackBars label="창고별 재고" unit="개" empty="담당 창고가 없습니다." bars={stocks.map((r) => {
              const w = `/stocks?warehouseId=${r.warehouseId}`;
              return { key: String(r.warehouseId), name: String(r.warehouseNm), sub: String(r.warehouseCd), to: w, parts: [
                { name: "판매 가능", value: n(r.available) }, { name: "예약", value: n(r.reserved) }, { name: "할당", value: n(r.allocated) }, { name: "불량", value: n(r.defective), to: `${w}&defective=true` }] };
            })} />
            <PanelNote>판매 가능 = 정상 − 예약 − 할당. 불량은 팔 수 없는 수량이라 정상에 들지 않습니다. 보류는 아래 표에 있습니다.</PanelNote>
          </Panel>
        )}
        {ships && <Stages stages={sec<Row>(data, "stages")} todo={todo} hours={hours} />}
        {stocks && <Share share={sec<Row>(data, "stockShare")} />}
        {stocks && <Shortage list={sections.shortage} total={sections.shortageCnt} low={sum("low")} />}
      </div>
      {sections.trend !== undefined && <Trend first={data} />}
      <Panel title="처리할 일" sub="위에 없는 것만. 누르면 그 목록으로 갑니다">
        <div className={s.todo}><TodoGrid label="재고·물류 처리할 일" cells={cells} /></div>
      </Panel>
      {stocks && (
        <Panel title="재고 현황" sub="창고마다의 모든 수량" to="/stocks" link="재고 목록">
          <div className={`${table.wrap} ${s.links}`} tabIndex={0} role="group" aria-label="창고마다의 모든 수량">
            <table className={table.table}>
              <thead>
                <tr><th>창고</th><th className={table.num}>정상</th><th className={table.num}>판매 가능</th><th className={table.num}>예약</th>
                  <th className={table.num}>할당</th><th className={table.num}>불량</th><th className={table.num}>보류</th>
                  <th className={table.num}>품절</th><th className={table.num}>판매 가능 0</th><th className={table.num}>품절 임박 (1~5)</th></tr>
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
        </Panel>
      )}
      {recon && (
        <Panel title="최근 대사 실행" sub="최근 30일, 5건까지" to="/stock-recon-runs" link="대사 실행">
          <div className={`${table.wrap} ${s.links}`} tabIndex={0} role="group" aria-label="최근 대사 실행 표">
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
        </Panel>
      )}
    </>
  );
}

/** 요청 하나는 한 단계에만 든다. 서버가 나눠 주지 않으면 두 단계만 보이고 그렇게 적는다 */
function Stages({ stages, todo, hours }: { stages?: Row; todo: Row; hours?: Row }) {
  const working = "/shipments?status=WAREHOUSE_WORKING&openOnly=true", stalled = n(todo.DISPATCH_STALLED);
  const list: Stage[] = [
    { key: "ready", name: "작업 지시 전", count: n(stages ? stages.ready : todo.SHIPMENT_READY), to: "/shipments?status=READY&openOnly=true" },
    { key: "working", name: "창고 작업 중", count: n(stages ? stages.working : todo.SHIPMENT_WAREHOUSE_WORKING), to: working, note: stages ? undefined : "출발을 기다리는 건도 들어 있습니다" },
    ...(stages ? [{ key: "await", name: "출발 대기", count: n(stages.awaitingDispatch), to: working, note: stalled > 0 ? `이 가운데 ${n(hours?.dispatch)}시간 넘게 기다린 것 ${num(stalled)}건` : undefined }] : []),
  ];
  return (
    <Panel title="출고, 지금 머문 곳" sub="출고 요청 수" to="/shipments?openOnly=true" link="출고 목록">
      <StageBars label="출고 단계마다 머문 건수" stages={list} />
      <PanelNote>지금 그 단계에 있는 건수입니다. 단계 사이의 비율이 아닙니다.{stages && " 작업 중과 출발 대기는 출고 목록에 함께 나옵니다."}</PanelNote>
    </Panel>
  );
}

/** 판매 가능 수량의 구성. 칸의 크기가 수량이다 (트리맵은 22번의 공용 부품) */
function Share({ share }: { share?: Row }) {
  const [by, setBy] = useState<"byCategory" | "byBrand">("byCategory");
  const all = rows(share?.[by]), list = all.filter((r) => n(r.available) > 0).sort((a, b) => n(b.available) - n(a.available));
  const total = list.reduce((a, r) => a + n(r.available), 0), part = (r: Row) => `${((n(r.available) / total) * 100).toFixed(1)}%`, zero = all.length - list.length;
  const to = (r: Row) => (by === "byCategory" ? `/stocks?category=${encodeURIComponent(String(r.key))}` : `/stocks?brandId=${r.key}`);
  return (
    <Panel title="무엇이 재고를 차지하나" sub="판매 가능 수량의 몫">
      {!share ? <PanelEmpty>{NONE}</PanelEmpty> : (
        <>
          <div className={s.pick} role="group" aria-label="나누는 기준">
            {([["byCategory", "관리 분류"], ["byBrand", "브랜드"]] as const).map(([k, t]) => <button key={k} type="button" aria-pressed={by === k} className={`${tabs.tabButton} ${by === k ? tabs.active : ""}`} onClick={() => setBy(k)}>{t}</button>)}
          </div>
          {total === 0 ? <PanelEmpty>팔 수 있는 재고가 없습니다.</PanelEmpty> : (
            <>
              <Treemap label="판매 가능 수량의 몫" height={400} format={(v) => `${num(v)}개`} items={list.map((r) => ({ key: String(r.key), label: String(r.name), value: n(r.available), note: part(r), to: to(r) }))} />
              {zero > 0 && <PanelNote>팔 수 있는 재고가 없는 {num(zero)}개는 그림에 없습니다.</PanelNote>}
              <details className={s.gapTop}>
                <summary>표로 보기</summary>
                <RankTable label="재고의 몫" valueLabel="판매 가능" format={(v) => `${num(v)}개`} empty="" extraLabel="몫" rows={list.map((r) => ({ key: String(r.key), name: String(r.name), to: to(r), value: n(r.available), extra: part(r) }))} />
              </details>
            </>
          )}
        </>
      )}
    </Panel>
  );
}

function Shortage({ list, total, low }: { list: unknown; total: unknown; low: number }) {
  const items = [...rows(list)].sort((a, b) => n(a.orderable) - n(b.orderable)).slice(0, 8);
  return (
    <Panel title="곧 품절될 상품" sub={list === undefined ? undefined : `남은 수량이 적은 순서로 ${num(items.length)}건${n(total) > items.length ? ` (모두 ${num(n(total))}건)` : ""}`} to="/stocks?saleStatus=ON_SALE&sort=ORDERABLE" link="적은 순서 목록">
      {list === undefined ? <PanelEmpty>{NONE}</PanelEmpty> : items.length === 0 ? <PanelEmpty>지금 주문 가능 수량이 1~5개인 판매 중 상품이 없습니다.</PanelEmpty> : (
        <ol className={s.urgent} aria-label="곧 품절될 상품, 남은 수량이 적은 순서">
          {items.map((r) => {
            const left = n(r.orderable);
            return (
              <li key={String(r.stockId)}>
                <span><Link to={`/stocks/${r.stockId}`}>{String(r.styleNm)}</Link><small>{String(r.colorNm)} / {String(r.sizeCd)} · {String(r.warehouseNm)}</small></span>
                <b className={left === 1 ? s.last : left <= 3 ? s.few : s.some}>{left === 1 ? "마지막 1개" : `${num(left)}개 남음`}</b>
              </li>
            );
          })}
        </ol>
      )}
      <PanelNote>남은 수량은 판매 가능에서 안전 재고를 뺀, 지금 주문받을 수 있는 수입니다. 팔리는 속도는 넣지 않았습니다. 판매 중인 상품만이라 위의 품절 임박 {num(low)}건과 다를 수 있습니다.</PanelNote>
    </Panel>
  );
}

const DAYS = [7, 14, 30];
/** 출고의 기간만 바꾼다. 서버가 기간을 받지 않으면(trendDays 없음) 고르는 단추를 내지 않는다 */
function Trend({ first }: { first: Dashboard }) {
  const picks = first.sections.trendDays !== undefined, base = n(first.sections.trendDays) || 14, [days, setDays] = useState(base);
  const other = useQuery({ queryKey: ["dashboard", "inventory", days], queryFn: () => fetchDashboard("inventory", days), enabled: days !== base, staleTime: 60_000, refetchOnWindowFocus: false });
  const list = rows((days === base ? first : other.data)?.sections.trend);
  const top = Math.max(0, ...list.flatMap((r) => [n(r.shippedCnt), n(r.deliveredCnt)]));   // 두 그래프의 눈금을 같게
  const clock = (days === base ? first : other.data ?? first).baseAt.slice(11, 16);
  return (
    <Panel title={`최근 ${days}일 출고·배송 완료`} sub="오늘은 아직 다 세지 않은 수입니다">
      {picks && (
        <div className={s.pick} role="group" aria-label="출고 기간">
          {DAYS.map((x) => <button key={x} type="button" aria-pressed={days === x} className={`${tabs.tabButton} ${days === x ? tabs.active : ""}`} onClick={() => setDays(x)}>{x}일</button>)}
        </div>
      )}
      {days !== base && !other.data ? (other.error ? <PanelFailed retry={other.refetch} /> : <Loading />) : (
        <>
          <div className={s.pair}>
            {([["창고 출발", "shippedCnt", "출고"], ["배송 완료", "deliveredCnt", "운송장"]] as const).map(([name, k, unit]) => (
              <div key={k}>
                <h3>{name} <small>{unit} 수</small></h3>
                <CompareChart title={`최근 ${days}일 ${name}`} name={name} format={(v) => `${num(v)}건`} tick={(v) => num(v)} atLeast={top}
                  points={list.slice(0, -1).map((r) => ({ label: String(r.dt).slice(5), name: String(r.dt), value: n(r[k]) }))}
                  open={{ label: "오늘", value: n(list.at(-1)?.[k]), note: `${clock}까지, 진행 중` }} />
              </div>
            ))}
          </div>
          <details className={s.gapTop}>
            <summary>날짜마다 보기</summary>
            <div className={`${table.wrap} ${s.links}`} tabIndex={0} role="group" aria-label="날짜마다의 출고와 배송 완료">
              <table className={table.table}>
                <thead><tr><th scope="col">날짜</th><th scope="col" className={table.num}>창고 출발</th><th scope="col" className={table.num}>배송 완료</th></tr></thead>
                <tbody>{[...list].reverse().map((r, i) => <tr key={String(r.dt)}><th scope="row" className={table.nowrap}>{String(r.dt)}{i === 0 && " (오늘)"}</th><td className={table.num}>{num(n(r.shippedCnt))}</td><td className={table.num}>{num(n(r.deliveredCnt))}</td></tr>)}</tbody>
              </table>
            </div>
          </details>
        </>
      )}
      {!picks && <PanelNote>이 그래프만은 내가 맡은 창고가 아니라 모든 창고의 수입니다.</PanelNote>}
    </Panel>
  );
}
