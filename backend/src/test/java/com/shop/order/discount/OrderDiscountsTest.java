package com.shop.order.discount;

import com.shop.order.discount.OrderDiscounts.Line;
import com.shop.order.discount.OrderDiscounts.LineResult;
import com.shop.order.discount.OrderDiscounts.Result;
import com.shop.order.discount.OrderDiscounts.Shared;
import com.shop.promotion.rule.DiscountRules.Benefit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** 기대값은 질문 원문(PM-192, OC-391)의 예시와 손 계산이다 */
class OrderDiscountsTest {

    private static Benefit pct(String r) { return new Benefit.Rate(new BigDecimal(r), null); }
    private static Benefit won(long a) { return new Benefit.Fixed(a); }
    private static Line line(long sale) { return new Line(sale, 0, 0, null, null); }

    @Test
    @DisplayName("코트 200,000원에 즉시 할인 10%와 상품 쿠폰 10%: 20,000 + 18,000을 빼서 162,000원")
    void sequential() {
        Result r = OrderDiscounts.calculate(List.of(new Line(200_000, 0, 0, pct("10"), pct("10"))), null, null);
        assertThat(r.lines().get(0)).isEqualTo(new LineResult(0, 0, 20_000, 18_000, 0, 0));
    }

    @Test
    @DisplayName("네 할인이 모두 겹침: 100,000 → 즉시 10% 10,000 → 쿠폰 10% 9,000 → 장바구니 10% 8,100 → 결제 수단 10% 7,290. 등급 5%는 할인 전 금액의 5,000 그대로")
    void allFour() {
        Shared ten = new Shared(pct("10"), Set.of(0));
        Result r = OrderDiscounts.calculate(List.of(new Line(100_000, 5_000, 0, pct("10"), pct("10"))), ten, ten);
        assertThat(r.lines().get(0)).isEqualTo(new LineResult(5_000, 0, 10_000, 9_000, 8_100, 7_290));
        assertThat(r.total()).isEqualTo(39_390);
    }

    @Test
    @DisplayName("10,000원 양말 3켤레에 29,999원: 10,000 / 10,000 / 9,999 (OC-391 A)")
    void leftoverWon() {
        Result r = OrderDiscounts.calculate(List.of(line(10_000), line(10_000), line(10_000)), new Shared(won(29_999), Set.of(0, 1, 2)), null);
        assertThat(r.lines()).extracting(LineResult::cartCouponAmt).containsExactly(10_000L, 10_000L, 9_999L);
    }

    @Test
    @DisplayName("이미 많이 깎인 상품은 남은 금액까지만 받고 넘는 몫은 다른 상품이 받는다")
    void overflowMoves() {
        // 60,000원 상품은 즉시 할인으로 1,000원만 남음. 쿠폰 10,000원의 몫은 6,000이지만 1,000까지만, 5,000은 40,000원 상품으로
        Result r = OrderDiscounts.calculate(List.of(new Line(60_000, 0, 0, won(59_000), null), line(40_000)), new Shared(won(10_000), Set.of(0, 1)), null);
        assertThat(r.lines()).extracting(LineResult::cartCouponAmt).containsExactly(1_000L, 9_000L);
        assertThat(r.cartCouponTotal()).isEqualTo(10_000);
    }

    @Test
    @DisplayName("등급 할인의 몫을 먼저 비워 둔다: 5,000원(즉시 90%)과 13,645원, 등급 10%, 장바구니 쿠폰 1,000원이면 낼 돈 11,281원 (23번이 찾은 예)")
    void gradeRoomFirst() {
        Result r = OrderDiscounts.calculate(List.of(new Line(5_000, 500, 0, pct("90"), null), new Line(13_645, 1_364, 0, null, null)), new Shared(won(1_000), Set.of(0, 1)), null);
        assertThat(r.lines()).extracting(LineResult::cartCouponAmt).containsExactly(0L, 1_000L);
        assertThat(5_000 + 13_645 - r.total()).isEqualTo(11_281);
    }

    @Test
    @DisplayName("등급 할인 때문에 상품값을 넘으면 뒤에 매긴 할인부터 줄이고, 0원이 된 쿠폰은 쓰지 않은 것이다")
    void reduceFromTheBack() {
        // 10,000: 등급 2,000 + 즉시 7,000 + 쿠폰 3,000(남은 전부) + 장바구니 0 = 12,000 → 쿠폰을 1,000으로
        Result a = OrderDiscounts.calculate(List.of(new Line(10_000, 2_000, 0, won(7_000), won(5_000))), null, null);
        assertThat(a.lines().get(0)).isEqualTo(new LineResult(2_000, 0, 7_000, 1_000, 0, 0));
        // 등급 3,000 + 즉시 7,000이면 쿠폰은 0
        Result b = OrderDiscounts.calculate(List.of(new Line(10_000, 3_000, 0, won(7_000), won(5_000))), null, null);
        assertThat(b.lines().get(0).couponAmt()).isZero();
    }

    @Test
    @DisplayName("대상이 아닌 상품은 깎이지 않고, 원 미만은 버린다")
    void targetsAndRounding() {
        Result r = OrderDiscounts.calculate(List.of(line(9_990), line(9_990)), new Shared(pct("12.5"), Set.of(1)), null);
        assertThat(r.lines()).extracting(LineResult::cartCouponAmt).containsExactly(0L, 1_248L);   // 1,248.75
    }

    @Test
    @DisplayName("무작위 20만 주문: 상품마다 할인 ≤ 상품값, 등급·임직원은 그대로, 장바구니 할인의 합은 따로 셈한 금액과 꼭 같다(남은 자리가 모자랄 때만 그만큼)")
    void random() {
        Random rnd = new Random(20261225);
        for (int k = 0; k < 200_000; k++) {
            int n = 1 + rnd.nextInt(6);
            boolean fixedPart = rnd.nextBoolean();
            List<Line> lines = new ArrayList<>();
            Set<Integer> targets = new HashSet<>();
            for (int i = 0; i < n; i++) {
                long sale = rnd.nextInt(4) == 0 ? rnd.nextInt(5) : 10L * rnd.nextInt(30_000);
                long grade = fixedPart && sale > 0 ? rnd.nextLong(sale + 1) / 2 : 0, emp = fixedPart && sale > 0 ? rnd.nextLong(sale + 1) / 2 : 0;
                lines.add(new Line(sale, grade, emp, any(rnd), any(rnd)));
                if (rnd.nextInt(4) > 0) targets.add(i);
            }
            Benefit cart = any(rnd), method = any(rnd);
            Shared c = cart == null ? null : new Shared(cart, targets), m = method == null ? null : new Shared(method, targets);
            Result r = OrderDiscounts.calculate(lines, c, m);
            for (int i = 0; i < n; i++) {
                LineResult x = r.lines().get(i);
                assertThat(x.total()).isBetween(0L, lines.get(i).saleAmt());
                assertThat(List.of(x.promotionAmt(), x.couponAmt(), x.cartCouponAmt(), x.paymentMethodAmt())).allMatch(v -> v >= 0);
                assertThat(x.gradeAmt()).isEqualTo(lines.get(i).gradeAmt());
                assertThat(x.employeeAmt()).isEqualTo(lines.get(i).employeeAmt());
                if (!targets.contains(i)) assertThat(x.cartCouponAmt() + x.paymentMethodAmt()).isZero();
            }
            if (c != null) {
                long base = IntStream.range(0, n).filter(targets::contains).mapToLong(i -> lines.get(i).saleAmt() - r.lines().get(i).promotionAmt() - r.lines().get(i).couponAmt()).sum();
                long room = base - IntStream.range(0, n).filter(targets::contains).mapToLong(i -> lines.get(i).gradeAmt() + lines.get(i).employeeAmt()).sum();
                assertThat(r.cartCouponTotal()).isEqualTo(Math.min(expected(cart, base), room));
            }
        }
    }

    private static Benefit any(Random rnd) {
        return switch (rnd.nextInt(4)) {
            case 0 -> null;
            case 1 -> won(1 + rnd.nextInt(200_000));
            case 2 -> new Benefit.Rate(BigDecimal.valueOf(1 + rnd.nextInt(1000), 1), 1L + rnd.nextInt(50_000));
            default -> new Benefit.Rate(BigDecimal.valueOf(1 + rnd.nextInt(1000), 1), null);
        };
    }

    /** 계산기와 따로 정수로 셈한다 */
    private static long expected(Benefit b, long base) {
        return switch (b) {
            case Benefit.Fixed f -> Math.min(f.amt(), base);
            case Benefit.Rate r -> {
                long d = r.rate().movePointRight(1).longValueExact() * base / 1000;
                yield r.maxAmt() == null ? d : Math.min(d, r.maxAmt());
            }
        };
    }
}
