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
        job.executionLimitMinuteCnt = 30;
        job.oncePerBaseDateYn = "N";
        when(mapper.findJob(any())).thenReturn(job);
        when(mapper.acquireLock(anyLong(), anyLong(), any(), any(), any(), any(), any())).thenReturn(1);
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
    @DisplayName("업무 작업: 진행을 계속 적지 못한 채 잠금의 만료가 지나면 남은 대상을 두고 실패한다 (다른 실행이 넘겨받을 수 있으므로)")
    void expired() {
        when(mapper.extendLock(anyLong(), anyLong(), any(), any(), any())).thenThrow(new CannotAcquireLockException("잠금 대기 초과"));
        List<Integer> done = new ArrayList<>();
        BatchRunRow r = run(done, 16);
        assertThat(done).containsExactly(1, 2);
        assertThat(r.batchRunStatusCd).isEqualTo("FAILED");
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
