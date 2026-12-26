package com.shop.batch;

import com.shop.batch.BatchRunner.BatchContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 합계 검증을 구간으로 나눠 읽는 법과 결과 상태 (STB-52). DB 없이 */
class SumChecksTest {

    static final SumChecks.Rule RULE = new SumChecks.Rule("PAYMENT_CANCELED_SUM", "PAY_PAYMENT", "PAYMENT_ID", 10);
    final SumCheckMapper mapper = mock(SumCheckMapper.class);
    final PlatformTransactionManager tm = mock(PlatformTransactionManager.class);
    final BatchPolicy policy = mock(BatchPolicy.class);
    final BatchContext ctx = mock(BatchContext.class);
    final Map<String, Object> item = new LinkedHashMap<>();
    SumChecks checks;

    @BeforeEach
    void setUp() {
        when(policy.checkRuleLimit()).thenReturn(Duration.ofMinutes(5));
        when(ctx.now()).thenReturn(LocalDateTime.of(2026, 12, 25, 5, 30));
        SumChecks.Head h = new SumChecks.Head();
        h.baseAt = LocalDateTime.of(2026, 12, 25, 5, 30);
        h.connectionId = 7;
        h.minId = 5L;
        h.maxId = 34L;   // 5~14, 15~24, 25~34
        h.total = 30;
        when(mapper.head(anyString(), anyString())).thenReturn(h);
        when(mapper.connectionId()).thenReturn(7L);
        when(mapper.seen(anyString(), anyString(), anyLong(), anyLong())).thenReturn(10L);
        when(mapper.find(anyString(), anyLong(), anyLong(), any(), anyInt())).thenReturn(List.of());
        checks = new SumChecks(mapper, tm, policy);
    }

    @Test
    @DisplayName("재고 번호가 10억 떨어져도 실제 행 두 개는 한 구간으로 모두 비교한다")
    void sparseStockIdsUseOneSlice() {
        SumChecks.Head h = new SumChecks.Head();
        h.baseAt = LocalDateTime.of(2026, 12, 25, 5, 30);
        h.connectionId = 7;
        h.minId = 1L;
        h.maxId = 1_000_000_001L;
        h.total = 2;
        when(mapper.head("INV_STOCK", "STOCK_ID")).thenReturn(h);
        when(mapper.stockSliceLast(1L, h.maxId, 1_000L)).thenReturn(h.maxId);
        when(mapper.seen(eq("INV_STOCK"), eq("STOCK_ID"), anyLong(), anyLong())).thenReturn(2L);
        // 이전 번호 폭 방식이 계속 빈 구간을 돌면 세 번째 시도에서 중단한다.
        when(ctx.stopReason()).thenReturn(null, null, "시험 구간 한도");
        checks.check(ctx, SumChecks.INVENTORY.getFirst(), item);
        assertThat(item).containsEntry("status", DailyChecks.PASSED).containsEntry("slices", 1)
                .containsEntry("rowsSeen", 2L).containsEntry("rowsTotal", 2L);
        verify(mapper).find(eq("STOCK_LEDGER_SUM"), eq(1L), eq(1_000_000_002L), any(), anyInt());
    }

    // 근거: bat_content.py 구현 IM-1022 A·STB-52 — 같은 시점의 전체 행을 읽고 위반을 남긴다.
    @Test
    void sparseStockSlicesKeepEveryBoundaryAndViolation() {
        SumChecks.Rule stock = new SumChecks.Rule("STOCK_LEDGER_SUM", "INV_STOCK", "STOCK_ID", 2);
        SumChecks.Head h = stockHead();
        when(mapper.stockSliceLast(1L, h.maxId, 2L)).thenReturn(2L);
        when(mapper.stockSliceLast(3L, h.maxId, 2L)).thenReturn(h.maxId);
        when(mapper.seen("INV_STOCK", "STOCK_ID", 1L, 3L)).thenReturn(2L);
        when(mapper.seen("INV_STOCK", "STOCK_ID", 3L, h.maxId + 1)).thenReturn(1L);
        found(1, List.of("INV_STOCK:2"));
        found(3, List.of("INV_STOCK:1000000001"));
        assertThat(checks.check(ctx, stock, item)).isEqualTo(2);
        var order = org.mockito.Mockito.inOrder(mapper);
        order.verify(mapper).find(eq(stock.code()), eq(1L), eq(3L), any(), anyInt());
        order.verify(mapper).find(eq(stock.code()), eq(3L), eq(h.maxId + 1), any(), anyInt());
        verify(mapper, org.mockito.Mockito.times(2)).find(eq(stock.code()), anyLong(), anyLong(), any(), anyInt());
        assertThat(item).containsEntry("status", DailyChecks.VIOLATED).containsEntry("rowsSeen", 3L)
                .containsEntry("rowsTotal", 3L).containsEntry("slices", 2)
                .containsEntry("rows", List.of("INV_STOCK:2", "INV_STOCK:1000000001"));
    }

    private SumChecks.Head stockHead() {
        SumChecks.Head h = new SumChecks.Head();
        h.baseAt = LocalDateTime.of(2026, 12, 25, 5, 30);
        h.connectionId = 7;
        h.minId = 1L;
        h.maxId = 1_000_000_001L;
        h.total = 3;
        when(mapper.head("INV_STOCK", "STOCK_ID")).thenReturn(h);
        return h;
    }

    // 근거: bat_content.py 구현 IM-1022 A — 끝까지 보지 못하면 미검증, 이미 찾은 위반은 보존한다.
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(longs = {2L, 1_000_000_002L})
    void missingOrInvalidStockBoundaryCannotPass(Long last) {
        SumChecks.Head h = stockHead();
        when(mapper.stockSliceLast(1L, h.maxId, 1_000L)).thenReturn(2L);
        when(mapper.stockSliceLast(3L, h.maxId, 1_000L)).thenReturn(last);
        when(mapper.seen("INV_STOCK", "STOCK_ID", 1L, 3L)).thenReturn(2L);
        found(1, List.of("INV_STOCK:2"));
        checks.check(ctx, SumChecks.INVENTORY.getFirst(), item);
        verify(mapper, never()).find(anyString(), eq(3L), anyLong(), any(), anyInt());
        assertThat(item).containsEntry("status", DailyChecks.UNVERIFIED).containsEntry("rowsSeen", 2L)
                .containsEntry("rowsTotal", 3L).containsEntry("readTo", 2L)
                .containsEntry("violations", 1L).containsEntry("rows", List.of("INV_STOCK:2"))
                .containsEntry("error", "재고 구간 경계를 읽지 못함");
    }

    // 근거: bat_content.py 구현 IM-1022 A — 시간 초과 구간이 있으면 통과로 기록하지 않는다.
    @Test
    void stockBoundaryTimeoutCannotHideUnreadRows() {
        SumChecks.Head h = stockHead();
        when(mapper.stockSliceLast(1L, h.maxId, 1_000L)).thenThrow(new QueryTimeoutException("경계 조회 시간 한도"));
        when(ctx.stopReason()).thenReturn(null, "시험 중단");
        checks.check(ctx, SumChecks.INVENTORY.getFirst(), item);
        verify(mapper, never()).find(anyString(), anyLong(), anyLong(), any(), anyInt());
        assertThat(item).containsEntry("status", DailyChecks.UNVERIFIED).containsEntry("rowsSeen", 0L)
                .containsEntry("rowsTotal", 3L).containsKey("failedSlices");
    }

    private void found(long from, List<String> rows) {
        when(mapper.find(anyString(), eq(from), anyLong(), any(), anyInt())).thenReturn(rows);
    }

    private void fails(long from) {
        when(mapper.find(anyString(), eq(from), anyLong(), any(), anyInt())).thenThrow(new QueryTimeoutException("시간 한도"));
    }

    @Test
    @DisplayName("구간은 빈틈도 겹침도 없고, 규칙 하나는 읽기 전용 REPEATABLE READ 트랜잭션 하나다. 모두 읽고 위반이 없어야 통과")
    void passed() {
        assertThat(checks.check(ctx, RULE, item)).isZero();
        verify(mapper).find(eq(RULE.code()), eq(5L), eq(15L), any(), anyInt());
        verify(mapper).find(eq(RULE.code()), eq(15L), eq(25L), any(), anyInt());
        verify(mapper).find(eq(RULE.code()), eq(25L), eq(35L), any(), anyInt());
        verify(tm).getTransaction(argThat((TransactionDefinition d) -> d.isReadOnly() && d.getIsolationLevel() == TransactionDefinition.ISOLATION_REPEATABLE_READ && d.getTimeout() == 300));
        assertThat(item).containsEntry("status", DailyChecks.PASSED).containsEntry("slices", 3).containsEntry("rowsSeen", 30L).containsEntry("rowsTotal", 30L).containsKeys("tookMs", "slowestSliceMs").doesNotContainKeys("failedSlices", "error", "readTo");
    }

    @Test
    @DisplayName("한 구간이 시간 한도로 멈추면 다음 구간은 이어 읽되 통과가 아니라 미검증이고, 찾은 위반은 남는다")
    void oneSliceFails() {
        found(5, List.of("PAY_PAYMENT:9"));
        fails(15);
        found(25, List.of("PAY_PAYMENT:31"));
        assertThat(checks.check(ctx, RULE, item)).isEqualTo(2);
        assertThat(item).containsEntry("status", DailyChecks.UNVERIFIED).containsEntry("violations", 2L).containsEntry("slices", 2)
                .containsEntry("failedSlices", List.of("15~24")).containsEntry("readTo", 14L).containsEntry("rows", List.of("PAY_PAYMENT:9", "PAY_PAYMENT:31"));
    }

    @Test
    @DisplayName("접속이 바뀌었으면 처음 순간의 자료가 아니므로 거기서 멈춘다")
    void connectionChanged() {
        found(5, List.of("PAY_PAYMENT:9"));
        fails(15);
        when(mapper.connectionId()).thenReturn(8L);
        assertThat(checks.check(ctx, RULE, item)).isEqualTo(1);
        verify(mapper, never()).find(anyString(), eq(25L), anyLong(), any(), anyInt());
        assertThat(item).containsEntry("status", DailyChecks.UNVERIFIED).containsKey("error");
    }

    @Test
    @DisplayName("본 행 수가 전체와 다르면 위반이 없어도 미검증")
    void rowsMissing() {
        when(mapper.seen(anyString(), anyString(), eq(15L), anyLong())).thenReturn(9L);
        checks.check(ctx, RULE, item);
        assertThat(item).containsEntry("status", DailyChecks.UNVERIFIED).containsEntry("rowsSeen", 29L).containsEntry("rowsTotal", 30L);
    }

    @Test
    @DisplayName("앱을 끄거나 시간이 다 되면 구간 사이에서 멈추고 미검증")
    void stopped() {
        found(5, List.of("PAY_PAYMENT:9"));
        when(ctx.stopReason()).thenReturn(null, BatchRunner.CHECK_CLOSING);
        checks.check(ctx, RULE, item);
        verify(mapper, never()).find(anyString(), eq(15L), anyLong(), any(), anyInt());
        assertThat(item).containsEntry("status", DailyChecks.UNVERIFIED).containsEntry("violations", 1L).containsEntry("error", BatchRunner.CHECK_CLOSING).containsEntry("readTo", 14L);
    }

    @Test
    @DisplayName("한 구간의 위반이 상한에 닿으면 수가 정확하지 않다고 적고, 표본은 20개만 남긴다. 빈 표는 통과")
    void atLeastAndEmpty() {
        found(5, Collections.nCopies(SumChecks.SLICE_MAX, "PAY_PAYMENT:9"));
        checks.check(ctx, RULE, item);
        assertThat(item).containsEntry("status", DailyChecks.VIOLATED).containsEntry("violationsAtLeast", true);
        assertThat((List<?>) item.get("rows")).hasSize(DailyChecks.SAMPLE_MAX);

        when(mapper.head(anyString(), anyString())).thenReturn(new SumChecks.Head() {{ baseAt = LocalDateTime.of(2026, 12, 25, 5, 30); }});
        Map<String, Object> empty = new LinkedHashMap<>();
        checks.check(ctx, RULE, empty);
        assertThat(empty).containsEntry("status", DailyChecks.PASSED).containsEntry("slices", 0);
    }

    @Test
    @DisplayName("반품이 있는데 신청과 하나도 견주지 못했거나 그 수를 세지 못했으면 반품 규칙은 미검증. 일부라도 견줬거나 반품이 없으면 통과")
    void returnsNotCompared() {
        SumChecks.Rule returns = new SumChecks.Rule("RETURN_THREE_WAY", "PRD_SKU", "SKU_ID", 10);
        when(mapper.returnsNotCompared(anyLong(), anyLong())).thenReturn(3L);
        checks.check(ctx, returns, item);
        assertThat(item).as("신청과 하나도 견주지 못함").containsEntry("status", DailyChecks.UNVERIFIED).containsEntry("notCompared", 3L).containsEntry("compared", 0L);
        when(mapper.returnsCompared(anyLong(), anyLong())).thenReturn(1L);
        checks.check(ctx, returns, item);
        assertThat(item).as("일부는 견줌").containsEntry("status", DailyChecks.PASSED).containsEntry("notCompared", 3L).containsEntry("compared", 1L);
        when(mapper.returnsNotCompared(anyLong(), anyLong())).thenReturn(0L);
        when(mapper.returnsCompared(anyLong(), anyLong())).thenReturn(0L);
        checks.check(ctx, returns, item);
        assertThat(item).as("반품이 없음").containsEntry("status", DailyChecks.PASSED);
        when(mapper.returnsNotCompared(anyLong(), anyLong())).thenThrow(new QueryTimeoutException("시간 한도"));
        Map<String, Object> again = new LinkedHashMap<>();
        checks.check(ctx, returns, again);
        assertThat(again).containsEntry("status", DailyChecks.UNVERIFIED);
    }
}
