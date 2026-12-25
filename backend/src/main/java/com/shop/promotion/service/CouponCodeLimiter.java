package com.shop.promotion.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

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
    private final Object[] locks = java.util.stream.Stream.generate(Object::new).limit(64).toArray();
    private final Clock clock;

    public CouponCodeLimiter(Clock clock) {
        this.clock = clock;
    }

    /**
     * 코드를 찾는다. 틀린 코드만 한 번으로 센다. 같은 회원의 찾기는 한 번에 하나씩 해서, 한꺼번에 보내도 상한보다 많이 알아맞힐 수 없다.
     * 맞는 코드를 여러 번 함께 눌러도 틀린 것으로 세지 않는다.
     * @param lookup 없는 코드면 null
     * @return 찾은 값. 틀렸으면 null
     * @throws Blocked 이미 상한만큼 틀렸다
     */
    <T> T find(String key, Supplier<T> lookup) {
        synchronized (locks[Math.floorMod(key.hashCode(), locks.length)]) {
            if (failures(key) >= MAX_FAILURES) throw new Blocked();
            T found = lookup.get();
            if (found == null) failed(key);
            return found;
        }
    }

    /** 찾기는 했지만 쓸 수 없는 코드(멈춤, 결재 전, 기간 밖)도 고객에게는 틀린 코드라 같이 센다 */
    void failed(String key) {
        Instant now = clock.instant();
        if (attempts.size() > CLEAN_SIZE) attempts.keySet().forEach(k -> attempts.computeIfPresent(k, (x, q) -> drop(q, now).isEmpty() ? null : q));
        attempts.compute(key, (k, q) -> {
            Deque<Instant> d = drop(q == null ? new ArrayDeque<>() : q, now);
            d.addLast(now);
            return d;
        });
    }

    private int failures(String key) {
        int[] n = {0};
        attempts.computeIfPresent(key, (k, q) -> {
            n[0] = drop(q, clock.instant()).size();
            return q.isEmpty() ? null : q;
        });
        return n[0];
    }

    static class Blocked extends RuntimeException {
        Blocked() { super(null, null, false, false); }
    }

    private static Deque<Instant> drop(Deque<Instant> q, Instant now) {
        while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(WINDOW))) q.pollFirst();
        return q;
    }
}
