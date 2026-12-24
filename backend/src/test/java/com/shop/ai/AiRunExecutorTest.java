package com.shop.ai;

import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.engine.AiRejectedException;
import com.shop.ai.engine.AiRunExecutor;
import com.shop.ai.engine.AiRunExecutor.Branch;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AI 실행 스레드와 허가 (AI-77 B, AI-78 B). DB 없이 돈다. 모든 시험을 가상 스레드와 플랫폼 스레드로 똑같이 돌린다 (인계 10장 13번) */
class AiRunExecutorTest {

    private static final Actor ADMIN = Actor.admin(21);

    /** 열린 트랜잭션 수만 세는 가짜. 실제로는 이 수가 쥐고 있는 DB 연결 수다 */
    private static class CountingTx extends AbstractPlatformTransactionManager {
        final AtomicInteger open = new AtomicInteger(), peak = new AtomicInteger();
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object t, TransactionDefinition d) { peak.accumulateAndGet(open.incrementAndGet(), Math::max); }
        @Override protected void doCommit(DefaultTransactionStatus s) {}
        @Override protected void doRollback(DefaultTransactionStatus s) {}
        @Override protected void doCleanupAfterCompletion(Object t) { open.decrementAndGet(); }
    }

    private final CountingTx tx = new CountingTx();

    private static AiEngineLimits limits(boolean platform, int run, int wait, int model, int db) {
        return new AiEngineLimits(new AiEngineLimits.Lane(run, wait), new AiEngineLimits.Lane(1, 0), model, db, Duration.ofMillis(200), Duration.ofSeconds(5), Duration.ofSeconds(5), platform);
    }

    private void accept(AiRunExecutor ex, Runnable work) {
        ActorContext.runAs(ADMIN, () -> new TransactionTemplate(tx).executeWithoutResult(s -> ex.submitAfterCommit(AiRunExecutor.Lane.REALTIME, work)));
    }

    private static void until(java.util.function.BooleanSupplier c) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!c.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new AssertionError("5초 안에 되지 않음");
            Thread.sleep(5);
        }
    }

    @ParameterizedTest(name = "플랫폼 스레드 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("커밋 전에는 시작하지 않고, 되돌려지면 시작하지 않으며 자리를 돌려준다")
    void startsOnlyAfterCommit(boolean platform) throws Exception {
        try (AiRunExecutor ex = new AiRunExecutor(limits(platform, 1, 0, 1, 1))) {
            AtomicBoolean started = new AtomicBoolean();
            ActorContext.runAs(ADMIN, () -> new TransactionTemplate(tx).executeWithoutResult(s -> {
                ex.submitAfterCommit(AiRunExecutor.Lane.REALTIME, () -> started.set(true));
                try { Thread.sleep(100); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                assertThat(started).as("커밋 전").isFalse();
                s.setRollbackOnly();
            }));
            Thread.sleep(100);
            assertThat(started).as("되돌린 뒤").isFalse();
            assertThat(ex.admittedCount()).isZero();
            accept(ex, () -> started.set(true));
            until(started::get);
            until(() -> ex.admittedCount() == 0);
        }
    }

    @ParameterizedTest(name = "플랫폼 스레드 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("동시 실행과 대기 수를 넘으면 기다리지 않고 거절하고, 끝나면 자리가 모두 돌아온다. 실행이 예외로 끝나도 같다")
    void boundedAndReleased(boolean platform) throws Exception {
        try (AiRunExecutor ex = new AiRunExecutor(limits(platform, 2, 3, 2, 1))) {
            CountDownLatch go = new CountDownLatch(1);
            AtomicInteger now = new AtomicInteger(), peak = new AtomicInteger();
            for (int i = 0; i < 5; i++) accept(ex, () -> {
                peak.accumulateAndGet(now.incrementAndGet(), Math::max);
                try { go.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                now.decrementAndGet();
                throw new IllegalArgumentException("시험용 실패");
            });
            until(() -> ex.runningCount() == 2);
            long t = System.nanoTime();
            assertThatThrownBy(() -> accept(ex, () -> {})).isInstanceOf(AiRejectedException.class).hasMessage("RUN_QUEUE_FULL");
            assertThat(Duration.ofNanos(System.nanoTime() - t)).isLessThan(Duration.ofSeconds(1));
            go.countDown();
            until(() -> ex.admittedCount() == 0);
            assertThat(peak).hasValue(2);
            assertThat(ex.runningCount()).isZero();
        }
    }

    @ParameterizedTest(name = "플랫폼 스레드 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("행위자는 실행과 갈래 스레드까지 접수한 사람이고, 접수한 스레드의 값은 그대로다. 행위자가 없으면 시작하지 않는다")
    void actorTravels(boolean platform) throws Exception {
        try (AiRunExecutor ex = new AiRunExecutor(limits(platform, 1, 1, 1, 1))) {
            AtomicReference<List<Branch<Actor>>> seen = new AtomicReference<>();
            AtomicReference<Actor> after = new AtomicReference<>();
            accept(ex, () -> {
                try {
                    seen.set(ex.fork(List.of(ActorContext::current, () -> ActorContext.callAs(Actor.admin(7), ActorContext::current), ActorContext::current), Duration.ofSeconds(2)));
                } catch (InterruptedException e) { throw new IllegalStateException(e); }
                after.set(ActorContext.current());
            });
            until(() -> after.get() != null);
            assertThat(seen.get()).extracting(Branch::value).containsExactly(ADMIN, Actor.admin(7), ADMIN);
            assertThat(after.get()).isEqualTo(ADMIN);
            assertThat(ActorContext.current()).isEqualTo(Actor.SYSTEM);
            assertThatThrownBy(() -> new TransactionTemplate(tx).executeWithoutResult(s -> ex.submitAfterCommit(AiRunExecutor.Lane.REALTIME, () -> {})))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("행위자");
            assertThat(ex.admittedCount()).isLessThanOrEqualTo(1);
        }
    }

    @ParameterizedTest(name = "플랫폼 스레드 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("모델 허가 1개, 부모 4개가 자식 3개씩 두어도 모두 끝난다 (부모·자식 정체 없음)")
    void parentAndChildrenDoNotStall(boolean platform) throws Exception {
        try (AiRunExecutor ex = new AiRunExecutor(limits(platform, 4, 0, 1, 1))) {
            AiCallPermits calls = new AiCallPermits(limits(platform, 4, 0, 1, 1), tx);
            AtomicInteger ok = new AtomicInteger();
            for (int i = 0; i < 4; i++) accept(ex, () -> {
                List<Callable<String>> kids = new ArrayList<>();
                for (int k = 0; k < 3; k++) kids.add(() -> calls.model(Duration.ofSeconds(5), () -> true, left -> { Thread.sleep(10); return "답"; }));
                try {
                    if (ex.fork(kids, Duration.ofSeconds(4)).stream().allMatch(Branch::ok)) ok.incrementAndGet();
                } catch (InterruptedException e) { throw new IllegalStateException(e); }
            });
            until(() -> ex.admittedCount() == 0);
            assertThat(ok).hasValue(4);
            assertThat(calls.modelInUse()).isZero();
        }
    }

    @ParameterizedTest(name = "플랫폼 스레드 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("갈래 하나가 실패하거나 늦어도 나머지 결과는 남고, 늦은 갈래의 스레드는 실제로 끊긴다")
    void partialFailureAndTimeout(boolean platform) throws Exception {
        try (AiRunExecutor ex = new AiRunExecutor(limits(platform, 1, 0, 1, 1))) {
            CountDownLatch interrupted = new CountDownLatch(1);
            List<Branch<String>> r = ActorContext.callAs(ADMIN, () -> {
                try {
                    return ex.fork(List.<Callable<String>>of(() -> "가격", () -> { throw new IllegalArgumentException("고시"); }, () -> {
                        try { Thread.sleep(10_000); } catch (InterruptedException e) { interrupted.countDown(); throw e; }
                        return "문구";
                    }), Duration.ofMillis(300));
                } catch (InterruptedException e) { throw new IllegalStateException(e); }
            });
            assertThat(r.get(0).value()).isEqualTo("가격");
            assertThat(r.get(1).error()).isInstanceOf(IllegalArgumentException.class);
            assertThat(r.get(2).error()).isInstanceOf(TimeoutException.class);
            assertThat(interrupted.await(2, TimeUnit.SECONDS)).as("늦은 갈래가 끊김").isTrue();
        }
    }

    @ParameterizedTest(name = "플랫폼 스레드 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("도구 DB 허가 2개면 실행 10개가 몰려도 트랜잭션은 동시에 2개까지, 모델을 기다리는 동안은 0개. 허가를 못 얻으면 TOOL_BUSY")
    void toolQueriesAreCapped(boolean platform) throws Exception {
        AiEngineLimits l = new AiEngineLimits(new AiEngineLimits.Lane(10, 0), new AiEngineLimits.Lane(1, 0), 10, 2, Duration.ofSeconds(3), Duration.ofSeconds(5), Duration.ofSeconds(5), platform);
        AiCallPermits calls = new AiCallPermits(l, tx);
        try (AiRunExecutor ex = new AiRunExecutor(l)) {
            for (int i = 0; i < 10; i++) accept(ex, () -> {
                try {
                    calls.toolQuery(true, () -> { Thread.sleep(20); return 1; });
                } catch (Exception e) { throw new IllegalStateException(e); }
            });
            until(() -> ex.admittedCount() == 0);
            assertThat(tx.peak.get()).as("접수 1개 + 도구 2개를 넘지 않음").isLessThanOrEqualTo(3);
            CountDownLatch inModel = new CountDownLatch(10), go = new CountDownLatch(1);
            for (int i = 0; i < 10; i++) accept(ex, () -> {
                try {
                    calls.model(Duration.ofSeconds(5), () -> true, left -> { inModel.countDown(); return go.await(5, TimeUnit.SECONDS); });
                } catch (Exception e) { throw new IllegalStateException(e); }
            });
            assertThat(inModel.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(tx.open).as("모델 대기 중 열린 트랜잭션").hasValue(0);
            go.countDown();
        }
        AiCallPermits one = new AiCallPermits(limits(platform, 1, 0, 1, 1), tx);
        CountDownLatch held = new CountDownLatch(1), free = new CountDownLatch(1);
        Thread h = Thread.ofVirtual().start(() -> { try { one.toolQuery(true, () -> { held.countDown(); free.await(); return 1; }); } catch (Exception e) { throw new IllegalStateException(e); } });
        held.await();
        assertThatThrownBy(() -> one.toolQuery(true, () -> 1)).isInstanceOf(AiRejectedException.class).hasMessage("TOOL_BUSY");
        free.countDown();
        h.join();
        assertThat(one.toolDbInUse()).isZero();
    }

    @ParameterizedTest(name = "플랫폼 스레드 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("트랜잭션 안에서 모델을 부르거나 허가를 겹쳐 쥐면 오류로 막고 허가는 남지 않는다")
    void misuseFailsFast(boolean platform) {
        AiCallPermits calls = new AiCallPermits(limits(platform, 1, 0, 1, 1), tx);
        assertThatThrownBy(() -> new TransactionTemplate(tx).execute(s -> {
            try { return calls.model(Duration.ofSeconds(5), () -> true, left -> 1); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        })).hasMessageContaining("트랜잭션 안에서");
        assertThatThrownBy(() -> calls.model(Duration.ofSeconds(5), () -> true, left -> calls.toolQuery(true, () -> 1))).hasMessageContaining("함께 쥐지");
        assertThat(calls.modelInUse() + calls.toolDbInUse()).isZero();
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("뒤에서 도는 실행이 자리를 다 채워도 바로 답을 기다리는 실행은 접수되고 바로 돈다")
    void lanesAreSeparate() throws Exception {
        try (AiRunExecutor ex = new AiRunExecutor(limits(false, 1, 0, 1, 1))) {
            var free = new java.util.concurrent.CountDownLatch(1);
            var ran = new java.util.concurrent.CountDownLatch(1);
            java.util.function.BiConsumer<AiRunExecutor.Lane, Runnable> go = (lane, w) ->
                    ActorContext.runAs(ADMIN, () -> new TransactionTemplate(tx).executeWithoutResult(s -> ex.submitAfterCommit(lane, w)));
            go.accept(AiRunExecutor.Lane.BACKGROUND, () -> { try { free.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
            assertThatThrownBy(() -> go.accept(AiRunExecutor.Lane.BACKGROUND, () -> {})).isInstanceOf(AiRejectedException.class);
            go.accept(AiRunExecutor.Lane.REALTIME, ran::countDown);
            assertThat(ran.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            free.countDown();
        }
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("P0 D7: 차례를 정한 시간까지만 기다리고, 넘으면 실행 대신 만료 처리가 한 번 돈다. 기다리는 중에 취소하면 자리가 바로 빈다")
    void queueWait() throws Exception {
        try (AiRunExecutor ex = new AiRunExecutor(limits(false, 1, 5, 1, 1))) {
            var free = new java.util.concurrent.CountDownLatch(1);
            var log = java.util.Collections.synchronizedList(new java.util.ArrayList<String>());
            accept(ex, () -> { try { free.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
            until(() -> ex.runningCount() == 1);
            java.util.function.BiFunction<String, Duration, AiRunExecutor.Ticket> go = (n, wait) -> ActorContext.callAs(ADMIN, () -> new TransactionTemplate(tx).execute(s ->
                    ex.submitAfterCommit(AiRunExecutor.Lane.REALTIME, wait, () -> log.add(n + " 실행"), () -> log.add(n + " 만료"))));
            go.apply("짧게", Duration.ofMillis(150));
            var canceled = go.apply("취소", Duration.ofSeconds(9));
            go.apply("오래", Duration.ofSeconds(9));
            assertThat(ex.admittedCount()).isEqualTo(4);
            canceled.abandon();
            assertThat(ex.admittedCount()).as("취소하자마자").isEqualTo(3);
            until(() -> log.contains("짧게 만료"));
            until(() -> ex.admittedCount() == 2);
            free.countDown();
            until(() -> log.contains("오래 실행") && ex.admittedCount() == 0);
            assertThat(log).containsExactly("짧게 만료", "오래 실행");
            assertThat(ex.runningCount()).isZero();
        }
    }
}
