package com.shop.order.discount;

import com.shop.order.discount.BundlePlanner.Bundle;
import com.shop.order.discount.DiscountResolver.Coupon;
import com.shop.order.discount.DiscountResolver.Line;
import com.shop.order.discount.DiscountResolver.Policy;
import com.shop.order.discount.DiscountResolver.Resolved;
import com.shop.promotion.rule.DiscountRules.Benefit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** 함께 구매 할인: 짝 수만큼, 짝을 이룬 상품에만, 고객이 낼 돈이 가장 적은 짝으로 (PM-24 A, PM-196 A) */
class BundlePlannerTest {

    private static final LocalDateTime END = LocalDateTime.of(2027, 1, 1, 0, 0);

    private static Policy pct(long id, int rate, boolean stack) { return new Policy(id, "PRM2612%04d".formatted(id), new Benefit.Rate(new BigDecimal(rate), null), 0, stack, END); }
    private static Policy won(long id, long amt) { return new Policy(id, "PRM2612%04d".formatted(id), new Benefit.Fixed(amt), 0, true, END); }
    private static Line line(long unit, int qty) { return new Line(unit * qty, qty, 0, List.of(), null, true); }
    private static Bundle pair(Policy p, Set<Integer> a, Set<Integer> b) { return new Bundle(p, Map.of(1, 1, 2, 1), Map.of(1, a, 2, b)); }
    private static List<Long> promotion(Resolved r) { return r.amounts().lines().stream().map(x -> x.promotionAmt()).toList(); }

    @Test
    @DisplayName("재킷 두 벌과 팬츠 한 벌이면 짝은 하나다: 298,000원의 10%")
    void onePair() {
        Resolved r = DiscountResolver.resolve(List.of(line(199_000, 2), line(99_000, 1)), null, List.of(pair(pct(1, 10, true), Set.of(0), Set.of(1))));
        assertThat(promotion(r)).containsExactly(19_900L, 9_900L);
        assertThat(r.instantPolicyId()).containsExactly(1L, 1L);
    }

    @Test
    @DisplayName("정액은 짝마다 매기고 남은 원까지 나눈다. 짝이 없으면 할인도 없다")
    void fixedPerPair() {
        Bundle b = pair(won(1, 10_000), Set.of(0), Set.of(1));
        assertThat(promotion(DiscountResolver.resolve(List.of(line(39_000, 3), line(29_000, 2)), null, List.of(b)))).containsExactly(11_471L, 8_529L).satisfies(x -> assertThat(x.get(0) + x.get(1)).isEqualTo(20_000));
        assertThat(DiscountResolver.resolve(List.of(line(39_000, 3), line(50_000, 1)), null, List.of(pair(won(1, 10_000), Set.of(0), Set.of()))).amounts().total()).isZero();
    }

    @Test
    @DisplayName("비싼 것부터가 아니라 쿠폰까지 셈한 금액이 가장 적은 짝을 고른다: 513,650원이 아니라 499,600원")
    void cheapestForCustomer() {
        List<Line> lines = List.of(new Line(299_000, 1, 0, List.of(), new Coupon(9, pct(3, 50, true)), true), line(290_000, 1), line(99_000, 1));
        Resolved r = DiscountResolver.resolve(lines, null, List.of(pair(pct(1, 10, true), Set.of(0, 1), Set.of(2))));
        assertThat(688_000 - r.amounts().total()).isEqualTo(499_600);
        assertThat(r.instantPolicyId()).containsExactly(null, 1L, 1L);
    }

    @Test
    @DisplayName("즉시 할인이 더 유리하면 짝을 짓지 않고, 등급 할인과 함께 못 쓰는 짝은 등급 할인보다 클 때만 짓는다")
    void others() {
        List<Line> sale = List.of(new Line(100_000, 1, 0, List.of(pct(2, 30, true)), null, true), line(50_000, 1));
        Bundle b = pair(pct(1, 10, true), Set.of(0), Set.of(1));
        assertThat(DiscountResolver.resolve(sale, null, List.of(b)).instantPolicyId()).containsExactly(2L, null);
        List<Line> grade = List.of(new Line(100_000, 1, 5_000, List.of(), null, true), new Line(50_000, 1, 2_500, List.of(), null, true));
        Resolved small = DiscountResolver.resolve(grade, null, List.of(pair(pct(1, 5, false), Set.of(0), Set.of(1))));
        assertThat(small.amounts().lines()).extracting(x -> x.gradeAmt()).containsExactly(5_000L, 2_500L);
        Resolved big = DiscountResolver.resolve(grade, null, List.of(pair(pct(1, 6, false), Set.of(0), Set.of(1))));
        assertThat(big.amounts().lines()).extracting(x -> x.gradeAmt()).containsExactly(0L, 0L);
        assertThat(big.amounts().total()).isEqualTo(9_000);
    }

    @Test
    @DisplayName("한 상품은 한 정책의 짝에만 든다. 정책이 둘이면 합이 큰 쪽으로 나눈다")
    void twoPolicies() {
        // 0번 재킷은 두 정책 모두의 대상이다. 1번 정책에 쓰면 30,000, 2번에 쓰면 20,000
        Resolved r = DiscountResolver.resolve(List.of(line(100_000, 1), line(50_000, 1), line(40_000, 1)), null,
                List.of(pair(won(1, 30_000), Set.of(0), Set.of(1)), pair(won(2, 20_000), Set.of(0), Set.of(2))));
        assertThat(r.instantPolicyId()).containsExactly(1L, 1L, null);
        assertThat(r.amounts().total()).isEqualTo(30_000);
    }

    @Test
    @DisplayName("값과 할인이 같은 상품은 묶어서 보고, 그래도 1,000가지를 넘으면 두 가지만 견주고 그렇다고 알린다")
    void limits() {
        List<Line> same = new ArrayList<>(IntStream.range(0, 10).mapToObj(i -> line(100_000, 9)).toList());
        same.add(line(50_000, 40));
        Set<Integer> tops = IntStream.range(0, 10).boxed().collect(Collectors.toSet());
        Resolved a = DiscountResolver.resolve(same, null, List.of(pair(pct(1, 10, true), tops, Set.of(10))));
        assertThat(a.exact()).isTrue();
        assertThat(a.amounts().total()).isEqualTo(600_000);
        List<Line> many = new ArrayList<>(IntStream.range(0, 10).mapToObj(i -> line(100_000 + i * 1_000, 9)).toList());
        many.add(line(50_000, 40));
        Resolved b = DiscountResolver.resolve(many, null, List.of(pair(pct(1, 10, true), tops, Set.of(10))));
        assertThat(b.exact()).isFalse();
        // 비싼 것부터 40벌: 109,000~106,000이 9벌씩 36벌, 105,000이 4벌
        assertThat(b.amounts().total()).isEqualTo((9 * (109_000 + 108_000 + 107_000 + 106_000) + 4 * 105_000 + 40 * 50_000) / 10);
    }
}
