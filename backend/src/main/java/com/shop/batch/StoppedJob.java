package com.shop.batch;

import java.time.LocalDateTime;

/** 감시가 다시 켜라고 알리는 멈춘 작업 (구현 IM-655 A) */
public class StoppedJob {
    public long batchJobId;
    public String jobCd;
    public LocalDateTime useStatusChangedAt;
    public String stopReasonCn;
}
