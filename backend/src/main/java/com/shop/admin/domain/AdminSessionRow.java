package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 관리자 세션 SYS_ADMIN_SESSION (AD-15 A): 로그인마다 1행, 토큰 원문 대신 SHA-256 해시. 조회 때 관리자 계정 칸을 함께 읽는다. */
public class AdminSessionRow extends Audited {
    public Long adminSessionId;
    public Long adminUserId;
    public byte[] sessionTokenHash;
    public LocalDateTime issuedAt;
    public LocalDateTime absoluteExpiresAt;
    public LocalDateTime lastActivityAt;
    public LocalDateTime secondFactorVerifiedAt;
    public String loginIp;
    public String userAgentVal;
    public LocalDateTime endedAt;
    public String sessionEndReasonCd;
    // 관리자 계정 (조회 때만)
    public String loginId;
    public String adminUserStatusCd;
    public LocalDateTime passwordChangedAt;
}
