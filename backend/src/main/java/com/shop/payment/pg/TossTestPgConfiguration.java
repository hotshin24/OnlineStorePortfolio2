package com.shop.payment.pg;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.net.URI;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "shop.payment.pg.client", havingValue = "toss-test")
public class TossTestPgConfiguration {
    @Bean TossTestPgClient tossTestPgClient(@Value("${SHOP_TOSS_SECRET_KEY:}") String secret,
                                           @Value("${SHOP_ENVIRONMENT:local}") String environment) {
        return new TossTestPgClient(secret, environment, URI.create("https://api.tosspayments.com"), Duration.ofSeconds(10));
    }
}
