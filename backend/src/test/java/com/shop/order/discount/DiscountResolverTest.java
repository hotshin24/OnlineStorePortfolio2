package com.shop.order.discount;

import com.shop.order.discount.DiscountResolver.*;
import com.shop.order.discount.PolicyMatcher.Product;
import com.shop.order.discount.PolicyMatcher.Target;
import com.shop.order.discount.PolicyMatcher.TargetType;
import com.shop.promotion.rule.DiscountRules.Benefit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DiscountResolverTest {

    private static final LocalDateTime END = LocalDateTime.of(2027, 1, 1, 0, 0);

    private static Policy pct(long id, String rate, boolean stack) { return new Policy(id, "PRM2612%04d".formatted(id), new Benefit.Rate(new BigDecimal(rate), null), 0, stack, END); }
    private static Policy won(long id, long amt, long min) { return new Policy(id, "PRM2612%04d".formatted(id), new Benefit.Fixed(amt), min, true, END); }
    private static Line line(long sale, long grade, List<Policy> instants, Coupon c) { return new Line(sale, grade, instants, c, true); }

    @Test
    @DisplayName("즉시 할인이 여럿이면 많이 깎이는 것 하나만. 최소 구매 금액은 그 정책의 대상 상품을 더해 본다")
    void bestInstant() {
        Policy ten = pct(1, "10", true), fixed = won(2, 15_000, 150_000);
        Resolved r = DiscountResolver.resolve(List.of(line(100_000, 0, List.of(ten, fixed), null), line(60_000, 0, List.of(fixed), null)), null);
        assertThat(r.instantPolicyId()).containsExactly(2L, 2L);   // 두 상품 합 160,000 ≥ 150,000
        Resolved alone = DiscountResolver.resolve(List.of(line(100_000, 0, List.of(ten, fixed), null)), null);
        assertThat(alone.instantPolicyId()).containsExactly(1L);
        assertThat(alone.amounts().total()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("등급 할인과 함께 못 쓰는 쿠폰: 더 깎이면 등급을 빼고, 덜 깎이거나 같으면 쿠폰을 쓰지 않고 남긴다")
    void nonStackable() {
        Resolved coupon = DiscountResolver.resolve(List.of(line(100_000, 5_000, List.of(), new Coupon(71, pct(1, "10", false)))), null);
        assertThat(coupon.amounts().lines().get(0)).satisfies(x -> { assertThat(x.gradeAmt()).isZero(); assertThat(x.couponAmt()).isEqualTo(10_000); });
        Resolved grade = DiscountResolver.resolve(List.of(line(100_000, 10_000, List.of(), new Coupon(71, pct(1, "10", false)))), null);
        assertThat(grade.amounts().lines().get(0)).satisfies(x -> { assertThat(x.gradeAmt()).isEqualTo(10_000); assertThat(x.couponAmt()).isZero(); });
        assertThat(grade.unused()).containsEntry(71L, Unused.BETTER_GRADE_DISCOUNT);
    }

    @Test
    @DisplayName("등급 할인이 유리해 즉시 할인을 버리면, 함께 쓸 수 있는 다음 즉시 할인을 건다")
    void nextInstant() {
        Resolved r = DiscountResolver.resolve(List.of(line(100_000, 9_000, List.of(pct(1, "8", false), pct(2, "3", true)), null)), null);
        assertThat(r.instantPolicyId()).containsExactly(2L);
        assertThat(r.amounts().total()).isEqualTo(12_000);
    }

    @Test
    @DisplayName("장바구니 쿠폰: 최소 구매 금액은 대상 상품의 할인 전 금액. 등급과 못 쓰면 대상 상품의 등급 할인 합과 견준다")
    void cart() {
        Coupon c = new Coupon(80, won(5, 10_000, 100_000));
        List<Line> two = List.of(line(60_000, 0, List.of(pct(1, "50", true)), null), line(40_000, 0, List.of(), null));
        assertThat(DiscountResolver.resolve(two, new CartCoupon(c, Set.of(0, 1))).amounts().cartCouponTotal()).isEqualTo(10_000);
        assertThat(DiscountResolver.resolve(two, new CartCoupon(c, Set.of(0))).unused()).containsEntry(80L, Unused.MIN_PURCHASE);
        assertThat(DiscountResolver.resolve(two, new CartCoupon(c, Set.of())).unused()).containsEntry(80L, Unused.NOT_TARGET);

        Coupon alone = new Coupon(81, pct(6, "10", false));
        List<Line> graded = List.of(line(100_000, 3_000, List.of(), null), line(100_000, 3_000, List.of(), null));
        Resolved r = DiscountResolver.resolve(graded, new CartCoupon(alone, Set.of(0)));
        assertThat(r.amounts().lines()).extracting(OrderDiscounts.LineResult::gradeAmt).containsExactly(0L, 3_000L);   // 대상이 아닌 상품의 등급 할인은 그대로
        assertThat(r.amounts().cartCouponTotal()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("쿠폰 제외 상품에는 상품 쿠폰을 쓰지 못한다. 즉시 할인은 걸린다")
    void couponExcluded() {
        Resolved r = DiscountResolver.resolve(List.of(new Line(50_000, 0, List.of(pct(1, "10", true)), new Coupon(9, won(3, 1_000, 0)), false)), null);
        assertThat(r.unused()).containsEntry(9L, Unused.NOT_TARGET);
        assertThat(r.amounts().total()).isEqualTo(5_000);
    }

    @Test
    @DisplayName("대상: 포함 행이 없으면 전 상품, 제외가 먼저, 상위 분류와 상위 브랜드는 아래까지")
    void targets() {
        Product coat = new Product(1, 11, Set.of(100L, 110L, 111L), Set.of(5L, 50L), 26);
        assertThat(PolicyMatcher.matches(List.of(), coat)).isTrue();
        assertThat(PolicyMatcher.matches(List.of(new Target(TargetType.CATEGORY, true, 100L)), coat)).isTrue();
        assertThat(PolicyMatcher.matches(List.of(new Target(TargetType.BRAND, true, 5L)), coat)).isTrue();
        assertThat(PolicyMatcher.matches(List.of(new Target(TargetType.CATEGORY, true, 200L)), coat)).isFalse();
        assertThat(PolicyMatcher.matches(List.of(new Target(TargetType.CATEGORY, true, 100L), new Target(TargetType.STYLE_COLOR, false, 11L)), coat)).isFalse();
        assertThat(PolicyMatcher.matches(List.of(new Target(TargetType.STYLE, false, 2L)), coat)).isTrue();
        assertThat(PolicyMatcher.matches(List.of(new Target(TargetType.MEMBER_GRADE, true, "VIP")), coat)).isTrue();
        assertThat(PolicyMatcher.matchesGrade(List.of(new Target(TargetType.MEMBER_GRADE, true, "VIP")), "GOLD")).isFalse();
        assertThat(PolicyMatcher.matchesGrade(List.of(new Target(TargetType.MEMBER_GRADE, false, "VIP")), "GOLD")).isTrue();
    }
}
