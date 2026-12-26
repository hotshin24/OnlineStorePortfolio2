package com.shop.inquiry.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 문의의 신청인(CLM_INQUIRY_APPLICANT), 법정 요구(CLM_INQUIRY_LEGAL_REQUEST), 비회원 문의의 인증번호 (고객센터2 확정표 1장, 2장) */
public final class GuestRows {

    private GuestRows() {}

    public static class Applicant extends Audited {
        public Long inquiryId;
        public String applicantTypeCd;
        public String applicantNm;
        public String relationshipCn;
        public byte[] mobilePhoneNumberEnc;
        public byte[] mobilePhoneNumberHash;
        public byte[] emailEnc;
        public Integer hashKeyVer;
        public String resultNotificationChannelCd;
        public LocalDateTime mobilePhoneVerifiedAt;
        public LocalDateTime privacyConsentedAt;
        public String privacyNoticeVer;
        public int lookupFailureCnt;
        public LocalDateTime lookupLockedAt;
        public LocalDateTime piiPurgedAt;

        /** 회원 본인이 아닌 사람이 대신 요구했는가 */
        public boolean representative() {
            return "LEGAL_REPRESENTATIVE".equals(applicantTypeCd) || "DELEGATE".equals(applicantTypeCd);
        }
    }

    public static class LegalRequest extends Audited {
        public Long inquiryId;
        public String inquiryKindCd;
        public String privacyRequestTypeCd;
        public String objectionYn;
        public String requestScopeCn;
        public LocalDateTime legalDueAt;
        public String identityVerificationMethodCd;
        public LocalDateTime identityVerifiedAt;
        public Long identityVerifiedByAdminUserId;
        public String representationBasisCn;
        public String privacyResultCd;
        public String rightsActionCd;
        public LocalDateTime resultDecidedAt;
        public String resultReasonCn;
        public LocalDateTime resultNotifiedAt;
        public Long processedByAdminUserId;
        public String deferralReasonCn;
        public LocalDate deferredUntilDt;
        public LocalDateTime deferralNotifiedAt;
        public int rowVer;

        public boolean privacy() {
            return "PRIVACY_REQUEST".equals(inquiryKindCd);
        }

        /** 마지막 결과까지 정했는가. 연기는 아직 끝난 것이 아니다 */
        public boolean settled() {
            return rightsActionCd != null || (privacyResultCd != null && !"DEFERRED".equals(privacyResultCd));
        }
    }

    public static class Code extends Audited {
        public Long verificationCodeId;
        public String verificationPurposeCd;
        public String verificationTargetTypeCd;
        public Long targetId;
        public byte[] recipientHash;
        public byte[] recipientEnc;
        public String hashKeyVer;
        public byte[] verificationCodeHash;
        public LocalDateTime expiresAt;
        public int attemptLimitCnt;
        public int failedAttemptCnt;
        public LocalDateTime verifiedAt;
        public LocalDateTime invalidatedAt;
    }

    /** 감사 칸만 채우려고 넘기는 행 */
    public static class Write extends Audited {}
}
