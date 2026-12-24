package com.shop.ai.run;

import com.shop.ai.run.AiRunService.Context;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 화면이 함께 보내는 값은 화면마다 정한 모양만 받는다 (IM-1030) */
class AiContextTest {

    @ParameterizedTest(name = "{0} {1} → {2}")
    @DisplayName("화면 이름과 번호: 정해진 모양만 받고, 번호를 받지 않는 화면이나 다른 모양은 거절")
    @CsvSource({
            ", , true", "HOME, , true", "PRODUCT_DETAIL, MW26FWKN103, true", "STYLE_DETAIL, MS26STS001, true",
            "PRICE_REQUEST, PCR-20261217-001, true", "BATCH_RUN, 770, true", "SALES_STAT, 2026-12-01~2026-12-24, true",
            ", MW26FWKN103, false", "HOME, 770, false", "MBR_MEMBER, M0837965194, false", "home, , false", "SCREEN_1, , false",
            "PRODUCT_DETAIL, 00000000000, false", "STYLE_DETAIL, mw26fwkn103, false", "PRICE_REQUEST, 770, false",
            "BATCH_RUN, 0000000000, false", "BATCH_RUN, 1234567890, false", "SALES_STAT, null~null, false", "SALES_STAT, 000-0000-0000, false"})
    void shape(String screen, String target, boolean valid) {
        assertThat(new Context(screen, target).valid()).isEqualTo(valid);
    }
}
