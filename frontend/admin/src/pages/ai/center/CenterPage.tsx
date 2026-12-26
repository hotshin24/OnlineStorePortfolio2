import { ScrollTable } from "../../../components/ui/ScrollTable";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { AiRunBadge } from "../../../components/ai/AiRunBadge";
import { BriefLanes } from "../../../components/ai/BriefLanes";
import { ServiceIcon } from "../../../components/ai/ServiceIcon";
import { KpiGrid } from "../../../components/ui/KpiGrid";
import { HBarChart } from "../../../components/ui/HBarChart";
import { ColorKpi, type ColorKpiItem } from "../../../components/ui/ColorKpi";
import { Panel, PanelEmpty, PanelFailed, PanelNote, StaleNote, type PanelQuery } from "../../../components/ui/Panel";
import type { ServiceIconName } from "../../../config/aiCenter";
import { label } from "../../../config/codes";
import { AGENT, useAgents } from "../../../lib/ai";
import { AI_AGENT, AI_BUDGET, fetchAiRuns, fetchAiUsage, fetchDaily, fetchServices, fetchTestRuns, modelNotice, usd } from "../../../lib/aiAdmin";
import { daysAgo, kstClock, num, shortDateTime } from "../../../lib/format";
import { canOps, clock, fetchOpsAi, fetchOpsRun, gap, ms } from "../../../lib/opsCenter";
import { useMe } from "../../../lib/session";
import table from "../../../components/ui/Table.module.css";
import { CallTrend, CostGauge, dayState, Meter, StatusDonut } from "./Charts";
import { Participants } from "./Participants";
import styles from "./Center.module.css";

// AI Control Center 통합 대시보드 (docs/dashboard-upgrade/center_trees.txt 2장, 사용자 지시 12-26).
// 숫자는 모두 서버가 준 것이다. 기록이 없으면 없다고 적고 예시 값이나 진행률을 만들지 않는다. 한 조회가 실패해도 다른 칸은 그대로 보인다.
const EVERY = 30_000;
const DAYS = 7;
type Q = PanelQuery;

export function CenterPage() {
  const { data: me } = useMe(), ops = canOps(me), meeting = useAgents().some((a) => a.agentCd === AGENT.MEETING);
  const from = daysAgo(DAYS - 1), to = daysAgo(0);
  const usage = useQuery({ queryKey: ["aiUsage", from, to], queryFn: () => fetchAiUsage(from, to), refetchInterval: EVERY });
  const today = useQuery({ queryKey: ["aiUsage", to, to], queryFn: () => fetchAiUsage(to, to), refetchInterval: EVERY });
  const daily = useQuery({ queryKey: ["aiDaily", from, to], queryFn: () => fetchDaily(from, to), refetchInterval: EVERY });
  const recent = useQuery({ queryKey: ["aiRuns", from, to, "recent"], queryFn: () => fetchAiRuns(from, to, { page: 1, size: 6 }), refetchInterval: EVERY });
  const tests = useQuery({ queryKey: ["aiTestRuns", "last"], queryFn: () => fetchTestRuns(1, 1) });
  const services = useQuery({ queryKey: ["aiServices"], queryFn: fetchServices, refetchInterval: EVERY });
  const now = useQuery({ queryKey: ["ops", "ai"], queryFn: fetchOpsAi, enabled: ops, refetchInterval: 5000 });
  const u = usage.data, r = u?.runs, total = r?.totalCnt ?? 0;
  // 실제 모델과 테스트 모델의 구분은 실행 전체를 센 일별 집계로만 말한다: 모델 호출 목록에는 호출 전에 끝난 실행이 없다
  const t = daily.data?.total, mix = t && t.real.runCnt + t.fake.runCnt > 0 ? (t.real.runCnt === 0 ? "모두 테스트 모델" : t.fake.runCnt === 0 ? "모두 실제 모델" : `실제 ${num(t.real.runCnt)} · 테스트 ${num(t.fake.runCnt)}`) : null;
  const notice = t && modelNotice([...(t.real.runCnt > 0 ? [false] : []), ...(t.fake.runCnt > 0 ? [true] : [])]);
  const active = now.data?.runs.value?.active.filter((x) => !x.parentRunNo).length;
  const tiles: { key: string; color: ColorKpiItem["color"]; name: string; value: number | undefined; icon: ServiceIconName; sub: string; to: string }[] = [
    { key: "all", color: "purple", name: "전체 실행", value: r?.totalCnt, icon: "chief", sub: mix ?? "최근 7일 접수 기준", to: "/ai/runs" },
    { key: "ok", color: "green", name: "성공", value: r?.succeededCnt, icon: "done", sub: "모든 단계 완료", to: "/ai/runs?status=SUCCEEDED" },
    { key: "part", color: "amber", name: "부분 성공", value: r?.partialCnt, icon: "check", sub: "일부 단계만 완료", to: "/ai/runs?status=PARTIALLY_SUCCEEDED" },
    { key: "fail", color: "orange", name: "실패", value: r?.failedCnt, icon: "label", sub: "오류 또는 한도 도달", to: "/ai/runs?status=FAILED" },
    { key: "cancel", color: "gray", name: "취소", value: r?.canceledCnt, icon: "doc", sub: "사용자 요청으로 중단", to: "/ai/runs?status=CANCELED" },
    { key: "active", color: "blue", name: "진행 중", value: r?.activeCnt, icon: "sales", sub: "대기 포함, 결과 집계 전", to: ops ? "/ops-center/ai" : "/ai/runs" },
  ];
  return (
    <div className={styles.page}>
      <section className={styles.band} aria-labelledby="ct-h">
        <div className={styles.head}>
          <div>
            <h1 id="ct-h">AI Control Center</h1>
            <p>쇼핑몰과 관리자 시스템의 AI 서비스를 한곳에서 운영하고 점검합니다.</p>
          </div>
          <div className={styles.go}>
            {meeting && <Link className={styles.primary} to="/ai/meeting"><ServiceIcon name="chief" />회의실 입장</Link>}
            {ops && <Link to="/ops-center/ai">현재 진행 중인 실행 {active === undefined ? "" : num(active)} ›</Link>}
          </div>
        </div>
        <ColorKpi label="최근 7일 실행 현황" items={tiles.filter((t) => !["part", "cancel"].includes(t.key)).map((t) => ({ ...t, unit: "건", icon: <ServiceIcon name={t.icon} />, sub: usage.error && !u ? "불러오지 못함" : t.sub }))} />
        <StaleNote q={usage} />
        <p className={styles.basis}>
          <span>집계 기간 {from} ~ {to} (오늘은 집계 중)</span>{u && <span>데이터베이스 {u.environmentNm ?? "이름 미설정"}</span>}<span>가상 고객 시험 포함</span>{usage.dataUpdatedAt > 0 && <span>{kstClock(usage.dataUpdatedAt)} 조회</span>}
          {services.data && <Link to="/ai/services">AI 서비스 운영 중 {num(services.data.services.filter((s) => s.running).length)} · 중지 {num(services.data.services.filter((s) => !s.running).length)}{services.error ? ` (${kstClock(services.dataUpdatedAt)} 조회 값, 갱신 실패)` : ""} ›</Link>}
        </p>
      </section>
      {notice && <p className={styles.notice} role="note">{notice}</p>}

      <div className={styles.grid}>
        {ops && <Together q={now} runs={now.data?.runs.value} meeting={meeting} />}
        <Panel title="실행 결과" sub="최근 7일" to="/ai/runs" link="실행 이력" q={usage} className={ops ? undefined : styles.wide}>
          {r && (total === 0 ? <PanelEmpty>최근 7일간 실행 기록이 없습니다.</PanelEmpty> : (
            <>
              <StatusDonut total={total} parts={[{ key: "ok", label: "성공", value: r.succeededCnt }, { key: "part", label: "부분 성공", value: r.partialCnt }, { key: "fail", label: "실패", value: r.failedCnt }, { key: "cancel", label: "취소", value: r.canceledCnt }, { key: "active", label: "진행 중", value: r.activeCnt }]} />
              <dl className={styles.legend}>
                {([["ok", "성공", r.succeededCnt], ["part", "부분 성공", r.partialCnt], ["fail", "실패", r.failedCnt], ["cancel", "취소", r.canceledCnt], ["active", "진행 중", r.activeCnt]] as const).map(([k, n, v]) => <div key={k}><dt><i className={styles[`k-${k}`]} />{n}</dt><dd>{num(v)}건</dd></div>)}
              </dl>
              <PanelNote>성공은 실행이 정상 종료되었음을 뜻하며, 답변의 정확도를 보증하지 않습니다.</PanelNote>
            </>
          ))}
        </Panel>

        <Panel title="일별 모델 호출 추이" sub={<><i className={styles.real} />실제 모델 <i className={styles.fake} />테스트 모델</>} to="/ai/usage" link="모델·비용" q={daily}>
          {daily.data === null ? <PanelEmpty>일별 집계를 제공하지 않는 서버입니다. 기간 합계는 모델·비용에서 확인하세요.</PanelEmpty>
            : daily.data && (daily.data.days.every((d) => d.real.modelCallCnt + d.fake.modelCallCnt === 0) ? <PanelEmpty>최근 7일간 모델 호출이 없습니다.</PanelEmpty> : (
              <>
                <CallTrend days={daily.data.days} openDt={daily.data.openDt} />
                <PanelNote>점선 테두리는 오늘 또는 진행 중인 실행이 남은 날로, 수치가 변경될 수 있습니다.</PanelNote>
                <details className={styles.table}>
                  <summary>표로 보기</summary>
                  <div className={table.wrap}><table className={table.table}>
                    <thead><tr><th scope="col">날짜</th><th scope="col" className={table.num}>실제 모델</th><th scope="col" className={table.num}>테스트 모델</th><th scope="col" className={table.num}>재시도</th></tr></thead>
                    <tbody>{daily.data.days.map((d) => <tr key={d.dt}><td className={table.nowrap}>{d.dt}{dayState(d, daily.data!.openDt) && <span className={table.badge}>{dayState(d, daily.data!.openDt)}</span>}</td><td className={table.num}>{num(d.real.modelCallCnt)}</td><td className={table.num}>{num(d.fake.modelCallCnt)}</td><td className={table.num}>{num(d.real.retryCnt + d.fake.retryCnt)}</td></tr>)}</tbody>
                  </table></div>
                </details>
              </>
            ))}
        </Panel>

        <Costs q={today} />

        <Panel title="최근 실행" to="/ai/runs" link="실행 이력" q={recent}>
          {recent.data && (recent.data.items.length === 0 ? <PanelEmpty>최근 7일간 실행 기록이 없습니다.</PanelEmpty> : (
            <ScrollTable label="최근 실행">
              <table className={table.table}>
                <thead><tr><th scope="col">접수</th><th scope="col">서비스</th><th scope="col">결과</th><th scope="col" className={table.num}>소요 시간</th><th scope="col" className={table.num}>모델 호출</th><th scope="col" className={table.num}>비용</th></tr></thead>
                <tbody>
                  {recent.data.items.map((x) => (
                    <tr key={x.runNo}>
                      <td className={table.nowrap}>{shortDateTime(x.acceptedAt)}</td>
                      <td className={table.nowrap}>{ops ? <Link to={`/ops-center/ai/${encodeURIComponent(x.runNo)}`}>{label(AI_AGENT, x.agentCd)}</Link> : label(AI_AGENT, x.agentCd)}</td>
                      <td><AiRunBadge status={x.status} failure={x.failure} fake={x.fake} /></td>
                      <td className={table.num}>{x.finishedAt ? ms(gap(x.acceptedAt, x.finishedAt)) : "진행 중"}</td><td className={table.num}>{num(x.modelCallCnt)}</td><td className={table.num}>{usd(x.actualUsd + x.estimatedUsd)}{x.estimatedUsd > 0 && <small className={styles.guess}>추정 포함</small>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </ScrollTable>
          ))}
          {!!recent.data?.items.length && <PanelNote>소요 시간은 접수부터 종료까지이며 대기 시간을 포함합니다.</PanelNote>}
        </Panel>

        <Panel title="서비스별 실행 비중" sub="최근 7일" to="/ai/services" link="AI 서비스" q={usage}>
          {u && (u.agents.every((a) => a.runCnt === 0) ? <PanelEmpty>최근 7일간 실행 기록이 없습니다.</PanelEmpty> : <Share agents={u.agents} total={total} />)}
        </Panel>

        <Panel title="HACDS 참여 에이전트" sub="역할 구성은 조회만 가능합니다" to={meeting ? "/ai/meeting" : undefined} link="운영 회의실" className={styles.wide}><Participants /></Panel>

        <Panel title="품질 검증" sub={tests.data?.items[0] && `최근 시험 ${shortDateTime(tests.data.items[0].openedAt)}`} to="/ai/test-runs" link="검증 결과" q={tests} className={styles.wide}>
          {tests.data && (tests.data.items.length === 0 ? <PanelEmpty>이 데이터베이스에 가상 고객 시험 기록이 없습니다.</PanelEmpty> : tests.data.items.slice(0, 1).map((t) => (
            <div key={t.runNo}>
              <KpiGrid colored label="최근 품질 검증" items={[
                { key: "customers", label: "가상 고객", value: t.customerCnt, unit: "명" },
                { key: "passed", label: "통과", value: t.passedCnt, unit: "명" },
                { key: "limited", label: "한도 도달로 중단", value: t.limitedCnt, unit: "명" },
                { key: "defect", label: "결함 발견", value: t.defectCnt, unit: "명" },
              ]} />
              <PanelNote>사용 모델: {t.fake ? "테스트 모델" : "실제 모델"}. 최신 시험 기록의 결과이며 현재 운영 상태를 뜻하지 않습니다.</PanelNote>
            </div>
          )))}
        </Panel>
      </div>
    </div>
  );
}

/** 가장 최근의 운영 회의에서 에이전트가 동시에 일한 기록. 진행 중이면 2초마다 다시 읽는다. 기록이 없으면 그리지 않는다 */
function Together({ q, runs, meeting }: { q: Q; runs: { active: { runNo: string; agentCd: string; parentRunNo: string | null }[]; ended: { runNo: string; agentCd: string; parentRunNo: string | null }[] } | null | undefined; meeting: boolean }) {
  const last = [...(runs?.active ?? []), ...(runs?.ended ?? [])].find((x) => x.agentCd === AGENT.MEETING && !x.parentRunNo);
  const tree = useQuery({ queryKey: ["ops", "run", last?.runNo], queryFn: () => fetchOpsRun(last!.runNo), enabled: !!last, refetchInterval: (s) => (s.state.data?.value?.run.endedAt ? false : 2000) });
  const v = tree.data?.value, live = v && !v.run.endedAt;
  return (
    <Panel className={styles.timeline} title="멀티에이전트 실행 현황" q={last ? tree : q} to={last ? `/ops-center/ai/${encodeURIComponent(last.runNo)}` : undefined} link="실행 상세"
      sub={v && <>{live ? <b className={styles.live}>진행 중</b> : "최근 운영 회의"} · {clock(v.run.acceptedAt)} 접수 · {v.run.fake ? "테스트 모델" : "실제 모델"}</>}>
      {v ? <BriefLanes tree={v} readAt={tree.data!.readAt} dense large />
        : last || runs === null ? <PanelFailed retry={last ? tree.refetch : q.refetch} />
          : <PanelEmpty action={meeting && <Link className={styles.start} to="/ai/meeting">운영 회의 시작하기</Link>}>최근 24시간 동안 진행된 운영 회의가 없습니다. 회의를 시작하면 에이전트별 실행 구간이 실제 시간 기준으로 표시됩니다.</PanelEmpty>}
    </Panel>
  );
}

/** 오늘의 비용: 실제 모델의 확정과 추정, 예약, 테스트 모델의 계산 금액을 나눈다 */
function Costs({ q }: { q: Q & { data?: Awaited<ReturnType<typeof fetchAiUsage>> } }) {
  const u = q.data, all = u?.budgets.find((b) => b.code === "TOTAL"), sum = (fake: boolean, k: "actualUsd" | "estimatedUsd") => (u?.models ?? []).filter((m) => m.fake === fake).reduce((a, m) => a + m[k], 0);
  return (
    <Panel title="비용 및 예산" sub={u && `오늘 ${u.budgetDt} · 집계 중`} to="/ai/usage" link="모델·비용" q={q}>
      {u && !all && <PanelEmpty>오늘의 전체 예산 자료가 없어 비용과 사용률을 표시할 수 없습니다. 모델·비용에서 세부 집계를 확인하세요.</PanelEmpty>}
      {u && all && (
        <>
          <CostGauge used={all.actualUsd + all.estimatedUsd} reserved={all.reservedUsd} limit={all.limitUsd} />
          <dl className={styles.costs}>
            <div><dt>실제 비용</dt><dd>{usd(sum(false, "actualUsd"))}</dd></div><div><dt>추정 비용</dt><dd>{usd(sum(false, "estimatedUsd"))}</dd></div>
            <div><dt><i className={styles.hold} />예약 비용</dt><dd>{usd(all.reservedUsd)}</dd></div><div><dt>테스트 모델 비용</dt><dd>{usd(sum(true, "actualUsd") + sum(true, "estimatedUsd"))}</dd></div>
          </dl>
          <ul className={styles.budgets}>
            {u.budgets.map((b) => {
              const spent = b.actualUsd + b.estimatedUsd + b.reservedUsd;
              return <li key={b.code}><span>{label(AI_BUDGET, b.code)}{b.remainingUsd <= 0 && <b> 신규 실행 중단</b>}</span><Meter value={spent} max={b.limitUsd} label={`${label(AI_BUDGET, b.code)} 예산 ${usd(b.limitUsd)} 가운데 ${usd(spent)} 사용`} /><small>{usd(spent)} / {usd(b.limitUsd)}</small></li>;
            })}
          </ul>
          <PanelNote>테스트 모델 비용은 단가로 계산한 값이며 청구되지 않습니다. 하루 한도와 예산에는 테스트 모델 사용분도 포함됩니다.</PanelNote>
        </>
      )}
    </Panel>
  );
}

function Share({ agents, total }: { agents: { agentCd: string; runCnt: number }[]; total: number }) {
  const list = agents.filter((a) => a.runCnt > 0).sort((a, b) => b.runCnt - a.runCnt), top = list.slice(0, 6), rest = list.slice(6), pct = (n: number) => `${((n / Math.max(1, total)) * 100).toFixed(1)}%`;
  const bars = top.map((a) => ({ label: label(AI_AGENT, a.agentCd).replace(/^HACDS | \(고객\)$/g, ""), value: a.runCnt, note: pct(a.runCnt) }));
  const more = rest.reduce((a, x) => a + x.runCnt, 0);
  return (
    <>
      <HBarChart title="실행 건수와 비중" bars={more > 0 ? [...bars, { label: `기타 ${rest.length}개`, value: more, note: pct(more), other: true }] : bars} format={(n) => `${num(n)}건`} />
      <PanelNote>운영 회의 1회는 참여 에이전트 수와 관계없이 1건으로 집계합니다.</PanelNote>
    </>
  );
}
