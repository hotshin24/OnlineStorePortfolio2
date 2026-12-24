package com.shop.batch;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 진행 적기가 실패했을 때 (DB 없이) */
class BatchProgressFailureTest {

    private final BatchMapper mapper = mock(BatchMapper.class);
    private final BatchPolicy policy = mock(BatchPolicy.class);
    private Instant now = Instant.parse("2026-12-25T00:00:00Z");
    private BatchRunner runner;

    @BeforeEach
    void setUp() {
        BatchJobRow job = new BatchJobRow();
        job.batchJobId = 1;
        job.jobCd = "PAY_REFUND_PROCESS";
        job.useYn = "Y";
        job.executionLimitMinuteCnt = 60;
        job.noProgressLimitMinuteCnt = 10;
        job.oncePerBaseDateYn = "N";
        when(mapper.findJob(any())).thenReturn(job);
        when(mapper.acquireLock(anyLong(), anyLong(), any(), any(), any(), any(), any())).thenReturn(1);
        when(mapper.insertRun(any())).thenAnswer(a -> {
            a.<BatchRunRow>getArgument(0).batchRunId = 10L;   // DB가 매기는 번호
            return 1;
        });
        when(mapper.updateProgress(any())).thenReturn(1);
        when(mapper.finishRun(any())).thenReturn(1);
        when(policy.failedItemMax()).thenReturn(10);
        when(policy.checkRunLimit()).thenReturn(Duration.ofMinutes(50));
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
            @Override public Clock withZone(ZoneId z) { return this; }
            @Override public Instant instant() { return now; }
        };
        runner = new BatchRunner(mapper, mock(PlatformTransactionManager.class), clock, policy);
    }

    private BatchRunRow run(List<Integer> done, int minutesEach) {
        return runner.run("PAY_REFUND_PROCESS", ctx -> ctx.each(List.of(1, 2, 3), String::valueOf, i -> {
            now = now.plus(Duration.ofMinutes(minutesEach));
            done.add(i);
            return BatchRunner.Outcome.SUCCESS;
        }));
    }

    @Test
    @DisplayName("업무 작업: 진행 적기가 한 번 실패해도 남은 대상을 처리하고 다음 대상 뒤에 다시 적어 성공으로 끝난다")
    void oneFailure() {
        when(mapper.extendLock(anyLong(), anyLong(), any(), any(), any())).thenThrow(new CannotAcquireLockException("잠금 대기 초과")).thenReturn(1);
        List<Integer> done = new ArrayList<>();
        BatchRunRow r = run(done, 1);
        assertThat(done).containsExactly(1, 2, 3);
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        verify(mapper, times(4)).extendLock(anyLong(), anyLong(), any(), any(), any());   // 대상 셋 뒤와 묶음의 끝
    }

    @Test
    @DisplayName("업무 작업: 진행을 계속 적지 못하면, 감시가 잠금을 풀 수 있는 진행 없음 한도(10분)의 절반에서 멈추고 실패한다. 두 실행이 겹치지 않는다")
    void expired() {
        when(mapper.extendLock(anyLong(), anyLong(), any(), any(), any())).thenThrow(new CannotAcquireLockException("잠금 대기 초과"));
        List<Integer> done = new ArrayList<>();
        Instant start = now;
        BatchRunRow r = run(done, 3);
        assertThat(done).containsExactly(1, 2);   // 3분에는 이어 가고 6분에는 멈춤
        assertThat(Duration.between(start, now)).isLessThan(Duration.ofMinutes(10));
        assertThat(r.batchRunStatusCd).isEqualTo("FAILED");
        assertThat(r.failureCnt).isZero();
    }

    @Test
    @DisplayName("업무 작업: 적기에 실패한 뒤 다시 적어 보니 잠금이 다른 실행 것이면(0행) 남은 대상을 시작하지 않는다")
    void lostAfterFailure() {
        when(mapper.extendLock(anyLong(), anyLong(), any(), any(), any())).thenThrow(new CannotAcquireLockException("잠금 대기 초과")).thenReturn(0);
        List<Integer> done = new ArrayList<>();
        BatchRunRow r = run(done, 1);
        assertThat(done).containsExactly(1, 2);
        assertThat(r.batchRunStatusCd).isEqualTo("FAILED");
        assertThat(r.errorSummaryCn).isEqualTo(BatchRunner.LOCK_LOST);
    }

    @Test
    @DisplayName("매일 검증: 진행을 적지 못하면 전처럼 바로 실패한다")
    void check() {
        when(mapper.extendLock(anyLong(), anyLong(), any(), any(), any())).thenThrow(new CannotAcquireLockException("잠금 대기 초과"));
        List<Integer> done = new ArrayList<>();
        BatchRunRow r = runner.runCheck("ORD_DAILY_CHECK", ctx -> ctx.each(List.of(1, 2), String::valueOf, i -> {
            done.add(i);
            return BatchRunner.Outcome.SUCCESS;
        }));
        assertThat(done).containsExactly(1);
        assertThat(r.batchRunStatusCd).isEqualTo("FAILED");
    }
}
