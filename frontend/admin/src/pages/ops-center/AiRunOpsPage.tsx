import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { Link, useParams } from "react-router";
import { faceOf } from "../../config/meetingText";
import { OpsLanes } from "../ai/meeting/OpsLanes";
import { ServiceIcon } from "../../components/ai/ServiceIcon";
import { AiRunBadge } from "../../components/ai/AiRunBadge";
import { KpiGrid } from "../../components/ui/KpiGrid";
import { Loading } from "../../components/ui/Loading";
import { StatePage } from "../../components/ui/StatePage";
import { label } from "../../config/codes";
import { AI_AGENT, AI_BUDGET, AI_FAILURE, usd } from "../../lib/aiAdmin";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { clock, fetchOpsRun, gap, ms, notJoined, REJECTION, STOP, type Call, type RunNode } from "../../lib/opsCenter";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import panel from "../../components/ui/Panel.module.css";
import table from "../../components/ui/Table.module.css";
import { every, RefreshLine } from "./OpsFrame";

// 실행 한 건: 부모와 자식이 언제 무엇을 불렀는지. 질문·답의 글, 도구에 넘긴 값, 이용자는 API가 주지 않는다.
const SECONDS = 2;
/** 회의에 참여하지 못한 도우미는 실패가 아니라 "참여하지 않음"으로 보인다 */
const absent = (r: RunNode) => { const why = notJoined(r.failureCd); return why && `참여하지 않음 (${why})`; };
const callName = (c: Call) => (c.kind === "MODEL" ? `모델 ${c.turn}차례` : `도구 ${c.toolCd}`);

export function AiRunOpsPage() {
  const { runNo = "" } = useParams();
  const [paused, setPaused] = useState(false);
  const q = useQuery({
    queryKey: ["ops", "run", runNo], queryFn: () => fetchOpsRun(runNo),
    refetchInterval: (s) => {
      const v = s.state.data?.value;
      return v && [v.run, ...v.children].every((r) => r.endedAt) ? false : every(SECONDS, paused)(s);
    },
  });
  const back = <Link className={page.back} to="/ops-center/ai">← AI 실행 관제</Link>;
  if (isApiError(q.error) && q.error.status === 403) return <Forbidden />;
  if (isApiError(q.error) && q.error.status === 404) return <StatePage code="404" title="없는 AI 실행입니다" text="번호를 확인하세요. 보관 기간이 지난 기록은 지워집니다." actions={back} />;
  const v = q.data?.value;
  if (!q.data || !v) return <>{back}{q.error || q.data ? <p className={form.alert} role="alert">{q.error ? errorText(q.error) : "지금 읽을 수 없습니다. 기록이 없다는 뜻이 아닙니다."}</p> : <Loading />}</>;
  const { run, children, total } = v, all = [run, ...children], over = all.every((r) => r.endedAt), readAt = q.data.readAt ?? run.acceptedAt;
  const from = run.startedAt ?? run.acceptedAt;
  return (
    <>
      {back}
      <div className={page.head}>
        <h1 className={page.title}>{label(AI_AGENT, run.agentCd)} <AiRunBadge status={run.status} failure={run.failureCd ? { code: run.failureCd } : null} fake={run.fake} /></h1>
        <p className={page.sub}>실행 번호 {run.runNo} · {run.parentRunNo ? <>하위 실행 {run.childSn} (<Link to={`/ops-center/ai/${encodeURIComponent(run.parentRunNo)}`}>상위 실행 보기</Link>)</> : children.length > 0 ? `상위 실행, 하위 실행 ${children.length}개` : "단독 실행"}</p>
      </div>
      {over ? <p className={page.muted}>종료된 실행입니다. 기록 조회 {clock(readAt)}</p>
        : <RefreshLine seconds={SECONDS} measured={`기록 조회 ${clock(q.data.readAt)}`} stale={q.data.stale} error={!!q.error} note="진행 중에만 자동 갱신" paused={paused} onPause={() => setPaused(!paused)} />}
      {(v.turns?.length ?? 0) > 1 && (
        <section className={`${panel.card} ${page.block}`} aria-labelledby="run-turns">
          <h2 id="run-turns">후속 질문 회차</h2>
          <ol>
            {v.turns!.map((t, i) => (
              <li key={t.runNo} aria-current={t.runNo === run.runNo ? "true" : undefined}>
                {i + 1}회차 · {clock(t.acceptedAt)} · {t.childCnt > 0 && `하위 실행 ${t.childCnt}개 · `}{t.durationMs == null ? "진행 중" : ms(t.durationMs)} <AiRunBadge status={t.status} fake={t.fake} /> {t.runNo === run.runNo ? <b>현재 실행</b> : <Link to={`/ops-center/ai/${encodeURIComponent(t.runNo)}`}>실행 보기</Link>}
              </li>
            ))}
          </ol>
          <p className={form.small}>회차마다 자료를 새로 조회하며, 이전 회차에서는 질문과 답변의 요약만 전달됩니다.</p>
        </section>
      )}
      <section className={`${panel.card} ${page.block}`} aria-labelledby="run-time">
        <h2 id="run-time">실행 시간{children.length > 0 && " (상위 실행)"}</h2>
        <KpiGrid label="시간" items={[
          { key: "all", label: "전체 실행 시간", value: run.durationMs, format: ms, empty: run.startedAt ? "진행 중" : "시작 전", sub: `시작 전 대기 ${ms(run.queueMs)}` },
          { key: "model", label: "모델 호출 시간", value: run.times.modelMs, format: ms, sub: `${num(run.usage.modelCallCnt)}번` },
          { key: "tool", label: "도구 호출 시간", value: run.times.toolMs, format: ms, sub: `${num(run.usage.toolCallCnt)}번` },
          { key: "wait", label: "호출 대기 시간", value: run.times.permitWaitMs, format: ms, sub: "동시 호출 한도에 따른 대기" },
        ]} />
        <p className={form.small}>종료된 호출만 합산했습니다{run.times.openCallCnt > 0 && ` (진행 중 ${run.times.openCallCnt}개)`}. 호출이 동시에 진행되거나 저장·검사 시간이 포함되어 세 시간의 합과 전체 시간은 다를 수 있습니다.</p>
      </section>
      <section className={`${panel.card} ${page.block}`} aria-labelledby="run-cost">
        <h2 id="run-cost">사용량</h2>
        <KpiGrid label="사용량" items={[
          { key: "model", label: "모델 호출", value: total.modelCallCnt }, { key: "tool", label: "도구 호출", value: total.toolCallCnt },
          { key: "in", label: "입력 토큰", value: total.inputTokens }, { key: "out", label: "출력 토큰", value: total.outputTokens },
          { key: "cost", label: "비용", value: total.costUsd, format: usd, sub: all.some((r) => r.calls.some((c) => c.kind === "MODEL" && !c.usageVerified)) ? "추정 금액 포함" : undefined },
        ]} />
        {children.length > 0 && <p className={form.small}>상위 실행과 하위 실행의 호출을 중복 없이 합산했습니다. 상위 실행만: 모델 {num(run.usage.modelCallCnt)}번, {usd(run.usage.costUsd)}.</p>}
      </section>
      <section className={`${panel.card} ${page.block}`} aria-labelledby="run-line">
        <h2 id="run-line">에이전트별 호출 내역</h2>
        <div className={page.clip}><OpsLanes tree={v} readAt={readAt} labels={new Map()} icon={(cd) => <ServiceIcon name={faceOf(cd, cd).icon} />} /></div>
        {all.map((r, i) => (
          <details key={r.runNo} open={i === 0} className={page.gapTop}>
            <summary>{r === run ? (children.length > 0 ? "상위 실행" : "이 실행") : `하위 실행 ${r.childSn}`} · {label(AI_AGENT, r.agentCd)} · {absent(r) ?? `호출 ${r.calls.length}개 · ${usd(r.usage.costUsd)}`}</summary>
            <Calls r={r} from={from} />
          </details>
        ))}
        {children.length > 0 && <p className={form.small}>참여하지 않은 에이전트는 권한 또는 사용 가능한 설정이 없어 AI를 호출하지 않았습니다. 실패로 집계하지 않으며 비용도 발생하지 않습니다.</p>}
      </section>
      <section className={`${panel.card} ${page.block}`} aria-labelledby="run-info">
        <h2 id="run-info">실행 설정</h2>
        <dl className={table.dl}>
          <dt>모델</dt><dd>{run.modelNm ?? "-"}</dd><dt>설정 버전</dt><dd>{run.agentVer}</dd><dt>예산 구분</dt><dd>{label(AI_BUDGET, run.budgetCd)}</dd>
          <dt>접수</dt><dd>{clock(run.acceptedAt)}</dd><dt>시작</dt><dd>{clock(run.startedAt)}</dd><dt>종료</dt><dd>{clock(run.endedAt)}</dd>
        </dl>
        <p className={form.small}>질문과 답변 내용, 조회 조건, 이용자 정보는 표시하지 않습니다.</p>
      </section>
    </>
  );
}

function result(c: Call): string {
  if (!c.endedAt) return "진행 중";
  if (c.failureCd) return `${label(AI_FAILURE, c.failureCd)}${c.kind === "MODEL" && c.vendorResult ? ` (${c.vendorResult})` : ""}`;
  if (c.kind === "MODEL") return label(STOP, c.stopCd);
  return c.rejectionCd ? `거절: ${label(REJECTION, c.rejectionCd)}` : `${num(c.resultCnt)}건${c.truncated ? " (잘라서 보냄)" : ""}`;
}

function Calls({ r, from }: { r: RunNode; from: string }) {
  return (
    <div className={table.wrap} role="group" aria-label="호출 목록" tabIndex={0}>
      <table className={table.table}>
        <thead><tr><th scope="col">순서</th><th scope="col">호출 대상</th><th scope="col" className={table.num}>경과 시간</th><th scope="col" className={table.num}>호출 대기</th><th scope="col" className={table.num}>소요 시간</th><th scope="col" className={table.num}>토큰 (입력 / 출력)</th><th scope="col" className={table.num}>비용</th><th scope="col">결과</th></tr></thead>
        <tbody>
          {r.calls.length === 0 && <tr><td colSpan={8} className={table.empty}>호출 기록이 없습니다.</td></tr>}
          {r.calls.map((c) => (
            <tr key={`${c.kind}${c.sn}`}>
              <td>{c.sn}</td>
              <td>{callName(c)}{c.kind === "MODEL" && c.attempt > 1 && <span className={table.badge}>재시도</span>}{c.kind === "TOOL" && <div className={page.muted}>{[c.askedBySn == null ? "시스템 조회 (모델 요청 아님)" : `${c.askedBySn}번 모델 호출의 요청`, c.menuCd && `권한 확인 ${c.menuCd}`].filter(Boolean).join(" · ")}</div>}</td>
              <td className={table.num}>{ms(gap(from, c.startedAt))}</td>
              <td className={table.num}>{c.kind === "MODEL" ? ms(c.waitMs) : "-"}</td>
              <td className={table.num}>{c.durationMs == null ? "진행 중" : ms(c.kind === "MODEL" ? Math.max(0, c.durationMs - c.waitMs) : c.durationMs)}</td>
              <td className={table.num}>{c.kind === "MODEL" ? `${num(c.inputTokens)} / ${num(c.outputTokens)}` : "-"}</td>
              <td className={table.num}>{c.kind === "MODEL" ? <>{usd(c.costUsd)}{!c.usageVerified && <div className={page.muted}>추정</div>}</> : "-"}</td>
              <td>{result(c)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
