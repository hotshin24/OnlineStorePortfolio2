package com.shop.claim.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 고객이 부담하는 반품 배송비 (CL-19 A, CL-34 A, CL-217 A) */
@Mapper
public interface ReturnShippingFeeMapper {

    class Claim {
        public long claimId;
        public String claimStatusCd;
        public String pickupMethodCd;
        public long customerShippingFeeAmt;
        public long remoteAreaShippingFeeAmt;
        public String shippingFeeWaiverReasonCd;
        public String freeCountUsedYn;
        public Long memberId;
        public LocalDateTime requestedAt;
        public long rowVer;
        /** 확정한 사유(없으면 신청 사유)로 판매자 잘못인 상품이 있음 */
        public boolean sellerFault;
        /** 모든 상품이 단순 변심이나 사이즈 사유. 등급의 월 무료 횟수를 쓸 수 있다 */
        public boolean freeCountReason;
        /** 도착을 확인한 수량 */
        public int approvedQty;
        /** 그 주문의 반품 배송비(편도)와 도서산간 추가 배송비 */
        public long orderFee;
        public long orderRemoteFee;
    }

    /** 이 클레임과 한 번이라도 같은 회수 접수에 묶인 클레임 (자신 포함) */
    List<Long> findSamePickup(@Param("claimId") long claimId);
    List<Claim> lock(@Param("ids") List<Long> ids);

    /** 신청할 때의 등급이 주는 월 무료 횟수. 없는 회원이면 0, 무제한이면 null */
    Integer findFreeLimit(@Param("memberId") long memberId, @Param("at") LocalDateTime at);
    int countFreeUsed(@Param("memberId") long memberId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("exceptClaimId") long exceptClaimId);

    int update(@Param("c") Claim c, @Param("limit") Integer limit, @Param("useSn") Integer useSn, @Param("at") LocalDateTime at, @Param("ut") String ut, @Param("ub") String ub);

    long findLastClaim(@org.apache.ibatis.annotations.Param("orderItemId") long orderItemId);

    /**
     * 회사가 부담한 반품 배송비 (CL-233 A): 같은 상자의 다른 반품이 낼 것으로 보고 면제한 뒤, 그 반품이 내지 않게 되어 아무도 내지 않은 상자.
     * 끝난 환불은 다시 셈하지 않으므로 행을 따로 만들지 않고 클레임에서 찾는다. 정산이 읽는다.
     */
    class CompanyBorne {
        public long pickupId;
        /** 배송비를 내지 않고 끝난 고객 부담 반품 */
        public String claimNo;
        /** 배송비를 낼 예정이던 반품 */
        public String payerClaimNo;
        public long feeAmt;
        /** 낼 예정이던 반품이 내지 않은 까닭: SELLER_FAULT 판매자 잘못, COURIER_LOSS 택배사 분실, CLAIM_ENDED 철회나 거절, REFUND_TOO_SMALL 환불액이 배송비보다 적음 */
        public String reasonCd;
        /** 상자의 마지막 반품이 끝난 때 */
        public LocalDateTime settledAt;
    }

    List<CompanyBorne> findCompanyBorne(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    int touch(@org.apache.ibatis.annotations.Param("claimId") long claimId, @org.apache.ibatis.annotations.Param("rowVer") long rowVer, @org.apache.ibatis.annotations.Param("at") java.time.LocalDateTime at, @org.apache.ibatis.annotations.Param("ut") String updatedByTypeCd, @org.apache.ibatis.annotations.Param("ub") String updatedBy);
}
