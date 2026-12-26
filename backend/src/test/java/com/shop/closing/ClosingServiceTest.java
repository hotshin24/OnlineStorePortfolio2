package com.shop.closing;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.api.AdminStockClosingController;
import com.shop.admin.web.AdminPrincipal;
import com.shop.closing.ClosingMapper.Row;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.mapper.StockMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 재고 월 마감 (2차, 8-2 C). 월 마감을 켠 서버로 시험하고, 끝나면 DB를 버린다 */
@SpringBootTest(properties = "shop.inventory.closing.enabled=true")
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class ClosingServiceTest {

    static final long ADMIN = 1, OTHER = 7;
    /** 시험 자료의 원장과 현재고는 서로 맞지 않는 것이 있어 까닭을 적어야 마감된다 */
    static final String NOTE = "시험";

    @Autowired JdbcTemplate jdbc;
    @Autowired ClosingService closing;
    @Autowired ClosingLedgerGuard guard;
    @Autowired ClosingBatchService batch;
    @Autowired AdminStockClosingController api;
    @Autowired StockMapper stocks;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;

    YearMonth last;

    /** 지난달만 남긴다: 앞 달을 모두 마감하지 않아도 되게 원장의 업무 일자를 지난달 이후로 모은다 */
    @BeforeEach
    void months() {
        last = YearMonth.now(clock).minusMonths(1);
        jdbc.update("DELETE FROM INV_MONTHLY_CLOSING");
        jdbc.update("UPDATE INV_STOCK_LEDGER SET BUSINESS_DT = ?, CREATED_AT = GREATEST(CREATED_AT, ?) WHERE BUSINESS_DT < ?", last.atDay(1), last.atDay(2), last.atDay(1));
        jdbc.update("UPDATE INV_FREEBIE_LEDGER SET BUSINESS_DT = ?, CREATED_AT = GREATEST(CREATED_AT, ?) WHERE BUSINESS_DT < ?", last.atDay(1), last.atDay(2), last.atDay(1));
        jdbc.update("UPDATE INV_SUPPLY_LEDGER SET BUSINESS_DT = ?, CREATED_AT = GREATEST(CREATED_AT, ?) WHERE BUSINESS_DT < ?", last.atDay(1), last.atDay(2), last.atDay(1));
        jdbc.update("UPDATE INV_STOCK_EXCEPTION SET STOCK_EXCEPTION_STATUS_CD = 'NO_ADJUSTMENT', PROCESSED_AT = NOW(6), PROCESSED_BY_ADMIN_USER_ID = 1, HANDLING_CN = 'test' WHERE STOCK_EXCEPTION_STATUS_CD = 'CHECKING'");
        closing.prepareMonths(LocalDate.now(clock));
    }

    private void ledger(LocalDate day, int qty) {
        LedgerRow r = new LedgerRow();
        r.stockId = 1;
        r.stockLedgerReasonCd = "OPENING_STOCK";
        r.ledgerKeyVal = "OPENING:T" + UUID.randomUUID();
        r.businessDt = day;
        r.normalDeltaQty = qty;
        stocks.insertLedger(r);
    }

    private String status(YearMonth m) { return jdbc.queryForObject("SELECT MONTHLY_CLOSING_STATUS_CD FROM INV_MONTHLY_CLOSING WHERE CLOSING_YM = ?", String.class, ClosingLedgerGuard.YM.format(m)); }
    private static void refused(String problem, org.assertj.core.api.ThrowableAssert.ThrowingCallable r) {
        assertThatThrownBy(r).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.STOCK_CLOSING_NOT_ALLOWED);
            assertThat((List<?>) e.properties().get("problems")).asList().contains(problem);
        });
    }
    private static void blocked(org.assertj.core.api.ThrowableAssert.ThrowingCallable r) {
        assertThatThrownBy(r).satisfies(e -> {
            Throwable x = e;
            while (x != null && !(x instanceof BusinessException)) x = x.getCause();
            assertThat(x).isInstanceOfSatisfying(BusinessException.class, b -> assertThat(b.code()).isEqualTo(ErrorCode.STOCK_MONTH_CLOSED));
        });
    }

    @Test
    @DisplayName("행 만들기: 첫 원장의 달부터 이번 달까지, 20일부터는 다음 달까지. 다시 돌려도 늘지 않고, 행이 없는 달의 날짜로는 원장을 넣지 못한다")
    void prepare() {
        jdbc.update("DELETE FROM INV_MONTHLY_CLOSING");
        YearMonth now = last.plusMonths(1);
        assertThat(closing.prepareMonths(now.atDay(19))).isEqualTo(2);
        assertThat(closing.prepareMonths(now.atDay(19))).isZero();
        assertThat(closing.prepareMonths(now.atDay(20))).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT CLOSING_YM FROM INV_MONTHLY_CLOSING ORDER BY CLOSING_YM", String.class))
                .containsExactly(ClosingLedgerGuard.YM.format(last), ClosingLedgerGuard.YM.format(now), ClosingLedgerGuard.YM.format(now.plusMonths(1)));
        assertThat(batch.prepareMonths().batchRunStatusCd).isEqualTo("SUCCEEDED");
        ledger(LocalDate.now(clock), 1);
        blocked(() -> ledger(last.minusMonths(1).atDay(5), 1));
    }

    @Test
    @DisplayName("기동 때 빈 달을 준비하여 바로 원장을 넣고, 다시 켜도 마감 상태를 보존한다")
    void startupPreparesAndPreservesClosedMonth() {
        jdbc.update("DELETE FROM INV_MONTHLY_CLOSING");
        var startup = new ClosingMonthPreparation(closing, clock);
        startup.run(null);
        tx.executeWithoutResult(s -> ledger(LocalDate.now(clock), 1));
        jdbc.update("UPDATE INV_MONTHLY_CLOSING SET MONTHLY_CLOSING_STATUS_CD = 'PRE_CLOSED', PRE_CLOSED_AT = NOW(6), PRE_CLOSED_BY_ADMIN_USER_ID = 1 WHERE CLOSING_YM = ?", ClosingLedgerGuard.YM.format(last));
        startup.run(null);
        assertThat(status(last)).isEqualTo("PRE_CLOSED");
        assertThat(status(last.plusMonths(1))).isEqualTo("OPEN");
    }

    @Test
    @DisplayName("다음 달을 미리 준비하면 새 달 0시 첫 원장이 들어간다")
    void firstLedgerAtMonthBoundary() {
        jdbc.update("DELETE FROM INV_MONTHLY_CLOSING");
        YearMonth next = last.plusMonths(1);
        closing.prepareMonths(last.atEndOfMonth());
        tx.executeWithoutResult(s -> ledger(next.atDay(1), 1));
        assertThat(status(next)).isEqualTo("OPEN");
    }

    @Test
    @DisplayName("두 서버가 빈 달을 동시에 준비해도 각 달은 하나만 생긴다")
    void concurrentPreparation() throws Exception {
        jdbc.update("DELETE FROM INV_MONTHLY_CLOSING");
        CountDownLatch start = new CountDownLatch(1);
        java.util.function.Supplier<Integer> prepare = () -> {
            try { start.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new RuntimeException(e); }
            return closing.prepareMonths(last.plusMonths(1).atDay(20));
        };
        var a = CompletableFuture.supplyAsync(prepare);
        var b = CompletableFuture.supplyAsync(prepare);
        start.countDown();
        a.get(10, TimeUnit.SECONDS);
        b.get(10, TimeUnit.SECONDS);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_MONTHLY_CLOSING", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT DISTINCT MONTHLY_CLOSING_STATUS_CD FROM INV_MONTHLY_CLOSING", String.class)).containsExactly("OPEN");
    }

    @Test
    @DisplayName("마감: 지난달을 마감하면 그 달 원장은 막히고 이번 달은 들어간다. 이번 달은 아직 마감할 수 없다. 원장 수와 합계를 적어 두고, 뒤에 달라지면 찾는다")
    void close() {
        ledger(last.atDay(10), 7);
        refused("MONTH_NOT_ENDED", () -> closing.close(last.plusMonths(1), NOTE, ADMIN));
        refused("PREVIOUS_MONTH_NOT_CLOSED", () -> closing.close(last.plusMonths(1), NOTE, ADMIN));
        Row r = closing.close(last, NOTE, ADMIN);
        assertThat(r.closedLedgerRowCnt).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE BUSINESS_DT BETWEEN ? AND ?", Long.class, last.atDay(1), last.atEndOfMonth()));
        blocked(() -> ledger(last.atEndOfMonth(), 1));
        ledger(LocalDate.now(clock), 1);
        assertThat(closing.changedAfterClosing()).isEmpty();
        jdbc.update("INSERT INTO INV_STOCK_LEDGER (STOCK_ID, STOCK_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 'OPENING_STOCK', ?, ?, 1, 'SYSTEM', 'TEST')",
                "OPENING:T" + UUID.randomUUID(), last.atDay(3));
        assertThat(closing.changedAfterClosing()).containsExactly(ClosingLedgerGuard.YM.format(last));
        refused("STATUS_NOT_ALLOWED", () -> closing.close(last, NOTE, ADMIN));
        refused("SETTLEMENT_NOT_FINALIZED", () -> closing.finalizeMonth(last, ADMIN));
    }

    @Test
    @DisplayName("가마감: 늦게 확정되는 사유만 받는다. 취소하면 다시 모두 받는다")
    void preClose() {
        closing.preClose(last, ADMIN);
        blocked(() -> ledger(last.atDay(10), 1));   // 기초 재고는 가마감에 받지 않는 사유
        String late = jdbc.queryForObject("SELECT CODE_CD FROM SYS_CODE WHERE CODE_GROUP_CD = 'STOCK_LEDGER_REASON' AND ATTR2_VAL = 'Y' ORDER BY CODE_ID LIMIT 1", String.class);
        tx.executeWithoutResult(s -> guard.requireOpen(last.atDay(10), "STOCK_LEDGER_REASON", late));
        closing.cancelPreClose(last, ADMIN);
        ledger(last.atDay(10), 1);
        assertThat(status(last)).isEqualTo("OPEN");
    }

    @Test
    @DisplayName("마감 수정: 요청자는 승인하지 못하고, 승인하면 원장이 다시 들어가며, 다시 마감하면 새 합계가 남는다")
    void revision() {
        long before = closing.close(last, NOTE, ADMIN).closedLedgerRowCnt;
        refused("APPROVER_IS_REQUESTER", () -> closing.allowRevision(last, "빠진 입고", ADMIN, ADMIN));
        closing.allowRevision(last, "빠진 입고", ADMIN, OTHER);
        ledger(last.atDay(20), 3);
        Row r = closing.close(last, NOTE, OTHER);
        assertThat(r.closedLedgerRowCnt).isEqualTo(before + 1);
        assertThat(r.closingRevisionCnt).isEqualTo(1);
        assertThat(r.firstClosedAt).isBefore(r.closedAt);
        blocked(() -> ledger(last.atDay(21), 1));
        assertThat(jdbc.queryForList("SELECT AFTER_STATUS_CD FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'INV_MONTHLY_CLOSING' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID", String.class, r.monthlyClosingId))
                .containsExactly("CLOSED", "REVISION_ALLOWED", "CLOSED");
    }

    @Test
    @DisplayName("확인 중인 재고 예외가 있으면 까닭을 적어야 마감된다")
    void openException() {
        jdbc.update("UPDATE INV_STOCK_EXCEPTION SET STOCK_EXCEPTION_STATUS_CD = 'CHECKING', PROCESSED_AT = NULL, PROCESSED_BY_ADMIN_USER_ID = NULL, DETECTED_AT = ? ORDER BY STOCK_EXCEPTION_ID LIMIT 1", last.atDay(5).atStartOfDay());
        refused("NOTE_REQUIRED", () -> closing.close(last, " ", ADMIN));
        assertThat(closing.close(last, "창고가 확인 중인 1건은 다음 달에 정리", ADMIN).openExceptionCnt).isEqualTo(1);
    }

    @Test
    @DisplayName("대사: 실재고와 원장 합계가 다르거나, 월초 + 증감이 월말과 다르면 찾는다. 까닭 없이는 마감되지 않는다. 스냅샷이 없으면 견준 수가 0이다")
    void reconcile() {
        assertThat(closing.reconcile(last).snapshotCompared()).isZero();
        long physical = jdbc.queryForObject("SELECT NORMAL_QTY + INSPECTION_PENDING_QTY + DEFECTIVE_QTY + HOLD_QTY FROM INV_STOCK WHERE STOCK_ID = 1", Long.class);
        long book = jdbc.queryForObject("SELECT COALESCE(SUM(NORMAL_DELTA_QTY + INSPECTION_PENDING_DELTA_QTY + DEFECTIVE_DELTA_QTY + HOLD_DELTA_QTY), 0) FROM INV_STOCK_LEDGER WHERE STOCK_ID = 1", Long.class);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + ? WHERE STOCK_ID = 1", book + 100 - physical);
        ledger(last.atDay(9), 100);
        assertThat(off()).as("맞춤").isFalse();
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1 WHERE STOCK_ID = 1");
        assertThat(off()).as("실재고가 1 많음").isTrue();
        refused("NOTE_REQUIRED", () -> closing.close(last, null, ADMIN));
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY - 1 WHERE STOCK_ID = 1");

        long delta = jdbc.queryForObject("SELECT SUM(NORMAL_DELTA_QTY + INSPECTION_PENDING_DELTA_QTY + DEFECTIVE_DELTA_QTY + HOLD_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_ID = 1 AND BUSINESS_DT BETWEEN ? AND ?",
                Long.class, last.atDay(1), last.atEndOfMonth());
        for (Object[] d : new Object[][] {{last.atDay(1).minusDays(1), 5L}, {last.atEndOfMonth(), 5 + delta}}) {
            jdbc.update("DELETE FROM INV_STOCK_SNAPSHOT WHERE STOCK_ID = 1 AND SNAPSHOT_DT = ?", d[0]);
            jdbc.update("INSERT INTO INV_STOCK_SNAPSHOT (STOCK_ID, SNAPSHOT_DT, MONTH_END_YN, NORMAL_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, ?, 'Y', ?, 'SYSTEM', 'TEST')", d);
        }
        assertThat(closing.reconcile(last).snapshotCompared()).isEqualTo(1);
        assertThat(off()).isFalse();
        jdbc.update("UPDATE INV_STOCK_SNAPSHOT SET NORMAL_QTY = NORMAL_QTY + 1 WHERE STOCK_ID = 1 AND SNAPSHOT_DT = ?", last.atEndOfMonth());
        assertThat(off()).as("월말이 1 많음").isTrue();
        jdbc.update("DELETE FROM INV_STOCK_SNAPSHOT WHERE CREATED_BY = 'TEST'");
    }

    @Test
    @DisplayName("정산이 확정된 달은 재고를 따로 확정하며 동시 두 확정 가운데 하나만 반영한다")
    void finalizeAfterSettlementRace() throws Exception {
        closing.close(last, NOTE, ADMIN);
        String ym = ClosingLedgerGuard.YM.format(last);
        var previous = jdbc.queryForList("SELECT * FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", ym);
        try {
            // 재고 확정의 선행 상태만 준비하며 이 시험 행으로 운영 회계 기준을 승인하거나 켜지 않는다.
            // V316(WC-460 A)의 마감 버전 >= 1, V327(WC-474 A)의 검토 완료 기준 V1을 함께 준비한다.
            jdbc.update("""
                    INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING
                    (CLOSING_YM, SETTLEMENT_CLOSING_STATUS_CD, CLOSING_VERSION_NO, ACCOUNTING_POLICY_VER, PRE_CLOSED_AT, CLOSED_AT, CLOSED_BY_ADMIN_USER_ID,
                     OPEN_DIFFERENCE_CNT, HANDED_OVER_AT, HANDED_OVER_BY_ADMIN_USER_ID, FINALIZED_AT,
                     FINALIZED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY)
                    VALUES (?, 'FINALIZED', 1, 'V1', NOW(6), NOW(6), ?, 0, NOW(6), ?, NOW(6), ?, 'SYSTEM', 'TEST')
                    ON DUPLICATE KEY UPDATE SETTLEMENT_CLOSING_STATUS_CD = 'FINALIZED',
                    CLOSING_VERSION_NO = GREATEST(CLOSING_VERSION_NO, 1), ACCOUNTING_POLICY_VER = 'V1',
                    PRE_CLOSED_AT = NOW(6), PRE_CLOSED_BY_ADMIN_USER_ID = NULL,
                    CLOSED_AT = NOW(6), CLOSED_BY_ADMIN_USER_ID = ?, OPEN_DIFFERENCE_CNT = 0,
                    HANDED_OVER_AT = NOW(6), HANDED_OVER_BY_ADMIN_USER_ID = ?, FINALIZED_AT = NOW(6), FINALIZED_BY_ADMIN_USER_ID = ?
                    """, ym, ADMIN, ADMIN, ADMIN, ADMIN, ADMIN, ADMIN);
            assertThat(jdbc.queryForObject("SELECT ACCOUNTING_POLICY_VER FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", String.class, ym))
                    .as("재고 확정 시험 전용 자료도 검토 완료 버전 제약을 지킨다")
                    .isEqualTo("V1");
            var go = new java.util.concurrent.CyclicBarrier(2);
            java.util.function.Supplier<String> attempt = () -> {
                try {
                    go.await(10, TimeUnit.SECONDS);
                    return closing.finalizeMonth(last, ADMIN).monthlyClosingStatusCd;
                } catch (BusinessException e) { return e.code().name(); }
                catch (Exception e) { throw new IllegalStateException(e); }
            };
            var a = CompletableFuture.supplyAsync(attempt);
            var b = CompletableFuture.supplyAsync(attempt);
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("FINALIZED", "STOCK_CLOSING_NOT_ALLOWED");
            var row = closing.months().stream().filter(r -> r.closingYm.equals(ym)).findFirst().orElseThrow();
            assertThat(row.finalizedAt).isNotNull();
            assertThat(row.finalizedByAdminUserId).isEqualTo(ADMIN);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'INV_MONTHLY_CLOSING' AND TARGET_ROW_ID = ? AND AFTER_STATUS_CD = 'FINALIZED'", Integer.class, row.monthlyClosingId)).isEqualTo(1);
        } finally {
            if (previous.isEmpty()) jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", ym);
            else {
                var old = previous.getFirst();
                jdbc.update("""
                        UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET SETTLEMENT_CLOSING_STATUS_CD = ?,
                        CLOSING_VERSION_NO = ?, ACCOUNTING_POLICY_VER = ?,
                        PRE_CLOSED_AT = ?, PRE_CLOSED_BY_ADMIN_USER_ID = ?, CLOSED_AT = ?, CLOSED_BY_ADMIN_USER_ID = ?,
                        OPEN_DIFFERENCE_CNT = ?, HANDED_OVER_AT = ?, HANDED_OVER_BY_ADMIN_USER_ID = ?,
                        FINALIZED_AT = ?, FINALIZED_BY_ADMIN_USER_ID = ? WHERE CLOSING_YM = ?
                        """, old.get("SETTLEMENT_CLOSING_STATUS_CD"), old.get("CLOSING_VERSION_NO"), old.get("ACCOUNTING_POLICY_VER"), old.get("PRE_CLOSED_AT"), old.get("PRE_CLOSED_BY_ADMIN_USER_ID"),
                        old.get("CLOSED_AT"), old.get("CLOSED_BY_ADMIN_USER_ID"), old.get("OPEN_DIFFERENCE_CNT"),
                        old.get("HANDED_OVER_AT"), old.get("HANDED_OVER_BY_ADMIN_USER_ID"), old.get("FINALIZED_AT"), old.get("FINALIZED_BY_ADMIN_USER_ID"), ym);
            }
        }
    }

    private boolean off() { return closing.reconcile(last).mismatches().stream().anyMatch(m -> m.stockId == 1); }

    @Test
    @DisplayName("권한: 창고 하나만 맡은 관리자는 마감하지 못한다. 요청한 관리자에게 권한이 없으면 다시 열기를 승인할 수 없다")
    void scope() {
        String ym = ClosingLedgerGuard.YM.format(last);
        long one = jdbc.queryForObject("SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER WHERE LOGIN_ID = 'wh.ich'", Long.class);
        AdminPrincipal p = new AdminPrincipal(one, 1, "wh.ich", AdminPrincipal.Stage.ACTIVE), root = new AdminPrincipal(ADMIN, 1, "admin.root", AdminPrincipal.Stage.ACTIVE);
        MockHttpServletRequest req = new MockHttpServletRequest();
        assertThatThrownBy(() -> api.close(p, req, ym, new AdminStockClosingController.CloseRequest(NOTE)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_SCOPE_DENIED));
        assertThat(api.close(root, req, ym, new AdminStockClosingController.CloseRequest(NOTE)).monthlyClosingStatusCd).isEqualTo("CLOSED");
        assertThatThrownBy(() -> api.allowRevision(root, req, ym, new AdminStockClosingController.RevisionRequest(one, "빠진 입고")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.INVALID_REQUEST));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'INV_MONTHLY_CLOSING'", Integer.class)).isPositive();
    }

    @Test
    @DisplayName("동시성: 원장을 넣는 중이면 마감이 기다렸다가 그 원장까지 센다. 마감하는 중에 온 원장은 거절된다")
    void race() throws Exception {
        CountDownLatch written = new CountDownLatch(1), commit = new CountDownLatch(1);
        CompletableFuture<Void> writing = CompletableFuture.runAsync(() -> tx.executeWithoutResult(s -> {
            ledger(last.atDay(15), 9);
            written.countDown();
            try {
                commit.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }));
        assertThat(written.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<Row> closed = CompletableFuture.supplyAsync(() -> closing.close(last, NOTE, ADMIN));
        Thread.sleep(400);
        assertThat(closed).isNotDone();
        CompletableFuture<Boolean> late = CompletableFuture.supplyAsync(() -> {
            try {
                ledger(last.atDay(16), 1);
                return true;
            } catch (RuntimeException e) {
                return false;
            }
        });
        Thread.sleep(200);
        commit.countDown();
        writing.join();
        Row r = closed.join();
        boolean lateIn = late.join();
        assertThat(r.closedLedgerRowCnt).as("먼저 들어간 원장은 모두 센다")
                .isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE BUSINESS_DT BETWEEN ? AND ?", Long.class, last.atDay(1), last.atEndOfMonth()));
        assertThat(closing.changedAfterClosing()).isEmpty();
        assertThat(lateIn).as("기다리던 마감보다 늦게 온 원장").isFalse();
    }
}
