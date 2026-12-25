package com.shop.review.mapper;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 리뷰 적립 PRM_REVIEW_REWARD (PM-408 A) */
@Mapper
public interface ReviewRewardMapper {

    class Reward extends Audited {
        public Long reviewRewardId;
        public long reviewId;
        public Long memberId;
        public String rewardTypeCd;
        public String ledgerKeyVal;
        public Long discountPolicyId;
        public long rewardAmt;
        public String rewardStatusCd = "GRANTED";
        public long pointLedgerId;
        public LocalDateTime grantedAt;
        public String revocationReasonCd;
        public long revocationTargetAmt;
        public long revokedAmt;
        public Long revocationPointLedgerId;
        public LocalDateTime revokedAt;
        public Long replacedReviewRewardId;
    }

    /** 지금 상품평을 쓰면 주는 이벤트 적립 정책 하나. 정액만 */
    class Offer {
        public long discountPolicyId;
        public long discountAmt;
        public int pointValidMonthCnt;
        public String customerDisplayNm;
        public String firstPurchaseOnlyYn;
        public Integer newMemberJoinDayCnt;
        public String rejoinRestrictionAppliedYn;
    }

    List<Reward> lockOf(@Param("reviewId") long reviewId);
    void insert(Reward r);
    int updateRevocation(Reward r);

    /** 계기와 때에 맞는 정책. 금액이 큰 것, 먼저 끝나는 것, 번호가 작은 것 순 (PM-21 A). 임직원 제외는 늘 켜져 있다 (PM-145 A) */
    List<Offer> findOffers(@Param("trigger") String trigger, @Param("at") LocalDateTime at, @Param("orderItemId") long orderItemId);
    int validMonths(@Param("discountPolicyId") long discountPolicyId);
    boolean isRewardable(@Param("memberId") long memberId);
    /** 이 주문 상품에서 돌려받은 것 가운데 회사 잘못(불량, 오배송, 설명과 다름)인 수량 */
    int sumSellerFaultReturned(@Param("orderItemId") long orderItemId);
    /** 반품으로 거두거나 구매 확정으로 확정할 적립이 있는 회원 */
    List<Long> findMembersToSettle(@Param("orderItemIds") List<Long> orderItemIds);

    void forgetMember(@Param("reviewId") long reviewId);
    int verify(@Param("after") long after, @Param("upTo") long upTo, @Param("now") LocalDateTime now);
    Long lastIdOfPage(@Param("after") long after, @Param("size") int size);
}
