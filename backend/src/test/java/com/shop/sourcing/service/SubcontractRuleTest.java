package com.shop.sourcing.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 하도급법 적용 판정 (WC-438 A, NS-123 A) */
class SubcontractRuleTest {

    @ParameterizedTest(name = "{0}, 매출 {1}, 기업집단 {2} → {3}")
    @DisplayName("중소기업은 늘 적용. 중견기업은 우리 회사가 기업집단이거나 매출이 2조 원을 넘을 때만. 대기업과 해외는 적용하지 않는다")
    @CsvSource({"SME, 375000000000, false, true", "MIDSIZE, 375000000000, false, false", "MIDSIZE, 2000000000000, false, false", "MIDSIZE, 2000000000001, false, true",
            "MIDSIZE, 375000000000, true, true", "LARGE, 9000000000000, true, false", "OVERSEAS, 9000000000000, true, false", ", 9000000000000, true, false"})
    void applied(String size, long revenue, boolean group, boolean expected) {
        assertThat(SubcontractRule.applied(size, revenue, group)).isEqualTo(expected);
    }
}
