package com.shop.ai.engine;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AI 실행 스레드 (AI-77 B). 스레드를 만드는 곳은 여기뿐이고 Spring Bean으로 내놓지 않는다(정기 배치가 AI 스레드를 쓰지 않게, 5번 R4).
 * 기본은 가상 스레드, 비교 시험 때만 플랫폼 스레드로 바꾼다. 한도는 두 방식이 같은 허가를 쓴다.
 */
public class AiRunExecutor implements AutoCloseable {

    /** 바로 답을 기다리는 실행과 뒤에서 도는 실행(관리자가 시작한 점검, 가상 고객)은 자리를 나눈다 (AI-83) */
    public enum Lane { REALTIME, BACKGROUND }

    private record Seats(AiEngineLimits.Lane size, Semaphore admitted, Semaphore running) {
        Seats(AiEngineLimits.Lane size) { this(size, new Semaphore(size.running() + size.waiting()), new Semaphore(size.running(), true)); }
    }

    private final Map<Lane, Seats> seats;
    private final ExecutorService threads;
    private volatile boolean closing;

    public AiRunExecutor(AiEngineLimits limits) {
        this.seats = Map.of(Lane.REALTIME, new Seats(limits.realtime()), Lane.BACKGROUND, new Seats(limits.background()));
        this.threads = Executors.newThreadPerTaskExecutor(limits.platformThreads()
                ? Thread.ofPlatform().name("ai-run-", 0).factory() : Thread.ofVirtual().name("ai-run-", 0).factory());
    }

    /** 접수 허가. 어떻게 끝나든 한 번만 돌려준다 */
    public final class Ticket {
        private final AtomicBoolean released = new AtomicBoolean();
        private final Seats lane;
        private final long since = System.nanoTime();
        private enum State { WAITING, STARTED, ABANDONED }
        private final java.util.concurrent.atomic.AtomicReference<State> state = new java.util.concurrent.atomic.AtomicReference<>(State.WAITING);
        private volatile Thread waiter;

        private Ticket(Seats lane) { this.lane = lane; }

        /** 차례를 기다리는 중이면 그만두고 자리를 바로 돌려준다. 이미 시작했으면 아무것도 하지 않는다 */
        public void abandon() {
            if (!state.compareAndSet(State.WAITING, State.ABANDONED)) return;
            release();
            Thread t = waiter;
            if (t != null) t.interrupt();
        }

        public boolean abandoned() { return state.get() == State.ABANDONED; }

        void release() {
            if (released.compareAndSet(false, true)) lane.admitted().release();
        }
    }

    /**
     * 접수 트랜잭션 안에서 부른다. 자리가 없으면 바로 거절하고, 커밋된 뒤에만 work를 시작한다. 되돌려지면 시작하지 않고 자리를 돌려준다.
     * work는 접수한 사람의 행위자로 돈다. 행위자가 없으면(SYSTEM) 시작하지 않는다.
     */
    public Ticket submitAfterCommit(Lane lane, Runnable work) { return submitAfterCommit(lane, null, work, () -> {}); }

    /**
     * @param queueWait 접수한 때부터 차례를 기다릴 최대 시간, 제한이 없으면 null (AI-95 B)
     * @param tooLate   그 안에 차례가 오지 않으면 work 대신 돈다
     */
    public Ticket submitAfterCommit(Lane lane, Duration queueWait, Runnable work, Runnable tooLate) {
        Actor actor = requirePerson();
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("접수 트랜잭션 안에서만 부른다");
        if (closing) throw new AiRejectedException(AiRejectedException.Reason.SHUTTING_DOWN);
        Seats s = seats.get(lane);
        if (!s.admitted().tryAcquire()) throw new AiRejectedException(AiRejectedException.Reason.RUN_QUEUE_FULL);
        Ticket t = new Ticket(s);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    t.release();
                    return;
                }
                try {
                    threads.execute(() -> run(t, actor, queueWait, work, tooLate));
                } catch (RuntimeException e) {   // 끄는 중: 행은 접수로 남고 만료 정리가 닫는다
                    t.release();
                    throw e;
                }
            }
        });
        return t;
    }

    private void run(Ticket t, Actor actor, Duration queueWait, Runnable work, Runnable tooLate) {
        t.waiter = Thread.currentThread();
        try {
            if (t.state.get() != Ticket.State.WAITING) return;
            boolean seat = true;
            if (queueWait == null) t.lane.running().acquire();
            else seat = t.lane.running().tryAcquire(Math.max(0, queueWait.toNanos() - (System.nanoTime() - t.since)), TimeUnit.NANOSECONDS);
            try {
                if (!t.state.compareAndSet(Ticket.State.WAITING, Ticket.State.STARTED)) return;   // 기다리는 동안 취소됨
                if (seat && queueWait != null && System.nanoTime() - t.since > queueWait.toNanos()) {
                    t.lane.running().release();
                    seat = false;
                }
                if (!seat) t.release();
                ActorContext.runAs(actor, seat ? work : tooLate);
            } finally {
                if (seat) t.lane.running().release();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            t.release();
        }
    }

    /** 가상 고객의 한 단계처럼 짧은 일. 자리를 쓰지 않으므로 부르는 쪽이 동시 수를 제한한다 */
    public void start(Runnable work) {
        Actor actor = requirePerson();
        if (closing) throw new AiRejectedException(AiRejectedException.Reason.SHUTTING_DOWN);
        threads.execute(() -> ActorContext.runAs(actor, work));
    }

    /** 한 갈래의 결과: 값 또는 오류 */
    public record Branch<T>(T value, Throwable error) {
        public boolean ok() { return error == null; }
    }

    /**
     * 도구 여러 개나 자식 실행을 함께 돌리고 모두 모은다. 갈래마다 행위자를 넘기고, 하나가 실패해도 나머지는 계속한다.
     * 시간이 지나면 남은 갈래의 스레드를 끊는다(CompletableFuture의 cancel은 도는 작업을 멈추지 않아 Future를 따로 쥔다).
     * 갈래는 실행 허가를 새로 받지 않으므로 부모와 서로 기다리지 않는다.
     */
    public <T> List<Branch<T>> fork(List<Callable<T>> branches, Duration timeout) throws InterruptedException {
        Actor actor = requirePerson();
        List<CompletableFuture<T>> results = new ArrayList<>();
        List<Future<?>> tasks = new ArrayList<>();
        for (Callable<T> b : branches) {
            CompletableFuture<T> r = new CompletableFuture<>();
            results.add(r);
            tasks.add(threads.submit(() -> {
                try (ActorContext.Scope ignored = ActorContext.open(actor)) {
                    r.complete(b.call());
                } catch (Throwable e) {
                    r.completeExceptionally(e);
                }
            }));
        }
        try {
            CompletableFuture.allOf(results.toArray(CompletableFuture[]::new)).get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            // 갈래마다 아래에서 읽는다
        } catch (TimeoutException e) {
            TimeoutException te = new TimeoutException("시간 초과");
            results.forEach(r -> r.completeExceptionally(te));
        } finally {
            tasks.forEach(f -> f.cancel(true));
        }
        List<Branch<T>> out = new ArrayList<>();
        for (CompletableFuture<T> r : results) out.add(r.isCompletedExceptionally() ? new Branch<>(null, r.exceptionNow()) : new Branch<>(r.join(), null));
        return out;
    }

    private static Actor requirePerson() {
        Actor a = ActorContext.current();
        if (a.type() == ActorType.SYSTEM) throw new IllegalStateException("행위자 없이 AI를 실행하지 않는다");
        return a;
    }

    public int runningCount() { return seats.values().stream().mapToInt(s -> s.size().running() - s.running().availablePermits()).sum(); }

    public int admittedCount() { return seats.values().stream().mapToInt(s -> s.size().running() + s.size().waiting() - s.admitted().availablePermits()).sum(); }

    @Override
    public void close() {
        closing = true;
        threads.shutdownNow();
    }
}
