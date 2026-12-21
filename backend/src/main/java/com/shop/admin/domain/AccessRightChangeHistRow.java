package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 권한 변경 이력 SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST (AD-19 A). 이번에는 연속 실패 자동 잠금(ACCOUNT_LOCKED, 처리 관리자 NULL)만 쓴다. */
public class AccessRightChangeHistRow extends Audited {
    public String accessRightChangeTypeCd;
    public LocalDateTime processedAt;
    public Long targetAdminUserId;
    public String beforeValueJson;
    public String afterValueJson;
    public String accessRightChangeReasonCd;
}
