package com.shop.batch;

import java.time.LocalDate;

/** 자동 재시도할 실행: 작업의 마지막 실행이 실패로 끝났고 재시도 횟수가 남은 것 (배치 BT-15 A) */
public class RetryTarget {
    public long batchRunId;
    public String jobCd;
    public int attemptSn;
    public LocalDate baseDt;
}
