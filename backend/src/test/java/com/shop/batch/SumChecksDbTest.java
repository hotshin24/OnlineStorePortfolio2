package com.shop.batch;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunner.BatchContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 돈과 재고의 합계 검증을 실제 MySQL에서 (STB-52) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class SumChecksDbTest {

    static final List<SumChecks.Rule> ALL = Stream.of(SumChecks.INVENTORY, SumChecks.PAYMENT, SumChecks.ORDER).flatMap(List::stream).toList();
    /** 규칙 → 그 규칙을 깨는 SQL (2번 세션의 stb52_checks.sql) */
    static final Map<String, String> BREAK = Map.of(
            "STOCK_LEDGER_SUM", "UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1 ORDER BY STOCK_ID LIMIT 1",
            "PAYMENT_CANCELED_SUM", "UPDATE PAY_PAYMENT SET PG_CANCELED_AMT = PG_CANCELED_AMT + 1 WHERE REFUNDABLE_AMT > 0 ORDER BY PAYMENT_ID LIMIT 1",
            "REFUND_PENDING_SUM", "UPDATE PAY_PAYMENT SET REFUND_PENDING_AMT = REFUND_PENDING_AMT + 1 WHERE REFUNDABLE_AMT > 0 ORDER BY PAYMENT_ID LIMIT 1",
            "REFUND_REQUEST_DONE_SUM", "DELETE d, c FROM PAY_PAYMENT_REFUND c JOIN PAY_PAYMENT_REFUND_DETAIL d ON d.PAYMENT_REFUND_ID = c.PAYMENT_REFUND_ID JOIN PAY_REFUND_REQUEST r ON r.REFUND_REQUEST_ID = c.REFUND_REQUEST_ID WHERE r.PAYMENT_REFUND_COMPLETED_AMT > 0",
            "SHORTAGE_THREE_WAY", "UPDATE DLV_SHIPMENT_REQUEST_ITEM SET OUT_OF_STOCK_EVENT_CNT = OUT_OF_STOCK_EVENT_CNT + 1 WHERE OUT_OF_STOCK_QTY > 0 ORDER BY SHIPMENT_REQUEST_ITEM_ID LIMIT 1",
            "DEPOSIT_BALANCE_SUM", "UPDATE PAY_DEPOSIT_LEDGER SET REMAINING_AMT = REMAINING_AMT - 1 WHERE REMAINING_AMT > 0 ORDER BY DEPOSIT_LEDGER_ID LIMIT 1",
            "DEPOSIT_RESTORE_SUM", "UPDATE PAY_DEPOSIT_LEDGER SET DEPOSIT_DEDUCTION_JSON = JSON_SET(DEPOSIT_DEDUCTION_JSON, '$[0].restoredAmt', 1) WHERE DEPOSIT_TRANSACTION_TYPE_CD = 'PAYOUT' ORDER BY DEPOSIT_LEDGER_ID LIMIT 1",
            "RETURN_THREE_WAY", "UPDATE CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID AND c.CLAIM_TYPE_CD = 'RETURN' SET ci.REQUESTED_QTY = ci.REQUESTED_QTY + 1, ci.APPROVED_QTY = ci.APPROVED_QTY + 1, ci.INSPECTED_NORMAL_QTY = ci.INSPECTED_NORMAL_QTY + 1 WHERE ci.APPROVED_QTY > 0");

    @Autowired SumChecks checks;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tm;
    final BatchContext ctx = mock(BatchContext.class);

    @BeforeEach
    void setUp() {
        when(ctx.now()).thenReturn(LocalDateTime.of(2026, 12, 6, 12, 0));
    }

    @AfterEach
    void restore() {
        checks.betweenSlices = () -> {};
    }

    private Map<String, Object> run(SumChecks.Rule rule) {
        Map<String, Object> item = new LinkedHashMap<>();
        checks.check(ctx, rule, item);
        return item;
    }

    private static SumChecks.Rule narrow(SumChecks.Rule r) {
        return r.width() == Long.MAX_VALUE ? r : new SumChecks.Rule(r.code(), r.table(), r.idCol(), 1);
    }

    @Test
    @DisplayName("정상 자료에서는 여섯 규칙이 모두 통과하고, 한 번호씩 잘라도 결과와 본 행 수가 같다")
    void normal() {
        for (SumChecks.Rule r : ALL) {
            Map<String, Object> whole = run(r), one = run(narrow(r));
            assertThat(whole).as(r.code() + " " + whole).containsEntry("status", DailyChecks.PASSED);
            assertThat(one).as(r.code() + " " + one).containsEntry("status", DailyChecks.PASSED);
            assertThat(one.get("rowsSeen")).as(r.code()).isEqualTo(whole.get("rowsSeen"));   // 나누지 않는 규칙은 둘 다 없다
        }
    }

    @Test
    @DisplayName("규칙마다 자료를 하나 깨면 그 규칙이 위반을 찾고, 한 번호씩 잘라도 같은 행을 찾는다")
    void eachRuleCatches() {
        TransactionTemplate tx = new TransactionTemplate(tm);
        assertThat(ALL).extracting(SumChecks.Rule::code).containsExactlyInAnyOrderElementsOf(BREAK.keySet());
        for (SumChecks.Rule r : ALL) tx.executeWithoutResult(s -> {
            jdbc.execute("SET FOREIGN_KEY_CHECKS = 0");   // 완료된 환불 행을 지울 때 가리키는 행이 막는다. 같은 접속이라 바로 되돌린다
            try {
                assertThat(jdbc.update(BREAK.get(r.code()))).as(r.code() + " 깨기").isPositive();
            } finally {
                jdbc.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
            Map<String, Object> whole = run(r);
            assertThat(whole).as(r.code() + " " + whole).containsEntry("status", DailyChecks.VIOLATED);
            assertThat(run(narrow(r)).get("rows")).as(r.code()).isEqualTo(whole.get("rows"));
            s.setRollbackOnly();
        });
    }

    @Test
    @DisplayName("도는 동안 다른 접속이 커밋한 변경은 뒤 구간에서도 보이지 않고, 다음 실행에서 보인다")
    void oneMoment() {
        SumChecks.Rule r = narrow(SumChecks.INVENTORY.getFirst());
        long last = jdbc.queryForObject("SELECT MAX(STOCK_ID) FROM INV_STOCK", Long.class);
        AtomicInteger n = new AtomicInteger();
        checks.betweenSlices = () -> {   // 첫 구간을 읽은 뒤 마지막 구간의 재고를 다른 접속에서 바꾸고 커밋
            if (n.getAndIncrement() == 0) CompletableFuture.runAsync(() -> jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1 WHERE STOCK_ID = ?", last)).join();
        };
        try {
            Map<String, Object> during = run(r);
            assertThat(n.get()).isGreaterThan(1);
            assertThat(during).as(during.toString()).containsEntry("status", DailyChecks.PASSED);
            checks.betweenSlices = () -> {};
            assertThat(run(r)).containsEntry("status", DailyChecks.VIOLATED).containsEntry("rows", List.of("INV_STOCK:" + last));
        } finally {
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY - 1 WHERE STOCK_ID = ? AND ? > 0", last, n.get());
        }
    }
}
