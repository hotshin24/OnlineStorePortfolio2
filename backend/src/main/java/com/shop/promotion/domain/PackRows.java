package com.shop.promotion.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 쿠폰팩과 구성의 행 (확정설계 12장, 13장) */
public final class PackRows {

    private PackRows() {}

    public static class Pack extends Audited {
        public Long couponPackId;
        public String couponPackNo;
        public String couponPackTypeCd;
        public String managementNm;
        public String customerDisplayNm;
        public String couponPackDesc;
        public String issueNotificationYn;
        public Long responsibleAdminUserId;
        public String useYn;
        public String stopReasonCd;
        public String stopDetailDesc;
        public LocalDateTime stoppedAt;
        public long rowVer;
        /** 읽을 때만: 이 팩을 가리키는 등급 코드들 */
        public String gradeCds;
        public String responsibleAdminNm;
    }

    public static class Item extends Audited {
        public Long couponPackItemId;
        public long couponPackId;
        public String couponPackTypeCd;
        public long discountPolicyId;
        public String discountPolicyTypeCd;
        public LocalDate applyStartDt;
        public LocalDate applyEndDt;
        public int issueQty;
        public int issueDelayDayCnt;
        public int sortSn;
        public long registeredByAdminUserId;
        public Long verifiedByAdminUserId;
        public LocalDateTime verifiedAt;
        public Long verifiedRowVer;
        public LocalDateTime firstIssuedAt;
        public String stopReasonCd;
        public LocalDateTime stoppedAt;
        public long rowVer;
        /** 읽을 때만 */
        public String discountPolicyNo;
        public String policyDisplayNm;
        public String registeredByAdminNm;
        public String verifiedByAdminNm;
    }

    /** 발급할 회원 한 명과 근거. 등급 월 팩이면 근거가 비어 있다 */
    public static class Candidate {
        public long memberId;
        public LocalDateTime occurredAt;
        public Long orderId;
    }
}
