package com.shop.ai.run;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiRunSaveFailureHookTest {
    @BeforeEach
    void resetBefore() { AiRunSaveFailureHook.reset(); }
    @AfterEach
    void resetAfter() { AiRunSaveFailureHook.reset(); }

    private AiMapper wrapped(AiMapper target) {
        return (AiMapper) AiRunSaveFailureHook.aiRunSaveFailureProcessor().postProcessAfterInitialization(target, "aiMapper");
    }

    @Test
    void generatedRunIdIsAssignedByDelegateEvenWhenInitiallyNull() {
        AiMapper target = mock(AiMapper.class);
        doAnswer(call -> { ((AiRows.Run) call.getArgument(0)).aiRunId = 42L; return null; }).when(target).insertRun(any());
        AiMapper proxy = wrapped(target);
        var run = new AiRows.Run();
        assertThat(run.aiRunId).isNull();
        proxy.insertRun(run);
        assertThat(run.aiRunId).isEqualTo(42L);
        verify(target).insertRun(run);
    }

    @Test
    void unrelatedArmedFailureDoesNotInterceptRunInsert() {
        AiMapper target = mock(AiMapper.class);
        doAnswer(call -> { ((AiRows.Run) call.getArgument(0)).aiRunId = 43L; return null; }).when(target).insertRun(any());
        AiRunSaveFailureHook.arm(-1, "insertModelCall");
        var run = new AiRows.Run();
        wrapped(target).insertRun(run);
        assertThat(run.aiRunId).isEqualTo(43L);
    }

    @Test
    void modelCallFailureHappensBeforeDelegateOnlyOnce() throws Exception {
        AiMapper target = mock(AiMapper.class);
        AiMapper proxy = wrapped(target);
        var call = new AiRows.ModelCall();
        call.aiRunId = 42L;
        AiRunSaveFailureHook.arm(-1, "insertModelCall");
        assertThatThrownBy(() -> proxy.insertModelCall(call)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(AiRunSaveFailureHook.awaitFailure()).isTrue();
        verify(target, never()).insertModelCall(any());
        proxy.insertModelCall(call);
        verify(target).insertModelCall(call);
    }

    @Test
    void answerFailureHappensAfterDelegateOnlyForMatchingRunAndOnce() throws Exception {
        AiMapper target = mock(AiMapper.class);
        when(target.endRun(any())).thenReturn(1);
        AiMapper proxy = wrapped(target);
        var other = new AiRows.Run();
        other.aiRunId = 43L; other.answerEnc = new byte[]{1};
        var run = new AiRows.Run();
        run.aiRunId = 42L; run.answerEnc = new byte[]{1};
        AiRunSaveFailureHook.arm(42L, "endRun");
        assertThat(proxy.endRun(other)).isEqualTo(1);
        assertThatThrownBy(() -> proxy.endRun(run)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(AiRunSaveFailureHook.awaitFailure()).isTrue();
        verify(target).endRun(run);
        assertThat(proxy.endRun(run)).isEqualTo(1);
        verify(target, times(2)).endRun(run);
    }
}
