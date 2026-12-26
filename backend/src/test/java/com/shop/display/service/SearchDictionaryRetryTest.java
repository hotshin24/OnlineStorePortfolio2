package com.shop.display.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.display.domain.DictionaryRow;
import com.shop.display.mapper.SearchDictionaryMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SearchDictionaryRetryTest {
    @Test
    void deadlockedInsertIsRolledBackBeforeAWholeNewAttempt() {
        var mapper = mock(SearchDictionaryMapper.class);
        var logs = mock(AdminWorkLog.class);
        var tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenAnswer(x -> new SimpleTransactionStatus());
        when(mapper.findSameWord(anyString(), anyString())).thenReturn(List.of());
        doThrow(new CannotAcquireLockException("검수 교착"))
                .doAnswer(x -> { ((DictionaryRow) x.getArgument(0)).searchDictionaryId = 41L; return null; }).when(mapper).insert(any());
        assertThat(new SearchDictionaryService(mapper, logs, Clock.systemUTC(), tm).create(input(), 7L)).isEqualTo(41L);
        var order = inOrder(tm, mapper, logs);
        order.verify(tm).getTransaction(any());
        order.verify(mapper).insert(any());
        order.verify(tm).rollback(any());
        order.verify(tm).getTransaction(any());
        order.verify(mapper).insert(any());
        order.verify(logs).together(eq(7L), anyString(), anyString(), eq(41L), eq("금칙어 승인 요청"), eq("시험용 차단 사유"), eq(java.util.Map.of("유형", "BLOCKED", "낱말", "검수 낱말")));
        order.verify(tm).commit(any());
        verify(tm, times(2)).getTransaction(any());
        verifyNoMoreInteractions(logs);
    }

    @Test
    void retrySeesTheWinningRegistrationAndKeepsTheDuplicateResponse() {
        var mapper = mock(SearchDictionaryMapper.class);
        var logs = mock(AdminWorkLog.class);
        var tm = mock(PlatformTransactionManager.class);
        when(tm.getTransaction(any())).thenAnswer(x -> new SimpleTransactionStatus());
        var winner = new DictionaryRow();
        winner.searchDictionaryId = 42L; winner.dictionaryStatusCd = "REVIEW_REQUESTED";
        when(mapper.findSameWord(anyString(), anyString())).thenReturn(List.of(), List.of(winner));
        doThrow(new CannotAcquireLockException("검수 교착")).when(mapper).insert(any());
        assertThatThrownBy(() -> new SearchDictionaryService(mapper, logs, Clock.systemUTC(), tm).create(input(), 7L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.DICTIONARY_DUPLICATE));
        verify(mapper).insert(any());
        verify(tm, times(2)).rollback(any());
        verify(tm, never()).commit(any());
        verifyNoInteractions(logs);
    }

    private SearchDictionaryService.Input input() {
        return new SearchDictionaryService.Input("BLOCKED", "검수 낱말", null, null, "PROFANITY", "CONTAINS", List.of(), List.of("REVIEW"), "시험용 차단 사유", null, null, null, null, null);
    }
}
