package com.shop.inquiry.service;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 비회원 문의에서 표에 적을 자리가 없는 횟수: 접속 주소, 맞는 문의가 없는 시도, 본인인증으로 여는 시도 (CL-227 수정 A).
 * 서버 메모리에만 두므로 서버를 다시 켜면 0부터 세고, 여러 대면 대마다 따로 센다(1차 주문 조회의 제한과 같음).
 * 맞는 문의가 없는 시도의 기록은 그 시도의 답을 꾸미는 데만 쓴다. 이것으로 실제 문의의 주인을 막지 않는다:
 * 휴대폰 번호만 아는 사람이 아무 문의 번호나 넣어 주인을 잠글 수 있게 되기 때문이다.
 */
@Component
public class GuestAttempts {

    static final int IP_MAX = 10, RECOVERY_MAX = 5;   // 구현 상수 (확정표 1장)
    static final Duration IP_WINDOW = Duration.ofMinutes(30), DAY = Duration.ofHours(24);
    private static final int CLEAN_SIZE = 10_000;

    private final Map<String, Deque<Instant>> marks = new ConcurrentHashMap<>();
    private final Clock clock;

    public GuestAttempts(Clock clock) {
        this.clock = clock;
    }

    /** 한 번 센다. 이미 max면 세지 않고 false */
    boolean acquire(String key, int max, Duration window) {
        Instant now = clock.instant();
        if (marks.size() > CLEAN_SIZE) marks.keySet().forEach(k -> marks.computeIfPresent(k, (x, d) -> d.peekLast() == null || d.peekLast().isBefore(now.minus(DAY)) ? null : d));
        boolean[] ok = {false};
        marks.compute(key, (k, old) -> {
            Deque<Instant> d = drop(old == null ? new ArrayDeque<>() : old, now.minus(window));
            if (d.size() < max) {
                d.addLast(now);
                ok[0] = true;
            }
            return d;
        });
        return ok[0];
    }

    int count(String key, Duration window) {
        int[] n = {0};
        marks.computeIfPresent(key, (k, d) -> {
            n[0] = drop(d, clock.instant().minus(window)).size();
            return d;
        });
        return n[0];
    }

    /** 맞게 확인했으면 그 과정에서 센 것을 뺀다 */
    void release(String key, int n) {
        marks.computeIfPresent(key, (k, d) -> {
            for (int i = 0; i < n; i++) d.pollLast();
            return d.isEmpty() ? null : d;
        });
    }

    void clear(String key) {
        marks.remove(key);
    }

    private static Deque<Instant> drop(Deque<Instant> d, Instant from) {
        while (!d.isEmpty() && !d.peekFirst().isAfter(from)) d.pollFirst();
        return d;
    }

    /** 시험에서 처음 상태로 */
    public void clear() {
        marks.clear();
    }
}
