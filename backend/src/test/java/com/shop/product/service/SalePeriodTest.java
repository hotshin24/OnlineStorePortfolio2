package com.shop.product.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 판매 기간의 계산 (STB-81, PC-126 A, PC-139 A). DB 없음 */
class SalePeriodTest {

    private static LocalDateTime d(int day) { return LocalDateTime.of(2026, 12, day, 0, 0); }

    private static String state(int today, LocalDateTime[] starts, LocalDateTime[] ends) { return ProductQueryService.state(d(today), "ON_SALE", SalePeriod.start(starts), SalePeriod.end(ends)); }

    private static LocalDateTime[] of(LocalDateTime... v) { return v; }

    @Test
    @DisplayName("상품 종료를 앞당기면 컬러와 사이즈의 종료가 더 늦어도 끝난다. 상품 시작을 늦추면 컬러의 시작이 빨라도 열리지 않는다")
    void outerWins() {
        assertThat(state(20, of(null, null, d(1)), of(d(31), d(31), d(20)))).isEqualTo("ENDED");
        assertThat(state(19, of(null, null, d(1)), of(d(31), d(31), d(20)))).isEqualTo("ON_SALE");
        assertThat(state(9, of(d(1), d(5), d(10)), of(null, null, null))).isEqualTo("COMING_SOON");
        assertThat(state(10, of(d(1), d(5), d(10)), of(null, null, null))).isEqualTo("ON_SALE");
    }

    @Test
    @DisplayName("안쪽이 더 좁으면 안쪽을 따르고, 빈 값은 제한이 없다. 모두 비면 시작은 정해지지 않은 것, 종료는 없는 것")
    void innerAndEmpty() {
        assertThat(state(9, of(d(10), null, d(1)), of(null, null, null))).isEqualTo("COMING_SOON");
        assertThat(state(15, of(null, null, d(1)), of(d(15), null, d(31)))).isEqualTo("ENDED");
        assertThat(state(15, of(null, null, d(1)), of(null, null, null))).isEqualTo("ON_SALE");
        assertThat(SalePeriod.start(null, null)).isNull();
        assertThat(SalePeriod.end(null, null)).isNull();
    }

    @Test
    @DisplayName("저장할 때: 상위 기간과 같거나 안이면 되고, 한쪽이라도 벗어나거나 겹치지 않으면 안 된다")
    void within() {
        assertThat(SalePeriod.within(d(5), d(20), d(5), d(20))).isTrue();
        assertThat(SalePeriod.within(null, null, d(5), d(20))).isTrue();
        assertThat(SalePeriod.within(d(6), null, d(5), d(20))).isTrue();
        assertThat(SalePeriod.within(d(1), d(31), null, null)).isTrue();
        assertThat(SalePeriod.within(d(4), null, d(5), d(20))).isFalse();
        assertThat(SalePeriod.within(null, d(21), d(5), d(20))).isFalse();
        assertThat(SalePeriod.within(d(20), null, d(5), d(20))).isFalse();
        assertThat(SalePeriod.within(null, d(5), d(5), d(20))).isFalse();
    }
}
