package com.shop.member.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 회원 탈퇴·내 정보 변경 매퍼의 행 (구현 IM-237 A~IM-246 A) */
public final class AccountRows {

    private AccountRows() {}

    /** 회원 행에서 탈퇴·상태 판단에 쓰는 칸 */
    public static class MemberState {
        public long memberId;
        public String memberStatusCd;
        public LocalDateTime withdrawalRequestedAt;
        public LocalDateTime withdrawalScheduledAt;
        public LocalDateTime withdrawalRevocationPromptedAt;
        public String withdrawalReasonCd;
        public byte[] ciHash;
        public String analyticsIdentifierVal;
        public String memberNm;
        public LocalDate birthDt;
        public LocalDateTime joinedAt;
    }

    /** 요청마다 읽는 회원 상태와 본인인증 재요구 여부 (회원 가드, 구현 IM-240 A·IM-379 B) */
    public static class GuardState {
        public String memberStatusCd;
        public String identityReverificationRequiredYn;
        /** 이 토큰의 로그인을 회원이 로그아웃했거나(STB-118) 관리자가 끊었거나(IM-885 B) 비밀번호를 바꾸거나 재설정해 끊겼으면 Y */
        public String loggedOutYn;
    }

    /** 이메일 로그인 행: 비밀번호·재설정 토큰·잠금 (구현 IM-371 A~IM-375 A) */
    public static class EmailAccount {
        public long loginAccountId;
        public long memberId;
        public String passwordHash;
        public String previousPasswordHash;
        public byte[] passwordResetTokenHash;
        public LocalDateTime passwordResetTokenExpiresAt;
        public LocalDateTime loginLockedAt;
        public int consecutiveLoginFailureCnt;
    }

    /** 본인 정보 갱신 값 (C-14, C-18, 구현 IM-377 A) */
    public static class IdentityWrite extends Audited {
        public long memberId;
        public String memberNm;
        public LocalDate birthDt;
        public byte[] mobilePhoneNumberEnc;
        public byte[] mobilePhoneNumberHash;
        public String mobileCarrierCd;
        public byte[] emailHash;
        public byte[] memberNameBirthDateHash;
        public byte[] memberNameMobilePhoneNumberLastFourDigitsHash;
        public String hashKeyVer;
        public String birthMonthDayVal;
        public String genderCd;
        public String foreignerYn;
        public LocalDateTime lastIdentityVerifiedAt;
    }

    /** UPDATE 인자 (감사 컬럼은 인터셉터가 채운다) */
    public static class Write extends Audited {
        public long memberId;
        public LocalDateTime now;
        public LocalDateTime scheduledAt;
        public String reasonCd;
        public String reasonDesc;
        public LocalDate rejoinRestrictionEndDt;
        public String analyticsStatusCd;
        public boolean clearAnalyticsId;

        public static Write of(long memberId, LocalDateTime now) {
            Write w = new Write();
            w.memberId = memberId;
            w.now = now;
            return w;
        }
    }

    public static class EmailCode extends Audited {
        public Long verificationCodeId;
        public long targetId;
        public byte[] recipientHash;
        public byte[] recipientEnc;
        public String hashKeyVer;
        public byte[] pendingValueEnc;
        public byte[] verificationCodeHash;
        public LocalDateTime expiresAt;
        public int attemptLimitCnt;
        public int failedAttemptCnt;
    }
}
