package com.shop.promotion.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 쿠폰 코드를 알아맞히는 시도의 제한: 회원마다 30분에 10번 틀리면 막는다. 로그인 없는 주문 조회(IM-954 A)와 같은 값이다.
 * 서버 메모리에만 두므로 서버를 다시 켜면 0부터 세고, 서버가 여러 대면 대마다 따로 센다.
 */
@Component
public class CouponCodeLimiter {

    static final int MAX_FAILURES = 10;
    static final Duration WINDOW = Duration.ofMinutes(30);
    private static final int CLEAN_SIZE = 10_000;

    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public CouponCodeLimiter(Clock clock) {
        this.clock = clock;
    }

    /** 먼저 한 번으로 세고, 코드가 맞았으면 release로 뺀다. 그래야 동시에 여러 번 보내도 상한을 넘지 못한다 */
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
}
