package com.shop.resilience;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

import static org.assertj.core.api.Assertions.assertThat;

/** DB 없이 설정값만 본다. 장애 시험 도구의 자체 시험이라 전체 시험에서는 돌지 않는다: CHAOS_TOOLS_TEST=1일 때만 */
@EnabledIfEnvironmentVariable(named = "CHAOS_TOOLS_TEST", matches = "1")
class ChaosServerSettingsTest {

    static class Nothing {}

    @Test
    @DisplayName("장애 시험 서버의 설정이 application.yml을 이긴다: 서버 밖 결제사, 정기 배치 끔, 모델 끔")
    void ourSettingsWin() {
        try (var c = new SpringApplicationBuilder(Nothing.class).web(WebApplicationType.NONE).run(ChaosServer.withOurs("--server.port=8499"))) {
            var e = c.getEnvironment();
            assertThat(e.getProperty("shop.payment.pg.client")).isEqualTo("outside");
            assertThat(e.getProperty("shop.batch.scheduling.enabled")).isEqualTo("false");
            assertThat(e.getProperty("shop.ai.model.mode")).isEqualTo("OFF");
            assertThat(e.getProperty("server.port")).isEqualTo("8499");
            assertThat(e.getProperty("shop.notification.vendor.client")).isEqualTo("fake");   // application.yml을 읽었는지
        }
    }
}
