package com.shop.ops;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 관제가 DB를 많이 쓰지 못하게 하는 장치 (구현 IM-1053). DB 없이 돈다 */
class OpsReaderTest {

    private static OpsReader reader() {
        PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        return new OpsReader(tm, Clock.systemDefaultZone());
    }

    @Test
    @DisplayName("화면 20개가 함께 물어도 DB는 한 번 읽고, 서로 다른 조회도 동시에 하나만 돈다")
    void once() throws Exception {
        OpsReader r = reader();
        AtomicInteger queries = new AtomicInteger(), running = new AtomicInteger(), most = new AtomicInteger();
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<OpsReader.Reading<Integer>>> all = IntStream.range(0, 40).mapToObj(i -> pool.submit(() -> {
                go.await();
                return r.read(i % 2 == 0 ? "a" : "b", Duration.ofMinutes(1), () -> {
                    most.accumulateAndGet(running.incrementAndGet(), Math::max);
                    try { Thread.sleep(50); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                    running.decrementAndGet();
                    return queries.incrementAndGet();
                });
            })).toList();
            go.countDown();
            for (var f : all) assertThat(f.get().stale()).isFalse();
        }
        assertThat(queries.get()).isEqualTo(2);
        assertThat(most.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("읽지 못하면 마지막 값을 오래된 값으로, 한 번도 못 읽었으면 빈 값으로. 다음 조회를 막지 않는다")
    void stale() {
        OpsReader r = reader();
        OpsReader.Reading<Integer> none = r.read("a", Duration.ZERO, () -> { throw new QueryTimeoutException("x"); });
        assertThat(none.value()).isNull();
        assertThat(none.stale()).isTrue();
        assertThat(r.read("a", Duration.ZERO, () -> 7).stale()).isFalse();
        OpsReader.Reading<Integer> last = r.read("a", Duration.ZERO, () -> { throw new QueryTimeoutException("x"); });
        assertThat(last.value()).isEqualTo(7);
        assertThat(last.stale()).isTrue();
        assertThat(last.readAt()).isNotNull();
    }
}
