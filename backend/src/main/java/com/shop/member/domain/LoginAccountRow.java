package com.shop.member.domain;

import com.shop.common.persistence.Audited;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 로그인 계정 MBR_LOGIN_ACCOUNT (이메일 로그인 행). */
public class LoginAccountRow extends Audited {
    private Long loginAccountId;
    private Long memberId;
    private String loginTypeCd;
    private String passwordHash;
    private LocalDateTime passwordChangedAt;
    private LocalDate nextPasswordChangeNoticeDt;
    private LocalDateTime lastLoginAt;
    private Integer consecutiveLoginFailureCnt;
    private LocalDateTime loginLockedAt;

    public Long getLoginAccountId() { return loginAccountId; }
    public LoginAccountRow setLoginAccountId(Long v) { this.loginAccountId = v; return this; }
    public Long getMemberId() { return memberId; }
    public LoginAccountRow setMemberId(Long v) { this.memberId = v; return this; }
    public String getLoginTypeCd() { return loginTypeCd; }
    public LoginAccountRow setLoginTypeCd(String v) { this.loginTypeCd = v; return this; }
    public String getPasswordHash() { return passwordHash; }
    public LoginAccountRow setPasswordHash(String v) { this.passwordHash = v; return this; }
    public LocalDateTime getPasswordChangedAt() { return passwordChangedAt; }
    public LoginAccountRow setPasswordChangedAt(LocalDateTime v) { this.passwordChangedAt = v; return this; }
    public LocalDate getNextPasswordChangeNoticeDt() { return nextPasswordChangeNoticeDt; }
    public LoginAccountRow setNextPasswordChangeNoticeDt(LocalDate v) { this.nextPasswordChangeNoticeDt = v; return this; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public LoginAccountRow setLastLoginAt(LocalDateTime v) { this.lastLoginAt = v; return this; }
    public Integer getConsecutiveLoginFailureCnt() { return consecutiveLoginFailureCnt; }
    public LoginAccountRow setConsecutiveLoginFailureCnt(Integer v) { this.consecutiveLoginFailureCnt = v; return this; }
    public LocalDateTime getLoginLockedAt() { return loginLockedAt; }
    public LoginAccountRow setLoginLockedAt(LocalDateTime v) { this.loginLockedAt = v; return this; }
}
