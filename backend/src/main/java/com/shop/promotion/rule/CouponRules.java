package com.shop.promotion.rule;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.OptionalLong;

/** 쿠폰이 사용 가능으로 돌아가는 처리와 할인 정책의 결재 판정 (PM-13 A, PM-171 A, PM-174 A, PM-179 A, PM-185 A, 확정설계_마케팅전시.md 8-1·9-3) */
public final class CouponRules {

    public enum State { AVAILABLE, RESERVED, USED, EXPIRED, REVOKED }

    /** UNDECIDED: 예산 결재 한도가 정해지지 않아 판정할 수 없다. 이때는 정책을 저장하거나 시작하지 않는다 */
    public enum Approval { REQUIRED, NOT_REQUIRED, UNDECIDED }

    private CouponRules() {}

    /** 결제 전 주문이 끝나 예약을 풀 때 차례로 거치는 상태. 이력은 하나마다 1행이다 */
    public static List<State> release(boolean policyRevoked, LocalDateTime expiresAt, LocalDateTime now) {
        if (!now.isBefore(expiresAt)) return List.of(State.EXPIRED);
        return policyRevoked ? List.of(State.AVAILABLE, State.REVOKED) : List.of(State.AVAILABLE);
    }

    /** 쿠폰이 걸린 상품이 모두 취소·반품됐을 때. 만료가 지났으면 사용 그대로라 비어 있다 */
    public static List<State> restore(boolean policyRevoked, LocalDateTime expiresAt, LocalDateTime now) {
        return now.isBefore(expiresAt) ? release(policyRevoked, expiresAt, now) : List.of();
    }

    /** 쿠폰 1장이 가장 많이 깎는 금액. 정률인데 최대 할인 금액이 없으면 계산할 수 없다. 무료배송 쿠폰은 기본 배송비를 정액으로 넘긴다 */
    public static OptionalLong maxPerCoupon(DiscountRules.Benefit benefit) {
        return switch (benefit) {
            case DiscountRules.Benefit.Fixed f -> OptionalLong.of(f.amt());
            case DiscountRules.Benefit.Rate r -> r.maxAmt() == null ? OptionalLong.empty() : OptionalLong.of(r.maxAmt());
        };
    }

    /** 정책이 쓸 수 있는 가장 큰 비용. 예산이 있으면 예산, 쿠폰이면 발급 한도 × 1장 최대. 그 밖에는 계산할 수 없다 */
    public static OptionalLong maxCost(boolean coupon, Long budgetAmt, Integer maxIssueQty, DiscountRules.Benefit benefit) {
        if (budgetAmt != null) return OptionalLong.of(budgetAmt);
        OptionalLong one = maxPerCoupon(benefit);
        return coupon && maxIssueQty != null && one.isPresent() ? OptionalLong.of(Math.multiplyExact((long) maxIssueQty, one.getAsLong())) : OptionalLong.empty();
    }

    /** @param costLimit 예산 결재 한도. 아직 [미정]이라 null일 수 있다 */
    public static Approval approval(DiscountRules.Benefit benefit, OptionalLong maxCost, BigDecimal rateLimit, Long costLimit) {
        if (benefit instanceof DiscountRules.Benefit.Rate r && r.rate().compareTo(rateLimit) > 0) return Approval.REQUIRED;
        if (maxCost.isEmpty()) return Approval.REQUIRED;
        if (costLimit == null) return Approval.UNDECIDED;
        return maxCost.getAsLong() > costLimit ? Approval.REQUIRED : Approval.NOT_REQUIRED;
    }
}
