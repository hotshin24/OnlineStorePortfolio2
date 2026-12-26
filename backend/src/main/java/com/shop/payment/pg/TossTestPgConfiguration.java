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
                                           @Value("${SHOP_ENVIRONMENT:local}") String environment,
                                           @Value("${SHOP_TOSS_CLIENT_KEY:}") String clientKey) {
        validatePair(secret, clientKey);
        return new TossTestPgClient(secret, environment, URI.create("https://api.tosspayments.com"), Duration.ofSeconds(10));
    }
    public static void validatePair(String secret, String clientKey) {
        if (secret == null || clientKey == null) throw new IllegalArgumentException("토스 테스트 설정을 확인하세요");
        boolean individual = secret.startsWith("test_sk_") && clientKey.startsWith("test_ck_") && clientKey.length() > 8;
        boolean widget = secret.startsWith("test_gsk_") && clientKey.startsWith("test_gck_") && clientKey.length() > 9;
        if ((!individual && !widget) || clientKey.toLowerCase(java.util.Locale.ROOT).contains("live"))
            throw new IllegalArgumentException("토스 테스트 설정을 확인하세요");
    }
}
