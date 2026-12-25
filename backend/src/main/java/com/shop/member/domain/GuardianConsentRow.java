package com.shop.member.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 법정대리인 구매 동의 1건 (MBR_LEGAL_GUARDIAN_CONSENT, C-321 A). 종료 일시가 없으면 유효한 동의이고, 회원마다 하나다 */
public class GuardianConsentRow extends Audited {
    public Long legalGuardianConsentId;
    public long memberId;
    public Long previousLegalGuardianConsentId;
    public String legalGuardianRelationCd;
    public String legalGuardianNm;
    public byte[] legalGuardianCiHash;
    public String identityTransactionNo;
    public LocalDateTime identityVerifiedAt;
    public Long monthlyPurchaseLimitAmt;
    public String termsVer;
    public LocalDateTime consentedAt;
    public LocalDateTime consentEndedAt;
    public String consentEndReasonCd;
    public String consentEndRequestPathCd;
    public Long consentEndedByAdminUserId;
    public String requestIp;
    public LocalDate piiRetentionBaseDt;
    public LocalDate piiRetentionEndDt;
}
