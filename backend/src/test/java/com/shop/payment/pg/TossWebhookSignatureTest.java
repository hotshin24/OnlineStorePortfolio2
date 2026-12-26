package com.shop.payment.pg;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.jupiter.api.Assertions.*;

class TossWebhookSignatureTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-26T10:00:00Z"), ZoneOffset.UTC);
    @Test void acceptsAnyMatchingSignatureAndChecksTime() throws Exception {
        String secret = "a".repeat(64), body = "{\"eventType\":\"PAYMENT_STATUS_CHANGED\"}", time = "2026-12-26T19:00:00+09:00";
        Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = "v1:" + Base64.getEncoder().encodeToString(mac.doFinal((body + ":" + time).getBytes(StandardCharsets.UTF_8)));
        assertTrue(TossWebhookSignature.valid(secret, body, time, "v1:AA==," + signature, clock));
        assertFalse(TossWebhookSignature.valid(secret, body + " ", time, signature, clock));
        assertFalse(TossWebhookSignature.valid(secret, body, time, signature, Clock.offset(clock, Duration.ofMinutes(6))));
        assertFalse(TossWebhookSignature.valid(secret, body, null, null, clock));
        assertTrue(TossWebhookSignature.valid("", body, null, null, clock));
    }
}
