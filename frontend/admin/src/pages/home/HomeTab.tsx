import { PanelFailed } from "../../components/ui/Panel";
import { useState } from "react";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, type Me } from "../../lib/session";
import { fetchFailedSends, fetchOrderFlow, fetchTodo, TODO_GROUPS } from "../../lib/home";
import { fetchSales, fetchMembers, n0, byDate, MEMBER_SUM_KEYS, SALES_SUM_KEYS, type Row } from "../../lib/stats";
import { fetchSupplyDeadlines } from "../../lib/orders";
import { fetchStallCounts } from "../../lib/shipments";
import { fetchJobs, fetchRuns } from "../../lib/batches";
import { label, NOTIFICATION_CHANNEL, NOTIFICATION_FAILURE_REASON, NOTIFICATION_TYPE } from "../../config/codes";
import { daysAgo, num, shortDateTime, shortWon, won } from "../../lib/format";
import { BarChart } from "../../components/ui/BarChart";
import { HistoryTrend } from "../dashboards/HistoryTrend";
import { LineChart } from "../../components/ui/LineChart";
import { SectionCard } from "../../components/ui/SectionCard";
import { Loading } from "../../components/ui/Loading";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import tabs from "../../components/ui/LinkTabs.module.css";
import h from "./Home.module.css";
import { TodoGrid } from "../../components/ui/TodoGrid";
import { AiConversation } from "../../components/ai/AiConversation";
import { AGENT, useAgents } from "../../lib/ai";

// 관리자 29 홈 탭 (IM-938 A 두 칸, IM-939 A 할 일, IM-940 B 현황 탭 3개, IM-941 A 오른쪽 칸).
// 숫자를 누르면 그 조건의 목록으로 간다. 권한 없는 칸·탭·카드는 그리지 않는다.

const WAREHOUSE: Record<number, string> = { 1: "이천 출고 센터", 2: "부산 보관 센터" };

/** [오늘 급한 일 정리] (켜기-운영 A, AI-122): 누를 때만 묻는다. 저절로 돌지 않는다 */
function UrgentAi() {
  const agent = useAgents().find((a) => a.agentCd === AGENT.OPERATIONS);
  const [open, setOpen] = useState(false);
  if (!agent) return null;
  return (
    <div>
      <button type="button" className={page.toolSmall} aria-expanded={open} onClick={() => setOpen(!open)}>{open ? "AI 정리 닫기" : "오늘 급한 일 정리 (AI)"}</button>
      {open && <AiConversation agent={agent} context={{ screenCd: "HOME" }} examples={[]} ask="오늘 급한 일부터 알려 주세요." />}
    </div>
  );
}

/** 오늘의 할 일: 묶음마다 한 줄, 권한 있는 칸만 (서버가 그 칸만 돌려줌) */
function TodoPanel() {
  const { data, isLoading, error, refetch } = useQuery({ queryKey: ["homeTodo"], queryFn: fetchTodo, staleTime: 60_000 });
  const today = data?.baseDt ?? daysAgo(0);
  const weekday = new Date(`${today}T00:00:00`).toLocaleDateString("ko-KR", { weekday: "short" });
  const groups = TODO_GROUPS.map((g) => ({ ...g, items: g.items.filter((i) => data && i.key in data.counts) })).filter((g) => g.items.length > 0);
  return (
    <section className={page.card} aria-labelledby="home-todo">
      <div className={h.head}>
        <h2 id="home-todo">오늘의 할 일</h2>
        <small>{today} ({weekday})</small>
      </div>
      {data && groups.length > 0 && <UrgentAi />}
      {isLoading && <Loading />}
      {error && <PanelFailed retry={refetch} />}
      {data && groups.length > 0 && <p className={page.muted}>각 묶음에서 공급 기한 지남·오늘 환불 기한을 먼저, 나머지는 미처리 건수가 많은 순서입니다.</p>}
      {data && groups.length === 0 && <p className={page.muted}>볼 수 있는 할 일이 없습니다.</p>}
      {groups.map((g) => (
        <div key={g.name} className={h.todoGroup}>
          <div className={h.todoName}>{g.name}</div>
          {/* 공용 할 일 칸 (관리자 33에서 공용으로 옮김) */}
          <TodoGrid label={g.name} cells={[...g.items].sort((a, b) => Number(["SUPPLY_OVERDUE", "REFUND_DUE"].includes(b.key)) - Number(["SUPPLY_OVERDUE", "REFUND_DUE"].includes(a.key)) || data!.counts[b.key] - data!.counts[a.key]).map((i) => ({ key: i.key, label: i.label, count: data!.counts[i.key], late: i.key === "SUPPLY_OVERDUE" && data!.counts[i.key] > 0, to: i.to(today) }))} />
        </div>
      ))}
    </section>
  );
}

type Col = { key: string; label: string; fmt: (n: number) => string };
type FlowTab = { id: string; label: string; lines: [string, string][]; chartLabel: string; chartFmt: (n: number) => string; tick: (n: number) => string; cols: Col[]; rows: Row[] | undefined; dateKey: string; loading: boolean };

const cnt = (n: number) => `${num(n)}건`;

/** 기간별 표: 최근 3일(오늘 표시) · 최근 7일 평균·합계 · 최근 30일 평균·합계 (날짜는 최신이 위) */
function PeriodTable({ tab, today }: { tab: FlowTab; today: string }) {
  const days = tab.rows ?? [];
  const at = (i: number) => days[days.length - 1 - i];
  const total = (n: number) => {
    const t: Row = {};
    for (const d of days.slice(-n)) for (const c of tab.cols) t[c.key] = n0(t[c.key]) + n0(d[c.key]);
    return t;
  };
  const avg = (r: Row, n: number) => Object.fromEntries(tab.cols.map((c) => [c.key, Math.round(n0(r[c.key]) / n)]));
  const t7 = total(7), t30 = total(30);
  const line = (name: string, r: Row | undefined, cls?: string, mark?: boolean) => (
    <tr key={name} className={cls}>
      <td className={table.nowrap}>{name}{mark && <span className={table.badge}> 오늘</span>}</td>
      {tab.cols.map((c) => <td key={c.key} className={table.num}>{r ? c.fmt(n0(r[c.key])) : "-"}</td>)}
    </tr>
  );
  return (
    <details><summary>표로 보기</summary><div className={table.wrap}>
      <table className={table.table}>
        <thead><tr><th>기간</th>{tab.cols.map((c) => <th key={c.key} className={table.num}>{c.label}</th>)}</tr></thead>
        <tbody>
          {[0, 1, 2].map((i) => {
            const r = at(i);
            const d = r ? String(r[tab.dateKey]) : "";
            return line(d ? d.slice(5).replace("-", "월 ") + "일" : "-", r, d === today ? h.today : undefined, d === today);
          })}
          {line("최근 7일 평균", avg(t7, 7), h.firstSummary)}
          {line("최근 7일 합계", t7)}
          {line("최근 30일 평균", avg(t30, 30))}
          {line("최근 30일 합계", t30)}
        </tbody>
      </table>
    </div></details>
  );
}

/** 현황: 일별 매출 · 주문 처리 · 회원 가입 탭 (권한 있는 탭만, IM-940 B) */
function FlowPanel({ me }: { me: Me }) {
  const today = daysAgo(0);
  const q30 = new URLSearchParams({ from: daysAgo(29), to: today });
  const sales = useQuery({ queryKey: ["homeSales", today], queryFn: () => fetchSales(q30), enabled: can(me, "SYS_STAT_SALES"), staleTime: 60_000 });
  const flow = useQuery({ queryKey: ["homeFlow", today], queryFn: () => fetchOrderFlow(30), enabled: can(me, "ORD_ORDER"), staleTime: 60_000 });
  const members = useQuery({ queryKey: ["homeMembers", today], queryFn: () => fetchMembers(q30), enabled: can(me, "SYS_STAT_MEMBER"), staleTime: 60_000 });
  const salesDays = sales.data ? byDate(sales.data, "salesDt", SALES_SUM_KEYS).map((d) => ({ ...d.total, salesDt: d.date })) : undefined;
  const memberDays = members.data ? byDate(members.data, "statDt", MEMBER_SUM_KEYS).map((d) => ({ ...d.total, statDt: d.date })) : undefined;
  const all: (FlowTab | null)[] = [
    can(me, "SYS_STAT_SALES") ? { id: "sales", label: "일별 매출 현황", lines: [["paidAmt", "결제 금액"], ["refundTotalAmt", "환불 금액"]], chartLabel: "최근 14일 결제·환불 금액 (원)", chartFmt: won, tick: shortWon, dateKey: "salesDt", rows: salesDays, loading: sales.isLoading,
      cols: [{ key: "paidOrderCnt", label: "결제 건", fmt: cnt }, { key: "paidAmt", label: "결제 금액", fmt: won }, { key: "refundRequestCompletedCnt", label: "환불 건", fmt: cnt },
        { key: "refundTotalAmt", label: "환불 금액", fmt: won }, { key: "netSalesAmt", label: "순매출", fmt: won }] } : null,
    can(me, "ORD_ORDER") ? { id: "orders", label: "주문 처리 현황", lines: [["paidOrderCnt", "결제 완료 주문"], ["shippedCnt", "창고 출발 출고"], ["deliveredItemCnt", "배송 완료 상품"], ["confirmedItemCnt", "구매 확정 상품"]],
      chartLabel: "최근 14일 주문 처리 (건)", chartFmt: cnt, tick: num, dateKey: "flowDt", rows: flow.data, loading: flow.isLoading,
      cols: [{ key: "paidOrderCnt", label: "결제 완료 주문", fmt: cnt }, { key: "shippedCnt", label: "창고 출발 출고", fmt: cnt },
        { key: "deliveredItemCnt", label: "배송 완료 상품", fmt: cnt }, { key: "confirmedItemCnt", label: "구매 확정 상품", fmt: cnt }] } : null,
    can(me, "SYS_STAT_MEMBER") ? { id: "members", label: "회원 가입 현황", lines: [["joinCnt", "가입"], ["withdrawalConfirmedCnt", "탈퇴 확정"], ["dormantConvertedCnt", "휴면 전환"]],
      chartLabel: "최근 14일 회원 (명)", chartFmt: (n) => `${num(n)}명`, tick: num, dateKey: "statDt", rows: memberDays, loading: members.isLoading,
      cols: [{ key: "joinCnt", label: "가입", fmt: (n) => `${num(n)}명` }, { key: "withdrawalConfirmedCnt", label: "탈퇴 확정", fmt: (n) => `${num(n)}명` },
        { key: "dormantConvertedCnt", label: "휴면 전환", fmt: (n) => `${num(n)}명` }] } : null,
  ];
  const list = all.filter((t): t is FlowTab => t !== null);
  const [sel, setSel] = useState<string | null>(null);
  if (list.length === 0) return null;
  const tab = list.find((t) => t.id === sel) ?? list[0];
  const current = tab.id === "sales" ? sales : tab.id === "orders" ? flow : members;
  return (
    <section className={page.card} aria-label="현황">
      <div className={tabs.tabs} role="tablist" aria-label="현황">
        {list.map((t) => (
          <button key={t.id} type="button" role="tab" id={`flow-tab-${t.id}`} aria-selected={t.id === tab.id} aria-controls="flow-panel"
            className={`${tabs.tabButton} ${t.id === tab.id ? tabs.active : ""}`} onClick={() => setSel(t.id)}>
            {t.label}
          </button>
        ))}
      </div>
      <div id="flow-panel" role="tabpanel" aria-labelledby={`flow-tab-${tab.id}`}>
        {tab.loading && <Loading />}
        {current.error && <PanelFailed retry={current.refetch} />}
        {tab.rows && (
          <div className={h.flow}>
            <div className={h.charts}>
            {tab.id === "sales" ? <HistoryTrend height={160} title={tab.chartLabel} rows={tab.rows.slice(-14)} today={today} dateKey={tab.dateKey} fields={tab.lines} format={tab.chartFmt} tick={tab.tick} separate /> : <LineChart height={300} title={tab.chartLabel} format={tab.chartFmt} tick={tab.tick}
              labels={tab.rows.slice(-14).map((r) => String(r[tab.dateKey]).slice(5))}
              series={tab.lines.map(([k, name]) => ({ name, values: tab.rows!.slice(-14).map((r) => typeof r[k] === "number" ? r[k] as number : null) }))} />}
            {flow.data && flow.data.length > 0 && <BarChart showValues wrapLabels title="최근 집계일 처리량 · 독립 단위" format={num} bars={[
              { label: "결제 주문\n(건)", value: n0(flow.data.at(-1)?.paidOrderCnt) },
              { label: "출고\n(건)", value: n0(flow.data.at(-1)?.shippedCnt) },
              { label: "배송 상품\n(개)", value: n0(flow.data.at(-1)?.deliveredItemCnt) },
              { label: "확정 상품\n(개)", value: n0(flow.data.at(-1)?.confirmedItemCnt) },
            ]} />}
            </div>
            <p className={page.muted}>오늘은 진행 중입니다. 처리량은 주문·출고·상품의 개별 집계로 단계 전환율이 아닙니다. {flow.data?.at(-1)?.flowDt as string}</p>
            <PeriodTable tab={tab} today={today} />
          </div>
        )}
      </div>
    </section>
  );
}

/** 오른쪽 칸 (IM-941 A): 내 정보 · 공급 기한 · 출고 정체 · 최근 실패 배치 · 최근 발송 실패 (바로가기는 IM-947로 뺌) */
function SidePanel({ me, roleNms }: { me: Me; roleNms: string | null | undefined }) {
  const supply = useQuery({ queryKey: ["supplyDeadlines", "summary"], queryFn: () => fetchSupplyDeadlines(new URLSearchParams({ size: "1" })), enabled: can(me, "ORD_ORDER"), staleTime: 60_000 });
  const stall = useQuery({ queryKey: ["shipmentStallCounts"], queryFn: fetchStallCounts, enabled: can(me, "DLV_SHIPMENT"), staleTime: 60_000 });
  const jobs = useQuery({ queryKey: ["homeBatchJobs"], queryFn: fetchJobs, enabled: can(me, "SYS_BATCH"), staleTime: 60_000 });
  const runs = useQuery({ queryKey: ["homeFailedRuns"], queryFn: () => fetchRuns(new URLSearchParams({ status: "FAILED", size: "5" })), enabled: can(me, "SYS_BATCH"), staleTime: 60_000 });
  const sends = useQuery({ queryKey: ["homeFailedSends"], queryFn: fetchFailedSends, enabled: can(me, "SYS_NOTIFICATION"), staleTime: 60_000 });
  const scopes = me.warehouseScopes.includes(-1) ? "전체 창고" : me.warehouseScopes.map((w) => WAREHOUSE[w] ?? `창고 ${w}`).join(", ") || "없음";
  return (
    <aside className={h.side} aria-label="보조 정보">
      <SectionCard title="내 정보">
        <ul className={h.sideList}>
          <li>{me.adminNm} <small>{me.loginId}</small></li>
          <li>역할 <small>{roleNms || "-"}</small></li>
          <li>담당 창고 <small>{scopes}</small></li>
        </ul>
      </SectionCard>
      {[supply, stall, runs, sends].map((query, i) => query.error && (
        <SectionCard key={i} title={["공급 기한", "출고 정체", "최근 실패 배치", "최근 발송 실패"][i]}><PanelFailed retry={query.refetch} /></SectionCard>
      ))}
      {supply.data && (
        <SectionCard title="공급 기한" tools={<Link className={form.textLink} to="/orders/supply-deadlines">목록</Link>}>
          <ul className={h.sideList}>
            <li>기한 지남 {num(supply.data.overdueCnt)} · 오늘 {num(supply.data.dueTodayCnt)} <small>법정 공급 기한 (결제 완료 + 3영업일), {supply.data.baseDt} 기준</small></li>
            <li>다음 영업일 재고 입고 대기 {num(supply.data.upcomingCnt)}</li>
          </ul>
        </SectionCard>
      )}
      {stall.data && (
        <SectionCard title="출고 정체">
          <ul className={h.sideList}>
            <li>
              {!stall.data.cutoff.shipmentWorkDay ? "오늘은 출고 쉬는 날" : !stall.data.cutoff.passed ? `당일 출고 ${stall.data.cutoff.time} 마감 전`
                : <Link to="/shipments?cutoffMissed=true&sort=DUE">당일 마감 넘김 {num(stall.data.cutoffMissedCnt)}건</Link>}
              {" "}<small>{stall.data.cutoff.shipmentWorkDay ? `${stall.data.cutoff.time}까지 결제한 오늘 출고분` : "영업일 달력 기준"}</small>
            </li>
            <li><Link to="/shipments?dueSoon=true">출고 기한 임박 ({stall.data.dueSoonHours}시간)</Link></li>
            <li><Link to="/shipments?cancelStalled=true&sort=DUE">출발 전 취소 확인 지연 {num(stall.data.cancelStalledCnt)}건</Link> <small>요청 후 {stall.data.cancelStalledHours}시간</small></li>
            <li><Link to="/shipments?dispatchStalled=true&sort=DUE">출발 대기 정체 {num(stall.data.dispatchStalledCnt)}건</Link> <small>{stall.data.dispatchStalledHours}시간</small></li>
            <li><Link to="/shipments?missingOpen=true">못 받은 수량 처리 대기 {num(stall.data.missingOpenCnt)}건</Link> <small>재발송이나 환불을 정하지 않음</small></li>
          </ul>
        </SectionCard>
      )}
      {runs.data && (
        <SectionCard title="최근 실패한 배치" tools={<Link className={form.textLink} to="/batches/runs?status=FAILED">목록</Link>}>
          <ul className={h.sideList}>
            {runs.data.items.length === 0 && <li className={page.muted}>없습니다.</li>}
            {runs.data.items.map((r) => (
              <li key={r.batchRunId}><Link to={`/batches/runs/${r.batchRunId}`}>{jobs.data?.find(j => j.jobCd === r.jobCd)?.jobNm ?? (r.jobCd === "ORD_PAYMENT_EXPIRY" ? "미결제 주문 만료 처리" : "배치 작업")} <small>({r.jobCd})</small></Link> <small>{shortDateTime(r.startedAt)}</small></li>
            ))}
          </ul>
        </SectionCard>
      )}
      {sends.data && (
        <SectionCard title={`최근 ${sends.data.days}일 발송 실패 ${num(sends.data.totalCnt)}건`} tools={<Link className={form.textLink} to="/notifications">발송 조회</Link>}>
          <ul className={h.sideList}>
            {sends.data.items.length === 0 && <li className={page.muted}>없습니다.</li>}
            {sends.data.items.map((s) => (
              <li key={String(s.NOTIFICATION_SEND_ID)}>
                {label(NOTIFICATION_TYPE, s.NOTIFICATION_TYPE_CD) || String(s.NOTIFICATION_TYPE_CD)}
                <small>{label(NOTIFICATION_CHANNEL, s.NOTIFICATION_CHANNEL_CD)} · {label(NOTIFICATION_FAILURE_REASON, s.FAILURE_REASON_CD) || "-"} · {shortDateTime(s.CREATED_AT)}</small>
              </li>
            ))}
          </ul>
        </SectionCard>
      )}
    </aside>
  );
}

export function HomeTab({ me, statCards }: { me: Me; statCards: React.ReactNode }) {
  const todo = useQuery({ queryKey: ["homeTodo"], queryFn: fetchTodo, staleTime: 60_000 });
  return (
    <div className={h.fit}>
      {statCards}
      <FlowPanel me={me} />
      <div className={h.grid}>
        <div className={h.main}>
          <TodoPanel />
        </div>
        <SidePanel me={me} roleNms={todo.data?.roleNms} />
      </div>
    </div>
  );
}
