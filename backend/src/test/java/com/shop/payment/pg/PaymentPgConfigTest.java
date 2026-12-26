package com.shop.payment.pg;

import com.shop.payment.api.PaymentController;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;

class PaymentPgConfigTest {
    @Test void configExposesClientOnlyForTossAndListsSupportedMethods() {
        var controller = new PaymentController(null);
        ReflectionTestUtils.setField(controller, "tossClientKey", "test_ck_fixture");
        assertThat(controller.pgConfig()).doesNotContainKey("clientKey");
        ReflectionTestUtils.setField(controller, "pgClientType", "toss-test");
        assertThat(controller.pgConfig()).containsEntry("clientKey", "test_ck_fixture");
        assertThat(controller.pgConfig().get("availableEasyPayProviders").toString())
                .contains("TOSS_PAY", "NAVER_PAY", "SAMSUNG_PAY", "APPLE_PAY").doesNotContain("KAKAO_PAY", "PAYCO");
    }
}
