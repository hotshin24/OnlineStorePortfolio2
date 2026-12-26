import styles from "./OpsCenter.module.css";
import { ScrollTable } from "../../components/ui/ScrollTable";
import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { AiRunBadge } from "../../components/ai/AiRunBadge";
import { BriefLanes } from "../../components/ai/BriefLanes";
import { ServiceIcon } from "../../components/ai/ServiceIcon";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { ColorKpi } from "../../components/ui/ColorKpi";
import { Panel, PanelEmpty, PanelNote } from "../../components/ui/Panel";
import { RankTable } from "../../components/ui/RankTable";
import { label } from "../../config/codes";
import { AI_AGENT, AI_FAILURE, usd } from "../../lib/aiAdmin";
import { num, shortDateTime } from "../../lib/format";
import { clock, fetchOpsAi, fetchOpsRun, gap, ms, notJoined, type OpsRun, type OpsToday } from "../../lib/opsCenter";
import { CostGauge, StatusDonut } from "../ai/center/Charts";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
import center from "../ai/center/Center.module.css";
import { every, OpsFrame, RefreshLine, Unread } from "./OpsFrame";

// AI 실행 관제: 지금 진행 중인 실행과 오늘의 합계, 최근 종료된 실행. 기간 합계는 통합 대시보드와 모델·비용에 있다.
const SECONDS = 2;
const of = (max: number) => (n: number) => `${num(n)} / ${num(max)}`;

export function AiOpsPage() {
  const [paused, setPaused] = useState(false);
  const q = useQuery({ queryKey: ["ops", "ai"], queryFn: fetchOpsAi, refetchInterval: every(SECONDS, paused) });
  const d = q.data, runs = d?.runs.value, today = d?.today.value;
  return (
    <OpsFrame q={q} ai>
      {d && (
        <div className={center.page}>
          <RefreshLine seconds={SECONDS} asked={clock(d.respondedAt)} measured={`실행 목록 ${clock(d.runs.readAt)} 기준 · 오늘 합계 ${clock(d.today.readAt)} 기준`} stale={d.runs.stale || d.today.stale} error={!!q.error}
            note="오늘 합계는 최대 10초 간격으로 갱신" paused={paused} onPause={() => setPaused(!paused)} />
          {!d.enabled && <p className={form.notice} role="note">AI 모델이 비활성화되어 신규 실행을 받지 않습니다.</p>}
          <ColorKpi label="현재 처리 현황 (이 서버)" items={[
            { key: "run", color: "blue", name: "처리 중인 실행", value: d.engine.running, format: of(d.engine.runningMax), sub: "현재 / 동시 처리 한도", icon: <ServiceIcon name="sales" /> },
            { key: "wait", color: "purple", name: "대기 중인 실행", value: runs ? runs.active.filter((r) => r.status === "ACCEPTED").length : undefined, unit: "건", sub: runs ? "처리 순서 대기" : "불러오지 못함", icon: <ServiceIcon name="doc" /> },
            { key: "model", color: "green", name: "모델 동시 호출", value: d.engine.modelCalls, format: of(d.engine.modelCallsMax), sub: "현재 / 한도", icon: <ServiceIcon name="chief" /> },
            { key: "db", color: "amber", name: "DB 동시 조회", value: d.engine.dbAccesses, format: of(d.engine.dbAccessesMax), sub: "현재 / 한도", icon: <ServiceIcon name="stock" /> },
          ]} />
          {runs && <Meeting runs={[...runs.active, ...runs.ended]} />}
          <Panel title="현재 진행 중인 실행" sub="대기 포함">{runs ? <Active runs={runs.active} now={d.runs.readAt ?? d.respondedAt} /> : <Unread />}</Panel>
          <div className={center.grid2}>
            <Panel title="오늘의 실행 결과" sub="집계 중">{today ? <Results t={today} /> : <Unread />}</Panel>
            <Panel title="오늘의 비용" sub="집계 중" to="/ai/usage" link="모델·비용">{today ? <Cost t={today} /> : <Unread />}</Panel>
          </div>
          <div className={center.grid2}>
            <Panel title="오늘의 사용량">{today ? <Used t={today} /> : <Unread />}</Panel>
            <Panel title="오늘의 실패 원인" to="/ai/runs?status=FAILED" link="실패한 실행">{today ? <Why t={today} /> : <Unread />}</Panel>
          </div>
          <Panel title="최근 종료된 실행" sub="최근 24시간, 최대 20건" to="/ai/runs" link="실행 이력">{runs ? <Ended runs={runs.ended} /> : <Unread />}</Panel>
        </div>
      )}
    </OpsFrame>
  );
}

/** 첫 화면의 병렬 실행 (AI관제-2 A): 진행 중인 회의, 없으면 최근 24시간의 마지막 회의. 기록이 없으면 그리지 않고 없다고 적는다 */
function Meeting({ runs }: { runs: OpsRun[] }) {
  const last = runs.find((r) => r.agentCd === "OPERATIONS_MEETING" && !r.parentRunNo);
  const q = useQuery({ queryKey: ["ops", "run", last?.runNo], queryFn: () => fetchOpsRun(last!.runNo), enabled: !!last, refetchInterval: (s) => (s.state.data?.value?.run.endedAt ? false : SECONDS * 1000) });
  const v = q.data?.value;
  return (
    <Panel className={styles.primary} title="멀티에이전트 실행 현황" q={last ? q : undefined} to={last && `/ops-center/ai/${encodeURIComponent(last.runNo)}`} link="실행 상세"
      sub={v && <>{v.run.endedAt ? "최근 운영 회의" : <b className={center.live}>진행 중</b>} · {clock(v.run.acceptedAt)} 접수 · {v.run.fake ? "테스트 모델" : "실제 모델"}</>}>
      {!last ? <PanelEmpty>최근 24시간 동안 진행된 운영 회의가 없습니다.</PanelEmpty> : v ? <BriefLanes tree={v} readAt={q.data!.readAt} dense large /> : <Unread />}
    </Panel>
  );
}

const RunLink = ({ r }: { r: OpsRun }) => <Link to={`/ops-center/ai/${encodeURIComponent(r.runNo)}`} title={r.runNo}>{r.runNo.slice(0, 8)}</Link>;

/** 하위 실행은 상위 실행 바로 아래. 상위가 목록에 없으면 제 자리에 */
function Active({ runs, now }: { runs: OpsRun[]; now: string }) {
  const nos = new Set(runs.map((r) => r.runNo));
  const rows = runs.filter((r) => !r.parentRunNo || !nos.has(r.parentRunNo)).flatMap((t) => [t, ...runs.filter((r) => r.parentRunNo === t.runNo)]);
  if (rows.length === 0) return <PanelEmpty>현재 진행 중인 실행이 없습니다.</PanelEmpty>;
  return (
    <ScrollTable label="현재 진행 중인 실행">
      <table className={table.table}>
        <thead><tr><th scope="col">실행 번호</th><th scope="col">서비스</th><th scope="col">상태</th><th scope="col">접수</th><th scope="col" className={table.num}>경과 시간</th><th scope="col" className={table.num}>예약 비용</th></tr></thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.runNo}>
              <td className={table.nowrap}>{r.parentRunNo && "└ "}<RunLink r={r} />{r.parentRunNo && <div className={center.guess}>하위 실행 {r.childSn} · 상위 {r.parentRunNo.slice(0, 8)}</div>}</td>
              <td className={table.nowrap}>{label(AI_AGENT, r.agentCd)}</td>
              <td><AiRunBadge status={r.status} failure={null} fake={r.fake} />{r.cancelRequestedAt && <span className={table.badge}>취소 요청됨</span>}{r.overdue && <span className={table.badgeStrong}>제한 시간 초과</span>}</td>
              <td className={table.nowrap}>{shortDateTime(r.acceptedAt)}</td>
              <td className={table.num}>{ms(Math.max(0, gap(r.acceptedAt, now)))}</td>
              <td className={table.num}>{r.parentRunNo && r.expectedUsd === 0 ? "상위 실행에 포함" : usd(r.expectedUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </ScrollTable>
  );
}

function Results({ t }: { t: OpsToday }) {
  const cnt = (s: string, test = false) => t.statuses.filter((x) => x.test === test && x.status === s).reduce((a, x) => a + x.cnt, 0);
  const tested = t.statuses.filter((x) => x.test).reduce((a, x) => a + x.cnt, 0), out = t.notJoined.reduce((a, x) => a + x.cnt, 0);
  const parts = [{ key: "ok", label: "성공", value: cnt("SUCCEEDED") }, { key: "part", label: "부분 성공", value: cnt("PARTIALLY_SUCCEEDED") }, { key: "fail", label: "실패", value: cnt("FAILED") }, { key: "cancel", label: "취소", value: cnt("CANCELED") }, { key: "active", label: "진행 중", value: cnt("RUNNING") + cnt("ACCEPTED") }];
  const total = parts.reduce((a, p) => a + p.value, 0);
  return (
    <>
      {total === 0 ? <PanelEmpty>오늘 실행 기록이 없습니다.</PanelEmpty> : (
        <div className={center.split}>
          <StatusDonut total={total} parts={parts} />
          <dl className={center.legend} aria-label="오늘의 실행 결과">{parts.map((p) => <div key={p.key}><dt><i className={center[`k-${p.key}`]} />{p.label}</dt><dd>{num(p.value)}건</dd></div>)}</dl>
        </div>
      )}
      {out > 0 && <PanelNote>회의에 참여하지 않은 에이전트 {num(out)}건 ({t.notJoined.map((x) => `${notJoined(x.failureCd)} ${num(x.cnt)}`).join(", ")}). AI를 호출하지 않아 결과에 포함하지 않습니다.</PanelNote>}
      {tested > 0 && <PanelNote>가상 고객 시험 {num(tested)}명은 결과에서 제외하고 비용과 사용량에는 포함합니다. 성공 {cnt("SUCCEEDED", true)}, 부분 성공 {cnt("PARTIALLY_SUCCEEDED", true)}, 실패 {cnt("FAILED", true)}, 취소 {cnt("CANCELED", true)}.</PanelNote>}
      <PanelNote>성공은 실행이 정상 종료되었음을 뜻하며, 답변의 정확도를 보증하지 않습니다. 운영 회의 1회는 1건으로 집계합니다.</PanelNote>
    </>
  );
}

function Cost({ t }: { t: OpsToday }) {
  return (
    <>
      <CostGauge used={t.settledUsd} reserved={t.reservedUsd} limit={t.limitUsd} />
      <dl className={center.costs} aria-label="오늘의 비용">
        <div><dt>사용 금액 (실제와 추정)</dt><dd>{usd(t.settledUsd)}</dd></div><div><dt><i className={center.hold} />예약 비용</dt><dd>{usd(t.reservedUsd)}</dd></div><div><dt>하루 한도</dt><dd>{usd(t.limitUsd)}</dd></div><div><dt>잔여 한도</dt><dd>{usd(t.remainingUsd)}</dd></div>
      </dl>
      <PanelNote>테스트 모델의 계산 금액이 포함됩니다. 실제 모델과의 구분은 모델·비용에서 확인하세요.</PanelNote>
    </>
  );
}

function Used({ t }: { t: OpsToday }) {
  return <KpiGrid colored label="오늘의 사용량" items={[
    { key: "calls", label: "모델 호출", value: t.calls.modelCallCnt, unit: "회", sub: `재시도 ${num(t.calls.retryCnt)} · 실패 ${num(t.calls.failedCallCnt)}` },
    { key: "in", label: "입력 토큰", value: t.calls.inputTokens },
    { key: "out", label: "출력 토큰", value: t.calls.outputTokens },
    { key: "wait", label: "최대 호출 대기 시간", value: t.calls.maxPermitWaitMs, format: ms, empty: "호출 없음" },
  ]} />;
}

function Why({ t }: { t: OpsToday }) {
  const why = t.statuses.filter((x) => !x.test && x.failureCd && x.status !== "SUCCEEDED").reduce((m, x) => m.set(x.failureCd!, (m.get(x.failureCd!) ?? 0) + x.cnt), new Map<string, number>());
  if (why.size === 0) return <PanelEmpty>오늘 실패한 실행이 없습니다.</PanelEmpty>;
  return <RankTable label="오늘의 실패 원인" valueLabel="건수" format={num} empty="" rows={[...why].sort((a, b) => b[1] - a[1]).map(([k, v]) => ({ key: k, name: label(AI_FAILURE, k), value: v }))} />;
}

function Ended({ runs }: { runs: OpsRun[] }) {
  if (runs.length === 0) return <PanelEmpty>최근 24시간 동안 종료된 실행이 없습니다.</PanelEmpty>;
  return (
    <ScrollTable label="최근 종료된 실행">
      <table className={table.table}>
        <thead><tr><th scope="col">실행 번호</th><th scope="col">서비스</th><th scope="col">결과</th><th scope="col">접수</th><th scope="col" className={table.num}>실행 시간</th><th scope="col" className={table.num}>비용</th></tr></thead>
        <tbody>
          {runs.map((r) => (
            <tr key={r.runNo}>
              <td className={table.nowrap}><RunLink r={r} /></td>
              <td className={table.nowrap}>{label(AI_AGENT, r.agentCd)}</td>
              <td><AiRunBadge status={r.status} failure={r.failureCd ? { code: r.failureCd } : null} fake={r.fake} /></td>
              <td className={table.nowrap}>{shortDateTime(r.acceptedAt)}</td>
              <td className={table.num}>{r.startedAt && r.endedAt ? ms(gap(r.startedAt, r.endedAt)) : "시작 전 종료"}</td>
              <td className={table.num}>{usd(r.actualUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </ScrollTable>
  );
}
