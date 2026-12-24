package com.shop.order.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/** 주문에 걸 할인을 고르는 데 필요한 읽기와, 주문에 쓴 쿠폰 찾기 */
@Mapper
public interface OrderDiscountMapper {

    /** 분류는 소·중·대분류 번호, 브랜드는 라인과 상위 브랜드 */
    class StyleKeys {
        public long styleId;
        public long seasonId;
        public long brandId;
        public Long parentBrandId;
        public long categoryId;
        public Long middleCategoryId;
        public Long largeCategoryId;
        public String couponExcludedYn;
    }

    class PolicyRow {
        public long discountPolicyId;
        public String discountPolicyNo;
        public String discountPolicyTypeCd;
        public String customerDisplayNm;
        public String benefitMethodCd;
        public Long discountAmt;
        public BigDecimal discountRt;
        public Long maxDiscountAmt;
        public long minPurchaseAmt;
        public LocalDateTime policyEndAt;
        public String gradeDiscountStackableYn;
        public Integer newMemberJoinDayCnt;
        public String rejoinRestrictionAppliedYn;
    }

    class TargetRow {
        public long discountPolicyId;
        public String targetTypeCd;
        public String inclusionTypeCd;
        public Long targetKeyId;
        public String gradeCd;
    }

    class MemberFacts {
        public LocalDateTime joinedAt;
        public LocalDate newMemberBenefitRestrictionEndDt;
        public boolean couponRestricted;
    }

    /** 주문 상품에 쓴 쿠폰. itemId가 null이면 배송비 쿠폰 */
    class UsedCoupon {
        public Long orderItemId;
        public long memberCouponId;
    }

    List<StyleKeys> findStyleKeys(@Param("styleIds") Collection<Long> styleIds);
    List<PolicyRow> findInstantPolicies(@Param("now") LocalDateTime now);
    List<TargetRow> findTargets(@Param("policyIds") Collection<Long> policyIds, @Param("now") LocalDateTime now);
    MemberFacts findMemberFacts(@Param("memberId") long memberId, @Param("now") LocalDateTime now);
    List<UsedCoupon> findUsedCoupons(@Param("orderId") long orderId);
}
