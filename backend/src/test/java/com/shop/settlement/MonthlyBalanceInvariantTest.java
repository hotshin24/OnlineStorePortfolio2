package com.shop.settlement;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 월 잔액에서 회계 기준과 상관없이 맞아야 하는 것 (WC-40 A, WC-423 A, WC-425 A, WC-460 A). 근거는 docs/db/4차재설계/확정_정산20표.md 3장과 월 잔액 표다.
 * 견주는 합은 서버의 조회를 쓰지 않고 원장에서 따로 더한다. 계정의 짝, 부가세 끝수, 수수료의 달처럼 회계 검토 전인 것은 기대값으로 쓰지 않는다.
 * 가마감은 시험 환경의 임시 기준(TEMP-1)으로만 돌고, 회계 전달과 결산 확정은 부르지 않는다. 월 부가세는 만드는 서버가 없어 여기에 없다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SettlementClosingTest.Inventory.class})
class MonthlyBalanceInvariantTest {

    /** 시험 자료에 적립금과 예치금이 없는 달. 월 잔액만 바로 만든다 */
    static final YearMonth JUL = YearMonth.of(2026, 7), AUG = YearMonth.of(2026, 8);
    /** 가마감 전체를 돌리는 달. SettlementClosingTest와 같다 */
    static final YearMonth SEP = YearMonth.of(2026, 9), OCT = YearMonth.of(2026, 10);
    static final long STAFF = 1, APPROVER = 3, NO_SUCH_ID = 990001;
    static final String DEPOSIT = "DEPOSIT", CONFIRMED = "POINT_CONFIRMED", EXPECTED = "POINT_EXPECTED", FREIGHT = "UNRECOGNIZED_FREIGHT";
    static final List<String> TYPES = List.of(DEPOSIT, CONFIRMED, EXPECTED, FREIGHT);

    @Autowired BalanceService balances;
    @Autowired SettlementClosingService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    /** 한 줄의 금액. 사용, 출금, 회수, 소멸은 줄어든 만큼이 +다 */
    record Amounts(long opening, long earned, long restored, long used, long withdrawn, long revoked, long expired, long adjusted, long total, long closing) {}

    // ---------------------------------------------------------------- 준비

    @BeforeEach
    void ready() {
        clear();
        SettlementClosingTest.inventoryClosed = true;
    }

    @AfterEach
    void clear() {
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'SCM_SETTLEMENT_MONTHLY_CLOSING'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_JOURNAL_SUMMARY");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_BALANCE ORDER BY BALANCE_YM DESC");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_OPENING_BALANCE WHERE BASIS_CN = 'MBT'");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_CLOSING_REOPENING");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_VAT");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING");
        jdbc.update("DELETE FROM SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION WHERE TRACKING_NO LIKE 'MBT%'");
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL LIKE 'MBT:%' ORDER BY POINT_LEDGER_ID DESC");
        jdbc.update("DELETE FROM PAY_DEPOSIT_LEDGER WHERE LEDGER_KEY_VAL LIKE 'MBT:%' ORDER BY DEPOSIT_LEDGER_ID DESC");
    }

    /** 첫 달에 정산을 연다. 처음 값은 모두 0원으로 승인한다 */
    void months(YearMonth... all) {
        for (YearMonth m : all) jdbc.update("INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'TEST')", ym(m));
        for (String type : TYPES)
            jdbc.update("""
                    INSERT INTO SCM_SETTLEMENT_OPENING_BALANCE
                    (OPENING_BALANCE_TYPE_CD, BASE_DT, OPENING_BALANCE_STATUS_CD, OPENING_AMT, OPENING_BALANCE_BASIS_CD, BASIS_CN,
                     REGISTERED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY)
                    VALUES (?, ?, 'APPROVED', 0, 'LEDGER_TOTAL', 'MBT', 1, 3, NOW(6), 'SYSTEM', 'TEST')
                    """, type, all[0].atDay(1));
    }

    /** 예치금 원장 한 줄. @param reason 입금 행만 */
    long deposit(String key, String type, long amt, String reason, Long original, String at) {
        boolean credit = "CREDIT".equals(type), adjusted = "ADMIN_ADJUSTMENT".equals(reason);
        jdbc.update("""
                INSERT INTO PAY_DEPOSIT_LEDGER
                (MEMBER_ID, LEDGER_KEY_VAL, DEPOSIT_TRANSACTION_TYPE_CD, DEPOSIT_AMT, DEPOSIT_CREDIT_REASON_CD, ADJUSTMENT_REASON_CN,
                 REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, DEPOSIT_SOURCE_TYPE_CD, REMAINING_AMT, ORIGINAL_DEPOSIT_LEDGER_ID,
                 DEPOSIT_DEDUCTION_JSON, PAYMENT_REFUND_ID, DEPOSIT_PAYOUT_REQUEST_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SYSTEM', 'TEST', ?)
                """, "MBT:" + key, type, amt, reason, adjusted ? "시험" : null, adjusted ? 7 : null, adjusted ? 1 : null,
                credit ? "OTHER" : null, credit ? 0 : null, original,
                "USE".equals(type) ? "[{\"creditLedgerId\": 1, \"deductedAmt\": " + -amt + ", \"restoredAmt\": 0}]" : null,
                "REFUND_CREDIT".equals(reason) ? NO_SUCH_ID : null, "PAYOUT_CANCEL".equals(type) ? 1 : null, at);
        return one("SELECT DEPOSIT_LEDGER_ID FROM PAY_DEPOSIT_LEDGER WHERE LEDGER_KEY_VAL = ?", "MBT:" + key);
    }

    /** 적립금 원장 한 줄. 확정으로 넣으면 적은 때가 곧 확정한 때다 */
    long point(String key, String type, String status, long amt, Long original, String at) {
        boolean accrual = "ACCRUAL".equals(type);
        jdbc.update("""
                INSERT INTO PAY_POINT_LEDGER
                (MEMBER_ID, LEDGER_KEY_VAL, POINT_TRANSACTION_TYPE_CD, POINT_LEDGER_STATUS_CD, POINT_AMT, POINT_KIND_CD, POINT_ACCRUAL_REASON_CD,
                 ORIGINAL_POINT_LEDGER_ID, CONFIRMED_AT, POINT_DEDUCTION_JSON, ORDER_ITEM_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SYSTEM', 'TEST', ?)
                """, "MBT:" + key, type, status, amt, accrual ? "PURCHASE" : null, accrual ? "PURCHASE" : null, original, "CONFIRMED".equals(status) ? at : null,
                accrual ? null : "[{\"accrualLedgerId\": 1, \"deductedAmt\": " + -amt + ", \"restoredAmt\": 0}]", accrual ? NO_SUCH_ID : null, at);
        return one("SELECT POINT_LEDGER_ID FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = ?", "MBT:" + key);
    }

    /** 예정을 확정한다. 서버처럼 같은 줄의 상태를 고친다 */
    void confirm(long id, String at) {
        jdbc.update("""
                UPDATE PAY_POINT_LEDGER SET POINT_LEDGER_STATUS_CD = 'CONFIRMED', CONFIRMED_AT = ?,
                       REMAINING_AMT = IF(POINT_TRANSACTION_TYPE_CD = 'ACCRUAL', POINT_AMT, NULL), EXPIRES_DT = IF(POINT_TRANSACTION_TYPE_CD = 'ACCRUAL', '2027-12-31', NULL)
                 WHERE POINT_LEDGER_ID = ?
                """, at, id);
    }

    void cancel(long id, String at) { jdbc.update("UPDATE PAY_POINT_LEDGER SET POINT_LEDGER_STATUS_CD = 'CANCELED', CANCELED_AT = ? WHERE POINT_LEDGER_ID = ?", at, id); }

    /** 운임 배분 한 줄. @param cost 매출로 인식한 달. 아직이면 null */
    void freight(int no, long amt, YearMonth shipped, YearMonth cost) {
        jdbc.update("""
                INSERT INTO SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION
                (SHIPMENT_WAYBILL_ID, SHIPMENT_REQUEST_ITEM_ID, TRACKING_NO, FREIGHT_TARGET_CD, ALLOCATED_FREIGHT_AMT, ALLOCATION_BASIS_AMT, PACKED_QTY,
                 SHIPPED_YM, COST_YM, ORDER_ITEM_ID, CREATED_BY_TYPE_CD, CREATED_BY)
                VALUES (?, ?, ?, 'ORDER_ITEM', ?, 0, 1, ?, ?, ?, 'SYSTEM', 'TEST')
                """, NO_SUCH_ID + no, NO_SUCH_ID + no, "MBT" + no, amt, ym(shipped), cost == null ? null : ym(cost), NO_SUCH_ID);
    }

    // ---------------------------------------------------------------- 부르기와 읽기

    static String ym(YearMonth m) { return ItemCostService.ym(m); }

    long one(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    long id(YearMonth m) { return one("SELECT SETTLEMENT_CLOSING_ID FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", ym(m)); }

    long ver(YearMonth m) { return one("SELECT ROW_VER FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", ym(m)); }

    String status(YearMonth m) { return jdbc.queryForObject("SELECT SETTLEMENT_CLOSING_STATUS_CD FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", String.class, ym(m)); }

    /** 가마감 가운데 월 잔액만 */
    void prepare(YearMonth m, boolean first) { tx.executeWithoutResult(s -> balances.prepare(m, id(m), first)); }

    void preClose(YearMonth m) { ActorContext.callAs(Actor.admin(STAFF), () -> service.preClose(m, STAFF, ver(m))); }

    void close(YearMonth m) { ActorContext.callAs(Actor.admin(APPROVER), () -> service.close(m, APPROVER, null, ver(m))); }

    static void refused(ThrowingCallable c) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.SETTLEMENT_STATE));
    }

    static long n(Map<String, Object> r, String k) { return ((Number) r.get(k)).longValue(); }

    Amounts amounts(YearMonth m, String type) {
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM SCM_SETTLEMENT_MONTHLY_BALANCE WHERE BALANCE_YM = ? AND BALANCE_TYPE_CD = ?", ym(m), type);
        return new Amounts(n(r, "OPENING_BALANCE_AMT"), n(r, "EARNED_AMT"), n(r, "RESTORED_AMT"), n(r, "USED_AMT"), n(r, "WITHDRAWN_AMT"), n(r, "REVOKED_AMT"),
                n(r, "EXPIRED_AMT"), n(r, "ADJUSTED_AMT"), n(r, "LEDGER_TOTAL_AMT"), n(r, "CLOSING_BALANCE_AMT"));
    }

    long rowCnt(YearMonth m, String type) { return one("SELECT LEDGER_ROW_CNT FROM SCM_SETTLEMENT_MONTHLY_BALANCE WHERE BALANCE_YM = ? AND BALANCE_TYPE_CD = ?", ym(m), type); }

    /** 만든 때만 빼고 모두 */
    List<Map<String, Object>> snapshot(YearMonth m) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT BALANCE_TYPE_CD, PREVIOUS_BALANCE_YM, SETTLEMENT_CLOSING_ID, OPENING_BALANCE_AMT, EARNED_AMT, RESTORED_AMT, USED_AMT, WITHDRAWN_AMT, REVOKED_AMT,
                       EXPIRED_AMT, ADJUSTED_AMT, LEDGER_TOTAL_AMT, LEDGER_ROW_CNT, CLOSING_BALANCE_AMT
                  FROM SCM_SETTLEMENT_MONTHLY_BALANCE WHERE BALANCE_YM = ? ORDER BY BALANCE_TYPE_CD
                """, ym(m));
        assertThat(rows).as(ym(m) + "의 줄").hasSize(TYPES.size());
        return rows;
    }

    /** 그 달이 끝날 때 남아 있어야 하는 금액. 달마다 나누지 않고 원장을 처음부터 한 번에 더한다 */
    long source(YearMonth m, String type) {
        String next = m.plusMonths(1).atDay(1) + " 00:00:00";
        return switch (type) {
            case DEPOSIT -> one("SELECT COALESCE(SUM(DEPOSIT_AMT), 0) FROM PAY_DEPOSIT_LEDGER WHERE CREATED_AT < ?", next);
            case CONFIRMED -> one("SELECT COALESCE(SUM(POINT_AMT), 0) FROM PAY_POINT_LEDGER WHERE CONFIRMED_AT < ?", next);
            case EXPECTED -> one("SELECT COALESCE(SUM(POINT_AMT), 0) FROM PAY_POINT_LEDGER WHERE POINT_TRANSACTION_TYPE_CD = 'ACCRUAL' AND CREATED_AT < ?"
                    + " AND (CONFIRMED_AT IS NULL OR CONFIRMED_AT >= ?) AND (CANCELED_AT IS NULL OR CANCELED_AT >= ?)", next, next, next);
            case FREIGHT -> one("SELECT COALESCE(SUM(ALLOCATED_FREIGHT_AMT), 0) FROM SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION WHERE SHIPPED_YM <= ? AND (COST_YM IS NULL OR COST_YM > ?)", ym(m), ym(m));
            default -> throw new IllegalArgumentException(type);
        };
    }

    /** 앞 달 월말 = 월초, 월초 + 까닭별 금액 = 월말, 월말 = 원장을 처음부터 더한 값 */
    void everySumRight(YearMonth... all) {
        for (int i = 0; i < all.length; i++) {
            snapshot(all[i]);
            for (String type : TYPES) {
                String at = ym(all[i]) + " " + type;
                Amounts a = amounts(all[i], type);
                if (i > 0) assertThat(a.opening()).as(at + " 월초 = 앞 달 월말").isEqualTo(amounts(all[i - 1], type).closing());
                assertThat(a.opening() + a.total()).as(at + " 월초 + 원장 증감 = 월말").isEqualTo(a.closing());
                assertThat(a.earned() + a.restored() - a.used() - a.withdrawn() - a.revoked() - a.expired() + a.adjusted()).as(at + " 까닭별 금액의 합 = 원장 증감").isEqualTo(a.total());
                assertThat(a.closing()).as(at + " 월말 = 원장을 처음부터 더한 값").isEqualTo(source(all[i], type));
                assertThat(a.closing()).as(at + " 월말은 0보다 작지 않다").isNotNegative();
            }
        }
    }

    /** 늦게 들어온 줄을 어느 달에 넣을지는 정해지지 않았다. 멈추고 알리거나, 만들었으면 합이 맞아야 한다. 조용히 틀리는 것만 안 된다 */
    void stoppedOrRight(YearMonth before, YearMonth m) {
        try {
            preClose(m);
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.SETTLEMENT_STATE);
            assertThat(status(m)).isEqualTo("OPEN");
            return;
        }
        everySumRight(before, m);
    }

    /** 재무 담당의 다시 열기 요청. 앞 금액은 지금 전기 자료에서 센다 (확정_다시열기와결제구분.md 1장). 요청을 받는 서버가 아직 없어 직접 넣는다. 거둔 요청이 없으므로 순번은 버전과 같다 */
    long request(YearMonth m) {
        Map<String, Long> net = new TreeMap<>();
        long debit = 0;
        for (Map<String, Object> r : jdbc.queryForList("SELECT ACCOUNT_CD, DEBIT_CREDIT_CD, SUM(JOURNAL_AMT) AMT FROM SCM_SETTLEMENT_JOURNAL_SUMMARY WHERE SETTLEMENT_CLOSING_ID = ? GROUP BY ACCOUNT_CD, DEBIT_CREDIT_CD", id(m))) {
            boolean d = "DEBIT".equals(r.get("DEBIT_CREDIT_CD"));
            if (d) debit += n(r, "AMT");
            net.merge((String) r.get("ACCOUNT_CD"), d ? n(r, "AMT") : -n(r, "AMT"), Long::sum);
        }
        jdbc.update("""
                INSERT INTO SCM_SETTLEMENT_CLOSING_REOPENING
                (SETTLEMENT_CLOSING_ID, REOPENING_SN, CLOSING_REOPENING_STATUS_CD, BEFORE_CLOSING_STATUS_CD, BEFORE_CLOSING_VERSION_NO, BEFORE_ACCOUNTING_POLICY_VER,
                 REQUEST_REASON_CN, REQUESTED_BY_ADMIN_USER_ID, REQUESTED_AT, BEFORE_NET_REVENUE_AMT, BEFORE_COST_OF_SALES_AMT, BEFORE_EXPENSE_AMT, BEFORE_DEBIT_TOTAL_AMT,
                 BEFORE_ACCOUNT_AMT_JSON, CREATED_BY_TYPE_CD, CREATED_BY)
                SELECT SETTLEMENT_CLOSING_ID, CLOSING_VERSION_NO, 'REQUESTED', SETTLEMENT_CLOSING_STATUS_CD, CLOSING_VERSION_NO, ACCOUNTING_POLICY_VER,
                       '빠진 운임', ?, '2026-11-02 00:00:00', ?, ?, ?, ?, ?, 'SYSTEM', 'TEST'
                  FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?
                """, STAFF, -sum(net, Set.of("PRODUCT_SALES", "DELIVERY_FEE_SALES", "OTHER_INCOME")), sum(net, Set.of("COST_OF_GOODS_SOLD")),
                sum(net, Set.of("FREIGHT_EXPENSE", "PAYMENT_FEE", "NOTIFICATION_EXPENSE", "AFFILIATE_COMMISSION", "ADVERTISING_EXPENSE", "SAMPLE_EXPENSE", "CUSTOMER_COMPENSATION",
                        "SALES_PROMOTION_EXPENSE", "REPAIR_EXPENSE", "LOSS", "INTEREST_EXPENSE", "FOREIGN_EXCHANGE_LOSS")),
                debit, net.entrySet().stream().map(e -> "\"" + e.getKey() + "\": " + e.getValue()).collect(Collectors.joining(", ", "{", "}")), ym(m));
        return one("SELECT MAX(CLOSING_REOPENING_ID) FROM SCM_SETTLEMENT_CLOSING_REOPENING WHERE SETTLEMENT_CLOSING_ID = ?", id(m));
    }

    static long sum(Map<String, Long> net, Set<String> accounts) { return net.entrySet().stream().filter(e -> accounts.contains(e.getKey())).mapToLong(Map.Entry::getValue).sum(); }

    void approve(YearMonth m, long request) { ActorContext.runAs(Actor.admin(APPROVER), () -> service.approveReopening(m, request, APPROVER, 0)); }

    Map<String, Object> reopening(long request) {
        return jdbc.queryForMap("SELECT CLOSING_REOPENING_STATUS_CD, BEFORE_CLOSING_VERSION_NO, AFTER_CLOSING_VERSION_NO, BEFORE_DEBIT_TOTAL_AMT, AFTER_DEBIT_TOTAL_AMT,"
                + " CAST(BEFORE_ACCOUNT_AMT_JSON AS CHAR) BEFORE_ACCOUNTS, CAST(AFTER_ACCOUNT_AMT_JSON AS CHAR) AFTER_ACCOUNTS FROM SCM_SETTLEMENT_CLOSING_REOPENING WHERE CLOSING_REOPENING_ID = ?", request);
    }

    long debitTotal(YearMonth m) { return one("SELECT COALESCE(SUM(JOURNAL_AMT), 0) FROM SCM_SETTLEMENT_JOURNAL_SUMMARY WHERE SETTLEMENT_CLOSING_ID = ? AND DEBIT_CREDIT_CD = 'DEBIT'", id(m)); }

    // ---------------------------------------------------------------- 이어지는 석 달

    @Test
    @DisplayName("앞 달 잔액 + 이 달의 움직임 = 이 달 잔액: 환불로 되돌린 달, 줄어든 달, 0원인 달. 예정이 확정되거나 취소된 달에만 세고 풀린 사용은 세지 않음")
    void chain() {
        months(JUL, AUG, SEP);
        // 7월: 예치금 50,000원이 생기고 20,000원을 씀. 적립 예정 3,000원과 1,000원. 운임 3,500원 가운데 1,000원은 그 달에 인식
        deposit("credit", "CREDIT", 50_000, "REFUND_CREDIT", null, "2026-07-10 10:00:00");
        long use = deposit("use:1", "USE", -20_000, null, null, "2026-07-20 10:00:00");
        long kept = point("accrual:1", "ACCRUAL", "SCHEDULED", 3_000, null, "2026-07-12 10:00:00"), dropped = point("accrual:2", "ACCRUAL", "SCHEDULED", 1_000, null, "2026-07-15 10:00:00");
        long paid = point("use:1", "USE", "SCHEDULED", -500, null, "2026-07-31 23:50:00"), unpaid = point("use:2", "USE", "SCHEDULED", -700, null, "2026-07-31 23:55:00");
        freight(1, 2_500, JUL, AUG);
        freight(2, 1_000, JUL, JUL);
        prepare(JUL, true);

        // 8월: 7월 사용을 환불로 되돌리고, 앞서 나간 출금 3,000원이 되돌아오고, 48,000원을 써서 한 달의 합이 0보다 작다
        deposit("restore", "USE_CANCEL", 20_000, null, use, "2026-08-05 10:00:00");
        deposit("use:2", "USE", -48_000, null, null, "2026-08-20 10:00:00");
        deposit("payout-back", "PAYOUT_CANCEL", 3_000, null, 2L, "2026-08-21 10:00:00");
        deposit("admin", "CREDIT", 1_000, "ADMIN_ADJUSTMENT", null, "2026-08-25 10:00:00");
        confirm(paid, "2026-08-01 00:05:00");
        cancel(unpaid, "2026-08-01 00:10:00");
        confirm(kept, "2026-08-03 10:00:00");
        cancel(dropped, "2026-08-10 10:00:00");
        freight(3, 700, AUG, null);
        prepare(AUG, false);

        // 9월: 예치금과 운임은 아무 일도 없고, 적립금은 소멸 100원과 반품으로 거둔 200원
        point("expire", "EXPIRATION", "CONFIRMED", -100, null, "2026-09-01 04:00:00");
        point("clawback", "ACCRUAL_CLAWBACK", "CONFIRMED", -200, kept, "2026-09-15 10:00:00");
        prepare(SEP, false);

        everySumRight(JUL, AUG, SEP);
        // 차례: 월초, 생김, 되돌아옴, 쓴 돈, 출금, 회수, 소멸, 조정, 증감, 월말
        assertThat(amounts(JUL, DEPOSIT)).isEqualTo(new Amounts(0, 50_000, 0, 20_000, 0, 0, 0, 0, 30_000, 30_000));
        assertThat(amounts(AUG, DEPOSIT)).isEqualTo(new Amounts(30_000, 0, 20_000, 48_000, -3_000, 0, 0, 1_000, -24_000, 6_000));
        assertThat(amounts(SEP, DEPOSIT)).isEqualTo(new Amounts(6_000, 0, 0, 0, 0, 0, 0, 0, 0, 6_000));
        assertThat(amounts(JUL, CONFIRMED)).isEqualTo(new Amounts(0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        assertThat(amounts(AUG, CONFIRMED)).isEqualTo(new Amounts(0, 3_000, 0, 500, 0, 0, 0, 0, 2_500, 2_500));
        assertThat(amounts(SEP, CONFIRMED)).isEqualTo(new Amounts(2_500, 0, 0, 0, 0, 200, 100, 0, -300, 2_200));
        assertThat(amounts(JUL, FREIGHT)).isEqualTo(new Amounts(0, 3_500, 0, 1_000, 0, 0, 0, 0, 2_500, 2_500));
        assertThat(amounts(AUG, FREIGHT)).isEqualTo(new Amounts(2_500, 700, 0, 2_500, 0, 0, 0, 0, -1_800, 700));
        assertThat(amounts(SEP, FREIGHT)).isEqualTo(new Amounts(700, 0, 0, 0, 0, 0, 0, 0, 0, 700));
        // 예정이 확정되거나 취소될 때 어느 까닭 칸에 적을지는 확정 문서에 없어 합만 본다
        assertThat(List.of(amounts(JUL, EXPECTED).closing(), amounts(AUG, EXPECTED).closing(), amounts(SEP, EXPECTED).closing())).containsExactly(4_000L, 0L, 0L);
        assertThat(List.of(rowCnt(JUL, DEPOSIT), rowCnt(AUG, DEPOSIT), rowCnt(SEP, DEPOSIT))).containsExactly(2L, 4L, 0L);
        assertThat(List.of(rowCnt(JUL, CONFIRMED), rowCnt(AUG, CONFIRMED), rowCnt(SEP, CONFIRMED))).containsExactly(0L, 2L, 2L);
    }

    @Test
    @DisplayName("같은 달을 두 번 만들어도 줄과 금액이 같음. 그 사이에 예정 적립이 다음 달 날짜로 확정돼 상태가 바뀌어도 같음")
    void sameMonthTwice() {
        months(JUL);
        deposit("credit", "CREDIT", 5_000, "REFUND_CREDIT", null, "2026-07-10 10:00:00");
        long accrual = point("accrual", "ACCRUAL", "SCHEDULED", 3_000, null, "2026-07-12 10:00:00"), use = point("use", "USE", "SCHEDULED", -500, null, "2026-07-31 23:50:00");
        freight(1, 2_500, JUL, null);
        prepare(JUL, true);
        List<Map<String, Object>> first = snapshot(JUL);
        prepare(JUL, true);
        assertThat(snapshot(JUL)).isEqualTo(first);
        confirm(accrual, "2026-08-03 10:00:00");
        confirm(use, "2026-08-01 00:05:00");
        jdbc.update("UPDATE SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION SET COST_YM = ? WHERE TRACKING_NO = 'MBT1'", ym(AUG));
        prepare(JUL, true);
        assertThat(snapshot(JUL)).isEqualTo(first);
    }

    @Test
    @DisplayName("달의 끝과 처음: 31일 23시 59분 59.999999초와 1일 0시의 줄이 각각 한 달에만 한 번씩 들어감")
    void monthEdge() {
        months(JUL, AUG);
        deposit("last", "CREDIT", 100, "REFUND_CREDIT", null, "2026-07-31 23:59:59.999999");
        deposit("first", "CREDIT", 10, "REFUND_CREDIT", null, "2026-08-01 00:00:00");
        confirm(point("last", "ACCRUAL", "SCHEDULED", 200, null, "2026-07-01 00:00:00"), "2026-07-31 23:59:59.999999");
        confirm(point("first", "ACCRUAL", "SCHEDULED", 20, null, "2026-07-01 00:00:00"), "2026-08-01 00:00:00");
        prepare(JUL, true);
        prepare(AUG, false);
        everySumRight(JUL, AUG);
        assertThat(List.of(amounts(JUL, DEPOSIT).total(), amounts(AUG, DEPOSIT).total(), rowCnt(JUL, DEPOSIT), rowCnt(AUG, DEPOSIT))).containsExactly(100L, 10L, 1L, 1L);
        assertThat(List.of(amounts(JUL, CONFIRMED).total(), amounts(AUG, CONFIRMED).total(), rowCnt(JUL, CONFIRMED), rowCnt(AUG, CONFIRMED))).containsExactly(200L, 20L, 1L, 1L);
    }

    @Test
    @DisplayName("원장 행 수: 한 달 안에 떠나고 인식한 운임, 한 달 안에 예정됐다 확정된 적립은 원장에 한 줄이므로 한 줄로 셈")
    void countsEachLedgerRowOnce() {
        months(JUL);
        freight(1, 1_000, JUL, JUL);
        confirm(point("accrual", "ACCRUAL", "SCHEDULED", 3_000, null, "2026-07-12 10:00:00"), "2026-07-20 10:00:00");
        prepare(JUL, true);
        everySumRight(JUL);
        assertThat(rowCnt(JUL, FREIGHT)).as("미인식 운임의 원장 행 수").isEqualTo(1);
        assertThat(rowCnt(JUL, EXPECTED)).as("예정 적립금의 원장 행 수").isEqualTo(1);
    }

    @Test
    @DisplayName("정산을 열기 전의 원장은 처음 값으로 한 번만 들어감. 처음 값이 1원 다르면 만들지 않음")
    void openingCountedOnce() {
        months(JUL);
        deposit("before", "CREDIT", 10_000, "REFUND_CREDIT", null, "2026-06-30 23:59:59.999999");
        deposit("after", "CREDIT", 500, "REFUND_CREDIT", null, "2026-07-01 00:00:00");
        String opening = "UPDATE SCM_SETTLEMENT_OPENING_BALANCE SET OPENING_AMT = ? WHERE BASIS_CN = 'MBT' AND OPENING_BALANCE_TYPE_CD = 'DEPOSIT'";
        jdbc.update(opening, 9_999);
        refused(() -> prepare(JUL, true));
        assertThat(one("SELECT COUNT(*) FROM SCM_SETTLEMENT_MONTHLY_BALANCE")).isZero();
        jdbc.update(opening, 10_000);
        prepare(JUL, true);
        everySumRight(JUL);
        assertThat(amounts(JUL, DEPOSIT)).isEqualTo(new Amounts(10_000, 500, 0, 0, 0, 0, 0, 0, 500, 10_500));
    }

    // ---------------------------------------------------------------- 닫은 달과 늦은 일

    @Test
    @DisplayName("닫은 달은 바뀌지 않음: 다음 달의 환불은 다음 달에만 들어가고, 닫은 달은 다시 만들지 못하고, 이어진 두 달의 금액은 1원도 고치지 못함")
    void closedMonthStays() {
        months(SEP, OCT);
        deposit("credit", "CREDIT", 50_000, "REFUND_CREDIT", null, "2026-09-05 10:00:00");
        long use = deposit("use", "USE", -30_000, null, null, "2026-09-10 10:00:00");
        preClose(SEP);
        close(SEP);
        List<Map<String, Object>> closed = snapshot(SEP);

        deposit("restore", "USE_CANCEL", 30_000, null, use, "2026-10-03 10:00:00");
        refused(() -> preClose(SEP));
        preClose(OCT);
        assertThat(snapshot(SEP)).isEqualTo(closed);
        everySumRight(SEP, OCT);
        assertThat(amounts(OCT, DEPOSIT)).isEqualTo(new Amounts(20_000, 0, 30_000, 0, 0, 0, 0, 0, 30_000, 50_000));

        String closingUp = "UPDATE SCM_SETTLEMENT_MONTHLY_BALANCE SET CLOSING_BALANCE_AMT = CLOSING_BALANCE_AMT + 1, ADJUSTED_AMT = ADJUSTED_AMT + 1, LEDGER_TOTAL_AMT = LEDGER_TOTAL_AMT + 1 WHERE BALANCE_TYPE_CD = 'DEPOSIT' AND BALANCE_YM = ?";
        String openingUp = "UPDATE SCM_SETTLEMENT_MONTHLY_BALANCE SET OPENING_BALANCE_AMT = OPENING_BALANCE_AMT + 1, CLOSING_BALANCE_AMT = CLOSING_BALANCE_AMT + 1 WHERE BALANCE_TYPE_CD = 'DEPOSIT' AND BALANCE_YM = ?";
        assertThatThrownBy(() -> jdbc.update(closingUp, ym(SEP))).as("다음 달이 있는 앞 달의 월말").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update(openingUp, ym(OCT))).as("앞 달 월말과 1원 다른 월초").isInstanceOf(DataIntegrityViolationException.class);
        assertThat(snapshot(SEP)).isEqualTo(closed);
    }

    @Test
    @DisplayName("가마감한 달에 떠난 운임이 늦게 배분됨: 다음 달 가마감이 멈추거나, 만들었으면 원장의 합과 같고 월말이 0보다 작지 않음")
    void lateFreight() {
        months(SEP, OCT);
        preClose(SEP);
        List<Map<String, Object>> before = snapshot(SEP);
        freight(1, 3_100, SEP, OCT);
        stoppedOrRight(SEP, OCT);
        assertThat(snapshot(SEP)).isEqualTo(before);
    }

    @Test
    @DisplayName("9월 날짜의 예치금 줄이 9월 가마감 뒤에야 보임(늦게 끝난 트랜잭션): 다음 달 가마감이 멈추거나, 만들었으면 원장의 합과 같음")
    void lateCommit() {
        months(SEP, OCT);
        preClose(SEP);
        List<Map<String, Object>> before = snapshot(SEP);
        deposit("late", "CREDIT", 7_000, "REFUND_CREDIT", null, "2026-09-30 23:59:59.900000");
        stoppedOrRight(SEP, OCT);
        assertThat(snapshot(SEP)).isEqualTo(before);
    }

    // ---------------------------------------------------------------- 다시 열기

    @Test
    @DisplayName("다시 열고 닫아도 앞 값이 남음: 빠진 운임을 넣어 두 번째 버전을 만들고 한 번 더 열어도 첫 버전의 금액이 그대로")
    void reopenKeepsOldAmounts() {
        months(SEP);
        deposit("credit", "CREDIT", 50_000, "REFUND_CREDIT", null, "2026-09-05 10:00:00");
        preClose(SEP);
        close(SEP);
        List<Map<String, Object>> firstBalance = snapshot(SEP);
        long firstDebit = debitTotal(SEP);

        long firstRequest = request(SEP);
        approve(SEP, firstRequest);
        freight(1, 3_100, SEP, null);
        preClose(SEP);
        everySumRight(SEP);
        assertThat(amounts(SEP, FREIGHT).closing()).isEqualTo(3_100);
        assertThat(withoutFreight(snapshot(SEP))).isEqualTo(withoutFreight(firstBalance));
        Map<String, Object> first = reopening(firstRequest);
        assertThat(first).containsEntry("CLOSING_REOPENING_STATUS_CD", "RECLOSED");
        assertThat(List.of(n(first, "BEFORE_CLOSING_VERSION_NO"), n(first, "AFTER_CLOSING_VERSION_NO"))).containsExactly(1L, 2L);
        assertThat(n(first, "BEFORE_DEBIT_TOTAL_AMT")).isEqualTo(firstDebit);
        assertThat(n(first, "AFTER_DEBIT_TOTAL_AMT")).isEqualTo(debitTotal(SEP)).isNotEqualTo(firstDebit);

        List<Map<String, Object>> secondBalance = snapshot(SEP);
        long secondRequest = request(SEP);
        approve(SEP, secondRequest);
        preClose(SEP);
        assertThat(snapshot(SEP)).as("원천이 그대로면 다시 만들어도 같다").isEqualTo(secondBalance);
        assertThat(reopening(firstRequest)).as("첫 번째 다시 열기의 기록").isEqualTo(first);
        assertThat(reopening(secondRequest).get("BEFORE_ACCOUNTS")).isEqualTo(first.get("AFTER_ACCOUNTS"));
        assertThat(one("SELECT CLOSING_VERSION_NO FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = ?", ym(SEP))).isEqualTo(3);
    }

    static List<Map<String, Object>> withoutFreight(List<Map<String, Object>> rows) { return rows.stream().filter(r -> !FREIGHT.equals(r.get("BALANCE_TYPE_CD"))).toList(); }

    @Test
    @DisplayName("두 달을 뒤부터 다시 열고 앞부터 다시 가마감함: 앞 달에 넣은 운임이 다음 달 월초까지 이어짐")
    void reopenTwoMonths() {
        months(SEP, OCT);
        deposit("credit", "CREDIT", 50_000, "REFUND_CREDIT", null, "2026-09-05 10:00:00");
        preClose(SEP);
        preClose(OCT);
        long september = request(SEP);
        refused(() -> approve(SEP, september));   // 뒤의 달부터 연다
        approve(OCT, request(OCT));
        approve(SEP, september);
        freight(1, 3_100, SEP, null);
        preClose(SEP);
        preClose(OCT);
        everySumRight(SEP, OCT);
        assertThat(List.of(amounts(SEP, FREIGHT).closing(), amounts(OCT, FREIGHT).opening(), amounts(OCT, FREIGHT).closing())).containsExactly(3_100L, 3_100L, 3_100L);
    }

    // ---------------------------------------------------------------- 아직 정해지지 않은 기준

    @Test
    @DisplayName("임시 기준: 부가세 끝수, 수수료의 달, 매출을 빼는 때, 기타 적립금 과세의 두 값 어느 쪽에서도 월 잔액의 합이 맞고 서로 같음")
    void temporaryPolicies() {
        months(JUL);
        deposit("credit", "CREDIT", 50_000, "REFUND_CREDIT", null, "2026-07-10 10:00:00");
        deposit("use", "USE", -20_001, null, null, "2026-07-20 10:00:00");
        freight(1, 2_500, JUL, null);
        prepare(JUL, true);
        List<Map<String, Object>> usual = snapshot(JUL);
        tx.executeWithoutResult(s -> {
            s.setRollbackOnly();   // 정책값은 이 안에서만 바꾼다
            for (String code : List.of("VAT_ROUND_HALF_UP_YN", "PG_FEE_ON_PAYOUT_MONTH_YN", "RETURN_REVENUE_ON_REFUND_YN", "OTHER_POINT_TAXABLE_YN"))
                for (String value : List.of("N", "Y")) {
                    assertThat(jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_GROUP_CD = 'SETTLEMENT_POLICY' AND CODE_CD = ?", value, code)).as(code).isOne();
                    balances.prepare(JUL, id(JUL), true);
                    everySumRight(JUL);
                    assertThat(snapshot(JUL)).as(code + "=" + value).isEqualTo(usual);
                }
        });
    }
}
