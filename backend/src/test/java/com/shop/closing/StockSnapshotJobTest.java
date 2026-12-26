package com.shop.closing;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 재고 일 스냅샷 작업 (V237, 8-1 A, IC-78 A). 작업은 DB의 오늘(CURDATE)을 쓴다. 끝나면 DB를 버린다 */
@SpringBootTest(properties = "shop.inventory.closing.enabled=true")
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class StockSnapshotJobTest {

    static final long A = 17, B = 18;   // 원장이 없는 수량 0 행

    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired ClosingService closing;

    LocalDate today;

    @BeforeEach
    void clean() {
        today = jdbc.queryForObject("SELECT CURDATE()", LocalDate.class);
        forget();
        jdbc.update("DELETE FROM INV_STOCK_SNAPSHOT");
        jdbc.update("DELETE FROM INV_MONTHLY_CLOSING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE STOCK_ID IN (17, 18) AND LEDGER_KEY_VAL NOT LIKE '%:T%'", Integer.class)).as("테스트 데이터의 두 재고에는 원장이 없어야 한다").isZero();
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_ID IN (17, 18)");
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 0, FIRST_GENERAL_ORDERABLE_AT = '2026-10-31', SOLD_OUT_AT = '2026-10-31' WHERE STOCK_ID IN (17, 18)");
        jdbc.update("UPDATE INV_STOCK SET STOCK_QUANTITY_CHANGED_AT = '2026-01-01' WHERE STOCK_ID NOT IN (17, 18)");
    }

    /** 원장과 현재고를 함께 */
    private void move(long stock, LocalDate day, String reason, int qty) {
        jdbc.update("INSERT INTO INV_STOCK_LEDGER (STOCK_ID, STOCK_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, ?, ?, 'SYSTEM', 'TEST')",
                stock, reason, reason + ":T" + UUID.randomUUID(), day, qty);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + ?, SOLD_OUT_AT = IF(NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY > SAFETY_STOCK_QTY, NULL, NOW(6)), STOCK_QUANTITY_CHANGED_AT = NOW(6) WHERE STOCK_ID = ?", qty, stock);
    }

    private void run(LocalDate base) { jdbc.update("CALL INV_SNAPSHOT_RUN('MANUAL', 1, ?, NULL)", base); }
    private Map<String, Object> lastRun() { return jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'INV_SNAPSHOT' ORDER BY r.BATCH_RUN_ID DESC LIMIT 1"); }
    private void forget() {   // 같은 기준 일자로 다시 돌리려고 앞 실행의 표시를 지운다
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'INV_SNAPSHOT')");
    }
    private int normal(long stock, LocalDate d) { return jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_STOCK_SNAPSHOT WHERE STOCK_ID = ? AND SNAPSHOT_DT = ?", Integer.class, stock, d); }
    /** 다시 계산해도 값은 같다. 언제 다시 계산했는지(수정한 때와 사람)만 뺀다 */
    private List<Map<String, Object>> rows() {
        List<Map<String, Object>> l = jdbc.queryForList("SELECT * FROM INV_STOCK_SNAPSHOT ORDER BY STOCK_ID, SNAPSHOT_DT");
        l.forEach(r -> r.keySet().removeAll(List.of("UPDATED_AT", "UPDATED_BY", "UPDATED_BY_TYPE_CD")));
        return l;
    }
    private int now(long stock) { return jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_STOCK WHERE STOCK_ID = ?", Integer.class, stock); }

    @Test
    @DisplayName("어제의 수량: 오늘 들어온 것은 빼고 남긴다. 다시 돌려도 같다. 원장이 없는 상품은 월말이 아니면 남기지 않는다")
    void yesterday() {
        LocalDate y = today.minusDays(1);
        move(A, y, "OPENING_STOCK", 10);
        int before = now(A);
        move(A, today, "OPENING_STOCK", 7);
        run(today);
        assertThat(lastRun()).containsEntry("BATCH_RUN_STATUS_CD", "SUCCEEDED");
        assertThat(normal(A, y)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT MONTH_TO_DATE_INBOUND_QTY FROM INV_STOCK_SNAPSHOT WHERE STOCK_ID = 17 AND SNAPSHOT_DT = ?", Integer.class, y)).isEqualTo(10);
        int rows = jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_SNAPSHOT", Integer.class);
        if (y.getDayOfMonth() != y.lengthOfMonth()) assertThat(rows).isLessThan(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK", Integer.class));
        var first = rows();
        forget();
        run(today);
        assertThat(rows()).isEqualTo(first);
        run(today);
        assertThat(rows()).as("같은 기준 일자로 두 번").isEqualTo(first);
    }

    @Test
    @DisplayName("빠진 날: 사흘을 쉬었다가 돌면 빠진 날마다 그날의 수량으로 남는다")
    void catchUp() {
        run(today.minusDays(4));
        int base = now(A);
        move(A, today.minusDays(4), "OPENING_STOCK", 1);
        move(A, today.minusDays(3), "OPENING_STOCK", 10);
        move(A, today.minusDays(1), "OPENING_STOCK", 100);
        run(today);
        assertThat(normal(A, today.minusDays(4))).isEqualTo(base + 1);
        assertThat(normal(A, today.minusDays(3))).isEqualTo(base + 11);
        assertThat(normal(A, today.minusDays(2))).isEqualTo(base + 11);
        assertThat(normal(A, today.minusDays(1))).isEqualTo(base + 111);
    }

    @Test
    @DisplayName("늦은 원장: 지난 날짜로 들어오면 그날부터 있던 행을 고치고 예약과 할당은 당시 값을 둔다. 음수가 되면 0으로 고치지 않고 그 상품만 건너뛰며 일부 실패로 끝난다")
    void late() {
        LocalDate d2 = today.minusDays(2);
        move(A, d2, "OPENING_STOCK", 20);
        move(B, d2, "OPENING_STOCK", 5);
        run(today.minusDays(1));
        int a = normal(A, d2), b = normal(B, d2);
        jdbc.update("UPDATE INV_STOCK_SNAPSHOT SET RESERVED_QTY = 77");
        move(A, today, "OPENING_STOCK", 50);
        move(A, d2, "OPENING_STOCK", 3);
        run(today);
        assertThat(normal(A, d2)).isEqualTo(a + 3);
        assertThat(jdbc.queryForObject("SELECT RESERVED_QTY FROM INV_STOCK_SNAPSHOT WHERE STOCK_ID = 17 AND SNAPSHOT_DT = ?", Integer.class, d2)).isEqualTo(77);

        move(B, today, "OPENING_STOCK", b + 10);
        jdbc.update("INSERT INTO INV_STOCK_LEDGER (STOCK_ID, STOCK_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, SHIPMENT_ID, SHIPMENT_REQUEST_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT 18, 'SALES_SHIPMENT', CONCAT('SALES_SHIPMENT:T', UUID()), ?, ?, SHIPMENT_ID, SHIPMENT_REQUEST_ID, 'SYSTEM', 'TEST' FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_REASON_CD = 'SALES_SHIPMENT' LIMIT 1", d2, -(b + 1));
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY - ? WHERE STOCK_ID = 18", b + 1);
        forget();
        run(today);
        // 그날과 어제, 이틀 모두 음수라 두 번 건너뛴다
        assertThat(lastRun()).containsEntry("BATCH_RUN_STATUS_CD", "PARTIALLY_FAILED").containsEntry("FAILURE_CNT", 2).satisfies(r -> assertThat((String) r.get("ERROR_SUMMARY_CN")).contains("18"));
        assertThat(normal(B, d2)).as("음수라 고치지 않고 둠").isEqualTo(b);
    }

    @Test
    @DisplayName("월말과 다시 마감: 월말에는 모든 상품이 남고, 마감한 달을 다시 열어 고친 뒤 마감하면 그 달부터의 스냅샷이 새 원장과 맞는다")
    void reopened() {
        YearMonth last = YearMonth.from(today).minusMonths(1);
        jdbc.update("UPDATE INV_STOCK_LEDGER SET BUSINESS_DT = ?, CREATED_AT = GREATEST(CREATED_AT, ?) WHERE BUSINESS_DT < ?", last.atDay(1), last.atDay(2), last.atDay(1));
        // 월 마감의 첫 달은 상품·사은품·소모품 원장 전체의 최소 업무 일자다.
        jdbc.update("UPDATE INV_FREEBIE_LEDGER SET BUSINESS_DT = ?, CREATED_AT = GREATEST(CREATED_AT, ?) WHERE BUSINESS_DT < ?", last.atDay(1), last.atDay(2), last.atDay(1));
        jdbc.update("UPDATE INV_SUPPLY_LEDGER SET BUSINESS_DT = ?, CREATED_AT = GREATEST(CREATED_AT, ?) WHERE BUSINESS_DT < ?", last.atDay(1), last.atDay(2), last.atDay(1));
        jdbc.update("UPDATE INV_STOCK_EXCEPTION SET STOCK_EXCEPTION_STATUS_CD = 'NO_ADJUSTMENT', PROCESSED_AT = NOW(6), PROCESSED_BY_ADMIN_USER_ID = 1, HANDLING_CN = 'test' WHERE STOCK_EXCEPTION_STATUS_CD = 'CHECKING'");
        closing.prepareMonths(today);
        // 근거: inv_content.py IC-276 A — 첫 원장의 달부터 월 마감 행을 만든다(목록 정렬과 무관).
        assertThat(closing.months().stream().map(m -> m.closingYm).min(String::compareTo).orElseThrow())
                .as("세 종류 원장 모두 지난달부터 시작하여 앞 달 미마감이 없어야 한다")
                .isEqualTo(ClosingLedgerGuard.YM.format(last));
        run(last.atDay(1));               // 앞 달 말일
        run(last.plusMonths(1).atDay(1)); // 지난달 하루하루와 말일
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_SNAPSHOT WHERE SNAPSHOT_DT = ? AND MONTH_END_YN = 'Y'", Integer.class, last.atEndOfMonth()))
                .isGreaterThan(0).isLessThanOrEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK", Integer.class));
        run(today);
        assertThat(closing.reconcile(last).negatives()).isEmpty();
        // 사은품 원장이 더 이른 달에 있으면 그 달부터 차례로 마감한다.
        for (ClosingMapper.Row month : closing.months()) {
            YearMonth ym = YearMonth.parse(month.closingYm, java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
            if (ym.isBefore(last)) closing.close(ym, "시험", 1);
        }
        closing.close(last, "시험", 1);
        closing.allowRevision(last, "빠진 입고", 1, 7);
        int end = normal(A, last.atEndOfMonth());
        move(A, last.atDay(20), "OPENING_STOCK", 4);
        ClosingMapper.Row r = closing.close(last, "시험", 7);
        assertThat(r.snapshotRecalculatedAt).isAfterOrEqualTo(r.closedAt);
        assertThat(normal(A, last.atEndOfMonth())).isEqualTo(end + 4);
        assertThat(closing.reconcile(last).mismatches()).noneMatch(m -> m.stockId == A && m.startQty != null && m.endQty != null && m.startQty + m.monthDeltaQty != m.endQty);
    }

    @Test
    @DisplayName("주문과 함께: 스냅샷을 만드는 트랜잭션이 끝나기 전에도 재고 행을 바꿀 수 있다")
    void doesNotBlockSales() {
        move(A, today.minusDays(1), "OPENING_STOCK", 1);
        tx.executeWithoutResult(s -> {
            jdbc.execute((java.sql.Connection c) -> {
                try (var call = c.prepareCall("{CALL INV_SNAPSHOT_FILL(?, 'N', 'TEST', ?, ?, ?)}")) {
                    call.setObject(1, today.minusDays(1));
                    for (int i = 2; i <= 3; i++) call.registerOutParameter(i, java.sql.Types.INTEGER);
                    call.registerOutParameter(4, java.sql.Types.VARCHAR);
                    return call.execute();
                }
            });
            CompletableFuture<Integer> sale = CompletableFuture.supplyAsync(() -> jdbc.update("UPDATE INV_STOCK SET UPDATED_AT = NOW(6) WHERE STOCK_ID IN (17, 18, 3)"));
            assertThat(sale).succeedsWithin(5, TimeUnit.SECONDS);
        });
    }
}
