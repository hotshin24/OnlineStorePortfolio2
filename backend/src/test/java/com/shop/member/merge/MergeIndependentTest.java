package com.shop.member.merge;

import com.shop.order.discount.OrderCoupons;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.payment.deposit.DepositLedgerService;
import com.shop.promotion.service.DiscountBudgetService;
import java.time.LocalDate;
import java.nio.file.Files;
import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.merge.AccountMergeService.Request;
import com.shop.payment.point.PointLedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 계정 병합의 안쪽 처리 (C-318 A, C-327 A, C-337 B). 시험마다 회원 둘을 새로 만들고 지우지 않으므로 끝나면 DB를 버린다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@DirtiesContext
class MergeIndependentTest {

    static final long ASKER = 7, APPROVER = 1;
    static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000 * 1000);

    /** 가짜 서류. 실제 서류나 번호는 시험에 쓰지 않는다 */
    static final byte[] PAPER = "%PDF-1.4 fake paper for tests".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    @org.junit.jupiter.api.io.TempDir static java.nio.file.Path papers;

    @org.springframework.test.context.DynamicPropertySource
    static void evidenceRoot(org.springframework.test.context.DynamicPropertyRegistry r) { r.add("shop.member.merge.evidence-root", papers::toString); }

    @Autowired JdbcTemplate jdbc;
    @Autowired AccountMergeService merges;
    @Autowired PointLedgerService points;
    @Autowired TransactionTemplate tx;
    @Autowired Clock clock;

    /** s = 없어지는 회원, t = 남는 회원 */
    long s, t;

    @BeforeEach
    void members() {
        s = member();
        t = member();
    }

    // ---------------------------------------------------------------- 준비

    private long copy(String table, String where, Map<String, Object> change) { return com.shop.member.RowCopy.copy(jdbc, SEQ, table, where, change); }

    private long member() {
        long id = copy("MBR_MEMBER", "MEMBER_ID = 1", Map.of());
        copy("MBR_MEMBER_DETAIL", "MEMBER_ID = 1", with("MEMBER_ID", id, "DEFAULT_DELIVERY_ADDRESS_ID", null, "NICKNAME_NM", null));
        jdbc.update("INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        jdbc.update("INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        return id;
    }

    private long order(long memberId) {
        long k = SEQ.incrementAndGet();
        StringBuilder no = new StringBuilder("20261201-");
        for (int i = 0; i < 6; i++, k /= 8) no.append((char) ('2' + k % 8));   // 주문번호에는 0과 1을 쓰지 않는다
        long id = copy("ORD_ORDER", "MEMBER_ID IS NOT NULL AND ORDER_STATUS_CD NOT IN ('PAYMENT_PENDING', 'PAYMENT_EXPIRED') ORDER BY ORDER_ID", with("MEMBER_ID", memberId, "ORDER_NO", no.toString()));
        copy("PAY_PAYMENT", "PAYMENT_STATUS_CD = 'APPROVED' AND PAYMENT_PURPOSE_CD = 'ORDER' ORDER BY PAYMENT_ID", with("MEMBER_ID", memberId, "ORDER_ID", id, "PAYMENT_NO", no + "001"));
        return id;
    }

    private static Map<String, Object> with(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private long ask() {
        return merges.request(new Request(s, t, "test-" + SEQ.incrementAndGet(), "CUSTOMER_SERVICE_DOCUMENT", LocalDateTime.now(clock).minusMinutes(5), LocalDateTime.now(clock).minusMinutes(5), "DUPLICATE_SIGNUP", "같은 사람의 두 계정", "BASIC_CERTIFICATE", PAPER, true), ASKER);
    }

    /** 서류를 열어 본 관리자가 아는 값 */
    private String opened(long id) { return jdbc.queryForObject("SELECT LOWER(HEX(EVIDENCE_FILE_HASH)) FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id); }

    @Autowired DepositLedgerService deposits;
    @Autowired OrderCoupons discounts;
    @Autowired DiscountBudgetService budgets;

    private LocalDateTime now() { return LocalDateTime.now(clock); }

    private long number(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private String approve(long id) {
        return merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id)).mergeStatusCd;
    }

    private void merge() { assertThat(approve(ask())).isEqualTo("COMPLETED"); }

    @Test
    void heldTwiceKeepsSameDocument() throws Exception {
        long o = order(t), id = ask();
        String query = "SELECT MERGE_STATUS_CD, EVIDENCE_FILE_URL, HEX(EVIDENCE_FILE_HASH) AS DIGEST, EVIDENCE_FILE_DELETED_AT FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?";
        var original = jdbc.queryForMap(query, id);
        var file = papers.resolve((String) original.get("EVIDENCE_FILE_URL"));
        byte[] bytes = Files.readAllBytes(file);
        var paid = jdbc.queryForMap("SELECT ORDER_STATUS_CD, PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", o);
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = 'PAYMENT_PENDING', PAYMENT_COMPLETED_AT = NULL WHERE ORDER_ID = ?", o);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> approve(id)).isInstanceOfSatisfying(BusinessException.class, e -> {
                assertThat(e.code()).isEqualTo(ErrorCode.MERGE_NOT_ALLOWED);
                assertThat(e.properties()).containsEntry("reason", "PAYMENT_IN_PROGRESS");
            });
            assertThat(jdbc.queryForMap(query, id)).isEqualTo(original);
            assertThat(Files.readAllBytes(file)).isEqualTo(bytes);
        }
        jdbc.update("UPDATE ORD_ORDER SET ORDER_STATUS_CD = ?, PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = ?", paid.get("ORDER_STATUS_CD"), paid.get("PAYMENT_COMPLETED_AT"), o);
        assertThat(original.get("MERGE_STATUS_CD")).isEqualTo("REQUESTED");
        assertThat(original.get("DIGEST")).isNotNull();
        assertThat(approve(id)).isEqualTo("COMPLETED");
        // C-342 A: 승인 직후 서류를 지우고 해시와 삭제 시각을 남긴다.
        var completed = jdbc.queryForMap(query, id);
        assertThat(completed).containsEntry("MERGE_STATUS_CD", "COMPLETED")
                .containsEntry("DIGEST", original.get("DIGEST"))
                .containsEntry("EVIDENCE_FILE_URL", null);
        assertThat(completed.get("EVIDENCE_FILE_DELETED_AT")).isNotNull();
        assertThat(file).doesNotExist();
    }

    @Test
    void balancesAreConserved() {
        long other = member();
        for (long m : List.of(s, t, other)) {
            copy("PAY_DEPOSIT_LEDGER", "DEPOSIT_LEDGER_ID = 1", with("MEMBER_ID", m));
            copy("PAY_POINT_LEDGER", "POINT_LEDGER_ID = 1", with("MEMBER_ID", m));
            copy("PAY_POINT_LEDGER", "POINT_LEDGER_ID = 7", with("MEMBER_ID", m));
        }
        long cash = deposits.balance(s) + deposits.balance(t);
        long credit = points.balance(s) + points.balance(t);
        long untouchedCash = deposits.balance(other), untouchedCredit = points.balance(other);
        assertThat(untouchedCash).isPositive();
        assertThat(untouchedCredit).isPositive();
        merge();
        assertThat(deposits.balance(s)).isZero();
        assertThat(points.balance(s)).isZero();
        assertThat(deposits.balance(t)).isEqualTo(cash);
        assertThat(points.balance(t)).isEqualTo(credit);
        assertThat(deposits.balance(other)).isEqualTo(untouchedCash);
        assertThat(points.balance(other)).isEqualTo(untouchedCredit);
    }

    private void limit(long memberId, int year, String status, long usedAmt) {
        jdbc.update("INSERT INTO MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT (MEMBER_ID, DISCOUNT_YEAR_VAL, LIMIT_STATUS_CD, STATUS_CHANGED_AT, BASE_DISCOUNT_LIMIT_AMT, ANNUAL_DISCOUNT_LIMIT_AMT, USED_DISCOUNT_AMT,"
                + " LIMIT_GRANTED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, NOW(6), 2000000, 2000000, ?, NOW(6), 'SYSTEM', 'test')", memberId, year, status, usedAmt);
    }

    private Map<String, Object> limitOf(long memberId, int year) {
        return jdbc.queryForMap("SELECT LIMIT_STATUS_CD, USED_DISCOUNT_AMT, MERGED_USED_DISCOUNT_AMT FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ? AND DISCOUNT_YEAR_VAL = ?", memberId, year);
    }

    private void employee(long m, LocalDate due) {
        byte[] hash = new byte[32];
        java.util.concurrent.ThreadLocalRandom.current().nextBytes(hash);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_YN = 'Y', EMPLOYEE_VERIFIED_AT = ?, EMPLOYEE_REVERIFICATION_DUE_DT = ?, EMPLOYEE_COMPANY_EMAIL_HASH = ? WHERE MEMBER_ID = ?",
                due.minusYears(1).atStartOfDay(), due, hash, m);
    }

    private LocalDate dueDate() {
        return jdbc.queryForObject("SELECT EMPLOYEE_REVERIFICATION_DUE_DT FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = ? AND EMPLOYEE_YN = 'Y'", LocalDate.class, t);
    }

    @Test
    void annualUsageAndEligibility() {
        LocalDate due = LocalDate.now(clock).plusMonths(5);
        int year = LocalDate.now(clock).getYear();
        employee(s, due);
        limit(s, year, "AVAILABLE", 123000);
        limit(t, year, "ELIGIBILITY_ENDED", 456000);
        limit(t, year - 1, "ELIGIBILITY_ENDED", 89000);
        var prior = limitOf(t, year - 1);
        merge();
        assertThat(dueDate()).isEqualTo(due);
        assertThat(limitOf(s, year)).containsEntry("USED_DISCOUNT_AMT", BigDecimal.valueOf(123000));
        assertThat(limitOf(t, year)).containsEntry("LIMIT_STATUS_CD", "AVAILABLE")
                .containsEntry("USED_DISCOUNT_AMT", BigDecimal.valueOf(456000))
                .containsEntry("MERGED_USED_DISCOUNT_AMT", BigDecimal.valueOf(123000));
        assertThat(limitOf(t, year - 1)).isEqualTo(prior);
    }

    @Test
    void observeExpiredTargetBeforeBatch() {
        LocalDate today = LocalDate.now(clock);
        employee(t, today.minusDays(1));
        employee(s, today.plusMonths(5));
        merge();
        LocalDate actual = dueDate();
        System.out.println("미확정: 만료 작업 전 유효 자격 승계 = " + actual.equals(today.plusMonths(5)));
        assertThat(actual).isIn(today.minusDays(1), today.plusMonths(5));
    }

    private long spent() {
        return number("SELECT BUDGET_USED_AMT FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID = 102");
    }

    @Test void chain() { cancelTwice(true, false); }
    @Test void withdrawalGrace() { cancelTwice(false, false); }
    @Test void withdrawalFinal() { cancelTwice(false, true); }

    private void cancelTwice(boolean chain, boolean withdrawn) {
        long o = order(s);
        LocalDateTime at = now();
        long c = copy("PRM_MEMBER_COUPON", "MEMBER_COUPON_ID = 8802", with("MEMBER_ID", s, "DISCOUNT_POLICY_ID", 102L,
                "COUPON_STATUS_CD", "USED", "STATUS_CHANGED_AT", at, "USAGE_START_AT", at.minusDays(10),
                "EXPIRES_AT", at.plusDays(30), "USED_ORDER_ID", o, "USED_AT", at, "ROW_VER", 0L));
        jdbc.update("UPDATE ORD_ORDER SET BASE_DELIVERY_FEE_AMT = BASE_DELIVERY_FEE_AMT - DELIVERY_FEE_DISCOUNT_AMT + 3000,"
                + " DELIVERY_FEE_DISCOUNT_AMT = 3000, DELIVERY_FEE_DISCOUNT_REASON_CD = 'COUPON', DELIVERY_FEE_MEMBER_COUPON_ID = ? WHERE ORDER_ID = ?", c, o);
        OrderShipmentItem item = new OrderShipmentItem();
        String no = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, o);
        item.orderItemId = copy("ORD_ORDER_ITEM", "ORDER_ITEM_ID = 5", with("ORDER_ID", o, "ORDER_ITEM_NO", no + "-01"));
        item.orderQty = item.canceledQty = (int) number("SELECT ORDER_QTY FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", item.orderItemId);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = BUDGET_USED_AMT + BUDGET_RESERVED_AMT + 100000 WHERE DISCOUNT_POLICY_ID = 102");
        long before = spent();
        tx.executeWithoutResult(x -> {
            assertThat(budgets.reserve(102, o, 3000, c, at)).isTrue();
            assertThat(budgets.settle(o, number("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = ?", o), at)).isOne();
        });
        assertThat(spent()).isEqualTo(before + 3000);
        long original = s;
        if (chain) {
            merge();
            s = t;
            t = member();
            merge();
        } else {
            LocalDateTime due = withdrawn ? at.minusDays(1) : at.plusDays(5);
            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = ?", due.minusDays(7), due, s);
            if (withdrawn) jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWN', WITHDRAWN_AT = WITHDRAWAL_SCHEDULED_AT, CI_HASH = NULL, MEMBER_NM = NULL, BIRTH_DT = NULL,"
                    + " ANALYTICS_IDENTIFIER_VAL = NULL, ANALYTICS_DATA_DELETION_STATUS_CD = 'NOT_TRANSFERRED', REJOIN_BENEFIT_RESTRICTION_END_DT = ? WHERE MEMBER_ID = ?", at.plusYears(1).toLocalDate(), s);
        }
        long owner = chain ? t : original;
        for (int i = 0; i < 2; i++) {
            tx.executeWithoutResult(x -> {
                assertThat(number("SELECT MEMBER_ID FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", o)).isEqualTo(owner);
                discounts.ended(o, owner, List.of(item), false, now());
            });
            assertThat(spent()).isEqualTo(before);
            assertThat(number("SELECT COUNT(*) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE ORDER_ID = ? AND BUDGET_EVENT_TYPE_CD = 'RESTORED' AND USED_DELTA_AMT = -3000", o)).isOne();
        }
        assertThat(jdbc.queryForMap("SELECT MEMBER_ID, COUPON_STATUS_CD, USED_ORDER_ID FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", c))
                .containsEntry("MEMBER_ID", owner).containsEntry("COUPON_STATUS_CD", withdrawn ? "USED" : "AVAILABLE")
                .containsEntry("USED_ORDER_ID", withdrawn ? o : null);
    }
}
