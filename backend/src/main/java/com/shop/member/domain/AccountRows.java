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
