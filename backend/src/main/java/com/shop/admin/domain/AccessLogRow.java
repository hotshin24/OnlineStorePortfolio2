package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 개인정보 접속 기록 SYS_PII_ACCESS_LOG (SY-9 A, AD-18 A). 관리자 로그인 계열 5개 유형(IM-118 A)과 주문·회원·출고 조회·가림 해제(IM-320 A)를 쓴다. */
public class AccessLogRow extends Audited {
    public Long piiAccessLogId;
    public LocalDateTime accessedAt;
    public Long adminUserId;
    public String attemptedLoginIdVal;
    public Long adminSessionId;
    public String accessIp;
    public String userAgentVal;
    public String accessTypeCd;
    public String resultCd;
    public String failureReasonCd;
    // 조회 계열 (IM-320 A)
    public String screenFunctionCd;
    public String accessReasonCd;
    public String accessReasonDesc;
    public String subjectTypeCd = "NONE";
    public String subjectRefVal;
    public String queryConditionCn;
    public LocalDateTime queryBaseAt;
    public Integer subjectCnt;
}
