package com.shop.common.security;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

final class WebhookRateLimiter {
    private static final class Window {
        final long start;
        int count;
        Window(long start) { this.start = start; }
    }
    private final int limit;
    private final int maxAddresses;
    private final long windowNanos;
    private final LongSupplier ticker;
    private final Map<String, Window> addresses = new LinkedHashMap<>();

    WebhookRateLimiter(int limit, int windowSeconds, int maxAddresses, LongSupplier ticker) {
        if (limit < 1 || windowSeconds < 1 || maxAddresses < 1)
            throw new IllegalArgumentException("웹훅 제한 설정은 양수여야 합니다.");
        this.limit = limit;
        this.maxAddresses = maxAddresses;
        this.windowNanos = windowSeconds * 1_000_000_000L;
        this.ticker = ticker;
    }

    Integer limitPerMinute() {
        return windowNanos == 60_000_000_000L ? limit : null;
    }

    synchronized long retryAfter(String address) {
        long now = ticker.getAsLong();
        Iterator<Window> it = addresses.values().iterator();
        while (it.hasNext()) {
            Window first = it.next();
            if (now - first.start < windowNanos) break;
            it.remove();
        }
        Window w = addresses.get(address);
        if (w == null) {
            if (addresses.size() >= maxAddresses)
                return secondsLeft(now, addresses.values().iterator().next());
            w = new Window(now);
            addresses.put(address, w);
        }
        if (w.count >= limit) return secondsLeft(now, w);
        w.count++;
        return 0;
    }

    private long secondsLeft(long now, Window w) {
        return Math.max(1, (windowNanos - (now - w.start) + 999_999_999L) / 1_000_000_000L);
    }
}
