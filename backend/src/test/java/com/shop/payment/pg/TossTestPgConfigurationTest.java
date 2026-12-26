package com.shop.payment.pg;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;
import static org.assertj.core.api.Assertions.assertThat;

class TossTestPgConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TossTestPgConfiguration.class, FakePgClient.class, TestClock.class);
    @Configuration(proxyBeanMethods = false)
    static class TestClock { @Bean Clock clock() { return Clock.systemUTC(); } }
    @Test void fakeIsDefaultAndRemainsAvailableWithToss() {
        runner.run(context -> assertThat(context).hasSingleBean(PgClient.class).hasSingleBean(FakePgClient.class));
        runner.withPropertyValues("shop.payment.pg.client=toss-test", "SHOP_TOSS_SECRET_KEY=test_gsk_fixture")
                .run(context -> assertThat(context).hasSingleBean(FakePgClient.class).hasSingleBean(TossTestPgClient.class));
    }
    @Test void missingKeyAndProductionRejectStartup() {
        runner.withPropertyValues("shop.payment.pg.client=toss-test").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("shop.payment.pg.client=toss-test", "SHOP_TOSS_SECRET_KEY=test_gsk_fixture", "SHOP_ENVIRONMENT=production")
                .run(context -> assertThat(context).hasFailed());
    }
}
