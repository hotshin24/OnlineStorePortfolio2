package com.shop.payment.pg;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;
import static org.assertj.core.api.Assertions.assertThat;

@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class TossTestPgConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TossTestPgConfiguration.class, FakePgClient.class, TestClock.class);
    @Configuration(proxyBeanMethods = false)
    static class TestClock { @Bean Clock clock() { return Clock.systemUTC(); } }
    @Test void fakeIsDefaultAndRemainsAvailableWithToss() {
        runner.run(context -> assertThat(context).hasSingleBean(PgClient.class).hasSingleBean(FakePgClient.class));
        runner.withPropertyValues("shop.payment.pg.client=toss-test", "SHOP_TOSS_SECRET_KEY=test_gsk_fixture", "SHOP_TOSS_CLIENT_KEY=test_gck_fixture")
                .run(context -> assertThat(context).hasSingleBean(FakePgClient.class).hasSingleBean(TossTestPgClient.class));
    }
    @Test void matchingPairsStartAndMixedPairsFailWithoutKeyDiagnostics(org.springframework.boot.test.system.CapturedOutput output) {
        runner.withPropertyValues("shop.payment.pg.client=toss-test", "SHOP_TOSS_SECRET_KEY=test_sk_fixture", "SHOP_TOSS_CLIENT_KEY=test_ck_fixture")
                .run(context -> assertThat(context).hasSingleBean(TossTestPgClient.class));
        runner.withPropertyValues("shop.payment.pg.client=toss-test", "SHOP_TOSS_SECRET_KEY=test_sk_fixture", "SHOP_TOSS_CLIENT_KEY=test_gck_fixture")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("토스 테스트 설정");
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("IllegalArgumentException");
                    assertThat(context.getStartupFailure().toString()).doesNotContain("test_sk_fixture", "test_gck_fixture");
                });
        assertThat(output.getAll()).doesNotContain("test_sk_fixture", "test_ck_fixture", "test_gck_fixture");
    }
    @Test void missingKeyAndProductionRejectStartup() {
        runner.withPropertyValues("shop.payment.pg.client=toss-test").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("shop.payment.pg.client=toss-test", "SHOP_TOSS_SECRET_KEY=test_gsk_fixture", "SHOP_TOSS_CLIENT_KEY=test_gck_fixture", "SHOP_ENVIRONMENT=production")
                .run(context -> assertThat(context).hasFailed());
    }
}
