package com.shop.payable.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** 외화 대금을 나눌 때의 원화 (DB 없이) */
class SplitKrwTest {

    @Test
    @DisplayName("몇 번을 나눠도 조각마다 외화 x 환율과 1원 안이고 합은 처음 원화와 같다")
    void keepsWithinOneWon() {
        Random r = new Random(28);
        for (int k = 0; k < 3_000; k++) {
            BigDecimal rate = BigDecimal.valueOf(1 + r.nextInt(20_000_000), 4), f = BigDecimal.valueOf(100 + r.nextInt(9_000_000), 2);
            BigDecimal krw = f.multiply(rate).setScale(0, RoundingMode.HALF_UP), sum = BigDecimal.ZERO, all = krw;
            for (int n = 0; n < 12 && f.signum() > 0; n++) {
                BigDecimal part = f.multiply(BigDecimal.valueOf(r.nextDouble())).setScale(2, RoundingMode.DOWN), w = PurchaseLedgerService.splitKrw(f, krw, rate, part);
                assertThat(w.subtract(part.multiply(rate)).abs()).isLessThanOrEqualTo(BigDecimal.ONE);
                f = f.subtract(part);
                krw = krw.subtract(w);
                sum = sum.add(w);
                assertThat(krw.subtract(f.multiply(rate)).abs()).isLessThanOrEqualTo(BigDecimal.ONE);
            }
            assertThat(sum.add(krw)).isEqualByComparingTo(all);
        }
    }
}
