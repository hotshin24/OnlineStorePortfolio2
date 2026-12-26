import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SectionCard } from "../../components/ui/SectionCard";
import { JsonView } from "../../components/ui/JsonView";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { shortDateTime } from "../../lib/format";
import { fetchRun } from "../../lib/batches";
import { EXECUTION_TRIGGER, label } from "../../config/codes";
import { RunBadge } from "./BatchJobPage";
import { RerunDialog } from "./BatchDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading } from "../../components/ui/Loading";
import { AiCard } from "../../components/ai/AiCard";
import { AGENT } from "../../lib/ai";

// 관리자 14 배치 실행 상세 (설계 운영 ③ 12·15, BT-6 A·BT-13 A, 구현 IM-434 A, 결과 요약 보기 IM-718 A).
// 재실행은 끝난 실행의 마지막 시도만 (서버가 최종 판단)
const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

export function BatchRunDetailPage() {
  const id = Number(useParams().runId);
  const { data: me } = useMe();
  const write = can(me, "SYS_BATCH", "WRITE");
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const { data: r, error } = useQuery({ queryKey: ["batchRun", id], queryFn: () => fetchRun(id) });
  const back = <Link className={styles.back} to="/batches/runs">← 실행 이력</Link>;
  if (!r) return <>{back}{error ? <p className={styles.muted}>{errorText(error)}</p> : <Loading />}</>;
  const ended = r.batchRunStatusCd !== "RUNNING";
  const last = (r.reruns ?? []).length === 0;
  return (
    <>
      {back}
      <div className={styles.head}>
        <h1 className={styles.title}>실행 #{r.batchRunId} <RunBadge status={r.batchRunStatusCd} /></h1>
        <p className={styles.sub}><Link to={`/batches?job=${r.jobCd}`}>{r.jobCd}</Link> · {label(EXECUTION_TRIGGER, r.executionTriggerCd)} · {r.attemptSn}차</p>
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={split.detail}>
        <SectionCard title="실행" tools={write ? (
          <button type="button" className={styles.toolSmall} disabled={!ended || !last} onClick={() => { setNotice(""); setOpen(true); }}>재실행</button>
        ) : null}>
          <dl className={table.dl}>
            <dt>계기</dt><dd>{label(EXECUTION_TRIGGER, r.executionTriggerCd)}{r.executedByAdminUserId ? ` · ${s(r.executedByAdminNm)} (${r.executedByAdminUserId})` : ""}</dd>
            {r.rerunOfBatchRunId && <><dt>원래 실행</dt><dd><Link to={`/batches/runs/${r.rerunOfBatchRunId}`}>#{r.rerunOfBatchRunId}</Link></dd></>}
            <dt>기준 일자</dt><dd>{s(r.baseDt)}</dd>
            <dt>시작 · 끝</dt><dd>{shortDateTime(r.startedAt)} ~ {shortDateTime(r.endedAt)}</dd>
            <dt>마지막 진행</dt><dd>{shortDateTime(r.lastProgressAt)}</dd>
            <dt>실행 서버</dt><dd>{s(r.executionServerNm)}</dd>
            <dt>건수</dt><dd>대상 {r.targetCnt} · 성공 {r.successCnt} · 실패 {r.failureCnt} · 건너뜀 {r.skipCnt}</dd>
            <dt>오류 요약</dt><dd>{s(r.errorSummaryCn)}</dd>
          </dl>
          {!ended ? <p className={form.small}>실행 중에는 재실행할 수 없습니다.</p> : !last && <p className={form.small}>이미 재실행한 실행입니다. 마지막 재실행에서 다시 돌리세요.</p>}
        </SectionCard>
        <SectionCard title="결과 요약"><JsonView text={r.resultSummaryJson} /></SectionCard>
        <SectionCard title="실패 건"><JsonView text={r.failedItemJson} fold label="실패 건 원문" /></SectionCard>
        {ended && <AiCard agentCd={AGENT.DAILY_CHECK} title="AI 해설" context={{ screenCd: "BATCH_RUN", targetNo: String(r.batchRunId) }} examples={["이 실행 결과를 설명해 주세요."]} />}
        {r.parameterJson && <SectionCard title="파라미터"><JsonView text={r.parameterJson} /></SectionCard>}
        {(r.reruns ?? []).length > 0 && (
          <SectionCard title="재실행">
            <ul className={form.small}>
              {(r.reruns ?? []).map((x) => (
                <li key={x.batchRunId}><Link to={`/batches/runs/${x.batchRunId}`}>#{x.batchRunId}</Link> · {x.attemptSn}차 · <RunBadge status={x.batchRunStatusCd} /> · {shortDateTime(x.startedAt)}</li>
              ))}
            </ul>
          </SectionCard>
        )}
      </div>
      {open && <RerunDialog r={r} onClose={() => setOpen(false)} onDone={(t) => { setOpen(false); setNotice(t); }} />}
    </>
  );
}
