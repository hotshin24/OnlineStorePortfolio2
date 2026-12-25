package com.shop.promotion.rule;

import com.shop.promotion.rule.DiscountRules.Benefit.*;
import com.shop.promotion.rule.DiscountRules.Candidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.shop.promotion.rule.DiscountRules.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DiscountRulesTest {

    private static Rate rate(String r, Long max) {
        return new Rate(new BigDecimal(r), max);
    }

    @Test
    @DisplayName("정액은 대상 금액까지, 정률은 원 미만 버림과 최대 할인 금액")
    void amounts() {
        assertThat(discount(new Fixed(5_000), 3_000)).isEqualTo(3_000);
        assertThat(discount(rate("12.5", null), 99_999)).isEqualTo(12_499);   // 12,499.875
        assertThat(discount(rate("20", 10_000L), 199_000)).isEqualTo(10_000);
        assertThat(discount(rate("0.1", null), 999)).isZero();
        assertThat(discount(rate("100", null), 999_999_999_999L)).isEqualTo(999_999_999_999L);
        assertThatThrownBy(() -> rate("0", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rate("100.1", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rate("12.55", null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("문서의 예: 재킷 199,000원과 팬츠 99,000원에 30,000원 → 20,034원과 9,966원")
    void allocateExample() {
        assertThat(allocate(30_000, List.of(199_000L, 99_000L))).containsExactly(20_034L, 9_966L);
        assertThat(allocate(10_000, List.of(30_000L, 30_000L, 30_000L))).containsExactly(3_334L, 3_333L, 3_333L);   // 같으면 번호가 빠른 행
        assertThat(allocate(0, List.of(0L, 0L))).containsExactly(0L, 0L);
        assertThatThrownBy(() -> allocate(3, List.of(1L, 1L))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("나누기 20,000번: 합계가 꼭 맞고 어느 행도 상품 금액을 넘지 않는다")
    void allocateInvariant() {
        Random r = new Random(16);
        for (int n = 0; n < 20_000; n++) {
            List<Long> amts = new ArrayList<>();
            for (int k = 1 + r.nextInt(10); k > 0; k--) amts.add(100L * (1 + r.nextInt(9_990)));
            long total = amts.stream().mapToLong(Long::longValue).sum(), d = r.nextLong(total * 9 / 10 + 1);
            List<Long> got = allocate(d, amts);
            assertThat(got.stream().mapToLong(Long::longValue).sum()).isEqualTo(d);
            for (int i = 0; i < amts.size(); i++) assertThat(got.get(i)).isBetween(0L, amts.get(i));
        }
    }

    @Test
    @DisplayName("[답 대기] 거의 전액 할인이면 남는 원이 가장 큰 행의 금액을 넘을 수 있다. 정해지지 않아 거절한다")
    void remainderOverflow() {
        assertThatThrownBy(() -> allocate(29_999, List.of(10_000L, 10_000L, 10_000L))).isInstanceOf(IllegalStateException.class);
        assertThat(allocate(30_000, List.of(10_000L, 10_000L, 10_000L))).containsExactly(10_000L, 10_000L, 10_000L);
    }

    @Test
    @DisplayName("고르기: 할인이 큰 것 → 먼저 끝나는 것 → 번호가 작은 것. 넣은 순서와 상관없다")
    void pickBest() {
        LocalDateTime t = LocalDateTime.of(2026, 12, 31, 0, 0);
        Candidate win = new Candidate("PRM26120002", 9_000, t);
        List<Candidate> all = new ArrayList<>(List.of(win, new Candidate("PRM26120001", 9_000, null), new Candidate("PRM26120003", 9_000, t),
                new Candidate("PRM26110001", 8_999, t.minusDays(9)), new Candidate("PRM26100001", 0, t.minusDays(20))));
        for (int n = 0; n < 50; n++) {
            Collections.shuffle(all, new Random(n));
            assertThat(best(all)).contains(win);
        }
        assertThat(best(List.of(new Candidate("PRM26100001", 0, t)))).isEmpty();
    }

    @Test
    @DisplayName("최소 구매 금액의 경계, 함께 구매의 짝 수")
    void minimumAndBundle() {
        assertThat(meetsMinimum(50_000, 50_000)).isTrue();
        assertThat(meetsMinimum(50_000, 49_999)).isFalse();
        assertThat(meetsMinimum(0, 0)).isTrue();
        assertThat(bundleCount(Map.of(1, 1, 2, 2), Map.of(1, 3, 2, 5))).isEqualTo(2);
        assertThat(bundleCount(Map.of(1, 1, 2, 1), Map.of(1, 3))).isZero();
    }
}
