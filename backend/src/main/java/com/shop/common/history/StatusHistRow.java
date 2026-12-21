package com.shop.common.history;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 범용 상태 이력 1행 (SYS_STATUS_HIST, SY-1 B·SY-2 A, 구현 IM-178 A). 바꾼 사람은 시스템 컬럼 CREATED_BY_TYPE_CD·CREATED_BY */
public class StatusHistRow extends Audited {
    public Long statusHistId;
    public String targetTableNm;
    public long targetRowId;
    public String statusColumnNm;
    public String beforeStatusCd;
    public String afterStatusCd;
    public String statusChangeReasonCd;
    public String statusChangeReasonCn;
    public LocalDateTime changedAt;
    public String sourceRefVal;
}
