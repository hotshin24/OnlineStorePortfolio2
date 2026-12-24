package com.shop.ops;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 관제의 DB 조회는 모두 여기를 지난다 (구현 IM-1053). 동시에 하나만 읽고(연결 1개), 3초를 넘기지 않고, 정한 시간 안의 결과는 화면이 몇 개든 함께 쓴다.
 * 읽지 못하면 마지막 값을 "오래된 값"으로 돌려준다. 업무 화면이 관제 때문에 연결을 기다리지 않게 하려는 것이다.
 */
@Component
public class OpsReader {

    private static final Logger log = LoggerFactory.getLogger(OpsReader.class);
    private static final long WAIT_SECONDS = 2;

    /** @param readAt 이 값을 DB에서 읽은 때. 한 번도 읽지 못했으면 value와 함께 null */
    public record Reading<T>(T value, LocalDateTime readAt, boolean stale) {}

    private record Kept(Object value, LocalDateTime readAt, long nanos) {}

    private final Map<String, Kept> kept = new ConcurrentHashMap<>();
    private final Semaphore one = new Semaphore(1, true);
    private final TransactionTemplate tx;
    private final Clock clock;

    public OpsReader(PlatformTransactionManager tm, Clock clock) {
        this.tx = new TransactionTemplate(tm);
        this.tx.setReadOnly(true);
        this.tx.setTimeout(3);
        this.clock = clock;
    }

    /** key는 정해진 몇 가지뿐이어야 한다(실행 번호처럼 끝없이 느는 값은 {@link #once}) */
    @SuppressWarnings("unchecked")
    public <T> Reading<T> read(String key, Duration keep, Supplier<T> query) {
        Kept k = kept.get(key);
        if (fresh(k, keep)) return new Reading<>((T) k.value(), k.readAt(), false);
        if (acquire()) {
            try {
                k = kept.get(key);   // 기다리는 동안 다른 요청이 읽었으면 그것을 쓴다
                if (fresh(k, keep)) return new Reading<>((T) k.value(), k.readAt(), false);
                Kept n = new Kept(tx.execute(s -> query.get()), LocalDateTime.now(clock), System.nanoTime());
                kept.put(key, n);
                return new Reading<>((T) n.value(), n.readAt(), false);
            } catch (DataAccessException | TransactionException e) {
                log.warn("관제 조회 {} 실패: {}", key, e.getClass().getSimpleName());
            } finally {
                one.release();
            }
        }
        return k == null ? new Reading<>(null, null, true) : new Reading<>((T) k.value(), k.readAt(), true);
    }

    /** 모아 두지 않는 조회. 읽지 못하면 stale */
    public <T> Reading<T> once(Supplier<T> query) {
        if (!acquire()) return new Reading<>(null, null, true);
        try {
            return new Reading<>(tx.execute(s -> query.get()), LocalDateTime.now(clock), false);
        } catch (DataAccessException | TransactionException e) {
            log.warn("관제 조회 실패: {}", e.getClass().getSimpleName());
            return new Reading<>(null, null, true);
        } finally {
            one.release();
        }
    }

    /** 모아 둔 값을 버린다. 시험이 앞 시험의 값을 읽지 않게 */
    void forget() { kept.clear(); }

    private static boolean fresh(Kept k, Duration keep) { return k != null && System.nanoTime() - k.nanos() < keep.toNanos(); }

    private boolean acquire() {
        try {
            return one.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
