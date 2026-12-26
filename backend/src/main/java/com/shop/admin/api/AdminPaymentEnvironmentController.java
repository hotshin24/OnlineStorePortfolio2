package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.common.security.WebhookRateLimitFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 결제 환경의 공개 가능한 상태만 조회한다. 키 원문은 보관하거나 응답하지 않는다. */
@RestController
public class AdminPaymentEnvironmentController {
    public record Keys(boolean secretKeyConfigured, boolean clientKeyConfigured,
                       boolean webhookSecurityKeyConfigured) {}
    public record Webhook(Integer limitPerMinute, Long rejectedLastHour, long rejectedSinceStartup) {}
    public record Environment(String pg, List<Object> providers, Keys keys, Webhook webhook) {}

    private final String pg;
    private final Keys keys;
    private final WebhookRateLimitFilter rateLimit;

    public AdminPaymentEnvironmentController(
            @Value("${shop.payment.pg.client:fake}") String client,
            @Value("${SHOP_TOSS_SECRET_KEY:}") String secret,
            @Value("${SHOP_TOSS_CLIENT_KEY:}") String clientKey,
            @Value("${SHOP_TOSS_WEBHOOK_SECURITY_KEY:}") String webhookKey,
            WebhookRateLimitFilter rateLimit) {
        this.pg = "toss-test".equals(client) ? "TOSS_TEST" : "FAKE";
        this.keys = new Keys(configured(secret), configured(clientKey), configured(webhookKey));
        this.rateLimit = rateLimit;
    }

    @GetMapping("/api/admin/payments/environment")
    @AdminPermission(menu = "PAY_PAYMENT", action = "READ")
    public Environment environment() {
        // 제공하지 않는 시간별 집계와 PG 통계는 0이나 연결 성공으로 꾸미지 않는다.
        return new Environment(pg, List.of(), keys,
                new Webhook(rateLimit.limitPerMinute(), null, rateLimit.rejectedSinceStartup()));
    }

    private static boolean configured(String value) { return value != null && !value.isBlank(); }
}
