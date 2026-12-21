package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 관리자 계정 SYS_ADMIN_USER (AD-2 A~AD-7 A). 이번 구현이 읽고 쓰는 컬럼만. */
public class AdminUserRow extends Audited {
    public Long adminUserId;
    public String loginId;
    public String adminNm;
    public String adminUserStatusCd;
    public String lockReasonCd;
    public LocalDateTime statusChangedAt;
    public byte[] mobilePhoneNumberEnc;
    public String passwordHash;
    public LocalDateTime passwordChangedAt;
    public String previousPasswordHashJson;
    public int consecutiveAuthenticationFailureCnt;
    public LocalDateTime lastAuthenticationFailedAt;
    public LocalDateTime lastLoginAt;
    /** 조건부 UPDATE의 이전 상태 */
    public String expectStatusCd;
}
