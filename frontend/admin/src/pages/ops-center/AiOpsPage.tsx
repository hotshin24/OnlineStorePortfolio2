import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link } from "react-router";
import { AiRunBadge } from "../../components/ai/AiRunBadge";
import { BriefLanes } from "../../components/ai/BriefLanes";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { RankTable } from "../../components/ui/RankTable";
import { label } from "../../config/codes";
import { AI_AGENT, AI_FAILURE, usd } from "../../lib/aiAdmin";
import { num, shortDateTime } from "../../lib/format";
import { clock, fetchOpsAi, fetchOpsRun, gap, ms, notJoined, type OpsRun, type OpsToday } from "../../lib/opsCenter";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { every, OpsFrame, RefreshLine, Unread } from "./OpsFrame";

// 관제센터 AI 탭: 지금 도는 실행, 오늘 합계, 방금 끝난 실행. 기간 합계는 사용량 화면에 있다.
const SECONDS = 2;
const of = (max: number) => (n: number) => `${num(n)} / ${num(max)}`;

export function AiOpsPage() {
  const [paused, setPaused] = useState(false);
  const q = useQuery({ queryKey: ["ops", "ai"], queryFn: fetchOpsAi, refetchInterval: every(SECONDS, paused) });
  const d = q.data, runs = d?.runs.value;
  return (
    <OpsFrame q={q} ai>
      {d && (
        <>
          <RefreshLine seconds={SECONDS} asked={clock(d.respondedAt)} measured={`실행 목록을 읽은 때 ${clock(d.runs.readAt)} · 오늘 합계를 읽은 때 ${clock(d.today.readAt)}`} stale={d.runs.stale || d.today.stale} error={!!q.error}
            note="목록은 2초, 합계는 10초까지 같은 값을 함께 씁니다" paused={paused} onPause={() => setPaused(!paused)} />
          {!d.enabled && <p className={form.notice} role="note">AI 모델이 꺼져 있습니다. 새 실행은 받지 않습니다.</p>}
          {runs && <Meeting runs={[...runs.active, ...runs.ended]} />}
          <section className={page.block} aria-labelledby="ai-now">
            <h2 id="ai-now">지금 (이 서버)</h2>
            <KpiGrid label="지금 쓰는 자리" items={[
              { key: "run", label: "도는 실행", value: d.engine.running, format: of(d.engine.runningMax) },
              { key: "wait", label: "기다리는 실행", value: runs ? runs.active.filter((r) => r.status === "ACCEPTED").length : null, empty: "읽지 못함" },
              { key: "model", label: "모델 호출", value: d.engine.modelCalls, format: of(d.engine.modelCallsMax) },
              { key: "db", label: "AI의 DB 조회", value: d.engine.dbAccesses, format: of(d.engine.dbAccessesMax) },
            ]} />
          </section>
          <section className={page.block} aria-labelledby="ai-active">
            <h2 id="ai-active">현재 진행 중인 실행</h2>
            {runs ? <Active runs={runs.active} now={d.runs.readAt ?? d.respondedAt} /> : <Unread />}
          </section>
          <section className={page.block} aria-labelledby="ai-today">
            <h2 id="ai-today">오늘</h2>
            {d.today.value ? <Today t={d.today.value} /> : <Unread />}
          </section>
          <section className={page.block} aria-labelledby="ai-ended">
            <h2 id="ai-ended">방금 끝난 실행 (최근 하루, 20건까지)</h2>
            {runs ? <Ended runs={runs.ended} /> : <Unread />}
          </section>
        </>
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
    <section className={`${page.card} ${page.block}`} aria-labelledby="ai-lanes">
      <h2 id="ai-lanes">멀티에이전트 실행 현황</h2>
      {!last ? <p className={page.muted}>최근 24시간 동안 진행된 운영 회의가 없습니다.</p> : v ? (
        <>
          <p className={page.muted}>{v.run.endedAt ? "최근 운영 회의" : "진행 중인 운영 회의"} · {clock(v.run.acceptedAt)} 접수 · {v.run.fake ? "테스트 모델" : "실제 모델"} · <Link to={`/ops-center/ai/${encodeURIComponent(last.runNo)}`}>실행 상세 ›</Link></p>
          <BriefLanes tree={v} readAt={q.data!.readAt ?? v.run.acceptedAt} dense />
        </>
      ) : q.isPending ? <p className={page.muted}>불러오는 중…</p> : <Unread />}
    </section>
  );
}

const RunLink = ({ r }: { r: OpsRun }) => <Link to={`/ops-center/ai/${encodeURIComponent(r.runNo)}`} title={r.runNo}>{r.runNo.slice(0, 8)}</Link>;

/** 자식은 부모 바로 아래. 부모가 목록에 없으면 제 자리에 */
function Active({ runs, now }: { runs: OpsRun[]; now: string }) {
  const nos = new Set(runs.map((r) => r.runNo));
  const tops = runs.filter((r) => !r.parentRunNo || !nos.has(r.parentRunNo));
  const rows = tops.flatMap((t) => [t, ...runs.filter((r) => r.parentRunNo === t.runNo)]);
  return (
    <div className={table.wrap} role="group" aria-label="실행 중과 대기" tabIndex={0}>
      <table className={table.table}>
        <thead><tr><th scope="col">실행 번호</th><th scope="col">도우미</th><th scope="col">상태</th><th scope="col">접수</th><th scope="col" className={table.num}>접수 뒤</th><th scope="col" className={table.num}>예약 비용</th></tr></thead>
        <tbody>
          {rows.length === 0 && <tr><td colSpan={6} className={table.empty}>지금 도는 실행이 없습니다.</td></tr>}
          {rows.map((r) => (
            <tr key={r.runNo}>
              <td className={table.nowrap}>{r.parentRunNo && "└ "}<RunLink r={r} />{r.parentRunNo && <div className={page.muted}>자식 {r.childSn} · 부모 {r.parentRunNo.slice(0, 8)}</div>}</td>
              <td>{label(AI_AGENT, r.agentCd)}</td>
              <td><AiRunBadge status={r.status} failure={null} fake={r.fake} />{r.cancelRequestedAt && <span className={table.badge}>취소 요청됨</span>}{r.overdue && <span className={table.badgeStrong}>만료 지남</span>}</td>
              <td className={table.nowrap}>{shortDateTime(r.acceptedAt)}</td>
              <td className={table.num}>{ms(Math.max(0, gap(r.acceptedAt, now)))}</td>
              <td className={table.num}>{r.parentRunNo && r.expectedUsd === 0 ? "부모가 예약" : usd(r.expectedUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function Today({ t }: { t: OpsToday }) {
  const cnt = (s: string, test = false) => t.statuses.filter((x) => x.test === test && x.status === s).reduce((a, x) => a + x.cnt, 0);
  const tested = t.statuses.filter((x) => x.test).reduce((a, x) => a + x.cnt, 0);
  const why = t.statuses.filter((x) => !x.test && x.failureCd && x.status !== "SUCCEEDED").reduce((m, x) => m.set(x.failureCd!, (m.get(x.failureCd!) ?? 0) + x.cnt), new Map<string, number>());
  return (
    <>
      <KpiGrid label="오늘의 실행과 호출" items={[
        { key: "ok", label: "성공", value: cnt("SUCCEEDED") }, { key: "part", label: "부분 성공", value: cnt("PARTIALLY_SUCCEEDED") }, { key: "fail", label: "실패", value: cnt("FAILED") }, { key: "cancel", label: "취소", value: cnt("CANCELED") },
        { key: "out-of", label: "회의에 참여하지 못한 도우미", value: t.notJoined.reduce((a, x) => a + x.cnt, 0), sub: t.notJoined.map((x) => `${notJoined(x.failureCd)} ${num(x.cnt)}`).join(", ") || undefined },
        { key: "in", label: "입력 토큰", value: t.calls.inputTokens }, { key: "out", label: "출력 토큰", value: t.calls.outputTokens },
        { key: "call", label: "모델 호출", value: t.calls.modelCallCnt, sub: `재시도 ${num(t.calls.retryCnt)}, 실패 ${num(t.calls.failedCallCnt)}` },
        { key: "wait", label: "가장 오래 기다린 허가", value: t.calls.maxPermitWaitMs, format: ms, empty: "호출 없음" },
      ]} />
      {tested > 0 && <p className={form.small}>위 건수에 넣지 않은 가상 고객 시험 {num(tested)}명: 성공 {cnt("SUCCEEDED", true)}, 부분 성공 {cnt("PARTIALLY_SUCCEEDED", true)}, 실패 {cnt("FAILED", true)}, 취소 {cnt("CANCELED", true)}. 토큰과 비용에는 들어 있습니다.</p>}
      <p className={form.small}>성공은 실행이 끝까지 돌았다는 뜻이고, 답이 맞거나 일을 해냈다는 뜻은 아닙니다. 회의에 참여하지 못한 도우미는 AI를 부르지 않아 성공에도 실패에도 넣지 않습니다. 실행 수는 질문 하나를 1건으로 셉니다. 함께 돈 자식 실행의 호출, 토큰, 비용은 한 번씩만 합계에 들어 있습니다.</p>
      <div className={page.gapTop}>
        <KpiGrid label="오늘의 비용" items={[
          { key: "used", label: "쓴 비용", value: t.settledUsd, format: usd }, { key: "hold", label: "예약", value: t.reservedUsd, format: usd },
          { key: "limit", label: "하루 한도", value: t.limitUsd, format: usd }, { key: "left", label: "남은 한도", value: t.remainingUsd, format: usd },
        ]} />
      </div>
      <p className={form.small}><Link to="/ai/usage">기간별 사용량·비용 ›</Link></p>
      <div className={page.gapTop}>
        <RankTable label="오늘 실패한 까닭" valueLabel="건수" format={num} empty="오늘 실패한 실행이 없습니다." rows={[...why].sort((a, b) => b[1] - a[1]).map(([k, v]) => ({ key: k, name: label(AI_FAILURE, k), value: v }))} />
      </div>
    </>
  );
}

function Ended({ runs }: { runs: OpsRun[] }) {
  return (
    <div className={table.wrap} role="group" aria-label="방금 끝난 실행" tabIndex={0}>
      <table className={table.table}>
        <thead><tr><th scope="col">실행 번호</th><th scope="col">도우미</th><th scope="col">상태와 까닭</th><th scope="col">접수</th><th scope="col" className={table.num}>전체 실행 시간</th><th scope="col" className={table.num}>비용</th></tr></thead>
        <tbody>
          {runs.length === 0 && <tr><td colSpan={6} className={table.empty}>최근 하루에 끝난 실행이 없습니다.</td></tr>}
          {runs.map((r) => (
            <tr key={r.runNo}>
              <td className={table.nowrap}><RunLink r={r} /></td>
              <td>{label(AI_AGENT, r.agentCd)}</td>
              <td><AiRunBadge status={r.status} failure={r.failureCd ? { code: r.failureCd } : null} fake={r.fake} /></td>
              <td className={table.nowrap}>{shortDateTime(r.acceptedAt)}</td>
              <td className={table.num}>{r.startedAt && r.endedAt ? ms(gap(r.startedAt, r.endedAt)) : "시작 안 함"}</td>
              <td className={table.num}>{usd(r.actualUsd)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
