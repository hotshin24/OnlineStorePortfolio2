package com.shop.payment.pg;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class TossWebhookSignature {
    private TossWebhookSignature() {}
    public static boolean valid(String secret, String body, String time, String signatures, Clock clock) {
        if (secret == null || secret.isBlank()) return true;
        try {
            if (time == null || signatures == null || Duration.between(OffsetDateTime.parse(time).toInstant(), clock.instant()).abs().compareTo(Duration.ofMinutes(5)) > 0) return false;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = mac.doFinal((body + ":" + time).getBytes(StandardCharsets.UTF_8));
            for (String signature : signatures.split(",")) {
                String s = signature.trim();
                if (s.startsWith("v1:")) {
                    try { if (MessageDigest.isEqual(expected, Base64.getDecoder().decode(s.substring(3)))) return true; }
                    catch (IllegalArgumentException ignored) { }
                }
            }
        } catch (Exception ignored) { }
        return false;
    }
}
