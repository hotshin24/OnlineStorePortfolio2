package com.shop.member.domain;

import com.shop.common.persistence.Audited;
import java.time.LocalDateTime;

/** 동의 MBR_CONSENT (변경마다 1행 + 현재 행, C-198 A). */
public class ConsentRow extends Audited {
    private Long consentId;
    private Long memberId;
    private String consentItemCd;
    private String agreedYn;
    private String termsVer;
    private LocalDateTime consentChangedAt;
    private String consentPathCd;
    private String channelCd;
    private String requestIp;
    private LocalDateTime noticeSentAt;

    public Long getConsentId() { return consentId; }
    public ConsentRow setConsentId(Long v) { this.consentId = v; return this; }
    public Long getMemberId() { return memberId; }
    public ConsentRow setMemberId(Long v) { this.memberId = v; return this; }
    public String getConsentItemCd() { return consentItemCd; }
    public ConsentRow setConsentItemCd(String v) { this.consentItemCd = v; return this; }
    public String getAgreedYn() { return agreedYn; }
    public ConsentRow setAgreedYn(String v) { this.agreedYn = v; return this; }
    public String getTermsVer() { return termsVer; }
    public ConsentRow setTermsVer(String v) { this.termsVer = v; return this; }
    public LocalDateTime getConsentChangedAt() { return consentChangedAt; }
    public ConsentRow setConsentChangedAt(LocalDateTime v) { this.consentChangedAt = v; return this; }
    public String getConsentPathCd() { return consentPathCd; }
    public ConsentRow setConsentPathCd(String v) { this.consentPathCd = v; return this; }
    public String getChannelCd() { return channelCd; }
    public ConsentRow setChannelCd(String v) { this.channelCd = v; return this; }
    public String getRequestIp() { return requestIp; }
    public ConsentRow setRequestIp(String v) { this.requestIp = v; return this; }
    /** 안내·통지 최근 발송 일시: 현재 행이 바뀌면 새 현재 행으로 옮긴다 (C-201 A) */
    public LocalDateTime getNoticeSentAt() { return noticeSentAt; }
    public ConsentRow setNoticeSentAt(LocalDateTime v) { this.noticeSentAt = v; return this; }
}
