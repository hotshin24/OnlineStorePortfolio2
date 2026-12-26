package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 정산 달의 상태 바꾸기. 재고가 없는 달(시험 자료는 2026-11부터)을 써서 원가 계산과 섞이지 않게 한다. 재고 월 마감은 시험용으로 답한다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SettlementClosingTest.Inventory.class})
class SettlementClosingTest {

    static volatile boolean inventoryClosed;

    @TestConfiguration
    static class Inventory {
        @Bean InventoryClosingStatus inventoryClosingStatus() { return m -> inventoryClosed; }
    }

    static final YearMonth SEP = YearMonth.of(2026, 9), OCT = YearMonth.of(2026, 10);
    static final long STAFF = 1, APPROVER = 3, OTHER = 7;

    @Autowired SettlementClosingService service;
    @Autowired SettlementQueryService query;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void months() {
        clear();
        inventoryClosed = true;
        for (String ym : List.of("202609", "202610")) jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'TEST')", ym);
        for (String type : BalanceService.TYPES.keySet()) opening(type, 0);
    }

    void opening(String type, long amt) {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_OPENING_BALANCE (OPENING_BALANCE_TYPE_CD, BASE_DT, OPENING_BALANCE_STATUS_CD, OPENING_AMT, OPENING_BALANCE_BASIS_CD, BASIS_CN, REGISTERED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID,"
                + " APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, '2026-09-01', 'APPROVED', ?, 'LEDGER_TOTAL', 'S20', 1, 3, NOW(6), 'SYSTEM', 'TEST')", type, amt);
    }

    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_SETTLEMENT_MONTHLY_CLOSING'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE WHERE DIFFERENCE_KEY_VAL = 'S20:CLOSING'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE PERIOD_START_DT = '2026-09-01'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_JOURNAL_SUMMARY");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_BALANCE ORDER BY BALANCE_YM DESC");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_OPENING_BALANCE WHERE BASIS_CN = 'S20'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_CLOSING_REOPENING");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_VAT");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING");
    }

    void journal(YearMonth m, String side, String accountNo) {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_JOURNAL_SUMMARY (SETTLEMENT_CLOSING_ID, ACCOUNT_CD, DEBIT_CREDIT_CD, JOURNAL_LINE_SN, EXTERNAL_ACCOUNT_NO, JOURNAL_AMT, JOURNAL_SOURCE_CD, CALCULATED_AT,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'LOSS', ?, ?, ?, 500, 'ADJUSTMENT', NOW(6), 'SYSTEM', 'TEST')", id(m), side, "DEBIT".equals(side) ? 1 : 2, accountNo);
    }

    void openDifference() {
        jdbc.update("INSERT INTO SCM_SETTLEMENT_RECONCILIATION_RUN (RECONCILIATION_KIND_CD, PERIOD_START_DT, PERIOD_END_DT, SETTLEMENT_RUN_STATUS_CD, STARTED_AT, FINISHED_AT, EXECUTED_BY_ADMIN_USER_ID,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('PG_FEE', '2026-09-01', '2026-09-30', 'COMPLETED', NOW(6), NOW(6), 1, 'SYSTEM', 'TEST')");
        jdbc.update("INSERT INTO SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE (SETTLEMENT_RUN_ID, LAST_SETTLEMENT_RUN_ID, DIFFERENCE_TYPE_CD, DIFFERENCE_AMT, OUR_AMT, COUNTERPART_AMT, DIFFERENCE_KEY_VAL,"
                + " FIRST_DETECTED_AT, LAST_DETECTED_AT, CREATED_BY_TYPE_CD, CREATED_BY) SELECT MAX(SETTLEMENT_RUN_ID), MAX(SETTLEMENT_RUN_ID), 'AMOUNT_MISMATCH', 5, 0, 5, 'S20:CLOSING', NOW(6), NOW(6), 'SYSTEM', 'TEST'"
                + " FROM SCM_SETTLEMENT_RECONCILIATION_RUN WHERE PERIOD_START_DT = '2026-09-01'");
    }

    static String ym(YearMonth m) { return ItemCostService.ym(m); }

    long id(YearMonth m) { return jdbc.queryForObject("SELECT SETTLEMENT_CLOSING_ID FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", Long.class, ym(m)); }

    long ver(YearMonth m) { return jdbc.queryForObject("SELECT ROW_VER FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", Long.class, ym(m)); }

    String status(YearMonth m) { return jdbc.queryForObject("SELECT SETTLEMENT_CLOSING_STATUS_CD FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", String.class, ym(m)); }

    static <T> T as(long admin, Supplier<T> c) { return ActorContext.callAs(Actor.admin(admin), c); }

    void preClose(YearMonth m) throws Exception { as(STAFF, () -> service.preClose(m, STAFF, ver(m))); }

    void close(YearMonth m) throws Exception { as(APPROVER, () -> service.close(m, APPROVER, null, ver(m))); }

    static void refused(ThrowingCallable c, String message) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.SETTLEMENT_STATE)).hasMessageContaining(message);
    }

    @Test
    void withdrawnOrRejectedReopeningCanBeRequestedAgain() throws Exception {
        preClose(SEP);
        long version = jdbc.queryForObject("SELECT ROW_VER FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE SETTLEMENT_CLOSING_ID = ?", Long.class, id(SEP));
        as(STAFF, () -> { service.requestReopening(SEP, STAFF, "누락 확인", version); return null; });
        var first = service.reopening(SEP);
        as(STAFF, () -> { service.decideReopening(SEP, first.closingReopeningId, STAFF, first.rowVer, "자료 재확인", true); return null; });
        assertThat(service.reopening(SEP)).isNull();
        as(STAFF, () -> { service.requestReopening(SEP, STAFF, "자료 확인 후 요청", version); return null; });
        var second = service.reopening(SEP);
        assertThat(second.closingReopeningId).isNotEqualTo(first.closingReopeningId);
        as(APPROVER, () -> { service.decideReopening(SEP, second.closingReopeningId, APPROVER, second.rowVer, "증빙 부족", false); return null; });
        assertThat(service.reopening(SEP)).isNull();
        assertThat(status(SEP)).isEqualTo("PRE_CLOSED");
        assertThat(jdbc.queryForList("SELECT CLOSING_REOPENING_STATUS_CD FROM SCM_SETTLEMENT_CLOSING_REOPENING WHERE SETTLEMENT_CLOSING_ID = ? ORDER BY REOPENING_SN", String.class, id(SEP)))
                .containsExactly("WITHDRAWN", "REJECTED");
    }

    @Test
    void requestFromServiceThenApproveAndReclose() throws Exception {
        preClose(SEP);
        long version = jdbc.queryForObject("SELECT ROW_VER FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE SETTLEMENT_CLOSING_ID = ?", Long.class, id(SEP));
        as(STAFF, () -> { service.requestReopening(SEP, STAFF, "누락 확인", version); return null; });
        var request = service.reopening(SEP);
        assertThat(request.closingReopeningStatusCd).isEqualTo("REQUESTED");
        assertThat(request.requestedByAdminUserId).isEqualTo(STAFF);
        assertThat(status(SEP)).isEqualTo("PRE_CLOSED");
        refused(() -> service.approveReopening(SEP, request.closingReopeningId, STAFF, request.rowVer), "요청한 사람");
        as(APPROVER, () -> { service.approveReopening(SEP, request.closingReopeningId, APPROVER, request.rowVer); return null; });
        assertThat(status(SEP)).isEqualTo("OPEN");
        preClose(SEP);
        assertThat(service.reopening(SEP)).isNull();
        assertThat(jdbc.queryForObject("SELECT CLOSING_REOPENING_STATUS_CD FROM SCM_SETTLEMENT_CLOSING_REOPENING WHERE CLOSING_REOPENING_ID = ?", String.class, request.closingReopeningId)).isEqualTo("RECLOSED");
    }

    @Test
    @DisplayName("다시 열기 승인 때 앞 전기 금액을 확인하고 다음 가마감까지 보존한다")
    void reopening() throws Exception {
        preClose(SEP);
        long month = id(SEP);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_JOURNAL_SUMMARY WHERE SETTLEMENT_CLOSING_ID = ?", month);
        journal(SEP, "DEBIT", "1000");
        journal(SEP, "CREDIT", "1000");
        jdbc.update("""
                INSERT INTO SCM_SETTLEMENT_CLOSING_REOPENING
                (SETTLEMENT_CLOSING_ID, REOPENING_SN, CLOSING_REOPENING_STATUS_CD, BEFORE_CLOSING_STATUS_CD,
                 BEFORE_CLOSING_VERSION_NO, BEFORE_ACCOUNTING_POLICY_VER, REQUEST_REASON_CN, REQUESTED_BY_ADMIN_USER_ID, REQUESTED_AT,
                 BEFORE_NET_REVENUE_AMT, BEFORE_COST_OF_SALES_AMT, BEFORE_EXPENSE_AMT, BEFORE_DEBIT_TOTAL_AMT,
                 BEFORE_ACCOUNT_AMT_JSON, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                VALUES (?, 1, 'REQUESTED', 'PRE_CLOSED', 1, 'TEMP-1', '누락 확인', ?, '2026-10-02',
                        0, 0, 0, 500, JSON_OBJECT('LOSS', 0), 'SYSTEM', 'TEST', NOW(6))
                """, month, STAFF);
        long request = jdbc.queryForObject("SELECT CLOSING_REOPENING_ID FROM SCM_SETTLEMENT_CLOSING_REOPENING WHERE SETTLEMENT_CLOSING_ID = ?", Long.class, month);
        refused(() -> service.approveReopening(SEP, request, STAFF, 0), "요청한 사람");
        String change = "UPDATE SCM_SETTLEMENT_JOURNAL_SUMMARY SET JOURNAL_AMT = ? WHERE SETTLEMENT_CLOSING_ID = ? AND DEBIT_CREDIT_CD = 'CREDIT'";
        jdbc.update(change, 499, month);
        refused(() -> service.approveReopening(SEP, request, APPROVER, 0), "전기 금액");
        jdbc.update(change, 500, month);
        as(APPROVER, () -> { service.approveReopening(SEP, request, APPROVER, 0); return null; });
        assertThat(status(SEP)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT ACCOUNTING_POLICY_VER FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE SETTLEMENT_CLOSING_ID = ?", String.class, month)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_JOURNAL_SUMMARY WHERE SETTLEMENT_CLOSING_ID = ?", Integer.class, month)).isEqualTo(2);
        preClose(SEP);
        assertThat(jdbc.queryForObject("SELECT CONCAT(CLOSING_REOPENING_STATUS_CD, ':', AFTER_CLOSING_VERSION_NO, ':', AFTER_ACCOUNTING_POLICY_VER) FROM SCM_SETTLEMENT_CLOSING_REOPENING WHERE CLOSING_REOPENING_ID = ?", String.class, request)).isEqualTo("RECLOSED:2:TEMP-1");
    }

    @Test
    @DisplayName("가마감 → 마감 → 취소 → 마감. 상태 이력이 모두 남음. 회계 검토 전 기준이면 회계 전달도 결산 확정도 못 하고, 넘긴 달은 취소하지 못함")
    void wholeWay() throws Exception {
        preClose(SEP);
        close(SEP);
        assertThatThrownBy(() -> as(APPROVER, () -> service.cancelClose(SEP, APPROVER, " ", ver(SEP)))).hasMessageContaining("까닭");
        as(APPROVER, () -> service.cancelClose(SEP, APPROVER, "청구서를 다시 확인", ver(SEP)));
        assertThat(status(SEP)).isEqualTo("PRE_CLOSED");
        assertThat(jdbc.queryForObject("SELECT ACCOUNTING_POLICY_VER FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = '202609'", String.class)).isEqualTo("TEMP-1");
        close(SEP);
        refused(() -> as(APPROVER, () -> service.finalizeMonth(SEP, APPROVER, ver(SEP))), "회계에 넘긴 달만");
        refused(() -> as(APPROVER, () -> service.handOver(SEP, APPROVER, ver(SEP), "127.0.0.1")), "회계 검토 전");
        // 검토가 끝난 정책은 아직 없다. 넘긴 뒤의 규칙만 보려고 넘긴 것으로 적는다
        jdbc.update("UPDATE SCM_SETTLEMENT_MONTHLY_CLOSING SET ACCOUNTING_POLICY_VER = 'V1', HANDED_OVER_AT = NOW(6), HANDED_OVER_BY_ADMIN_USER_ID = ? WHERE CLOSING_YM = '202609'", APPROVER);
        refused(() -> as(APPROVER, () -> service.cancelClose(SEP, APPROVER, "늦음", ver(SEP))), "회계에 넘긴 달은");
        refused(() -> as(APPROVER, () -> service.handOver(SEP, APPROVER, ver(SEP), "127.0.0.1")), "이미");
        refused(() -> as(APPROVER, () -> service.finalizeMonth(SEP, APPROVER, ver(SEP))), "회계 검토 전");
        assertThat(jdbc.queryForList("SELECT CONCAT(BEFORE_STATUS_CD, '>', AFTER_STATUS_CD) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_SETTLEMENT_MONTHLY_CLOSING' ORDER BY STATUS_HIST_ID", String.class))
                .containsExactly("OPEN>PRE_CLOSED", "PRE_CLOSED>CLOSED", "CLOSED>PRE_CLOSED", "PRE_CLOSED>CLOSED");
        assertThat(query.closing("2026-09", List.of("SCM_SETTLEMENT_CLOSING:APPROVE")).actions()).containsEntry("cancelClose", "회계에 넘긴 달은 취소할 수 없습니다.");
    }

    @Test
    @DisplayName("차례와 사람: 앞 달부터, 가마감한 사람은 승인 못 함, 뒤 달이 마감됐으면 앞 달 취소 못 함, 끝나지 않은 달은 가마감 못 함, 옛 화면은 거절")
    void orderAndPeople() throws Exception {
        refused(() -> preClose(OCT), "앞 달(202609)을 먼저 가마감");
        preClose(SEP);
        preClose(OCT);
        refused(() -> close(OCT), "앞 달(202609)을 먼저 마감");
        refused(() -> as(STAFF, () -> service.close(SEP, STAFF, null, ver(SEP))), "가마감한 사람은");
        long old = ver(SEP);
        close(SEP);
        assertThatThrownBy(() -> as(OTHER, () -> service.cancelClose(SEP, OTHER, "옛 화면", old))).isInstanceOf(RowVersionConflictException.class);
        close(OCT);
        refused(() -> as(APPROVER, () -> service.cancelClose(SEP, APPROVER, "앞 달만", ver(SEP))), "뒤의 달(202610)부터");
        jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('209901', 'SYSTEM', 'TEST')");
        refused(() -> preClose(YearMonth.of(2099, 1)), "그 달이 끝난 뒤에");
    }

    @Test
    @DisplayName("막는 것: 재고 월 마감 전, 차변과 대변이 다름. 남은 차이는 까닭을 적어야 하고 건수가 남음. 까닭 없이는 그대로 가마감")
    void blocks() throws Exception {
        preClose(SEP);
        // 가마감이 만든 전기 자료 대신 아래에서 1원 차이를 만들 한 쌍만 둔다.
        jdbc.update("DELETE FROM SCM_SETTLEMENT_JOURNAL_SUMMARY WHERE SETTLEMENT_CLOSING_ID = ?", id(SEP));
        for (String side : List.of("DEBIT", "CREDIT")) journal(SEP, side, "1000");
        inventoryClosed = false;
        refused(() -> close(SEP), "재고 월 마감을 먼저");
        inventoryClosed = true;
        jdbc.update("UPDATE SCM_SETTLEMENT_JOURNAL_SUMMARY SET JOURNAL_AMT = 501, EXTERNAL_ACCOUNT_NO = '미정' WHERE SETTLEMENT_CLOSING_ID = ? AND DEBIT_CREDIT_CD = 'DEBIT'", id(SEP));
        refused(() -> close(SEP), "1원 다릅니다");
        jdbc.update("UPDATE SCM_SETTLEMENT_JOURNAL_SUMMARY SET JOURNAL_AMT = 500 WHERE SETTLEMENT_CLOSING_ID = ?", id(SEP));
        openDifference();
        assertThatThrownBy(() -> close(SEP)).hasMessageContaining("까닭을 적으세요");
        assertThat(status(SEP)).isEqualTo("PRE_CLOSED");
        as(APPROVER, () -> service.close(SEP, APPROVER, "5원은 다음 달에 확인", ver(SEP)));
        assertThat(jdbc.queryForObject("SELECT CONCAT(OPEN_DIFFERENCE_CNT, CLOSING_NOTE_CN) FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = '202609'", String.class)).isEqualTo("15원은 다음 달에 확인");
    }

    @Test
    @DisplayName("월 잔액: 네 종류가 달마다 한 줄이고 다음 달은 앞 달을 가리킴. 처음 값이 원장과 다르거나 줄이 없으면 가마감하지 않고 아무것도 남지 않음")
    void balances() throws Exception {
        jdbc.update("DELETE FROM SCM_SETTLEMENT_OPENING_BALANCE WHERE BASIS_CN = 'S20' AND OPENING_BALANCE_TYPE_CD IN ('DEPOSIT', 'POINT_EXPECTED')");
        opening("DEPOSIT", 7000);
        refused(() -> preClose(SEP), "예치금 처음 값 7,000원, 원장 0원, 차이 7,000원");
        refused(() -> preClose(SEP), "예정 적립금 처음 값이 없음");
        assertThat(status(SEP)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_MONTHLY_BALANCE", Integer.class)).isZero();
        jdbc.update("DELETE FROM SCM_SETTLEMENT_OPENING_BALANCE WHERE BASIS_CN = 'S20' AND OPENING_BALANCE_TYPE_CD = 'DEPOSIT'");
        opening("DEPOSIT", 0);
        opening("POINT_EXPECTED", 0);
        preClose(SEP);
        preClose(OCT);
        assertThat(jdbc.queryForList("SELECT CONCAT(BALANCE_YM, '<', COALESCE(PREVIOUS_BALANCE_YM, '처음')) FROM SCM_SETTLEMENT_MONTHLY_BALANCE ORDER BY BALANCE_YM", String.class))
                .containsExactly("202609<처음", "202609<처음", "202609<처음", "202609<처음", "202610<202609", "202610<202609", "202610<202609", "202610<202609");
    }

    @Test
    @DisplayName("7월을 가마감한 뒤에 보인 7월 날짜의 적립금 300원은 8월의 조정 칸에 들어가고 7월은 그대로. 줄 수는 8월의 줄만 셈")
    void latePoint() throws Exception {
        // 근거: stl_content.py WC-40 A·WC-425 A — 지난 달의 늦은 원장은 열린 달 조정으로, 원장 건수는 당월분만 센다.
        // 10월 ADMIN_GRANT 시드와 격리한다. 기존 시드 금액은 바꾸지 않는다.
        YearMonth jul = YearMonth.of(2026, 7), aug = YearMonth.of(2026, 8);
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING");
        for (String month : List.of("202607", "202608"))
            jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'TEST')", month);
        jdbc.update("UPDATE SCM_SETTLEMENT_OPENING_BALANCE SET BASE_DT = '2026-07-01' WHERE BASIS_CN = 'S20'");
        preClose(jul);
        try {
            jdbc.update("INSERT INTO PAY_POINT_LEDGER (MEMBER_ID, LEDGER_KEY_VAL, POINT_TRANSACTION_TYPE_CD, POINT_LEDGER_STATUS_CD, POINT_AMT, POINT_KIND_CD, POINT_ACCRUAL_REASON_CD, REMAINING_AMT, EXPIRES_DT, ORDER_ITEM_ID,"
                    + " CONFIRMED_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (1, 'S20:LATE', 'ACCRUAL', 'CONFIRMED', 300, 'PURCHASE', 'PURCHASE', 300, '2027-12-31', 990001, '2026-07-31 23:59:59', 'SYSTEM', 'TEST', '2026-07-31 23:59:59')");
            preClose(aug);
            assertThat(jdbc.queryForList("SELECT CONCAT_WS('/', BALANCE_YM, OPENING_BALANCE_AMT, ADJUSTED_AMT, EXPIRED_AMT, LEDGER_TOTAL_AMT, CLOSING_BALANCE_AMT, LEDGER_ROW_CNT) FROM SCM_SETTLEMENT_MONTHLY_BALANCE"
                    + " WHERE BALANCE_TYPE_CD = 'POINT_CONFIRMED' ORDER BY BALANCE_YM", String.class)).containsExactly("202607/0/0/0/0/0/0", "202608/0/300/0/300/300/0");
        } finally {
            jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = 'S20:LATE'");
        }
    }

    @Test
    @DisplayName("동시성: 두 승인자가 같은 달을 함께 마감해도 한 번만 되고 이력도 한 줄")
    void twoApprovers() throws Exception {
        preClose(SEP);
        long v = ver(SEP);
        CountDownLatch go = new CountDownLatch(1);
        int ok = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Future<Long>> f = List.of(APPROVER, OTHER).stream().map(a -> pool.submit(() -> { go.await(); return as(a, () -> service.close(SEP, a, null, v)); })).toList();
            go.countDown();
            for (Future<Long> x : f) {
                try {
                    x.get();
                    ok++;
                } catch (java.util.concurrent.ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(RowVersionConflictException.class);
                }
            }
        }
        assertThat(ok).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_SETTLEMENT_MONTHLY_CLOSING' AND AFTER_STATUS_CD = 'CLOSED'", Integer.class)).isEqualTo(1);
    }
}
