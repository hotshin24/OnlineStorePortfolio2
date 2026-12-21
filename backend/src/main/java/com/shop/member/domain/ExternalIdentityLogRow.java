package com.shop.member.domain;

import com.shop.common.persistence.Audited;
import java.time.LocalDateTime;

/** 외부 인증 연동 로그 MBR_EXTERNAL_IDENTITY_LOG의 본인인증 행 (C-193 B). 월 파티션 테이블이라 OCCURRED_AT은 언제나 직접 넣는다. */
public class ExternalIdentityLogRow extends Audited {
    private Long externalIdentityLogId;
    private LocalDateTime occurredAt;
    private Long memberId;
    private String requestIp;
    private String failureReasonCn;
    private String verificationPurposeCd;
    private String verificationMethodCd;
    private Long externalVendorId;
    private String verificationResultCd;
    private byte[] ciHash;
    private LocalDateTime verificationCompletedAt;
    private LocalDateTime verificationResultUsedAt;
    private String vendorTransactionNo;

    public Long getExternalIdentityLogId() { return externalIdentityLogId; }
    public ExternalIdentityLogRow setExternalIdentityLogId(Long v) { this.externalIdentityLogId = v; return this; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
    public ExternalIdentityLogRow setOccurredAt(LocalDateTime v) { this.occurredAt = v; return this; }
    public Long getMemberId() { return memberId; }
    public ExternalIdentityLogRow setMemberId(Long v) { this.memberId = v; return this; }
    public String getRequestIp() { return requestIp; }
    public ExternalIdentityLogRow setRequestIp(String v) { this.requestIp = v; return this; }
    public String getFailureReasonCn() { return failureReasonCn; }
    public ExternalIdentityLogRow setFailureReasonCn(String v) { this.failureReasonCn = v; return this; }
    public String getVerificationPurposeCd() { return verificationPurposeCd; }
    public ExternalIdentityLogRow setVerificationPurposeCd(String v) { this.verificationPurposeCd = v; return this; }
    public String getVerificationMethodCd() { return verificationMethodCd; }
    public ExternalIdentityLogRow setVerificationMethodCd(String v) { this.verificationMethodCd = v; return this; }
    public Long getExternalVendorId() { return externalVendorId; }
    public ExternalIdentityLogRow setExternalVendorId(Long v) { this.externalVendorId = v; return this; }
    public String getVerificationResultCd() { return verificationResultCd; }
    public ExternalIdentityLogRow setVerificationResultCd(String v) { this.verificationResultCd = v; return this; }
    public byte[] getCiHash() { return ciHash; }
    public ExternalIdentityLogRow setCiHash(byte[] v) { this.ciHash = v; return this; }
    public LocalDateTime getVerificationCompletedAt() { return verificationCompletedAt; }
    public ExternalIdentityLogRow setVerificationCompletedAt(LocalDateTime v) { this.verificationCompletedAt = v; return this; }
    public LocalDateTime getVerificationResultUsedAt() { return verificationResultUsedAt; }
    public ExternalIdentityLogRow setVerificationResultUsedAt(LocalDateTime v) { this.verificationResultUsedAt = v; return this; }
    public String getVendorTransactionNo() { return vendorTransactionNo; }
    public ExternalIdentityLogRow setVendorTransactionNo(String v) { this.vendorTransactionNo = v; return this; }
}
