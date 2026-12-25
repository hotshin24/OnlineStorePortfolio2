package com.shop.claim.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 1차 고객 반품 신청의 클레임·클레임 상품·클레임 상태 이력 행 (클레임 CL-107~CL-116, 2026-12-20). 1차에 쓰지 않는 칸은 넣지 않는다. */
public final class ClaimRows {
    private ClaimRows() {}

    public static class Claim extends Audited {
        public long claimId;
        public String claimNo;
        public long orderId;
        public String applicantTypeCd;      // MEMBER, ADMIN_PROXY (CL-114 A)
        public Long memberId;
        public Long proxyAdminUserId;
        public LocalDateTime requestedAt;
        public String claimStatusCd;        // APPROVED → COMPLETED / WITHDRAWN / REJECTED (CL-109 A, CL-113 A, STB-103)
        public LocalDateTime statusChangedAt;
        public LocalDateTime completedAt;
        public LocalDateTime withdrawnAt;
        public String withdrawalActorTypeCd;
        public String faultPartyCd;         // CUSTOMER, SELLER (CL-110 A)
        public String shippingFeeWaiverReasonCd;
        public long rowVer;
    }

    public static class Item extends Audited {
        public long claimItemId;
        public long claimId;
        public long orderItemId;
        public long skuId;
        public int requestedQty;
        public int approvedQty;
        public String itemResultCd;
        public String customerReasonCd;
        public String confirmedReasonCd;
        public String reasonDetailDesc;
        public LocalDateTime withdrawalBaseAt;
        public LocalDateTime requestDeadlineAt;
        public String withdrawalBasisCd;
        public String taxationTypeCd;
    }

    public static class Hist extends Audited {
        public long claimId;
        public String beforeStatusCd;
        public String afterStatusCd;
        public String statusChangeReasonCd;
        public String statusChangeDetailDesc;
        public LocalDateTime occurredAt;
        public long claimRowVer;
        public Long claimItemId;
        public Integer itemApprovedQty;
        public Integer itemRejectedQty;
    }

    /** 신청할 수 있는지 보는 주문 상품 (잠금 조회 결과) */
    public static class Target {
        public long orderId;
        public long orderItemId;
        public String orderItemNo;
        public long skuId;
        public String orderItemStatusCd;
        public int orderQty;
        public int canceledQty;
        public int returnedQty;
        public int openClaimQty;            // 진행 중(승인) 신청 수량 − 이미 반품 확인된 수량
        public LocalDateTime deliveredAt;
        public String taxationTypeCd;
        public String consumerWithdrawalRestrictionCd;
        public String styleNm;
        public String colorNm;
        public String sizeNm;
        public String imageUrl;
    }
}
