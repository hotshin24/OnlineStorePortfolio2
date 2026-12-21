import { useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall } from "./api";

// 관리자 14 배치 API (구현 IM-429~IM-437, IM-654~IM-657, 화면 IM-716~IM-721). 조회 READ, 실행·중지·설정 WRITE (최고 관리자)

export type BatchRun = {
  batchRunId: number; batchJobId: number; jobCd: string; batchRunStatusCd: string; startedAt: string; endedAt: string | null;
  lastProgressAt: string | null; executionTriggerCd: string; executedByAdminUserId: number | null; executedByAdminNm: string | null;
  rerunOfBatchRunId: number | null; attemptSn: number; baseDt: string | null; oncePerBaseDateYn: string;
  targetCnt: number; successCnt: number; failureCnt: number; skipCnt: number; errorSummaryCn: string | null; executionServerNm: string | null;
  failedItemJson: string | null; resultSummaryJson: string | null; parameterJson: string | null; reruns: BatchRun[] | null;
};

export type BatchJob = {
  batchJobId: number; jobCd: string; jobNm: string; jobDesc: string | null; ownerDomainCd: string; executionMeansCd: string;
  useYn: string; useStatusChangedAt: string | null; stopReasonCn: string | null;
  executionLimitMinuteCnt: number; noProgressLimitMinuteCnt: number; responsibleAdminUserId: number | null; responsibleAdminNm: string | null;
  scheduleDesc: string | null; expectedIntervalMinuteCnt: number | null; oncePerBaseDateYn: string; autoRetryCnt: number; piiPurgeYn: string;
  lockExpiresAt: string | null; lockOwnerInstanceNm: string | null; currentBatchRunId: number | null;
  lastAlertedAt: string | null; lastAlertReasonCd: string | null; runnable: boolean; stoppable: boolean;
  lastRun: BatchRun | null; recentRuns: BatchRun[] | null;
};

export type RunPage = { page: number; size: number; totalCnt: number; items: BatchRun[] };
export type Accepted = { jobCd: string; executionTriggerCd: string; baseDt: string | null; rerunOfBatchRunId: number | null; acceptedAt: string };
export type Settings = { executionLimitMinuteCnt: number; noProgressLimitMinuteCnt: number; responsibleAdminUserId: number | null };
export type AdminOption = { adminUserId: number; adminNm: string; loginId: string };

/** 실패로 보는 실행 결과 (진하게 표시) */
export const FAIL = ["FAILED", "PARTIALLY_FAILED", "ABORTED"];

export const RUN_KEYS = ["jobCd", "status", "from", "to", "page", "size"] as const;

export const fetchJobs = () => adminCall<BatchJob[]>("/api/admin/batch-jobs");
export const fetchJob = (jobCd: string) => adminCall<BatchJob>(`/api/admin/batch-jobs/${encodeURIComponent(jobCd)}`);
export const fetchRuns = (p: URLSearchParams) => adminCall<RunPage>(`/api/admin/batch-runs?${p}`);
export const fetchRun = (id: number) => adminCall<BatchRun>(`/api/admin/batch-runs/${id}`);

/** 담당 관리자 고를 값 (IM-719 A) */
export function useBatchOptions() {
  return useQuery({ queryKey: ["batchOptions"], queryFn: () => adminCall<{ admins: AdminOption[] }>("/api/admin/batch-jobs/options"), staleTime: 300_000 });
}

const post = <T,>(path: string, body: unknown) => adminCall<T>(path, { method: "POST", body: JSON.stringify(body ?? {}) });

export const runJob = (jobCd: string, baseDt: string | null) => post<Accepted>(`/api/admin/batch-jobs/${encodeURIComponent(jobCd)}/runs`, { baseDt });
export const rerunRun = (runId: number) => post<Accepted>(`/api/admin/batch-runs/${runId}/rerun`, {});
export const stopJob = (j: BatchJob, reason: string) =>
  post<BatchJob>(`/api/admin/batch-jobs/${encodeURIComponent(j.jobCd)}/stop`, { reason, seenUseStatusChangedAt: j.useStatusChangedAt });
export const resumeJob = (j: BatchJob) =>
  post<BatchJob>(`/api/admin/batch-jobs/${encodeURIComponent(j.jobCd)}/resume`, { seenUseStatusChangedAt: j.useStatusChangedAt });
export const updateSettings = (j: BatchJob, to: Settings) =>
  adminCall<BatchJob>(`/api/admin/batch-jobs/${encodeURIComponent(j.jobCd)}/settings`, {
    method: "PUT",
    body: JSON.stringify({ to, seen: { executionLimitMinuteCnt: j.executionLimitMinuteCnt, noProgressLimitMinuteCnt: j.noProgressLimitMinuteCnt, responsibleAdminUserId: j.responsibleAdminUserId } }),
  });

/** 처리 뒤 작업·실행 목록을 다시 읽음 (성공·실패 모두) */
export function useBatchRefresh() {
  const qc = useQueryClient();
  return () => {
    void qc.invalidateQueries({ queryKey: ["batchJobs"] });
    void qc.invalidateQueries({ queryKey: ["batchJob"] });
    void qc.invalidateQueries({ queryKey: ["batchRuns"] });
    void qc.invalidateQueries({ queryKey: ["batchRun"] });
  };
}
