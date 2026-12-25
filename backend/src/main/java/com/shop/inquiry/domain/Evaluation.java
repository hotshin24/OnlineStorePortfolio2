package com.shop.inquiry.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 문의 한 건의 평가 (CL-224 A). 고객의 만족도와 상담원의 악성 표시는 서로 읽지도 고치지도 않는다 */
public class Evaluation extends Audited {
    public Long inquiryId;
    public LocalDateTime satisfactionDueAt;
    public Integer satisfactionScoreVal;
    public String satisfactionCommentCn;
    public LocalDateTime satisfactionSubmittedAt;
    public Long abuseInquiryMessageId;
    public String abuseReasonCd;
    public String abuseDetailCn;
    public Long abuseMarkedByAdminUserId;
    public LocalDateTime abuseMarkedAt;
    public String abuseMarkedByAdminUserNm;   // 조회만
}
