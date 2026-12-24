package com.shop.ai.engine;

import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * 호출 허가 (AI-77 B, AI-78 B, 5번 R1·R2). 모델 허가와 도구 DB 허가를 따로 세고, 실제로 부르는 순간에만 쥔다.
 * 한 스레드가 두 허가를 함께 쥐지 않으므로 부모·자식 실행이 서로를 기다리지 않는다.
 */
public class AiCallPermits {

    private static final ThreadLocal<Boolean> HOLDING = new ThreadLocal<>();

    private final Semaphore model;
    private final Semaphore toolDb;
    private final AiEngineLimits limits;
    private final PlatformTransactionManager tx;

    public AiCallPermits(AiEngineLimits limits, PlatformTransactionManager tx) {
        this.limits = limits;
        this.tx = tx;
        this.model = new Semaphore(limits.maxModelCalls(), true);
        this.toolDb = new Semaphore(limits.maxDbAccess(), true);
    }

    public interface ModelCall<T> {
        /** left = 허가를 기다린 시간을 뺀 남은 시간. 호출의 시간 제한은 이것을 넘지 않아야 한다 */
        T run(Duration left) throws Exception;
    }

    /**
     * 모델 호출. 트랜잭션이 열려 있으면 답을 기다리는 동안 DB 연결을 쥐게 되므로 오류로 막는다.
     * 허가는 실행에 남은 시간까지만 기다린다. 못 얻으면 MODEL_BUSY이고 모델은 부르지 않는다.
     * @param still 허가를 얻은 뒤, 부르기 바로 앞에서 하는 짧은 조회. false면 부르지 않고 null을 돌려준다 (P0 D16: 기다리는 동안 끝난 실행).
     *              허가 두 개를 함께 쥐는 곳은 여기뿐이고 순서는 늘 모델 → DB다. DB 허가를 쥔 채 모델을 기다리는 곳이 없어 서로 막지 않는다
     */
    public <T> T model(Duration left, Callable<Boolean> still, ModelCall<T> call) throws Exception {
        requireFree();
        long end = System.nanoTime() + left.toNanos();
        if (!model.tryAcquire(left.toNanos(), TimeUnit.NANOSECONDS)) throw new AiRejectedException(AiRejectedException.Reason.MODEL_BUSY);
        return hold(model, () -> {
            if (!acquired(limits.savePermitWait(), true, still)) return null;
            Duration rest = Duration.ofNanos(end - System.nanoTime());
            if (rest.isNegative() || rest.isZero()) throw new AiRejectedException(AiRejectedException.Reason.MODEL_BUSY);
            return call.run(rest);
        });
    }

    /**
     * 도구의 DB 조회. 허가를 정한 시간만 기다리고, 시간 제한이 있는 트랜잭션으로 감싼다. 제한은 SQL 하나가 아니라 도구 조회 전체의 합이다.
     * @param readOnly 통계처럼 임시 테이블을 만드는 조회만 false
     */
    public <T> T toolQuery(boolean readOnly, Callable<T> query) throws Exception { return db(limits.toolPermitWait(), readOnly, query); }

    /** 상태·호출 저장과 답을 저장하기 직전의 확인. 결과를 잃으면 안 되므로 허가를 더 오래 기다린다 */
    public <T> T save(Callable<T> work) throws Exception { return db(limits.savePermitWait(), false, work); }

    private <T> T db(Duration wait, boolean readOnly, Callable<T> query) throws Exception {
        requireFree();
        return acquired(wait, readOnly, query);
    }

    private <T> T acquired(Duration wait, boolean readOnly, Callable<T> query) throws Exception {
        if (!toolDb.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS))
            throw new AiRejectedException(AiRejectedException.Reason.TOOL_BUSY);
        TransactionTemplate t = new TransactionTemplate(tx);
        t.setReadOnly(readOnly);
        t.setTimeout((int) Math.max(1, limits.toolQueryTimeout().toSeconds()));
        return hold(toolDb, () -> t.execute(s -> {
            try {
                return query.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }));
    }

    public int modelInUse() { return limits.maxModelCalls() - model.availablePermits(); }

    public int toolDbInUse() { return limits.maxDbAccess() - toolDb.availablePermits(); }

    private static void requireFree() {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("트랜잭션 안에서 모델이나 도구를 부르지 않는다");
        if (HOLDING.get() != null) throw new IllegalStateException("한 호출이 허가 두 개를 함께 쥐지 않는다");
    }

    private static <T> T hold(Semaphore s, Callable<T> body) throws Exception {
        Boolean before = HOLDING.get();
        HOLDING.set(true);
        try {
            return body.call();
        } finally {
            if (before == null) HOLDING.remove();
            s.release();
        }
    }
}
