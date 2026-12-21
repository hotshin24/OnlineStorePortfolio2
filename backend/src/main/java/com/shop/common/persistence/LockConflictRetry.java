package com.shop.common.persistence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.function.Supplier;

/**
 * 교착(MySQL 1213)·잠금 대기 초과(1205)일 때 트랜잭션 전체를 다시 실행한다 (구현 IM-973 A).
 * <ul>
 *   <li>쓰는 곳: 주문 생성(요청 키로 같은 요청이면 같은 주문), 결제 승인 반영 T2(PG를 다시 부르지 않고 같은 결과로 반영, 이미 반영됐으면 아무것도 안 함).</li>
 *   <li>처음 실행 + 최대 2번 더, 사이에 50ms·150ms를 쉰다. 끝내 실패하면 그 예외를 그대로 던지고 응답은 409 LOCK_CONFLICT_RETRY (IM-974 A).</li>
 *   <li>work는 자기 트랜잭션을 열고 닫아야 한다. 이미 트랜잭션 안에서 부르면 되돌림 표시된 트랜잭션을 다시 쓸 수 없으므로 다시 시도하지 않고 한 번만 실행한다.</li>
 * </ul>
 */
public final class LockConflictRetry {

    private static final Logger log = LoggerFactory.getLogger(LockConflictRetry.class);
    static final long[] WAIT_MS = {50, 150};
    private static final java.util.concurrent.atomic.AtomicLong RETRIES = new java.util.concurrent.atomic.AtomicLong();

    private LockConflictRetry() {}

    public static <T> T run(String what, Supplier<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) return work.get();
        for (int attempt = 0; ; attempt++) {
            try {
                return work.get();
            } catch (RuntimeException e) {
                if (!isLockConflict(e) || attempt >= WAIT_MS.length) throw e;
                RETRIES.incrementAndGet();
                log.warn("잠금 충돌로 다시 시도: {} ({}번째, {}ms 뒤) {}", what, attempt + 2, WAIT_MS[attempt], rootMessage(e));
                try {
                    Thread.sleep(WAIT_MS[attempt]);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /** 앱이 뜬 뒤 다시 시도한 횟수 (운영 확인·시험용) */
    public static long retryCount() {
        return RETRIES.get();
    }

    public static void run(String what, Runnable work) {
        run(what, () -> {
            work.run();
            return null;
        });
    }

    /** 교착·잠금 대기 초과인지 (스프링 변환: DeadlockLoserDataAccessException, CannotAcquireLockException) */
    public static boolean isLockConflict(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause())
            if (t instanceof PessimisticLockingFailureException) return true;
        return false;
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null) t = t.getCause();
        return t.getClass().getSimpleName() + ": " + t.getMessage();
    }
}
