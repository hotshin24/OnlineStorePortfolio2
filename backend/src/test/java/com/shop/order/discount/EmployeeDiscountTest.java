package com.shop.order.discount;

import com.shop.order.discount.DiscountResolver.Coupon;
import com.shop.order.discount.DiscountResolver.Line;
import com.shop.order.discount.DiscountResolver.Policy;
import com.shop.order.discount.EmployeeDiscount.Plan;
import com.shop.promotion.rule.DiscountRules.Benefit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** 임직원 할인 고르기 (PM-204 A ~ PM-206 A, PM-25 A). DB 없음 */
class EmployeeDiscountTest {

    private static final BigDecimal THIRTY = new BigDecimal("30");
    private static final long PLENTY = 2_000_000;

    private static Policy policy(long id, String rate, boolean grade, boolean employee) {
        return new Policy(id, "PRM2612%04d".formatted(id), new Benefit.Rate(new BigDecimal(rate), null), 0, grade, employee, LocalDateTime.of(2026, 12, 31, 0, 0));
    }

    private static Plan plan(long[] sale, long[] grade, long left, List<List<Policy>> instants, Coupon... coupons) {
        return EmployeeDiscount.best(sale, grade, EmployeeDiscount.full(sale, new boolean[sale.length], THIRTY), left, (amt, emp) -> {
            List<Line> lines = new ArrayList<>();
            for (int i = 0; i < sale.length; i++) lines.add(new Line(sale[i], 1, amt[i], instants.get(i), i < coupons.length ? coupons[i] : null, true, emp[i]));
            return DiscountResolver.resolve(lines, null);
        });
    }

    private static List<Long> amounts(Plan p) { return p.resolved().amounts().lines().stream().map(OrderDiscounts.LineResult::gradeAmt).toList(); }

    @Test
    @DisplayName("299,000원 코트: 등급 2%(5,980원)와 임직원 30%(89,700원) 가운데 큰 89,700원만. 원 미만은 버리고 제외 상품은 하지 않는다")
    void biggerOne() {
        Plan p = plan(new long[]{299_000}, new long[]{5_980}, PLENTY, List.of(List.of()));
        assertThat(amounts(p)).containsExactly(89_700L);
        assertThat(p.employee()).containsExactly(true);
        assertThat(p.limited()).isFalse();
        assertThat(EmployeeDiscount.full(new long[]{33_333, 10_000}, new boolean[]{false, true}, THIRTY)).containsExactly(9_999L, 0L);
    }

    @Test
    @DisplayName("한도가 20,000원 남았으면 20,000원만. 등급 할인이 같거나 크면 등급 할인을 주고 한도를 아낀다. 남은 한도가 없거나 넘었으면 등급 할인")
    void limit() {
        Plan p = plan(new long[]{299_000}, new long[]{5_980}, 20_000, List.of(List.of()));
        assertThat(p.total()).isEqualTo(20_000);
        assertThat(p.limited()).isTrue();
        for (long left : new long[]{5_980, 0, -700_000}) {
            Plan none = plan(new long[]{299_000}, new long[]{5_980}, left, List.of(List.of()));
            assertThat(none.total()).as("남은 한도 " + left).isZero();
            assertThat(amounts(none)).containsExactly(5_980L);
        }
    }

    @Test
    @DisplayName("모자란 한도는 상품 금액의 비율로 나눈다. 나눈 몫이 등급 할인보다 작은 상품은 등급 할인을 받고 그 몫은 다른 상품이 받는다")
    void shared() {
        assertThat(amounts(plan(new long[]{100_000, 50_000}, new long[]{0, 0}, 15_000, List.of(List.of(), List.of())))).containsExactly(10_000L, 5_000L);
        Plan p = plan(new long[]{100_000, 50_000}, new long[]{0, 6_000}, 15_000, List.of(List.of(), List.of()));
        assertThat(amounts(p)).containsExactly(15_000L, 6_000L);
        assertThat(p.employee()).containsExactly(true, false);
    }

    @Test
    @DisplayName("임직원 할인과 함께 못 쓰는 할인이 더 유리하면 그 상품은 등급 할인으로 다시 견주고, 아낀 한도는 다른 상품이 받는다")
    void notStackable() {
        List<Policy> half = List.of(policy(1, "50", true, false));
        Plan p = plan(new long[]{100_000, 100_000}, new long[]{3_000, 0}, 30_000, List.of(half, List.of()));
        assertThat(amounts(p)).containsExactly(3_000L, 30_000L);   // 50,000 + 등급 3,000 / 임직원 30,000
        assertThat(p.employee()).containsExactly(false, true);
        assertThat(p.resolved().amounts().total()).isEqualTo(83_000);
        assertThat(p.limited()).isFalse();
        // 덜 유리하면 임직원 할인을 받고 그 할인은 걸지 않는다
        Plan q = plan(new long[]{100_000}, new long[]{3_000}, PLENTY, List.of(List.of(policy(2, "20", true, false))));
        assertThat(amounts(q)).containsExactly(30_000L);
        assertThat(q.resolved().instantPolicyId()).containsExactly((Long) null);
    }

    @Test
    @DisplayName("아무 주문이나 5,000개: 한도를 넘지 않고, 임직원 할인을 안 했을 때보다 비싸지지 않으며, 상품마다 등급과 임직원 가운데 하나만 있다")
    void random() {
        Random r = new Random(20261225);
        for (int t = 0; t < 5_000; t++) {
            int n = 1 + r.nextInt(5);
            long[] sale = new long[n], grade = new long[n];
            List<List<Policy>> instants = new ArrayList<>();
            Coupon[] coupons = new Coupon[n];
            for (int i = 0; i < n; i++) {
                sale[i] = 1_000 + r.nextInt(400_000);
                grade[i] = sale[i] * r.nextInt(6) / 100;
                instants.add(r.nextBoolean() ? List.of() : List.of(policy(i + 1, String.valueOf(1 + r.nextInt(60)), r.nextBoolean(), r.nextBoolean())));
                if (r.nextInt(3) == 0) coupons[i] = new Coupon(100 + i, policy(50 + i, String.valueOf(1 + r.nextInt(40)), r.nextBoolean(), r.nextBoolean()));
            }
            long left = r.nextInt(300_000) - 20_000;
            Plan p = plan(sale, grade, left, instants, coupons), without = plan(sale, grade, 0, instants, coupons);
            assertThat(p.total()).as("주문 " + t).isBetween(0L, Math.max(0, left));
            assertThat(p.resolved().amounts().total()).as("주문 " + t).isGreaterThanOrEqualTo(without.resolved().amounts().total()).isLessThanOrEqualTo(Arrays.stream(sale).sum());
            long[] full = EmployeeDiscount.full(sale, new boolean[n], THIRTY);
            for (int i = 0; i < n; i++) {
                long a = amounts(p).get(i);
                assertThat(a).isLessThanOrEqualTo(p.employee()[i] ? full[i] : grade[i]);
                if (p.employee()[i]) assertThat(a).isGreaterThan(grade[i]);
            }
        }
    }
}
