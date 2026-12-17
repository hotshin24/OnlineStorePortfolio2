import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import { daysAgo } from "../../lib/format";
import { rerunRun, resumeJob, runJob, stopJob, updateSettings, useBatchOptions, useBatchRefresh, type BatchJob, type BatchRun } from "../../lib/batches";
import type { CodeList } from "../../config/codes";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 14 배치 처리 창 (설계 운영 ③ 13·14, BT-57 A, 구현 IM-430~IM-434·IM-654~IM-657). 실행은 접수(202)만 하고 결과는 실행 이력에서 본다.
// 409(바뀐 작업·이미 실행됨)면 서버 문구를 보이고 목록을 다시 읽음
const FORM = "batch-dialog-form";
/** 기준 일자가 어제 이하인 통계 집계 작업 (구현 IM-432 A) */
const STAT_JOBS = ["SYS_STAT_DAILY_AGGREGATE", "PRD_SALES_AGGREGATE"];

function Err({ e }: { e: unknown }) {
  if (!e) return null;
  return <p className={form.alert} role="alert">{errorText(e)}{isApiError(e) && e.status === 409 ? " 목록을 다시 읽었습니다." : ""}</p>;
}

export function RunDialog({ j, onClose, onDone }: { j: BatchJob; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useBatchRefresh();
  const stat = STAT_JOBS.includes(j.jobCd);
  const needsDate = j.oncePerBaseDateYn === "Y";
  const [baseDt, setBaseDt] = useState(needsDate ? daysAgo(stat ? 1 : 0) : "");
  const m = useMutation({
    mutationFn: () => runJob(j.jobCd, needsDate && baseDt ? baseDt : null),
    onSettled: refresh,
    onSuccess: (a) => onDone(`${a.jobCd} 수동 실행을 접수했습니다${a.baseDt ? ` (기준 일자 ${a.baseDt})` : ""}. 결과는 잠시 뒤 실행 이력에서 보세요.`),
  });
  return (
    <Dialog title={`${j.jobCd} 수동 실행`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={!needsDate || baseDt !== ""} okText="실행" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{j.jobNm}. 실행은 뒤에서 한 번에 하나씩 돌고, 실행 행에 실행 관리자가 남습니다 (IM-430 A, IM-435 A).</p>
        {needsDate && (
          <label className={form.field}>
            <span>기준 일자 ({stat ? "어제 이하" : "오늘만"})</span>
            <input type="date" className={form.control} value={baseDt} max={daysAgo(stat ? 1 : 0)} onChange={(e) => setBaseDt(e.target.value)} />
          </label>
        )}
        {j.piiPurgeYn === "Y" && <p className={form.notice}>개인정보 파기 작업입니다. 실행하면 기한이 지난 개인정보를 지웁니다.</p>}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

export function RerunDialog({ r, onClose, onDone }: { r: BatchRun; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useBatchRefresh();
  const m = useMutation({ mutationFn: () => rerunRun(r.batchRunId), onSettled: refresh, onSuccess: () => onDone(`실행 #${r.batchRunId}의 재실행(${r.attemptSn + 1}차)을 접수했습니다.`) });
  return (
    <Dialog title={`실행 #${r.batchRunId} 재실행`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok okText="재실행" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{r.jobCd}을 {r.baseDt ? `기준 일자 ${r.baseDt}로 ` : ""}{r.attemptSn + 1}차로 다시 돌립니다. 원래 실행을 가리키는 새 실행 행이 생깁니다 (BT-13 A, IM-434 A).</p>
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

export function SettingsDialog({ j, onClose, onDone }: { j: BatchJob; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useBatchRefresh();
  const admins: CodeList = (useBatchOptions().data?.admins ?? []).map((a) => [String(a.adminUserId), `${a.adminNm} (${a.loginId})`] as const);
  const [limit, setLimit] = useState(String(j.executionLimitMinuteCnt));
  const [noProg, setNoProg] = useState(String(j.noProgressLimitMinuteCnt));
  const [owner, setOwner] = useState(j.responsibleAdminUserId ? String(j.responsibleAdminUserId) : "");
  const l = Number(limit), n = Number(noProg);
  const problem = !Number.isInteger(l) || l < 1 || l > 1440 ? "실행 한도는 1~1,440분입니다."
    : !Number.isInteger(n) || n < 1 || n > l ? "진행 없음 한도는 1분 이상, 실행 한도 이하입니다." : null;
  const changed = l !== j.executionLimitMinuteCnt || n !== j.noProgressLimitMinuteCnt || (owner || null) !== (j.responsibleAdminUserId ? String(j.responsibleAdminUserId) : null);
  const m = useMutation({
    mutationFn: () => updateSettings(j, { executionLimitMinuteCnt: l, noProgressLimitMinuteCnt: n, responsibleAdminUserId: owner ? Number(owner) : null }),
    onSettled: refresh,
    onSuccess: () => onDone("운영 칸을 저장했습니다."),
  });
  return (
    <Dialog title={`${j.jobCd} 운영 칸`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={!problem && changed} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <label className={form.field}><span>실행 한도 (분, 1~1,440)</span>
          <input className={form.control} inputMode="numeric" value={limit} onChange={(e) => setLimit(e.target.value)} /></label>
        <label className={form.field}><span>진행 없음 한도 (분, 실행 한도 이하)</span>
          <input className={form.control} inputMode="numeric" value={noProg} onChange={(e) => setNoProg(e.target.value)} /></label>
        <SelectField label="담당 관리자 (실패·감시 알림 받는 사람)" value={owner} onChange={setOwner} list={admins} empty="(없음)" />
        {problem && <p className={form.small}>{problem}</p>}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

export function UseDialog({ j, stop, onClose, onDone }: { j: BatchJob; stop: boolean; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useBatchRefresh();
  const [reason, setReason] = useState("");
  const m = useMutation({
    mutationFn: () => (stop ? stopJob(j, reason.trim()) : resumeJob(j)),
    onSettled: refresh,
    onSuccess: () => onDone(stop ? `${j.jobCd}을 멈췄습니다. 24시간이 지나면 담당 관리자에게 하루 한 번 알립니다.` : `${j.jobCd}을 다시 사용합니다.`),
  });
  return (
    <Dialog title={`${j.jobCd} ${stop ? "사용 중지" : "다시 사용"}`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={!stop || reason.trim() !== ""} okText={stop ? "사용 중지" : "다시 사용"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {stop ? (
          <>
            <p className={form.small}>멈춘 동안 정기 실행은 건너뜀 행만 하루 1행 남기고, 수동 실행도 막힙니다 (IM-656 A).
              {j.piiPurgeYn === "Y" && " 개인정보 파기 작업이라 멈추면 기한이 지난 개인정보가 남습니다."}</p>
            <MemoField label="중지 사유 (필수, 500자)" value={reason} onChange={setReason} maxLength={500} />
          </>
        ) : <p className={form.small}>다시 사용하면 중지 사유가 비워지고 다음 주기부터 돕니다.</p>}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}
