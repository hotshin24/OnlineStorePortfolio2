package com.shop.promotion.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 할인 정책·쿠폰 행. 행 버전은 DB 타입(INT/BIGINT, 쿠폰-1 답 대기)과 상관없이 long으로 읽는다 */
public final class PromotionRows {

    private PromotionRows() {}

    /** 정의(PRM_DISCOUNT_POLICY)와 적용 규칙(PRM_DISCOUNT_POLICY_RULE)의 쿠폰 칸. 두 테이블에 한 트랜잭션으로 넣는다 */
    public static class Policy extends Audited {
        public Long discountPolicyId;
        public String discountPolicyNo;
        public String discountPolicyTypeCd;
        public String managementNm;
        public String customerDisplayNm;
        public String noticeDesc;
        public String benefitMethodCd;
        public Long discountAmt;
        public BigDecimal discountRt;
        public Long maxDiscountAmt;
        public long minPurchaseAmt;
        public LocalDateTime policyStartAt;
        public LocalDateTime policyEndAt;
        public String gradeDiscountStackableYn;
        public String employeeDiscountStackableYn;
        public String approvalRequiredYn;
        public String approvalStatusCd;
        public long registeredByAdminUserId;
        public String useYn;
        public String stopReasonCd;
        public String stopDetailDesc;
        public LocalDateTime stoppedAt;
        public String issuedCouponRevokedYn;
        public long rowVer;
        public LocalDateTime deletedAt;
        // 적용 규칙
        public Integer newMemberJoinDayCnt;
        public String firstPurchaseOnlyYn;
        public String employeeExcludedYn;
        public String rejoinRestrictionAppliedYn;
        public String usagePeriodMethodCd;
        public LocalDateTime usageEndAt;
        public Integer usageDayCnt;
        public String defaultIssueMethodCd;
        public String publicCouponCd;
        public Integer maxIssueQty;
        public int issuedQty;
        public Integer perMemberIssueLimitQty;
        public String perMemberLimitPeriodCd;
        public Long freebieItemId, substituteFreebieItemId;
        public Integer freebieQty;
        public Long budgetAmt;
        public Long budgetExhaustionBaseAmt;
        public LocalDateTime budgetExhaustedAt;
        // 결제 수단 할인의 조건. 카드사와 간편결제사는 비우면 아무거나 (PM-27 A)
        public String conditionPaymentMethodCd;
        public String conditionCardCompanyCd;
        public String conditionEasyPayProviderCd;
        public String registeredByAdminNm;
        /** 화면에 보일 상태 하나. 칸이 아니라 조회할 때 지금 시각으로 정한다 (목록과 상세에서만 채움) */
        public String displayStatusCd;
    }

    public static class Target extends Audited {
        public Long discountPolicyTargetId;
        public long discountPolicyId;
        public String targetTypeCd;
        public String inclusionTypeCd;
        public Long styleId;
        public Long styleColorId;
        public Long categoryId;
        public Long brandId;
        public Long seasonId;
        public Long gradeId;
        public String exclusionReasonCd;
        /** 함께 구매: 정의 행은 definedBundleGroupNo·이름·최소 수량, 상품 행은 bundleGroupNo */
        public Integer definedBundleGroupNo;
        public String bundleGroupNm;
        public Integer bundleMinQty;
        public Integer bundleGroupNo;
        public LocalDateTime targetApplyStartAt;
        public LocalDateTime targetApplyEndAt;
        /** 읽을 때만: 회원 등급 대상의 등급 코드 (등급 버전이 바뀌어도 코드로 판정, PM-19 A) */
        public String gradeCd;
        /** 읽을 때만: 화면에 보일 코드와 이름 */
        public String targetCode;
        public String targetNm;
    }

    public static class Approval extends Audited {
        public String requestedByAdminNm;
        public String decidedByAdminNm;
        public Long discountPolicyApprovalHistId;
        public long discountPolicyId;
        public int approvalRoundSn;
        public String approvalRequestTypeCd;
        public String approvalStatusCd;
        public String approvalTriggerCd;
        public long requestedByAdminUserId;
        public LocalDateTime requestedAt;
        public String requestReasonDesc;
        public long requestedPolicyRowVer;
        public BigDecimal discountRt;
        public Long discountAmt;
        public Long maxDiscountAmt;
        public Long budgetAmt;
        public LocalDateTime policyStartAt;
        public LocalDateTime policyEndAt;
        public String targetJson;
        public String ruleJson;
        public BigDecimal approvalLimitDiscountRt;
        public long approvalLimitBudgetAmt;
        public Long decidedByAdminUserId;
        public LocalDateTime decidedAt;
        public String rejectionReasonCd;
        public String decisionCommentDesc;
        public String discountCostBasisCd;
        public Long maxDiscountCostAmt;
    }

    /** 발급 자격을 볼 회원 */
    public static class Member {
        public long memberId;
        public String memberNo;
        public String memberStatusCd;
        public LocalDateTime joinedAt;
        public String testAccountYn;
        public String memberTypeCd;
        public String gradeCd;
        public LocalDate newMemberBenefitRestrictionEndDt;
    }

    public static class Coupon extends Audited {
        public Long memberCouponId;
        public long discountPolicyId;
        public String discountPolicyTypeCd;
        public long memberId;
        public String couponStatusCd;
        public LocalDateTime statusChangedAt;
        public LocalDateTime usageStartAt;
        public LocalDateTime expiresAt;
        public String issueRouteCd;
        public String issueKeyVal;
        public LocalDateTime issuedAt;
        public Long issuedByAdminUserId;
        /** 쿠폰팩으로 받았으면 그 구성. 가입·첫 구매면 근거 사건의 일시와 주문 */
        public Long couponPackItemId;
        public LocalDateTime issueSourceOccurredAt;
        public Long issueSourceOrderId;
        public Long reservedOrderId;
        public LocalDateTime reservedAt;
        public Long usedOrderId;
        public LocalDateTime usedAt;
        public String revocationReasonCd;
        /** 칸이 아님: 다음 이력에 남길 경위 (관리자 지급 사유) */
        public Long batchRunId;
        public String eventDetailDesc;
        public long rowVer;
    }

    public static class CouponHist extends Audited {
        public Long memberCouponHistId;
        public long memberCouponId;
        public long afterMemberCouponRowVer;
        public String couponEventTypeCd;
        public String couponEventReasonCd;
        public String eventDetailDesc;
        public String beforeStatusCd;
        public String afterStatusCd;
        public LocalDateTime occurredAt;
        public Long orderId;
        public Long processedByAdminUserId;
        public Long batchRunId;
    }

    /** 일별 실적 변경 기록의 쿠폰 증감. 행위자는 언제나 SYSTEM이다 (회원 번호를 남기지 않음, 확정설계 10-4) */
    public static class StatChange extends Audited {
        public long discountPolicyId;
        public LocalDate statDt;
        public String changeEventKeyVal;
        public String statMetricCd;
        public int metricDeltaVal;
    }

    /** 적용 규칙 행의 예산 누계. 고칠 때 수정 컬럼과 행 버전을 바꾸지 않으므로 Audited가 아니다 */
    public static class Budget {
        public long discountPolicyId;
        public Long budgetAmt;
        public long reservedAmt;
        public long usedAmt;
        public Long exhaustionBaseAmt;
        public LocalDateTime exhaustedAt;
        public LocalDateTime statusChangedAt;
    }

    public static class BudgetLedger extends Audited {
        public Long discountPolicyBudgetLedgerId;
        public long discountPolicyId;
        public String budgetEventTypeCd;
        public String budgetEventKeyVal;
        public String budgetEventReasonCd;
        public long requestedAmt;
        public long reservedDeltaAmt;
        public long usedDeltaAmt;
        public long reservedAfterAmt;
        public long usedAfterAmt;
        public long budgetAmt;
        public Long sourceBudgetLedgerId;
        public Long orderId;
        public Long orderItemId;
        public Long paymentId;
        public Long memberCouponId;
        public Long pointLedgerId;
        public LocalDateTime occurredAt;
    }

    /** 관리자 회원 쿠폰 목록 한 줄 */
    public static class AdminCoupon {
        public long memberCouponId;
        public String memberNo;
        public String discountPolicyNo;
        public String discountPolicyTypeCd;
        public String customerDisplayNm;
        public String couponStatusCd;
        public String issueRouteCd;
        public LocalDateTime issuedAt;
        public LocalDateTime usageStartAt;
        public LocalDateTime expiresAt;
        public String orderNo;
        public long rowVer;
    }

    public static class AdminCouponHist {
        public long afterMemberCouponRowVer;
        public String couponEventTypeCd;
        public String couponEventReasonCd;
        public String beforeStatusCd;
        public String afterStatusCd;
        public String eventDetailDesc;
        public String orderNo;
        public String processedByAdminNm;
        public LocalDateTime occurredAt;
    }

    /** 고객 쿠폰함 한 줄 */
    public static class WalletRow {
        public long memberCouponId;
        public String discountPolicyTypeCd;
        public String customerDisplayNm;
        public String noticeDesc;
        public String benefitMethodCd;
        public Long discountAmt;
        public BigDecimal discountRt;
        public Long maxDiscountAmt;
        public long minPurchaseAmt;
        public String statusCd;
        public LocalDateTime usageStartAt;
        public LocalDateTime expiresAt;
        public String issueRouteCd;
        public String orderNo;
        public LocalDateTime usedAt;
        public LocalDateTime sortAt;
    }
}
