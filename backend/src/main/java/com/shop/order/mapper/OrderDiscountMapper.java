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
        public String employeeDiscountStackableYn;
        /** 예산이 있는가. 남은 예산은 findBudgets로 따로 읽는다 */
        public boolean budgeted;
        public String firstPurchaseOnlyYn;
        public Integer newMemberJoinDayCnt;
        public String rejoinRestrictionAppliedYn;
        /** 결제 수단 할인의 조건 (PM-27 A) */
        public String conditionPaymentMethodCd;
        public String conditionEasyPayProviderCd;
        public String conditionCardCompanyCd;
    }

    class TargetRow {
        public long discountPolicyId;
        public String targetTypeCd;
        public String inclusionTypeCd;
        public Long targetKeyId;
        public String gradeCd;
        /** 함께 구매: 이 상품이 드는 구성 그룹 */
        public Integer bundleGroupNo;
        /** 함께 구매: 구성 그룹을 정한 행의 그룹 번호와 한 짝에 드는 수량 */
        public Integer definedBundleGroupNo;
        public Integer bundleMinQty;
    }

    class MemberFacts {
        public LocalDateTime joinedAt;
        public LocalDate newMemberBenefitRestrictionEndDt;
        public boolean couponRestricted;
        /** 첫 구매 혜택을 받을 수 있는가: 구매 확정한 상품이 없고, 첫 구매 혜택을 쓴 살아 있는 주문도 없다 (PM-195 A) */
        public boolean firstPurchase;
    }

    /** 주문 상품에 쓴 쿠폰. itemId가 null이면 배송비 쿠폰 */
    class UsedCoupon {
        public Long orderItemId;
        public long memberCouponId;
    }

    class BudgetLeft {
        public long discountPolicyId;
        /** 예산 − 예약 − 사용 */
        public long leftAmt;
    }

    /** 이 주문의 상품에 건 할인 하나. 배송비 쿠폰이면 첫 상품의 번호를 빌린다 */
    class AppliedDiscount {
        public long discountPolicyId;
        public long orderItemId;
        public long discountAmt;
        public boolean deliveryFee;
        /** 이미 예산에 돌려놓은 금액 */
        public long restoredAmt;
    }

    /** 예산이 있는 정책의 남은 예산. lock이면 규칙 행을 번호 순으로 잠근다 */
    List<BudgetLeft> findBudgets(@Param("policyIds") Collection<Long> policyIds, @Param("lock") boolean lock);
    Long findGiftPolicy(@Param("orderId") long orderId);
    List<AppliedDiscount> findApplied(@Param("orderId") long orderId);
    List<StyleKeys> findStyleKeys(@Param("styleIds") Collection<Long> styleIds);
    List<PolicyRow> findOpenPolicies(@Param("now") LocalDateTime now, @Param("notEmployee") boolean notEmployee, @Param("paymentMethod") boolean paymentMethod);
    List<TargetRow> findTargets(@Param("policyIds") Collection<Long> policyIds, @Param("now") LocalDateTime now);
    MemberFacts findMemberFacts(@Param("memberId") long memberId, @Param("now") LocalDateTime now);
    /** 지금 쓸 수 있는 기간의 쿠폰. 먼저 끝나는 것부터 */
    List<Long> findUsableCouponIds(@Param("memberId") long memberId, @Param("now") LocalDateTime now, @Param("limit") int limit);
    List<UsedCoupon> findUsedCoupons(@Param("orderId") long orderId);
    /** 이 쿠폰 가운데 탈퇴가 확정된 회원의 것. 회원 행을 잠근 뒤에 읽는다 */
    List<Long> findWithdrawnOwnersCoupons(@Param("couponIds") Collection<Long> couponIds);
}
