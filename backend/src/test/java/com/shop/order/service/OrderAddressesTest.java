package com.shop.order.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 같은 집을 찾는 해시에 넣는 상세 주소 (주문 8-3 A, OC-99 B, STB-76) */
class OrderAddressesTest {

    @ParameterizedTest(name = "[{0}] = [{1}]")
    @DisplayName("동·호를 다르게 적어도 같은 집")
    @CsvSource({"101동 202호, 101-202", "101동202호, 101-202", "101동 202, 101-202", "101 202, 101-202", "101 - 202호, 101-202", "101–202, 101-202", "제101동 제202호, 101-202",
            "101동 202호실, 101-202", "１０１동 ２０２호, 101-202", "가동 101호, 가-101", "a동 101호, A-101", "래미안 101동 202호, 래미안101-202", "202호, 202", "12층 1204호, 12층1204"})
    void same(String written, String home) {
        assertThat(OrderAddresses.home(written)).isEqualTo(home);
        assertThat(OrderAddresses.home(home)).isEqualTo(home);   // 한 번 더 해도 그대로
    }

    @Test
    @DisplayName("다른 집은 다르게 남는다")
    void different() {
        List<String> homes = List.of("101동 202호", "102동 202호", "101동 203호", "10동 1202호", "101동 1202호", "1동 1202호", "101202호", "가동 101호", "나동 101호", "101호", "B101호", "지하 101호", "1층 101호",
                "101동 2층", "101동 1층 202호", "101동 경비실", "자양동 101호");
        assertThat(homes.stream().map(OrderAddresses::home)).doesNotHaveDuplicates();
    }
}
