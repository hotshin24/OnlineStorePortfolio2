package com.shop.member.domain;

import com.shop.common.persistence.Audited;
import java.time.LocalDateTime;

/** 외부 인증 연동 로그 MBR_EXTERNAL_AUTHENTICATION_LOG의 본인인증 행 (C-193 B). 월 파티션 테이블이라 OCCURRED_AT은 언제나 직접 넣는다. */
public class IdentityVerificationLogRow extends Audited {
    private Long externalAuthenticationLogId;
    private LocalDateTime occurredAt;
    private Long memberId;
    private String requestIp;
    private String failReasonDesc;
    private String verificationPurposeCd;
    private String verificationMethodCd;
    private Long externalVendorId;
    private String verificationResultCd;
    private byte[] ciHash;
    private LocalDateTime completedAt;
    private LocalDateTime usedAt;
    private String vendorTransactionNo;

    public Long getExternalAuthenticationLogId() { return externalAuthenticationLogId; }
    public IdentityVerificationLogRow setExternalAuthenticationLogId(Long v) { this.externalAuthenticationLogId = v; return this; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
    public IdentityVerificationLogRow setOccurredAt(LocalDateTime v) { this.occurredAt = v; return this; }
    public Long getMemberId() { return memberId; }
    public IdentityVerificationLogRow setMemberId(Long v) { this.memberId = v; return this; }
    public String getRequestIp() { return requestIp; }
    public IdentityVerificationLogRow setRequestIp(String v) { this.requestIp = v; return this; }
    public String getFailReasonDesc() { return failReasonDesc; }
    public IdentityVerificationLogRow setFailReasonDesc(String v) { this.failReasonDesc = v; return this; }
    public String getVerificationPurposeCd() { return verificationPurposeCd; }
    public IdentityVerificationLogRow setVerificationPurposeCd(String v) { this.verificationPurposeCd = v; return this; }
    public String getVerificationMethodCd() { return verificationMethodCd; }
    public IdentityVerificationLogRow setVerificationMethodCd(String v) { this.verificationMethodCd = v; return this; }
    public Long getExternalVendorId() { return externalVendorId; }
    public IdentityVerificationLogRow setExternalVendorId(Long v) { this.externalVendorId = v; return this; }
    public String getVerificationResultCd() { return verificationResultCd; }
    public IdentityVerificationLogRow setVerificationResultCd(String v) { this.verificationResultCd = v; return this; }
    public byte[] getCiHash() { return ciHash; }
    public IdentityVerificationLogRow setCiHash(byte[] v) { this.ciHash = v; return this; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public IdentityVerificationLogRow setCompletedAt(LocalDateTime v) { this.completedAt = v; return this; }
    public LocalDateTime getUsedAt() { return usedAt; }
    public IdentityVerificationLogRow setUsedAt(LocalDateTime v) { this.usedAt = v; return this; }
    public String getVendorTransactionNo() { return vendorTransactionNo; }
    public IdentityVerificationLogRow setVendorTransactionNo(String v) { this.vendorTransactionNo = v; return this; }
}
