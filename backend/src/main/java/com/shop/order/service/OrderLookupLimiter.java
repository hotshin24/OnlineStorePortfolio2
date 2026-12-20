package com.shop.order.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 로그인 없는 주문 조회의 실패 횟수 제한 (구현 IM-954 A): 같은 접속 주소, 같은 주문번호마다 30분 동안 10번.
 * 서버 메모리에만 두므로 서버를 다시 켜면 0부터 세고, 서버가 여러 대면 대마다 따로 센다.
 */
@Component
public class OrderLookupLimiter {

    static final int MAX_FAILURES = 10;
    static final Duration WINDOW = Duration.ofMinutes(30);
    private static final int CLEAN_SIZE = 10_000;

    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public OrderLookupLimiter(Clock clock) {
        this.clock = clock;
    }

    /** 한 번으로 센다. 이미 상한이면 세지 않고 false */
    boolean acquire(String key) {
        Instant now = clock.instant();
        if (attempts.size() > CLEAN_SIZE) attempts.keySet().forEach(k -> attempts.computeIfPresent(k, (x, q) -> drop(q, now).isEmpty() ? null : q));
        boolean[] ok = {false};
        attempts.compute(key, (k, q) -> {
            Deque<Instant> d = drop(q == null ? new ArrayDeque<>() : q, now);
            if (d.size() < MAX_FAILURES) {
                d.addLast(now);
                ok[0] = true;
            }
            return d;
        });
        return ok[0];
    }

    /** 맞게 조회했으면 방금 센 것을 뺀다 */
    void release(String key) {
        attempts.computeIfPresent(key, (k, q) -> {
            q.pollLast();
            return q.isEmpty() ? null : q;
        });
    }

    private static Deque<Instant> drop(Deque<Instant> q, Instant now) {
        while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(WINDOW))) q.pollFirst();
        return q;
    }

    /** 시험에서 처음 상태로 */
    void clear() {
        attempts.clear();
    }
}
