package com.shop.batch;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 배치 실행 행 (SYS_BATCH_RUN). 실행 1번 = 1행 (BT-1 A) */
public class BatchRunRow extends Audited {
    public Long batchRunId;
    public long batchJobId;
    public String batchRunStatusCd;
    public LocalDateTime startedAt;
    public LocalDateTime endedAt;
    public LocalDateTime lastProgressAt;
    public String executionTriggerCd = "SCHEDULED";
    public int attemptSn = 1;
    public Long executedByAdminUserId;
    public Long rerunOfBatchRunId;
    public java.time.LocalDate baseDt;
    public String oncePerBaseDateYn;
    public int targetCnt;
    public int successCnt;
    public int failureCnt;
    public int skipCnt;
    public String errorSummaryCn;
    public String failedItemJson;
    public String resultSummaryJson;
    public String executionServerNm;
    public String applicationVer;
    public String logTraceKeyVal;
}
