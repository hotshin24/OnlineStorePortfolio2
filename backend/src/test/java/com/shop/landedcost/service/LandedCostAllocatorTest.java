package com.shop.landedcost.service;

import com.shop.landedcost.service.LandedCostAllocator.Part;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** 부대비를 나누는 식만 (DB 없이) */
class LandedCostAllocatorTest {

    private static BigDecimal n(long v) { return BigDecimal.valueOf(v); }

    @Test
    @DisplayName("상품에 나눈 합은 청구와 같고 끝수는 비율이 가장 큰 상품에 붙는다. 관세가 모두 0이면 나눌 비율이 없다")
    void split() {
        Map<Long, BigDecimal> m = LandedCostAllocator.split(n(100), List.of(new Part(1, n(10), n(1)), new Part(2, n(10), n(3)), new Part(3, n(10), n(3))));
        assertThat(m).containsEntry(1L, n(14)).containsEntry(2L, n(44)).containsEntry(3L, n(42));
        assertThat(LandedCostAllocator.split(n(100), List.of(new Part(1, n(10), n(0))))).isEmpty();
    }

    @Test
    @DisplayName("몇 번으로 나눠 도착해도 몫은 음수가 되지 않고, 다 도착하면 합이 배분액과 같다")
    void cumulative() {
        Random r = new Random(28);
        for (int k = 0; k < 2_000; k++) {
            int qty = 1 + r.nextInt(300), got = 0;
            BigDecimal part = n(r.nextInt(1_000_000)), given = BigDecimal.ZERO;
            while (got < qty) {
                got += 1 + r.nextInt(qty - got);
                BigDecimal s = LandedCostAllocator.share(part, n(qty), n(got), given);
                assertThat(s.signum()).isNotNegative();
                given = given.add(s);
            }
            assertThat(given).isEqualByComparingTo(part);
        }
    }
}
