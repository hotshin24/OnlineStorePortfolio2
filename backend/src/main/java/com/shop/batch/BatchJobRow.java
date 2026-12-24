package com.shop.batch;

/** 배치 작업 행 중 실행기가 읽는 칸 (SYS_BATCH_JOB) */
public class BatchJobRow {
    public long batchJobId;
    public String jobCd;
    public String useYn;
    public String executionMeansCd;
    public int executionLimitMinuteCnt;
    public int noProgressLimitMinuteCnt;
    public String oncePerBaseDateYn;
}
