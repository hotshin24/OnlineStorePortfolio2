package com.shop.batch.admin;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 배치 운영 API 응답 (구현 IM-436 A) */
public final class BatchViews {

    private BatchViews() {
    }

    /** 작업 행 (SYS_BATCH_JOB). runnable = 코드가 있어 수동 실행할 수 있음 (IM-429 A) */
    public static class JobView {
        public long batchJobId;
        public String jobCd;
        public String jobNm;
        public String jobDesc;
        public String ownerDomainCd;
        public String executionMeansCd;
        public String useYn;
        public LocalDateTime useStatusChangedAt;
        public String stopReasonCn;
        public int executionLimitMinuteCnt;
        public int noProgressLimitMinuteCnt;
        public Long responsibleAdminUserId;
        /** 담당 관리자 이름 (구현 IM-719 A) */
        public String responsibleAdminNm;
        public String scheduleDesc;
        public Integer expectedIntervalMinuteCnt;
        public String oncePerBaseDateYn;
        public int autoRetryCnt;
        public String piiPurgeYn;
        public LocalDateTime lockExpiresAt;
        public String lockOwnerInstanceNm;
        public Long currentBatchRunId;
        public LocalDateTime lastAlertedAt;
        public String lastAlertReasonCd;
        public boolean runnable;
        /** 화면에서 멈출 수 있는 작업인지 (감시만 아님, 구현 IM-654 A) */
        public boolean stoppable;
        public RunView lastRun;
        public List<RunView> recentRuns;
    }

    /** 실행 행 (SYS_BATCH_RUN). 상세에서만 실패 건·결과 요약·파라미터·재실행 목록을 채운다 */
    public static class RunView {
        public long batchRunId;
        public long batchJobId;
        public String jobCd;
        public String batchRunStatusCd;
        public LocalDateTime startedAt;
        public LocalDateTime endedAt;
        public LocalDateTime lastProgressAt;
        public String executionTriggerCd;
        public Long executedByAdminUserId;
        /** 실행 관리자 이름 (구현 IM-719 A) */
        public String executedByAdminNm;
        public Long rerunOfBatchRunId;
        public int attemptSn;
        public LocalDate baseDt;
        public String oncePerBaseDateYn;
        public int targetCnt;
        public int successCnt;
        public int failureCnt;
        public int skipCnt;
        public String errorSummaryCn;
        public String executionServerNm;
        public String failedItemJson;
        public String resultSummaryJson;
        public String parameterJson;
        public List<RunView> reruns;
    }

    public record RunPage(int page, int size, long totalCnt, List<RunView> items) {}

    /** 수동 실행·재실행 접수 (202). 실행 번호는 실행 스레드가 잠금을 잡은 뒤 정해진다 (IM-430 A) */
    public record Accepted(String jobCd, String executionTriggerCd, LocalDate baseDt, Long rerunOfBatchRunId, LocalDateTime acceptedAt) {}
}
