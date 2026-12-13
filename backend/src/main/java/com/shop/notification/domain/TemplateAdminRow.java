package com.shop.notification.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 관리자 템플릿 화면의 템플릿 행 전체 (구현 IM-471 A). 테이블에 행 버전이 없어 화면에서 본 상태·수정 일시를 조건으로 쓴다 (IM-479 A) */
public class TemplateAdminRow extends Audited {
    public Long notificationTemplateId;
    public String notificationTypeCd;
    public String notificationChannelCd;
    public int templateVersionNo;
    public String templateApprovalStatusCd;
    public LocalDateTime reviewRequestedAt;
    public LocalDateTime approvedAt;
    public String rejectReasonCn;
    public LocalDateTime useStartAt;
    public LocalDateTime useEndAt;
    public Long externalVendorId;
    public String vendorTemplateCd;
    public String titleCn;
    public String bodyCn;
    public String variableKeyJson;
    public String buttonJson;
    public String changeReasonCn;
    public Long writtenByAdminUserId;
    public Long approvedByAdminUserId;
    /** 조건부 UPDATE: 화면에서 본 상태와 수정 일시 (수정 전 행은 NULL) */
    public String expectStatusCd;
    public LocalDateTime expectUpdatedAt;
}
