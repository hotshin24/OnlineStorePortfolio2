package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 관리자 작업 로그 SYS_ADMIN_ACTION_LOG (SY-8 A, 월 파티션 3년). 1차 DDL에는 통계 내려받기 기록으로 들어왔다 (구현 IM-215 A, 통계 ST-33 C). */
public class ActionLogRow extends Audited {
    public Long adminActionLogId;
    public LocalDateTime loggedAt;
    public Long adminUserId;
    public String actionTypeCd;
    public String screenFunctionCd;
    public String targetTableNm;
    public Long targetRowId;
    public String requestIp;
    public String resultCd;
    public String referenceJson;
    /** 관리자 작업 사유 상세 (예: 접속 기록 점검 완료의 요약 문장, SY-34 A) */
    public String actionReasonCn;
}
