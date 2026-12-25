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
    static final String BREAK_CHAIN = "UPDATE ORD_ORDER_ITEM_STATUS_HIST SET BEFORE_STATUS_CD = 'PAID' WHERE ORDER_ITEM_ID = 1 AND AFTER_ORDER_ITEM_ROW_VER = 3";
    static final SumChecks.Rule CHAIN = SumChecks.ORDER.stream().filter(r -> r.code().equals("STATUS_HIST_CHAIN")).findFirst().orElseThrow();
    /** 규칙 → 그 규칙을 깨는 SQL (2번 세션의 stb52_checks.sql) */
    static final Map<String, String> BREAK = new java.util.HashMap<>(Map.of(
            "STOCK_LEDGER_SUM", "UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1 ORDER BY STOCK_ID LIMIT 1",
            "PAYMENT_CANCELED_SUM", "UPDATE PAY_PAYMENT SET PG_CANCELED_AMT = PG_CANCELED_AMT + 1 WHERE REFUNDABLE_AMT > 0 ORDER BY PAYMENT_ID LIMIT 1",
            "REFUND_PENDING_SUM", "UPDATE PAY_PAYMENT SET REFUND_PENDING_AMT = REFUND_PENDING_AMT + 1 WHERE REFUNDABLE_AMT > 0 ORDER BY PAYMENT_ID LIMIT 1",
            "REFUND_REQUEST_DONE_SUM", "DELETE d, c FROM PAY_PAYMENT_REFUND c JOIN PAY_PAYMENT_REFUND_DETAIL d ON d.PAYMENT_REFUND_ID = c.PAYMENT_REFUND_ID JOIN PAY_REFUND_REQUEST r ON r.REFUND_REQUEST_ID = c.REFUND_REQUEST_ID WHERE r.PAYMENT_REFUND_COMPLETED_AMT > 0",
            "SHORTAGE_THREE_WAY", "UPDATE DLV_SHIPMENT_REQUEST_ITEM SET OUT_OF_STOCK_EVENT_CNT = OUT_OF_STOCK_EVENT_CNT + 1 WHERE OUT_OF_STOCK_QTY > 0 ORDER BY SHIPMENT_REQUEST_ITEM_ID LIMIT 1",
            "RETURN_THREE_WAY", "UPDATE CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID AND c.CLAIM_TYPE_CD = 'RETURN' SET ci.REQUESTED_QTY = ci.REQUESTED_QTY + 1, ci.APPROVED_QTY = ci.APPROVED_QTY + 1, ci.INSPECTED_NORMAL_QTY = ci.INSPECTED_NORMAL_QTY + 1 WHERE ci.APPROVED_QTY > 0",
            "ITEM_PRICE_OWNERSHIP", "UPDATE PRD_PRICE_HIST SET APPLY_START_AT = '2026-11-30 00:00:00' WHERE PRICE_HIST_ID = 3",
            "ORDERED_BEFORE_DISPLAY", "UPDATE PRD_STYLE_COLOR c JOIN PRD_SKU k ON k.STYLE_COLOR_ID = c.STYLE_COLOR_ID SET c.FIRST_DISPLAYED_AT = '2026-12-31 00:00:00' WHERE k.SKU_ID = 5",
            "STATUS_HIST_CHAIN", BREAK_CHAIN));

    static {
        BREAK.putAll(Map.of(
                "DEPOSIT_BALANCE_SUM", "UPDATE PAY_DEPOSIT_LEDGER SET REMAINING_AMT = REMAINING_AMT - 1 WHERE REMAINING_AMT > 0 ORDER BY DEPOSIT_LEDGER_ID LIMIT 1",
                "DEPOSIT_RESTORE_SUM", "UPDATE PAY_DEPOSIT_LEDGER SET DEPOSIT_DEDUCTION_JSON = JSON_SET(DEPOSIT_DEDUCTION_JSON, '$[0].restoredAmt', 1) WHERE DEPOSIT_TRANSACTION_TYPE_CD = 'PAYOUT' ORDER BY DEPOSIT_LEDGER_ID LIMIT 1"));
    }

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
    @DisplayName("정상 자료에서는 모든 규칙이 통과하고, 한 번호씩 잘라도 결과와 본 행 수가 같다")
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

    /** 이력을 하나 깬 채로(커밋) 일하고 되돌린다 */
    private void withBrokenChain(Runnable work) {
        String before = jdbc.queryForObject("SELECT BEFORE_STATUS_CD FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = 1 AND AFTER_ORDER_ITEM_ROW_VER = 3", String.class);
        assertThat(jdbc.update(BREAK_CHAIN)).isEqualTo(1);
        try {
            work.run();
        } finally {
            jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET BEFORE_STATUS_CD = ? WHERE ORDER_ITEM_ID = 1 AND AFTER_ORDER_ITEM_ROW_VER = 3", before);
        }
    }

    @Test
    @DisplayName("STB-30: 폭을 어떻게 잡아도 찾은 위반과 본 주문 상품 수가 같고, 본 수는 주문 상품 전체와 같다 (누락과 중복 0)")
    void anyWidthSameResult() {
        long all = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_ITEM", Long.class);
        withBrokenChain(() -> {
            Object rows = run(CHAIN).get("rows");
            for (long width : new long[] {1, 2, 3, 5, 7, 1_000}) {
                Map<String, Object> r = run(new SumChecks.Rule(CHAIN.code(), CHAIN.table(), CHAIN.idCol(), width));
                assertThat(r).as("폭 " + width + " " + r).containsEntry("rows", rows).containsEntry("violations", 1L).containsEntry("rowsSeen", all).containsEntry("rowsTotal", all);
            }
        });
    }

    @Test
    @DisplayName("STB-30: 도는 동안 뒤쪽 주문 상품의 이력이 바뀌어도 시작한 순간의 자료로 끝까지 보고, 다음 실행이 그 변경을 본다")
    void orderChangesWhileChecking() {
        SumChecks.Rule r = narrow(CHAIN);
        Long id = jdbc.queryForObject("SELECT MAX(ORDER_ITEM_STATUS_HIST_ID) FROM ORD_ORDER_ITEM_STATUS_HIST WHERE BEFORE_STATUS_CD = 'SHIPMENT_REQUESTED' AND ORDER_ITEM_ID > (SELECT MIN(ORDER_ITEM_ID) FROM ORD_ORDER_ITEM)", Long.class);
        assertThat(id).isNotNull();
        AtomicInteger n = new AtomicInteger();
        checks.betweenSlices = () -> {
            if (n.getAndIncrement() == 0) CompletableFuture.runAsync(() -> jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET BEFORE_STATUS_CD = 'PAID' WHERE ORDER_ITEM_STATUS_HIST_ID = ?", id)).join();
        };
        try {
            Map<String, Object> during = run(r);
            assertThat(during).as(during.toString()).containsEntry("status", DailyChecks.PASSED);
            assertThat(n.get()).isGreaterThan(1);
            checks.betweenSlices = () -> {};
            assertThat(run(r)).containsEntry("status", DailyChecks.VIOLATED).containsEntry("rows", List.of("ORD_ORDER_ITEM_STATUS_HIST:" + id));
        } finally {
            jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET BEFORE_STATUS_CD = 'SHIPMENT_REQUESTED' WHERE ORDER_ITEM_STATUS_HIST_ID = ?", id);
        }
    }

    @Test
    @DisplayName("STB-30: 도중에 DB 접속이 끊기면 통과가 아니라 미검증이고, 찾은 위반과 어디까지 봤는지가 남는다. 다시 돌리면 처음부터 전부 보고 위반은 한 번만 센다")
    void killedAndRunAgain() {
        SumChecks.Rule r = narrow(CHAIN);
        withBrokenChain(() -> {
            long first = jdbc.queryForObject("SELECT MIN(ORDER_ITEM_ID) FROM ORD_ORDER_ITEM", Long.class);
            AtomicInteger n = new AtomicInteger();
            checks.betweenSlices = () -> {
                if (n.getAndIncrement() > 0) return;
                long mine = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);   // 검증이 쓰는 접속
                CompletableFuture.runAsync(() -> jdbc.execute("KILL " + mine)).join();
            };
            Map<String, Object> cut = run(r);
            assertThat(cut).as(cut.toString()).containsEntry("status", DailyChecks.UNVERIFIED).containsEntry("violations", 1L).containsEntry("rowsSeen", 1L).containsEntry("readTo", first).containsKey("error");
            checks.betweenSlices = () -> {};
            Map<String, Object> again = run(r);
            assertThat(again).as(again.toString()).containsEntry("status", DailyChecks.VIOLATED).containsEntry("violations", 1L).containsEntry("rowsSeen", again.get("rowsTotal")).doesNotContainKeys("readTo", "error");
        });
    }

    @Test
    @DisplayName("STB-30: 세 규칙은 구간마다 표 전체를 읽지 않는다. 주문 상품과 이력은 번호 범위로, 나머지는 기본 키로 읽는다")
    void planReadsOnlyTheSlice() {
        String price = "SELECT STRAIGHT_JOIN i.ORDER_ITEM_ID FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID JOIN PRD_SKU k ON k.SKU_ID = i.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_PRICE_HIST h ON h.PRICE_HIST_ID = i.PRICE_HIST_ID"
                + " WHERE i.ORDER_ITEM_ID >= 1 AND i.ORDER_ITEM_ID < 3 AND (c.STYLE_ID <> i.STYLE_ID OR h.STYLE_ID <> i.STYLE_ID OR o.ORDERED_AT < h.APPLY_START_AT)";
        String chain = "SELECT LAG(h.AFTER_STATUS_CD) OVER (PARTITION BY h.ORDER_ITEM_ID ORDER BY h.AFTER_ORDER_ITEM_ROW_VER) FROM ORD_ORDER_ITEM_STATUS_HIST h FORCE INDEX (UK_ORD_ORDER_ITEM_STATUS_HIST_ORDER_ITEM_ID_ROW_VER) WHERE h.ORDER_ITEM_ID >= 1 AND h.ORDER_ITEM_ID < 3";
        for (String sql : List.of(price, chain)) {
            List<Map<String, Object>> plan = jdbc.queryForList("EXPLAIN FORMAT=TRADITIONAL " + sql);
            assertThat(plan).as(plan.toString()).allSatisfy(x -> assertThat(x.get("type")).as(x.toString()).isIn("range", "eq_ref", "ref", "const"));
        }
    }

    /** 나누기 전에 돌던 조회문 그대로 (OrderCheckMapper.xml, STB-30 전) */
    static final Map<String, String> BEFORE_SPLIT = Map.of(
            "ITEM_PRICE_OWNERSHIP", "SELECT CONCAT('ORD_ORDER_ITEM:', i.ORDER_ITEM_ID) AS K FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID JOIN PRD_SKU k ON k.SKU_ID = i.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID"
                    + " JOIN PRD_PRICE_HIST h ON h.PRICE_HIST_ID = i.PRICE_HIST_ID WHERE c.STYLE_ID <> i.STYLE_ID OR h.STYLE_ID <> i.STYLE_ID OR o.ORDERED_AT < h.APPLY_START_AT OR (h.APPLY_END_AT IS NOT NULL AND o.ORDERED_AT >= h.APPLY_END_AT) OR NOT (i.SALE_PRICE_AMT <=> h.SALE_PRICE_AMT)",
            "ORDERED_BEFORE_DISPLAY", "SELECT CONCAT('ORD_ORDER_ITEM:', i.ORDER_ITEM_ID) AS K FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID JOIN PRD_STYLE s ON s.STYLE_ID = i.STYLE_ID JOIN PRD_SKU k ON k.SKU_ID = i.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID"
                    + " WHERE s.FIRST_DISPLAYED_AT IS NULL OR c.FIRST_DISPLAYED_AT IS NULL OR o.ORDERED_AT < s.FIRST_DISPLAYED_AT OR o.ORDERED_AT < c.FIRST_DISPLAYED_AT",
            "STATUS_HIST_CHAIN", "SELECT CONCAT('ORD_ORDER_ITEM_STATUS_HIST:', x.ORDER_ITEM_STATUS_HIST_ID) AS K FROM (SELECT h.ORDER_ITEM_STATUS_HIST_ID, h.BEFORE_STATUS_CD, LAG(h.AFTER_STATUS_CD) OVER (PARTITION BY h.ORDER_ITEM_ID ORDER BY h.AFTER_ORDER_ITEM_ROW_VER, h.ORDER_ITEM_STATUS_HIST_ID) AS PREV_NEW,"
                    + " ROW_NUMBER() OVER (PARTITION BY h.ORDER_ITEM_ID ORDER BY h.AFTER_ORDER_ITEM_ROW_VER, h.ORDER_ITEM_STATUS_HIST_ID) AS RN FROM ORD_ORDER_ITEM_STATUS_HIST h) x WHERE x.RN > 1 AND NOT (x.BEFORE_STATUS_CD <=> x.PREV_NEW)");

    @Test
    @DisplayName("STB-30: 첫 줄, 끝 줄, 구간의 경계에 위반이 있고 번호가 빈 구간이 있어도, 나누기 전 조회문과 위반 목록이 똑같다")
    void sameListAsBeforeSplit() {
        new TransactionTemplate(tm).executeWithoutResult(s -> {
            s.setRollbackOnly();
            jdbc.execute("SET FOREIGN_KEY_CHECKS = 0");   // 번호를 옮겨 빈 구간을 만든다. 같은 접속이라 바로 되돌린다
            try {
                for (String t : List.of("ORD_ORDER_ITEM", "ORD_ORDER_ITEM_STATUS_HIST")) assertThat(jdbc.update("UPDATE " + t + " SET ORDER_ITEM_ID = ORDER_ITEM_ID + 20 WHERE ORDER_ITEM_ID >= 6 ORDER BY ORDER_ITEM_ID DESC")).isPositive();
            } finally {
                jdbc.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
            jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = '2020-01-01 00:00:00'");   // 두 규칙은 주문 상품 모두가 위반
            jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET BEFORE_STATUS_CD = 'GIFT_ACCEPT_PENDING' WHERE AFTER_ORDER_ITEM_ROW_VER = 2");   // 처음과 끝 주문 상품이 들고, 사이에 정상도 있다
            long first = jdbc.queryForObject("SELECT MIN(ORDER_ITEM_ID) FROM ORD_ORDER_ITEM", Long.class), last = jdbc.queryForObject("SELECT MAX(ORDER_ITEM_ID) FROM ORD_ORDER_ITEM", Long.class);
            assertThat(jdbc.queryForList("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM_STATUS_HIST WHERE BEFORE_STATUS_CD = 'GIFT_ACCEPT_PENDING'", Long.class)).contains(first, last);
            for (SumChecks.Rule r : SumChecks.ORDER.stream().filter(x -> BEFORE_SPLIT.containsKey(x.code())).toList()) {
                List<String> before = jdbc.queryForList(BEFORE_SPLIT.get(r.code()), String.class);
                assertThat(before).as(r.code()).hasSizeBetween(5, DailyChecks.SAMPLE_MAX);
                for (long width = 1; width <= 10; width++) {   // 폭마다 다른 줄이 구간의 첫 줄과 끝 줄이 된다
                    Map<String, Object> now = run(new SumChecks.Rule(r.code(), r.table(), r.idCol(), width));
                    assertThat((List<?>) now.get("rows")).as(r.code() + " 폭 " + width).map(String::valueOf).containsExactlyInAnyOrderElementsOf(before);
                    assertThat(now).as(r.code() + " 폭 " + width).containsEntry("violations", (long) before.size()).containsEntry("rowsSeen", now.get("rowsTotal"));
                }
            }
        });
    }
}
