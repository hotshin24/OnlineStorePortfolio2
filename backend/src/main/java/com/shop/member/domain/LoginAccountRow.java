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
    private LocalDate passwordChangeNextNoticeDt;
    private LocalDateTime lastLoginAt;
    private Integer consecutiveLoginFailCnt;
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
    public LocalDate getPasswordChangeNextNoticeDt() { return passwordChangeNextNoticeDt; }
    public LoginAccountRow setPasswordChangeNextNoticeDt(LocalDate v) { this.passwordChangeNextNoticeDt = v; return this; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public LoginAccountRow setLastLoginAt(LocalDateTime v) { this.lastLoginAt = v; return this; }
    public Integer getConsecutiveLoginFailCnt() { return consecutiveLoginFailCnt; }
    public LoginAccountRow setConsecutiveLoginFailCnt(Integer v) { this.consecutiveLoginFailCnt = v; return this; }
    public LocalDateTime getLoginLockedAt() { return loginLockedAt; }
    public LoginAccountRow setLoginLockedAt(LocalDateTime v) { this.loginLockedAt = v; return this; }
}
