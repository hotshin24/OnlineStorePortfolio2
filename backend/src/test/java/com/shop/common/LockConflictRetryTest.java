package com.shop.common;

import com.shop.common.persistence.LockConflictRetry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 잠금 충돌 재시도 (구현 IM-973 A): 처음 + 최대 2번, 교착·잠금 대기 초과만, 트랜잭션 안에서는 다시 하지 않음 */
class LockConflictRetryTest {

    @Test
    @DisplayName("교착이 한 번 나면 다시 실행해 성공한다")
    void retriesOnceOnDeadlock() {
        AtomicInteger n = new AtomicInteger();
        String out = LockConflictRetry.run("시험", () -> {
            if (n.incrementAndGet() == 1) throw new DeadlockLoserDataAccessException("1213", null);
            return "ok";
        });
        assertThat(out).isEqualTo("ok");
        assertThat(n.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("교착·잠금 대기 초과가 계속되면 세 번 실행한 뒤 마지막 예외를 던진다")
    void givesUpAfterThreeAttempts() {
        AtomicInteger n = new AtomicInteger();
        assertThatThrownBy(() -> LockConflictRetry.run("시험", () -> {
            n.incrementAndGet();
            throw new CannotAcquireLockException("1205");
        })).isInstanceOf(CannotAcquireLockException.class);
        assertThat(n.get()).isEqualTo(3);
    }

    @Test
    @DisplayName("잠금 충돌이 아닌 오류는 다시 하지 않는다")
    void noRetryForOtherErrors() {
        AtomicInteger n = new AtomicInteger();
        assertThatThrownBy(() -> LockConflictRetry.run("시험", () -> {
            n.incrementAndGet();
            throw new DataIntegrityViolationException("x");
        })).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(n.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("이미 트랜잭션 안이면 다시 하지 않는다 (되돌림 표시된 트랜잭션을 다시 쓸 수 없음)")
    void noRetryInsideTransaction() {
        AtomicInteger n = new AtomicInteger();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThatThrownBy(() -> LockConflictRetry.run("시험", () -> {
                n.incrementAndGet();
                throw new DeadlockLoserDataAccessException("1213", null);
            })).isInstanceOf(DeadlockLoserDataAccessException.class);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        assertThat(n.get()).isEqualTo(1);
    }
}
