package com.shop.common.security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class WebhookRateLimitTest {
    @Test void addressWindow() {
        AtomicLong now = new AtomicLong();
        var limit = new WebhookRateLimiter(300, 60, 2, now::get);
        for (int i = 0; i < 300; i++) assertEquals(0, limit.retryAfter("192.0.2.1"));
        assertEquals(60, limit.retryAfter("192.0.2.1"));
        assertEquals(0, limit.retryAfter("192.0.2.2"));
        now.set(59_000_000_001L);
        assertEquals(1, limit.retryAfter("192.0.2.1"));
        now.set(60_000_000_000L);
        assertEquals(0, limit.retryAfter("192.0.2.1"));
    }

    @Test void boundedAddresses() {
        AtomicLong now = new AtomicLong();
        var limit = new WebhookRateLimiter(1, 60, 1, now::get);
        assertEquals(0, limit.retryAfter("192.0.2.1"));
        assertEquals(60, limit.retryAfter("192.0.2.2"));
        assertEquals(60, limit.retryAfter("192.0.2.1"));
        now.set(60_000_000_000L);
        assertEquals(0, limit.retryAfter("192.0.2.2"));
    }

    @Test void requestBoundary() throws Exception {
        var registry = new SimpleMeterRegistry();
        var filter = new WebhookRateLimitFilter(new WebhookRateLimiter(1, 60, 4, () -> 0L), registry);
        AtomicLong accepted = new AtomicLong();
        for (int i = 0; i < 2; i++) {
            var req = new MockHttpServletRequest("POST", "/api/pg/webhooks/toss");
            req.setRemoteAddr("192.0.2.1");
            req.addHeader("X-Forwarded-For", "198.51.100." + i);
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, (a, b) -> accepted.incrementAndGet());
            assertEquals(i == 0 ? 200 : 429, res.getStatus());
            if (i == 1) assertEquals("60", res.getHeader("Retry-After"));
        }
        assertEquals(1, accepted.get());
        assertEquals(1, registry.get("shop.webhook.rejected").counter().count());
        assertEquals(1, filter.rejectedSinceStartup());
        assertEquals(1, filter.limitPerMinute());
        var req = new MockHttpServletRequest("POST", "/api/pg/webhooks-other");
        filter.doFilter(req, new MockHttpServletResponse(), (a, b) -> accepted.incrementAndGet());
        assertEquals(2, accepted.get());
    }

    @Test void validConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new WebhookRateLimiter(0, 60, 1, () -> 0L));
        assertThrows(IllegalArgumentException.class, () -> new WebhookRateLimiter(1, 0, 1, () -> 0L));
        assertThrows(IllegalArgumentException.class, () -> new WebhookRateLimiter(1, 60, 0, () -> 0L));
    }
}
