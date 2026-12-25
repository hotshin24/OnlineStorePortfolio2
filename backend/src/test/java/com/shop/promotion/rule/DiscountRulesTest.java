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
