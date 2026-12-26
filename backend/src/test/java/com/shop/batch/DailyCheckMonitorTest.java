package com.shop.batch;

import com.shop.TestcontainersConfiguration;
import com.shop.delivery.mapper.DeliveryCheckMapper;
import com.shop.delivery.service.DeliveryDailyCheckService;
import com.shop.inventory.mapper.InventoryCheckMapper;
import com.shop.inventory.service.InventoryReconService;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.order.mapper.OrderCheckMapper;
import com.shop.order.service.OrderDailyCheckService;
import com.shop.payment.mapper.PaymentCheckMapper;
import com.shop.payment.service.PaymentDailyCheckService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToLongFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 매일 검증·배치 감시 (구현 IM-248~IM-257). 시각은 2026-12-06(일) 12:00 KST, 정기 실행은 꺼 두고 배치는 직접 부른다.
 * 규칙마다 위반 행은 되돌릴 트랜잭션 안에서 만들고 같은 연결로 규칙 SQL을 세어 그 규칙만 잡히는지 본다(커밋하지 않음).
 * 배치 실행·알림처럼 커밋되는 것은 끝나면 넣은 실행·발송 행을 지우고 작업 행·실행 15(테스트 데이터의 진행 중 실행)를 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DailyCheckMonitorTest.Clocks.class})
class DailyCheckMonitorTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final JsonMapper JSON = JsonMapper.builder().build();

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired PlatformTransactionManager tm;
    @Autowired OrderCheckMapper ord;
    @Autowired PaymentCheckMapper pay;
    @Autowired DeliveryCheckMapper dlv;
    @Autowired InventoryCheckMapper inv;
    @Autowired MemberAccountMapper mbr;
    @Autowired OrderDailyCheckService ordBatch;
    @Autowired SumChecks sums;
    private final BatchRunner.BatchContext quiet = org.mockito.Mockito.mock(BatchRunner.BatchContext.class, i -> i.getMethod().getName().equals("now") ? java.time.LocalDateTime.of(2026, 12, 6, 12, 0) : org.mockito.Mockito.RETURNS_DEFAULTS.answer(i));
    @Autowired PaymentDailyCheckService payBatch;
    @Autowired DeliveryDailyCheckService dlvBatch;
    @Autowired InventoryReconService invBatch;
    @Autowired MemberWithdrawalBatchService mbrBatch;
    @Autowired com.shop.member.sanction.SanctionChecks sanctionChecks;
    @Autowired BatchMonitorService monitor;

    static final String JOB_COLS = "LOCK_EXPIRES_AT, LOCK_OWNER_INSTANCE_NM, CURRENT_BATCH_RUN_ID, LAST_ALERTED_AT, LAST_ALERT_REASON_CD, RESPONSIBLE_ADMIN_USER_ID, USE_YN,"
            + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";
    static final String RUN_COLS = "BATCH_RUN_STATUS_CD, ENDED_AT, ERROR_SUMMARY_CN, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT";
    long maxRun, maxSend, maxRecon, maxExc;
    List<Map<String, Object>> savedJobs, savedRuns;

    @BeforeEach
    void setUp() {
        clock.set(NOW);
        maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        maxSend = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        maxRecon = jdbc.queryForObject("SELECT COALESCE(MAX(RECONCILIATION_RUN_ID), 0) FROM INV_RECONCILIATION_RUN", Long.class);
        maxExc = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_EXCEPTION_ID), 0) FROM INV_STOCK_EXCEPTION", Long.class);
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, " + JOB_COLS + " FROM SYS_BATCH_JOB");
        savedRuns = jdbc.queryForList("SELECT BATCH_RUN_ID, " + RUN_COLS + " FROM SYS_BATCH_RUN");
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ? AND STOCK_EXCEPTION_ID <> 9001", maxExc);   // 재고 대사가 만든 예외 (구현 IM-301 A)
        jdbc.update("DELETE FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_ID > ?", maxRecon);
        put("SYS_BATCH_JOB", "BATCH_JOB_ID", JOB_COLS, savedJobs);
        put("SYS_BATCH_RUN", "BATCH_RUN_ID", RUN_COLS, savedRuns);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
    }

    private void put(String table, String pk, String cols, List<Map<String, Object>> rows) {
        List<String> names = Arrays.stream(cols.split(",")).map(String::trim).toList();
        String set = String.join(", ", names.stream().map(n -> n + " = ?").toList());
        for (Map<String, Object> r : rows) {
            List<Object> args = new ArrayList<>(names.stream().map(r::get).toList());
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + set + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    // ---------------------------------------------------------------- 규칙마다 위반 1건 (되돌리는 트랜잭션)

    /** 규칙 → 위반 행을 만드는 SQL. 다른 규칙·DB 제약에 걸리지 않게 테스트 데이터 행을 고른다 */
    static final String SANCTION_COLS = "SANCTION_ID, MEMBER_ID, RESTRICTION_TYPE_CD, SANCTION_SOURCE_CD, SANCTION_REASON_CD, SANCTION_STATUS_CD, STATUS_CHANGED_AT, SANCTION_START_AT, SANCTION_END_AT, REQUESTED_BY_ADMIN_USER_ID, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, RELEASE_REQUESTED_BY_ADMIN_USER_ID, RELEASE_REQUESTED_AT, RELEASE_APPROVED_BY_ADMIN_USER_ID, RELEASED_AT, RELEASED_BY_TYPE_CD, RELEASED_BY, RELEASE_REASON_CD, ROW_VER, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT";
    static final Map<String, List<String>> CASES = new LinkedHashMap<>();

    static {
        CASES.put("GRADE_FREE_SHIPPING_REASON", List.of("UPDATE ORD_MEMBER_ORDER_DETAIL SET ORDER_GRADE_FREE_DELIVERY_YN = 'N' WHERE ORDER_ID = 1"));
        CASES.put("ORDER_DETAIL_MISSING", List.of("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID = 4"));
        CASES.put("MEMBER_DETAIL_MATCH", List.of("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID = 4"));
        CASES.put("CONTENT_CONFIRMED_MISSING", List.of("UPDATE ORD_ORDER_DETAIL SET ORDER_CONTENT_VERIFIED_AT = NULL, APPLIED_TERMS_VER = NULL WHERE ORDER_ID = 1"));
        CASES.put("CONTENT_CONFIRMED_AFTER_PAYMENT", List.of("UPDATE ORD_ORDER_DETAIL d JOIN ORD_ORDER o ON o.ORDER_ID = d.ORDER_ID SET d.ORDER_CONTENT_VERIFIED_AT = o.PAYMENT_COMPLETED_AT + INTERVAL 1 SECOND WHERE d.ORDER_ID = 1"));
        CASES.put("REMOTE_AREA_FEE", List.of("UPDATE ORD_ORDER_DETAIL SET REMOTE_AREA_CD = 'JEJU' WHERE ORDER_ID = 1"));
        CASES.put("RECIPIENT_REQUIRED", List.of("UPDATE ORD_ORDER_DETAIL SET DELIVERY_PLACE_CD = NULL WHERE ORDER_ID = 1"));
        CASES.put("GRADE_DISCOUNT_SUM", List.of("UPDATE ORD_ORDER_ITEM_DETAIL SET ITEM_GRADE_DISCOUNT_AMT = ITEM_GRADE_DISCOUNT_AMT + 1000 WHERE ORDER_ITEM_ID = 1",
                "UPDATE ORD_ORDER_ITEM SET ITEM_PAYMENT_AMT = ITEM_PAYMENT_AMT - 1000 WHERE ORDER_ITEM_ID = 1"));
        CASES.put("EMPLOYEE_DISCOUNT_SUM", List.of("UPDATE ORD_ORDER_ITEM_DETAIL SET ITEM_EMPLOYEE_DISCOUNT_AMT = 1000, EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID = 1 WHERE ORDER_ITEM_ID = 1",
                "UPDATE ORD_ORDER_ITEM SET ITEM_PAYMENT_AMT = ITEM_PAYMENT_AMT - 1000 WHERE ORDER_ITEM_ID = 1",
                "UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT SET USED_DISCOUNT_AMT = 1000 WHERE EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID = 1"));   // 한도 규칙에는 걸리지 않게
        CASES.put("EMPLOYEE_LIMIT_BALANCE", List.of("UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT SET USED_DISCOUNT_AMT = 5000 WHERE EMPLOYEE_ANNUAL_DISCOUNT_LIMIT_ID = 1"));
        CASES.put("ITEM_PAYMENT_AMT", List.of("UPDATE ORD_ORDER_ITEM SET ITEM_PAYMENT_AMT = ITEM_PAYMENT_AMT - 1 WHERE ORDER_ITEM_ID = 1"));
        CASES.put("ITEM_DETAIL_MISSING", List.of("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = 5",
                "DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = 5"));
        CASES.put("ITEM_PRICE_OWNERSHIP", List.of("UPDATE PRD_PRICE_HIST SET APPLY_START_AT = '2026-11-30 00:00:00' WHERE PRICE_HIST_ID = 3"));
        CASES.put("ORDERED_BEFORE_DISPLAY", List.of("UPDATE PRD_STYLE_COLOR c JOIN PRD_SKU k ON k.STYLE_COLOR_ID = c.STYLE_COLOR_ID SET c.FIRST_DISPLAYED_AT = '2026-12-31 00:00:00' WHERE k.SKU_ID = 5"));
        CASES.put("CART_COUPON_SAME", List.of("UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = 'USED', USED_ORDER_ID = 1, USED_AT = '2026-11-10 14:02:00' WHERE MEMBER_COUPON_ID = 8804",   // 쿠폰 상태 규칙에는 걸리지 않게
                "UPDATE ORD_ORDER_ITEM_DETAIL SET CART_MEMBER_COUPON_ID = IF(ORDER_ITEM_ID = 1, 8801, 8804), ITEM_CART_COUPON_DISCOUNT_AMT = 1 WHERE ORDER_ITEM_ID IN (1, 2)",
                "UPDATE ORD_ORDER_ITEM_DETAIL SET ITEM_PRODUCT_COUPON_DISCOUNT_AMT = ITEM_PRODUCT_COUPON_DISCOUNT_AMT - 2 WHERE ORDER_ITEM_ID = 1",   // 주문의 할인 합계는 그대로 둔다
                "UPDATE ORD_ORDER_ITEM SET ITEM_PAYMENT_AMT = ITEM_PAYMENT_AMT + IF(ORDER_ITEM_ID = 1, 1, -1) WHERE ORDER_ITEM_ID IN (1, 2)"));
        CASES.put("DISCOUNT_SUM", List.of("UPDATE ORD_ORDER_ITEM_DETAIL SET ITEM_PRODUCT_COUPON_DISCOUNT_AMT = ITEM_PRODUCT_COUPON_DISCOUNT_AMT + 1000 WHERE ORDER_ITEM_ID = 1",
                "UPDATE ORD_ORDER_ITEM SET ITEM_PAYMENT_AMT = ITEM_PAYMENT_AMT - 1000 WHERE ORDER_ITEM_ID = 1"));
        CASES.put("PAYMENT_CONDITION", List.of("UPDATE ORD_ORDER_SUPPLEMENT SET CONDITION_PAYMENT_METHOD_CD = 'CARD' WHERE ORDER_ID = 1"));   // 할인은 없는데 조건만 있다
        CASES.put("COUPON_STATE", List.of("UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = 'AVAILABLE', USED_ORDER_ID = NULL, USED_AT = NULL WHERE MEMBER_COUPON_ID = 8801"));
        // V41 업그레이드 자료에는 V69 원장 행이 없다. 없는 경우도 결제된 주문의 잘못된 사용 예정을 만든다.
        CASES.put("ORDER_POINT_USE", List.of("INSERT INTO PAY_POINT_LEDGER (MEMBER_ID, LEDGER_KEY_VAL, POINT_TRANSACTION_TYPE_CD, POINT_LEDGER_STATUS_CD, POINT_AMT, POINT_DEDUCTION_JSON, ORDER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 'USE:1', 'USE', 'SCHEDULED', -1, '[]', 1, 'SYSTEM', 'test') ON DUPLICATE KEY UPDATE POINT_LEDGER_STATUS_CD = 'SCHEDULED', CONFIRMED_AT = NULL"));
        CASES.put("ORDER_POINT_RESTORE", List.of("UPDATE PAY_REFUND_REQUEST SET REFUND_TOTAL_AMT = REFUND_TOTAL_AMT + 1, POINT_RESTORE_AMT = 1, POINT_RESTORE_COMPLETED_AMT = 1 WHERE ORDER_ID = 1"));
        CASES.put("ORDER_POINT_EARN", List.of("INSERT INTO PAY_POINT_LEDGER (MEMBER_ID, LEDGER_KEY_VAL, POINT_TRANSACTION_TYPE_CD, POINT_LEDGER_STATUS_CD, POINT_AMT, POINT_KIND_CD, POINT_ACCRUAL_REASON_CD, ORDER_ID, ORDER_ITEM_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (3, 'ACCRUAL:PURCHASE:4:C33-080', 'ACCRUAL', 'SCHEDULED', 1, 'PURCHASE', 'PURCHASE', 3, 4, 'SYSTEM', 'test')"));
        CASES.put("STATUS_HIST_CHAIN", List.of("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET BEFORE_STATUS_CD = 'PAID' WHERE ORDER_ITEM_ID = 1 AND AFTER_ORDER_ITEM_ROW_VER = 3"));
        // 탈퇴 회원 5의 끝난 주문에 수령인 정보가 남음 (구현 IM-865 A)
        CASES.put("WITHDRAWN_ORDER_PII", List.of("UPDATE ORD_ORDER SET MEMBER_ID = 5 WHERE ORDER_ID = 6", "UPDATE PAY_PAYMENT SET MEMBER_ID = 5 WHERE ORDER_ID = 6",
                "UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_BASE_DT = '2026-11-28', PII_RETENTION_END_DT = '2031-11-28' WHERE ORDER_ID = 6"));
        // 예정일 (OC-396 A). 상품 3을 배송 완료로: 예정일이 이틀 넘게 지남
        CASES.put("CONFIRM_OVERDUE", List.of("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'DELIVERED', DELIVERED_AT = CURDATE() - INTERVAL 11 DAY, ROW_VER = 4,"
                + " AUTO_PURCHASE_CONFIRM_DUE_DT = CURDATE() - INTERVAL 3 DAY, AUTO_PURCHASE_CONFIRM_BASIS_CD = 'POLICY_AT_DELIVERY' WHERE ORDER_ITEM_ID = 3", deliveredHist("NOW(6)")));
        // 자동 확정(이력 39)보다 먼저 만들어지고 끝나지 않은 반품 신청 (STB-59)
        CASES.put("CONFIRMED_WITH_OPEN_CLAIM", List.of("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET STATUS_CHANGED_AT = CURDATE() - INTERVAL 1 HOUR WHERE ORDER_ITEM_STATUS_HIST_ID = 39",
                "INSERT INTO CLM_CLAIM (CLAIM_NO, REQUEST_GROUP_NO, ORDER_ID, CLAIM_TYPE_CD, APPLICANT_TYPE_CD, REQUESTED_AT, CLAIM_STATUS_CD, STATUS_CHANGED_AT, AUTO_APPROVAL_YN, APPROVED_AT,"
                        + " PICKUP_METHOD_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) SELECT 'C20261201-999999', 'C20261201-999999', ORDER_ID, 'RETURN', 'MEMBER', '2026-12-01', 'APPROVED', '2026-12-01', 'Y',"
                        + " '2026-12-01', 'CUSTOMER_SEND', 'SYSTEM', 'test', CURDATE() - INTERVAL 2 DAY FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = 9",
                "INSERT INTO CLM_CLAIM_ITEM (CLAIM_ID, CLAIM_ITEM_KIND_CD, ORDER_ITEM_ID, SKU_ID, REQUESTED_QTY, ITEM_RESULT_CD, CUSTOMER_REASON_CD, WITHDRAWAL_BASIS_CD, DEADLINE_JUDGMENT_CD,"
                        + " RESTRICTION_JUDGMENT_CD, TAXATION_TYPE_CD, CREATED_BY_TYPE_CD, CREATED_BY) SELECT LAST_INSERT_ID(), 'ORDER_ITEM', 9, SKU_ID, 1, 'PENDING', 'SIMPLE_CHANGE_OF_MIND', 'SIMPLE_CHANGE_7D',"
                        + " 'WITHIN_DEADLINE', 'NOT_APPLICABLE', 'TAXABLE', 'SYSTEM', 'test' FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = 9"));
        CASES.put("STATUS_CURRENT", List.of("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'DELIVERED', AUTO_PURCHASE_CONFIRM_DUE_DT = CURDATE() + INTERVAL 1 DAY, AUTO_PURCHASE_CONFIRM_BASIS_CD = 'POLICY_AT_DELIVERY' WHERE ORDER_ITEM_ID = 1"));
        CASES.put("ONE_CLICK_SAVED_METHOD", List.of("UPDATE PAY_PAYMENT SET PAYMENT_METHOD_CD = 'ONE_CLICK' WHERE PAYMENT_ID = 1",
                "UPDATE PAY_PAYMENT_PROCESSING SET PAYMENT_WINDOW_TYPE_CD = 'BILLING', MID_PURPOSE_CD = 'BILLING' WHERE PAYMENT_ID = 1"));
        CASES.put("NULL_METHOD_INTEGRATED", List.of("UPDATE PAY_PAYMENT SET PAYMENT_METHOD_CD = NULL WHERE PAYMENT_ID = 3",
                "UPDATE PAY_PAYMENT_METHOD_DETAIL SET VIRTUAL_ACCOUNT_BANK_CD = NULL, VIRTUAL_ACCOUNT_NO = NULL, DEPOSIT_DUE_AT = NULL, DEPOSITOR_NM = NULL, VIRTUAL_ACCOUNT_WEBHOOK_SECRET_HASH = NULL WHERE PAYMENT_ID = 3"));
        CASES.put("EASY_PAY_COLUMNS", List.of("UPDATE PAY_PAYMENT_PROCESSING SET EASY_PAY_INNER_METHOD_CD = 'CARD' WHERE PAYMENT_ID = 2"));
        CASES.put("EASY_PAY_INNER_AMT", List.of("UPDATE PAY_PAYMENT_PROCESSING SET EASY_PAY_INNER_CARD_AMT = EASY_PAY_INNER_CARD_AMT - 1 WHERE PAYMENT_ID = 4"));
        CASES.put("WINDOW_METHOD", List.of("UPDATE PAY_PAYMENT_PROCESSING SET PAYMENT_WINDOW_TYPE_CD = 'BILLING' WHERE PAYMENT_ID = 2"));
        CASES.put("APPROVED_TRANSACTION", List.of("UPDATE PAY_PAYMENT_PROCESSING SET PG_APPROVAL_TRANSACTION_NO = NULL WHERE PAYMENT_ID = 2"));
        CASES.put("CARD_DIRECT_METHOD", List.of("UPDATE PAY_PAYMENT_PROCESSING SET SETTLEMENT_METHOD_CD = 'CARD_DIRECT', CARD_MERCHANT_NO = '1234567890' WHERE PAYMENT_ID = 3"));
        CASES.put("MID_BILLING", List.of("UPDATE PAY_PAYMENT_PROCESSING SET MID_PURPOSE_CD = 'BILLING' WHERE PAYMENT_ID = 2"));
        CASES.put("MANUAL_CONFIRM_REASON", List.of("UPDATE PAY_PAYMENT SET RESULT_CONFIRM_ROUTE_CD = 'MANUAL' WHERE PAYMENT_ID = 2"));
        CASES.put("CASH_RECEIPT_NOT_APPROVED", List.of("UPDATE PAY_PAYMENT_PROCESSING SET CASH_RECEIPT_TARGET_AMT = 100 WHERE PAYMENT_ID = 1"));
        CASES.put("CASH_RECEIPT_LIMIT", List.of("UPDATE PAY_PAYMENT_PROCESSING SET CASH_RECEIPT_TARGET_AMT = 109001 WHERE PAYMENT_ID = 3"));
        CASES.put("CARD_APPROVAL_COLUMNS", List.of("UPDATE PAY_PAYMENT_METHOD_DETAIL SET CARD_APPROVAL_NO = NULL WHERE PAYMENT_ID = 2"));
        CASES.put("CARD_IDENTITY_METHOD", List.of("UPDATE PAY_PAYMENT_METHOD_DETAIL SET PAYMENT_AUTHENTICATION_METHOD_CD = 'NONE' WHERE PAYMENT_ID = 2"));
        CASES.put("OTHER_METHOD_COLUMNS", List.of("UPDATE PAY_PAYMENT_METHOD_DETAIL SET MASKED_MOBILE_PHONE_NO = '010****1234' WHERE PAYMENT_ID = 2"));
        CASES.put("ONE_CLICK_IDENTITY", List.of("UPDATE PAY_PAYMENT SET PAYMENT_METHOD_CD = 'ONE_CLICK' WHERE PAYMENT_ID = 6",
                "UPDATE PAY_PAYMENT_PROCESSING SET PAYMENT_WINDOW_TYPE_CD = 'BILLING', MID_PURPOSE_CD = 'BILLING', SAVED_PAYMENT_METHOD_ID = 1 WHERE PAYMENT_ID = 6"));
        CASES.put("EASY_PAY_IDENTITY", List.of("UPDATE PAY_PAYMENT_METHOD_DETAIL SET PAYMENT_AUTHENTICATION_PROVIDER_CD = 'ISSUER' WHERE PAYMENT_ID = 4"));
        CASES.put("CANCEL_REASON_BASIS", List.of("UPDATE PAY_PAYMENT_REFUND SET REFUND_EXECUTION_REASON_CD = 'LATE_DEPOSIT_REFUND' WHERE PAYMENT_REFUND_ID = 3"));
        CASES.put("TRANSFER_METHOD", List.of("UPDATE PAY_PAYMENT_REFUND_DETAIL SET TRANSFER_REFERENCE_NO = 'RT2612-1', TRANSFER_STARTED_AT = '2026-12-01 10:00:00' WHERE PAYMENT_REFUND_ID = 1"));
        CASES.put("REFUND_ACCOUNT", List.of("UPDATE PAY_PAYMENT_REFUND SET REFUND_METHOD_CD = 'DEPOSIT_CREDIT' WHERE PAYMENT_REFUND_ID = 1"));
        CASES.put("TRANSFER_HOLDER_MATCHED", List.of("UPDATE PAY_PAYMENT_REFUND SET REFUND_METHOD_CD = 'BANK_TRANSFER' WHERE PAYMENT_REFUND_ID = 1",
                "UPDATE PAY_PAYMENT_REFUND_DETAIL SET REFUND_BANK_CD = '004', REFUND_ACCOUNT_NUMBER_ENC = X'01', REFUND_ACCOUNT_HOLDER_NM = '홍길동', ACCOUNT_HOLDER_VERIFICATION_RESULT_CD = 'MISMATCHED' WHERE PAYMENT_REFUND_ID = 1"));
        CASES.put("BUNDLE_SINGLE_LINE", List.of("UPDATE DLV_SHIPMENT_REQUEST_ITEM SET BUNDLE_DELIVERY_YN = 'N' WHERE SHIPMENT_REQUEST_ITEM_ID = 1"));
        CASES.put("PICK_SHORTAGE_OVER_THRESHOLD", List.of("INSERT INTO INV_STOCK_EXCEPTION (STOCK_EXCEPTION_ID, STOCK_EXCEPTION_TYPE_CD, STOCK_ID, STOCK_EXCEPTION_STATUS_CD, DETECTED_AT, HANDLING_CN, ROW_VER, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (9001, 'FIELD_DISCOVERY', 1, 'CHECKING', '2026-12-06 10:00:00', '결품 12개', 0, 'ADMIN', '21', '2026-12-06 10:00:00')",
                "INSERT INTO INV_STOCK_LEDGER (STOCK_LEDGER_ID, STOCK_ID, STOCK_LEDGER_REASON_CD, LEDGER_KEY_VAL, BUSINESS_DT, NORMAL_DELTA_QTY, INSPECTION_PENDING_DELTA_QTY, DEFECTIVE_DELTA_QTY, HOLD_DELTA_QTY, STOCK_EXCEPTION_ID, ADJUSTMENT_DETAIL_REASON_CD, REQUESTED_BY_ADMIN_USER_ID, APPROVAL_THRESHOLD_QTY, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (9001, 1, 'STOCKTAKE_ADJUSTMENT', 'DLV_PICK:1:PICKNEG0001:1', '2026-12-06', -12, 0, 0, 0, 9001, 'PICK_SHORTAGE', 21, 10, 'ADMIN', '21', '2026-12-06 10:00:00')"));
        CASES.put("GRADE_STANDARD_SET", List.of("UPDATE INV_STOCK_GRADE_STANDARD SET SALES_LOOKBACK_MONTH_CNT = SALES_LOOKBACK_MONTH_CNT + 1 WHERE STOCK_GRADE_STANDARD_ID = 5"));
        CASES.put("GRADE_STANDARD_OVERLAP", List.of("UPDATE INV_STOCK_GRADE_STANDARD SET APPLY_END_DT = '2027-01-05' WHERE STOCK_GRADE_STANDARD_ID IN (1, 2, 3)"));
        // 반송 입고 원장이 없는 출고 운송장을 가리킴 (IC-539 A, 구현 IM-334 A)
        CASES.put("LEDGER_WAYBILL", List.of("UPDATE INV_STOCK_LEDGER SET STOCK_LEDGER_REASON_CD = 'COURIER_RETURN_INBOUND', WAYBILL_ID = 999 WHERE STOCK_LEDGER_REASON_CD = 'RETURN_INBOUND'"));
        CASES.put("GRADE_STANDARD_APPLY", List.of("UPDATE INV_STOCK_GRADE_STANDARD SET DEFAULTS_APPLIED_AT = NULL, DEFAULTS_APPLIED_STOCK_CNT = NULL WHERE STOCK_GRADE_STANDARD_ID = 4"));   // 적용되지 않은 채 하루 지남 (구현 IM-634 A)
        CASES.put("STOCK_ROW_MISSING", List.of("DELETE FROM INV_STOCK WHERE STOCK_ID = 22"));   // SKU 11 부산 행 (구현 IM-620 A)
        CASES.put("STOCK_LOCATION", List.of("UPDATE INV_STOCK SET WAREHOUSE_LOCATION_ID = 10 WHERE STOCK_ID = 17"));   // 이천 현재고가 부산 로케이션을 가리킴 (창고 WC-10 A)
        CASES.put("SANCTION_MEMBER_STATUS", List.of("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'SUSPENDED' WHERE MEMBER_ID = 1"));   // 정지 제재 없이 상태만 바꿈
        CASES.put("SANCTION_SUM_APPROVAL", List.of("INSERT INTO MBR_SANCTION (" + SANCTION_COLS + ") VALUES (9001, 1, 'REVIEW', 'ADMIN', 'REVIEW_ABUSE', 'ENDED', '2026-10-21 00:00:00', '2026-10-01 00:00:00', '2026-10-21 00:00:00', 7, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, 'ADMIN', '7', '2026-10-01 00:00:00')",
                "INSERT INTO MBR_SANCTION (" + SANCTION_COLS + ") VALUES (9002, 1, 'REVIEW', 'ADMIN', 'REVIEW_ABUSE', 'ENDED', '2026-11-10 00:00:00', '2026-10-21 00:00:00', '2026-11-10 00:00:00', 9, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 1, 'ADMIN', '9', '2026-10-21 00:00:00')"));   // 20일 + 20일, 담당자는 다름
        CASES.put("SANCTION_REPLACED_APPROVAL", List.of("INSERT INTO MBR_SANCTION (" + SANCTION_COLS + ") VALUES (9001, 1, 'ORDER', 'ADMIN', 'RETURN_ABUSE', 'RELEASED', '2026-11-01 00:00:00', '2026-10-01 00:00:00', NULL, 7, 1, '2026-10-01 00:00:00', 7, '2026-11-01 00:00:00', 1, '2026-11-01 00:00:00', 'ADMIN', '1', 'REPLACED', 1, 'ADMIN', '7', '2026-10-01 00:00:00')"));
        CASES.put("SANCTION_RELEASE_HIST", List.of("INSERT INTO MBR_SANCTION (" + SANCTION_COLS + ") VALUES (9001, 1, 'ORDER', 'ADMIN', 'RETURN_ABUSE', 'ACTIVE', '2026-10-01 00:00:00', '2026-10-01 00:00:00', NULL, 7, 1, '2026-10-01 00:00:00', 7, '2026-11-01 00:00:00', NULL, NULL, NULL, NULL, NULL, 1, 'ADMIN', '7', '2026-10-01 00:00:00')"));
        CASES.put("WITHDRAWN_DETAIL_REMAINS", List.of("INSERT INTO MBR_MEMBER_DETAIL (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (5, 'SYSTEM', 'test', NOW(6))"));
    }

    private Map<String, Long> allCounts() {
        Map<String, Long> all = new LinkedHashMap<>();
        all.putAll(counts(OrderDailyCheckService.RULES, ord::countCheck));
        for (SumChecks.Rule r : SumChecks.ORDER) if (CASES.containsKey(r.code())) all.put(r.code(), sums.check(quiet, new SumChecks.Rule(r.code(), r.table(), r.idCol(), 2), new LinkedHashMap<>()));   // 번호로 나눠 보는 규칙 (STB-30 C)
        all.putAll(counts(PaymentDailyCheckService.RULES, pay::countCheck));
        all.putAll(counts(DeliveryDailyCheckService.RULES, dlv::countCheck));
        all.putAll(counts(InventoryReconService.RULES, inv::countCheck));
        all.putAll(counts(MemberWithdrawalBatchService.CHECK_RULES, mbr::countCheck));
        all.putAll(counts(com.shop.member.sanction.SanctionChecks.RULES, sanctionChecks::count));
        return all;
    }

    private static String deliveredHist(String createdAt) {
        return "INSERT INTO ORD_ORDER_ITEM_STATUS_HIST (ORDER_ITEM_ID, AFTER_ORDER_ITEM_ROW_VER, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGED_AT, STATUS_CHANGE_REASON_CD, STATUS_CHANGE_REASON_CN, SOURCE_SHIPMENT_ID,"
                + " DELIVERY_JUDGMENT_TRIGGER_CD, DELIVERY_BASIS_SHIPMENT_WAYBILL_ID, JUDGMENT_DELIVERED_QTY, JUDGMENT_REQUIRED_QTY, JUDGMENT_CONTRIBUTING_WAYBILL_CNT, JUDGMENT_CONFIRMED_SHORTAGE_QTY,"
                + " JUDGMENT_RESHIP_DELIVERED_QTY, JUDGMENT_DAMAGE_RESHIP_EXCLUDED_QTY, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) SELECT 3, 4, 'SHIPPED', 'DELIVERED', '2026-12-01 13:40:00', 'DELIVERY_UPDATE', '시험', 2,"
                + " 'ADMIN_ENTRY', MIN(SHIPMENT_WAYBILL_ID), 1, 1, 1, 0, 0, 0, 'ADMIN', '7', " + createdAt + " FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = 2";
    }

    private static Map<String, Long> counts(List<String> rules, ToLongFunction<String> f) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (String r : rules) m.put(r, f.applyAsLong(r));
        return m;
    }

    @Test
    @DisplayName("테스트 데이터로 모든 매일 검증 규칙이 위반 0건")
    void testdataHasNoViolations() {
        assertThat(allCounts()).allSatisfy((k, v) -> assertThat(v).as(k).isZero());
    }

    @Test
    @DisplayName("규칙마다 위반 행 1개를 만들면 그 규칙만 잡힘 (구현 IM-257 A)")
    void eachRuleCatchesItsViolation() {
        assertThat(CASES.keySet()).containsExactlyInAnyOrderElementsOf(allCounts().keySet());
        TransactionTemplate tx = new TransactionTemplate(tm);
        CASES.forEach((rule, sqls) -> tx.executeWithoutResult(s -> {
            sqls.forEach(jdbc::update);
            Map<String, Long> c = allCounts();
            assertThat(c.get(rule)).as(rule).isPositive();
            c.forEach((k, v) -> { if (!k.equals(rule)) assertThat(v).as(rule + " 때 " + k).isZero(); });
            s.setRollbackOnly();
        }));
    }

    // ---------------------------------------------------------------- 배치 실행

    @Test
    @DisplayName("테스트 데이터로 매일 검증 배치 5개를 돌리면 모두 성공, 위반 0건, 알림 없음")
    void batchesOnTestdata() {
        for (BatchRunRow r : List.of(ordBatch.dailyCheck(), payBatch.dailyCheck(), dlvBatch.dailyCheck(), invBatch.recon(), mbrBatch.confirmWithdrawals())) {
            assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(checks(r).values()).allMatch(v -> v == 0);
        }
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:")).isZero();
    }

    @Test
    @DisplayName("주문 매일 검증 위반: 실행은 성공, 결과 요약에 규칙·표본, 받는 사람(권한 SYS_BATCH READ)마다 알림 1건, 데이터는 그대로")
    void orderViolationAlerts() {
        jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL SET ORDER_GRADE_FREE_DELIVERY_YN = 'N' WHERE ORDER_ID = 1");
        try {
            BatchRunRow r = ordBatch.dailyCheck();
            assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(checks(r).get("GRADE_FREE_SHIPPING_REASON")).isEqualTo(1L);
            assertThat(r.resultSummaryJson).contains("ORD_ORDER:1").contains("\"alerts\":1");
            long job = jobId(OrderDailyCheckService.JOB);
            List<Long> to = alerts.recipients(job);
            assertThat(to).isNotEmpty();
            assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + job + ":CHECK_VIOLATION:" + r.batchRunId + ":")).isEqualTo(to.size());
            assertThat(jdbc.queryForObject("SELECT LAST_ALERTED_AT FROM SYS_BATCH_JOB WHERE BATCH_JOB_ID = ?", LocalDateTime.class, job)).isNull();
        } finally {
            jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL SET ORDER_GRADE_FREE_DELIVERY_YN = 'Y' WHERE ORDER_ID = 1");
        }
    }

    @Test
    @DisplayName("결제 매일 검증: 결제 행 규칙은 결제 처리 정보, 취소 상세 규칙은 취소 상세에 예외 수동 처리 표시(사유 OTHER), 취소 사유 대조는 표시 안 함")
    void paymentViolationFlags() {
        Map<String, Object> pp = jdbc.queryForMap("SELECT PG_APPROVAL_TRANSACTION_NO, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID = 2");
        Map<String, Object> cd = jdbc.queryForMap("SELECT UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM PAY_PAYMENT_REFUND_DETAIL WHERE PAYMENT_REFUND_ID = 1");
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET PG_APPROVAL_TRANSACTION_NO = NULL WHERE PAYMENT_ID = 2");
        jdbc.update("UPDATE PAY_PAYMENT_REFUND_DETAIL SET TRANSFER_REFERENCE_NO = 'RT2612-1', TRANSFER_STARTED_AT = '2026-12-01 10:00:00' WHERE PAYMENT_REFUND_ID = 1");
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET REFUND_EXECUTION_REASON_CD = 'LATE_DEPOSIT_REFUND' WHERE PAYMENT_REFUND_ID = 3");
        try {
            BatchRunRow r = payBatch.dailyCheck();
            Map<String, Long> c = checks(r);
            assertThat(c.get("APPROVED_TRANSACTION")).isEqualTo(1L);
            assertThat(c.get("TRANSFER_METHOD")).isEqualTo(1L);
            assertThat(c.get("CANCEL_REASON_BASIS")).isEqualTo(1L);
            assertThat(jdbc.queryForMap("SELECT MANUAL_CHECK_REQUIRED_YN Y, MANUAL_CHECK_REASON_CD R FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID = 2"))
                    .containsEntry("Y", "Y").containsEntry("R", "OTHER");
            assertThat(jdbc.queryForMap("SELECT MANUAL_CHECK_REQUIRED_YN Y, REFUND_MANUAL_CHECK_REASON_CD R FROM PAY_PAYMENT_REFUND_DETAIL WHERE PAYMENT_REFUND_ID = 1"))
                    .containsEntry("Y", "Y").containsEntry("R", "OTHER");
            assertThat(jdbc.queryForObject("SELECT MANUAL_CHECK_REQUIRED_YN FROM PAY_PAYMENT_REFUND_DETAIL WHERE PAYMENT_REFUND_ID = 3", String.class)).isEqualTo("N");
        } finally {
            jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET PG_APPROVAL_TRANSACTION_NO = ?, MANUAL_CHECK_REQUIRED_YN = 'N', MANUAL_CHECK_REASON_CD = NULL,"
                    + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE PAYMENT_ID = 2",
                    pp.get("PG_APPROVAL_TRANSACTION_NO"), pp.get("UPDATED_BY_TYPE_CD"), pp.get("UPDATED_BY"), pp.get("UPDATED_AT"));
            jdbc.update("UPDATE PAY_PAYMENT_REFUND_DETAIL SET TRANSFER_REFERENCE_NO = NULL, TRANSFER_STARTED_AT = NULL, MANUAL_CHECK_REQUIRED_YN = 'N',"
                    + " REFUND_MANUAL_CHECK_REASON_CD = NULL, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE PAYMENT_REFUND_ID = 1",
                    cd.get("UPDATED_BY_TYPE_CD"), cd.get("UPDATED_BY"), cd.get("UPDATED_AT"));
            jdbc.update("UPDATE PAY_PAYMENT_REFUND SET REFUND_EXECUTION_REASON_CD = 'OUT_OF_STOCK_REFUND' WHERE PAYMENT_REFUND_ID = 3");
        }
    }

    @Test
    @DisplayName("재고 대사: 피킹 결품 실사 조정이 기준을 넘으면 그 재고 예외 처리 내용에 사후 확인 문구를 한 번만 덧붙임 (IC-521 A)")
    void pickShortageOverThresholdMarked() {
        CASES.get("PICK_SHORTAGE_OVER_THRESHOLD").forEach(jdbc::update);
        try {
            BatchRunRow r = invBatch.recon();
            assertThat(checks(r).get(InventoryReconService.PICK_RULE)).isEqualTo(1L);
            invBatch.recon();
            String cn = jdbc.queryForObject("SELECT HANDLING_CN FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID = 9001", String.class);
            assertThat(cn).startsWith("결품 12개 / [매일 검증] 기준 초과 사후 확인 필요 (원장 9001, 수량 12, 기준 10)");
            assertThat(cn.split("사후 확인 필요", -1)).hasSize(2);
            assertThat(jdbc.queryForObject("SELECT ROW_VER FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID = 9001", Integer.class)).isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = 9001");
            jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID = 9001");
        }
    }

    // ---------------------------------------------------------------- 감시

    @Test
    @DisplayName("감시: 진행 없음 한도를 넘은 실행 15를 중단으로 끝내고 잠금을 풀고 멈춘 실행 알림, 같은 사유는 재알림 간격 안에 다시 알리지 않음")
    void monitorStalledAndRepeat() {
        long job = jobId("ORD_PAYMENT_EXPIRY");
        jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = '2026-12-05 10:10:00', LOCK_OWNER_INSTANCE_NM = 'dead', CURRENT_BATCH_RUN_ID = 15 WHERE BATCH_JOB_ID = ?", job);
        BatchRunRow r = monitor.monitor();
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        Map<String, Object> run = jdbc.queryForMap("SELECT BATCH_RUN_STATUS_CD S, ERROR_SUMMARY_CN E, ENDED_AT FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = 15");
        assertThat(run).containsEntry("S", "ABORTED").containsEntry("E", BatchRunner.ABORT_SUMMARY);
        assertThat(jdbc.queryForObject("SELECT CURRENT_BATCH_RUN_ID FROM SYS_BATCH_JOB WHERE BATCH_JOB_ID = ?", Long.class, job)).isNull();
        int to = alerts.recipients(job).size();
        assertThat(to).isPositive();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + job + ":STALLED_RUN:")).isEqualTo(to);
        assertThat(jdbc.queryForObject("SELECT LAST_ALERT_REASON_CD FROM SYS_BATCH_JOB WHERE BATCH_JOB_ID = ?", String.class, job)).isEqualTo("STALLED_RUN");
        long recon = jobId("INV_RECON");     // 11-23 이후 실행 없음 → 빠진 실행
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + recon + ":MISSED_RUN:")).isEqualTo(alerts.recipients(recon).size());
        clock.set(NOW.plusMinutes(5));
        monitor.monitor();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + recon + ":MISSED_RUN:")).isEqualTo(alerts.recipients(recon).size());
        clock.set(NOW.plusMinutes(61));
        monitor.monitor();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + recon + ":MISSED_RUN:")).isEqualTo(2L * alerts.recipients(recon).size());
    }

    @Test
    @DisplayName("감시: 연속 실패 3번이면 알림, 개인정보 파기 작업은 실패 1번이면 바로 알림 (BT-27 A), 기록 없는 작업은 빠진 실행을 보지 않음")
    void monitorConsecutiveFailure() {
        long price = jobId("PRD_PRICE_APPLY"), purge = jobId("MBR_PII_PURGE"), never = jobId("ORD_EXPIRED_ORDER_PURGE");   // INV_GRADE는 2차 (배치 BT-68 A)
        insertRun(price, "FAILED", NOW.minusMinutes(3));
        insertRun(price, "FAILED", NOW.minusMinutes(2));
        insertRun(purge, "FAILED", NOW.minusMinutes(10));
        monitor.monitor();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + price + ":CONSECUTIVE_FAILURE:")).isZero();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + purge + ":CONSECUTIVE_FAILURE:")).isEqualTo(alerts.recipients(purge).size());
        insertRun(price, "PARTIALLY_FAILED", NOW.minusMinutes(1));
        clock.set(NOW.plusMinutes(5));
        monitor.monitor();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + price + ":CONSECUTIVE_FAILURE:")).isEqualTo(alerts.recipients(price).size());
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + never + ":")).isZero();
    }

    @Test
    @DisplayName("실행기: 만료된 잠금을 넘겨받으면 앞 실행 중 행을 중단으로 끝내고 새 실행을 시작 (BT-17 A, IM-256 A)")
    void runnerAbortsExpiredRun() {
        long job = jobId(OrderDailyCheckService.JOB);
        long dead = insertRun(job, "RUNNING", NOW.minusHours(2));
        jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = 'dead', CURRENT_BATCH_RUN_ID = ? WHERE BATCH_JOB_ID = ?",
                NOW.minusHours(1), dead, job);
        BatchRunRow r = ordBatch.dailyCheck();
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForMap("SELECT BATCH_RUN_STATUS_CD S, ERROR_SUMMARY_CN E FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", dead))
                .containsEntry("S", "ABORTED").containsEntry("E", BatchRunner.ABORT_SUMMARY);
    }

    private int lockMinutes(String jobCd) {
        return jdbc.queryForObject("SELECT EXECUTION_LIMIT_MINUTE_CNT FROM SYS_BATCH_JOB WHERE JOB_CD = ?", Integer.class, jobCd);
    }

    @Test
    @DisplayName("실행기: 진행을 적을 때 잠금 만료도 늘어, 한도를 넘겨 도는 멀쩡한 실행을 다음 실행이 넘겨받지 못한다 (BT-3 A, BT-8 A, STB-83)")
    void progressExtendsLock() {
        String jobCd = "PAY_MONITOR";
        int limit = stallMinutes(jobCd);
        assertThat(limit * 3 - 1).as("세 번째 대상이면 시작한 때의 잠금은 지났다").isGreaterThan(lockMinutes(jobCd));
        List<Integer> done = new ArrayList<>();
        BatchRunRow r = runner.run(jobCd, ctx -> ctx.each(List.of(1, 2, 3), String::valueOf, i -> {
            clock.set(LocalDateTime.now(clock).plusMinutes(limit).minusSeconds(5));
            if (i == 3) assertThat(runner.run(jobCd, c -> done.add(99))).as("시작한 때부터는 한도를 넘었다").isNull();
            done.add(i);
            return BatchRunner.Outcome.SUCCESS;
        }));
        assertThat(done).containsExactly(1, 2, 3);
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForMap("SELECT CURRENT_BATCH_RUN_ID R, LOCK_EXPIRES_AT L FROM SYS_BATCH_JOB WHERE JOB_CD = ?", jobCd)).containsEntry("R", null).containsEntry("L", null);
    }

    private int stallMinutes(String jobCd) {
        return jdbc.queryForObject("SELECT NO_PROGRESS_LIMIT_MINUTE_CNT FROM SYS_BATCH_JOB WHERE JOB_CD = ?", Integer.class, jobCd);
    }

    @Test
    @DisplayName("실행기: 진행을 적은 뒤의 잠금은 지금 + 진행 없음 한도다. 한도 안에는 다음 실행이 넘겨받지 못하고, 1초라도 넘으면 실행 한도 전이어도 넘겨받는다 (STB-90)")
    void lockAfterProgressIsStallLimit() {
        String jobCd = "PAY_MONITOR";
        int stall = stallMinutes(jobCd);
        jdbc.update("UPDATE SYS_BATCH_JOB SET EXECUTION_LIMIT_MINUTE_CNT = 60 WHERE JOB_CD = ?", jobCd);   // 실행 한도로 늘렸다면 1시간 뒤까지 막힌다
        List<String> done = new ArrayList<>();
        try {
            BatchRunRow old = runner.run(jobCd, ctx -> {
                LocalDateTime start = LocalDateTime.now(clock);
                assertThat(expires(jobCd)).as("시작할 때는 실행 한도").isEqualTo(start.plusMinutes(60));
                clock.set(start.plusSeconds(30));
                ctx.progress();
                assertThat(expires(jobCd)).as("진행을 적은 뒤").isEqualTo(start.plusSeconds(30).plusMinutes(stall));
                clock.set(start.plusSeconds(30).plusMinutes(stall));
                assertThat(runner.run(jobCd, c -> done.add("한도 안"))).isNull();
                clock.set(start.plusSeconds(31).plusMinutes(stall));
                assertThat(runner.run(jobCd, c -> done.add("한도 밖")).batchRunStatusCd).isEqualTo("SUCCEEDED");
            });
            assertThat(done).containsExactly("한도 밖");
            assertThat(status(old.batchRunId)).as("넘겨받을 때 앞 실행을 중단으로 적는다").isEqualTo("ABORTED");
        } finally {
            jdbc.update("UPDATE SYS_BATCH_JOB SET EXECUTION_LIMIT_MINUTE_CNT = 5 WHERE JOB_CD = ?", jobCd);
        }
    }

    private LocalDateTime expires(String jobCd) {
        return jdbc.queryForObject("SELECT LOCK_EXPIRES_AT FROM SYS_BATCH_JOB WHERE JOB_CD = ?", LocalDateTime.class, jobCd);
    }

    @Test
    @DisplayName("실행기: 진행을 적지 못한 채 한도가 지나 다른 실행이 넘겨받았으면, 앞 실행은 새 잠금을 늘리거나 풀지 않고 남은 대상을 시작하지 않는다 (STB-83)")
    void lostLockStops() {
        String jobCd = "PAY_MONITOR";
        int limit = lockMinutes(jobCd);
        List<String> done = new ArrayList<>();
        List<Map<String, Object>> during = new ArrayList<>();
        BatchRunRow old = runner.run(jobCd, ctx -> ctx.each(List.of(1, 2), String::valueOf, i -> {
            done.add("앞" + i);
            clock.set(LocalDateTime.now(clock).plusMinutes(limit + 1));
            BatchRunRow next = runner.run(jobCd, c -> {
                ctx.progress();
                during.add(jdbc.queryForMap("SELECT CURRENT_BATCH_RUN_ID R, LOCK_EXPIRES_AT L FROM SYS_BATCH_JOB WHERE JOB_CD = ?", jobCd));
                assertThat(((Number) during.getFirst().get("R")).longValue()).isEqualTo(c.runId());
                done.add("뒤");
            });
            assertThat(next.batchRunStatusCd).isEqualTo("SUCCEEDED");
            return BatchRunner.Outcome.SUCCESS;
        }));
        assertThat(done).containsExactly("앞1", "뒤");
        assertThat(during.getFirst().get("L")).isNotNull();
        assertThat(old.batchRunStatusCd).isEqualTo("ABORTED");
        assertThat(status(old.batchRunId)).isEqualTo("ABORTED");
    }

    @Test
    @DisplayName("동시성: 감시 두 개를 동시에 돌려도 실행 15는 한 번만 중단되고 같은 사유 알림은 받는 사람마다 1건")
    void concurrentMonitors() throws Exception {
        long job = jobId("ORD_PAYMENT_EXPIRY");
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            Future<BatchRunRow> a = ex.submit(() -> { go.await(); return monitor.monitor(); });
            Future<BatchRunRow> b = ex.submit(() -> { go.await(); return monitor.monitor(); });
            go.countDown();
            a.get(60, TimeUnit.SECONDS);
            b.get(60, TimeUnit.SECONDS);
        } finally {
            ex.shutdownNow();
        }
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + job + ":STALLED_RUN:")).isEqualTo(alerts.recipients(job).size());
        assertThat(jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = 15", String.class)).isEqualTo("ABORTED");
    }

    // ---------------------------------------------------------------- 검증을 따로 돌릴 때 (STB-56)

    @Autowired BatchRunner runner;
    @Autowired DailyChecks dailyChecks;

    /** 규칙마다 work를 부르는 검증. 돌려준 수가 위반 수다 */
    private BatchRunRow check(List<String> rules, ToLongFunction<String> work) {
        return runner.runCheck(OrderDailyCheckService.JOB, ctx -> dailyChecks.run(ctx, OrderDailyCheckService.JOB, "시험", rules, work, (r, max) -> List.of("X:" + r), null));
    }

    private String status(long runId) { return jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, runId); }

    private long running() { return jdbc.queryForObject("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = ?", Long.class, jobId(OrderDailyCheckService.JOB)); }

    @Test
    @DisplayName("검증 분리: 규칙마다 진행을 적어 27분 걸리는 멀쩡한 검증을 감시가 중단으로 적지 않는다. 그동안 차례를 기다리는 다른 검증은 빠진 실행이 아니고, 도는 검증이 없으면 알린다")
    void longCheckIsNotAborted() {
        long recon = jobId("INV_RECON");
        BatchRunRow r = check(List.of("A", "B", "C"), rule -> {
            clock.set(LocalDateTime.now(clock).plusMinutes(9));
            monitor.monitor();
            assertThat(status(running())).as(rule).isEqualTo("RUNNING");
            return 0;
        });
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + recon + ":MISSED_RUN:")).as("검증이 도는 동안").isZero();
        monitor.monitor();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + recon + ":MISSED_RUN:")).isEqualTo(alerts.recipients(recon).size());
    }

    @Test
    @DisplayName("검증 분리: 한 규칙에서 10분 넘게 멈춘 검증은 감시가 중단으로 적고, 그 실행은 남은 규칙을 시작하지 않는다. 이미 찾은 위반은 알린다")
    void stuckCheckStopsItself() {
        List<String> ran = new ArrayList<>();
        BatchRunRow r = check(List.of("A", "B", "C"), rule -> {
            ran.add(rule);
            if (!rule.equals("B")) return 1;
            clock.set(LocalDateTime.now(clock).plusMinutes(11));
            monitor.monitor();
            return 0;
        });
        assertThat(status(r.batchRunId)).isEqualTo("ABORTED");
        assertThat(ran).containsExactly("A", "B");
        assertThat(states(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId)))
                .as("중단으로 적힌 뒤에도 앞에서 찾은 위반이 남는다").isEqualTo(Map.of("A", "VIOLATED", "B", "UNVERIFIED", "C", "UNVERIFIED"));
        long job = jobId(OrderDailyCheckService.JOB);
        assertThat(jdbc.queryForObject("SELECT CURRENT_BATCH_RUN_ID FROM SYS_BATCH_JOB WHERE BATCH_JOB_ID = ?", Long.class, job)).isNull();
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + job + ":CHECK_VIOLATION:" + r.batchRunId + ":")).isEqualTo(alerts.recipients(job).size());
    }

    @Test
    @DisplayName("검증 분리: 제한 시간 50분이 지나거나 앱을 끄는 중이면 남은 규칙을 시작하지 않고 실패로 끝내며 그때까지의 결과를 남긴다. 업무 작업은 끝까지 돈다")
    void checkLimitAndClosing() {
        List<String> ran = new ArrayList<>();
        BatchRunRow r = check(List.of("A", "B", "C"), rule -> { ran.add(rule); clock.set(LocalDateTime.now(clock).plusMinutes(30)); return 1; });
        assertThat(ran).containsExactly("A", "B");
        assertThat(status(r.batchRunId)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT ERROR_SUMMARY_CN FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId)).isEqualTo(BatchRunner.CHECK_LIMIT);
        assertThat(checks(r)).containsOnlyKeys("A", "B");
        assertThat(states(r)).isEqualTo(Map.of("A", "VIOLATED", "B", "VIOLATED", "C", "UNVERIFIED"));

        clock.set(NOW.plusDays(1));
        ran.clear();
        try {
            r = check(List.of("A", "B"), rule -> { ran.add(rule); runner.closing(null); return 0; });
            assertThat(ran).containsExactly("A");
            assertThat(status(r.batchRunId)).isEqualTo("FAILED");
            assertThat(r.errorSummaryCn).isEqualTo(BatchRunner.CHECK_CLOSING);
            List<Integer> done = new ArrayList<>();
            r = runner.run("PAY_MONITOR", ctx -> ctx.each(List.of(1, 2), String::valueOf, i -> { done.add(i); return BatchRunner.Outcome.SUCCESS; }));
            assertThat(done).containsExactly(1, 2);
            assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(runner, "closing", false);
        }
    }

    @Test
    @DisplayName("미검증: 오류가 난 규칙은 통과가 아니라 미검증이고 실행은 일부 실패다. 위반을 센 뒤 표본에서 오류가 나도 위반 수는 남는다. 도는 동안에도 DB에 그때까지의 상태가 있다")
    void unverified() {
        BatchRunRow r = runner.runCheck(OrderDailyCheckService.JOB, ctx -> dailyChecks.run(ctx, OrderDailyCheckService.JOB, "시험", List.of("A", "B", "C", "D"), rule -> {
            if (rule.equals("B")) throw new IllegalStateException("늦음");
            if (rule.equals("D")) assertThat(states(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, running())))
                    .isEqualTo(Map.of("A", "PASSED", "B", "UNVERIFIED", "C", "VIOLATED", "D", "UNVERIFIED"));
            return rule.equals("C") ? 3 : 0;
        }, (rule, max) -> { throw new IllegalStateException("표본 오류"); }, null));
        assertThat(r.batchRunStatusCd).isEqualTo("PARTIALLY_FAILED");
        assertThat(states(r)).isEqualTo(Map.of("A", "PASSED", "B", "UNVERIFIED", "C", "VIOLATED", "D", "PASSED"));
        assertThat(checks(r)).containsEntry("C", 3L).doesNotContainKey("B");
        assertThat(r.resultSummaryJson).contains("\"rules_unverified\":1").contains("\"error\":\"IllegalStateException\"");
    }

    @Test
    @DisplayName("미검증: 진행을 적는 UPDATE가 오류를 내면 실행은 실패로 닫히고, 그때까지 본 규칙의 상태와 위반은 남고 알림도 나간다")
    void progressFailure(@Autowired BatchMapper real, @Autowired BatchPolicy props) {
        int[] n = new int[1];
        BatchMapper broken = (BatchMapper) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{BatchMapper.class}, (p, m, a) -> {
            if (m.getName().equals("updateProgress") && ++n[0] == 3) throw new org.springframework.dao.QueryTimeoutException("잠금 대기");
            try { return m.invoke(real, a); } catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
        });
        BatchRunRow r = new BatchRunner(broken, tm, clock, props).runCheck(OrderDailyCheckService.JOB,
                ctx -> dailyChecks.run(ctx, OrderDailyCheckService.JOB, "시험", List.of("A", "B", "C"), rule -> rule.equals("A") ? 2 : 0, (rule, max) -> List.of("X:1"), null));
        assertThat(status(r.batchRunId)).isEqualTo("FAILED");
        assertThat(states(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, r.batchRunId)))
                .isEqualTo(Map.of("A", "VIOLATED", "B", "PASSED", "C", "UNVERIFIED"));
        long job = jobId(OrderDailyCheckService.JOB);
        assertThat(sends("SYS_BATCH_MONITOR_ALERT:" + job + ":CHECK_VIOLATION:" + r.batchRunId + ":")).isEqualTo(alerts.recipients(job).size());
        assertThat(jdbc.queryForObject("SELECT CURRENT_BATCH_RUN_ID FROM SYS_BATCH_JOB WHERE BATCH_JOB_ID = ?", Long.class, job)).as("잠금을 풀었다").isNull();
    }

    @Test
    @DisplayName("동시성: 결제 검증의 예외 표시는 행마다 커밋해, 같은 두 결제를 거꾸로 잠그는 처리와 교착하지 않는다")
    void flagDoesNotDeadlock() throws Exception {
        List<Map<String, Object>> two = jdbc.queryForList("SELECT pp.PAYMENT_ID, pp.PG_APPROVAL_TRANSACTION_NO, pp.MANUAL_CHECK_REASON_CD, pp.UPDATED_BY_TYPE_CD, pp.UPDATED_BY, pp.UPDATED_AT FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING pp USING (PAYMENT_ID)"
                + " WHERE p.PAYMENT_STATUS_CD = 'APPROVED' AND pp.PG_APPROVAL_TRANSACTION_NO IS NOT NULL AND pp.MANUAL_CHECK_REQUIRED_YN = 'N' ORDER BY CONCAT('PAY_PAYMENT:', p.PAYMENT_ID) LIMIT 2");
        long first = (Long) two.get(0).get("PAYMENT_ID"), second = (Long) two.get(1).get("PAYMENT_ID");
        ExecutorService ex = Executors.newSingleThreadExecutor();
        try {
            for (Map<String, Object> m : two) jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET PG_APPROVAL_TRANSACTION_NO = NULL WHERE PAYMENT_ID = ?", m.get("PAYMENT_ID"));
            Future<?>[] run = new Future[1];
            new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(s -> {
                jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID = ? FOR UPDATE", Long.class, second);
                run[0] = ex.submit(() -> payBatch.dailyCheck());
                String flagged = "N";   // 앞 결제의 표시가 커밋되어 보일 때까지. 한 트랜잭션이면 끝까지 보이지 않는다
                for (int i = 0; i < 100 && flagged.equals("N"); i++) {
                    try { Thread.sleep(100); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                    flagged = jdbc.queryForObject("SELECT MANUAL_CHECK_REQUIRED_YN FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID = ?", String.class, first);
                }
                assertThat(flagged).isEqualTo("Y");
                jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET UPDATED_AT = UPDATED_AT WHERE PAYMENT_ID = ?", first);
            });
            BatchRunRow r = (BatchRunRow) run[0].get(60, TimeUnit.SECONDS);
            assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(checks(r)).containsEntry("APPROVED_TRANSACTION", 2L);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (?, ?) AND MANUAL_CHECK_REQUIRED_YN = 'Y'", Integer.class, first, second)).isEqualTo(2);
        } finally {
            ex.shutdownNow();
            for (Map<String, Object> m : two)
                jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET PG_APPROVAL_TRANSACTION_NO = ?, MANUAL_CHECK_REQUIRED_YN = 'N', MANUAL_CHECK_REASON_CD = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE PAYMENT_ID = ?",
                        m.get("PG_APPROVAL_TRANSACTION_NO"), m.get("MANUAL_CHECK_REASON_CD"), m.get("UPDATED_BY_TYPE_CD"), m.get("UPDATED_BY"), m.get("UPDATED_AT"), m.get("PAYMENT_ID"));
        }
    }

    // ---------------------------------------------------------------- 도우미

    @Autowired BatchAlerts alerts;

    private long jobId(String cd) {
        return jdbc.queryForObject("SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = ?", Long.class, cd);
    }

    private long sends(String keyPrefix) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? AND SEND_KEY_VAL LIKE ?",
                Long.class, maxSend, keyPrefix + "%");
    }

    @Test
    @DisplayName("자동 재시도 (BT-15 A, IM-897 A): 재시도 횟수 1·간격 15분인 작업이 실패하면 간격이 지난 뒤 감시가 관리자 없는 재실행(차수 2)을 한 번, 차수가 횟수를 넘으면 더 하지 않음")
    void autoRetry() throws Exception {
        long job = jobId("PAY_MONITOR");
        Map<String, Object> saved = jdbc.queryForMap("SELECT AUTO_RETRY_CNT, AUTO_RETRY_INTERVAL_MINUTE_CNT FROM SYS_BATCH_JOB WHERE BATCH_JOB_ID = ?", job);
        try {
            jdbc.update("UPDATE SYS_BATCH_JOB SET AUTO_RETRY_CNT = 1, AUTO_RETRY_INTERVAL_MINUTE_CNT = 15 WHERE BATCH_JOB_ID = ?", job);
            long failed = insertRun(job, "FAILED", NOW.minusMinutes(10));   // 끝난 지 9분 30초: 아직 간격 전
            monitor.monitor();
            Thread.sleep(500);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE RERUN_OF_BATCH_RUN_ID = ?", Integer.class, failed)).isZero();
            clock.set(NOW.plusMinutes(6));
            monitor.monitor();
            Map<String, Object> retry = null;
            for (int i = 0; i < 100 && retry == null; i++) {
                List<Map<String, Object>> r = jdbc.queryForList("SELECT EXECUTION_TRIGGER_CD, EXECUTED_BY_ADMIN_USER_ID, ATTEMPT_SN, BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN"
                        + " WHERE RERUN_OF_BATCH_RUN_ID = ? AND BATCH_RUN_STATUS_CD <> 'RUNNING'", failed);
                if (!r.isEmpty()) retry = r.getFirst(); else Thread.sleep(100);
            }
            assertThat(retry).isNotNull().containsEntry("EXECUTION_TRIGGER_CD", "RERUN").containsEntry("EXECUTED_BY_ADMIN_USER_ID", null).containsEntry("ATTEMPT_SN", 2);
            jdbc.update("UPDATE SYS_BATCH_RUN SET BATCH_RUN_STATUS_CD = 'FAILED' WHERE RERUN_OF_BATCH_RUN_ID = ?", failed);   // 재시도도 실패했다고 보고
            clock.set(NOW.plusMinutes(40));
            monitor.monitor();
            Thread.sleep(500);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = ? AND ATTEMPT_SN >= 3", Integer.class, job)).isZero();
        } finally {
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_JOB_ID = ? AND RERUN_OF_BATCH_RUN_ID IS NOT NULL AND BATCH_RUN_ID > ? ORDER BY BATCH_RUN_ID DESC", job, maxRun);
            jdbc.update("UPDATE SYS_BATCH_JOB SET AUTO_RETRY_CNT = ?, AUTO_RETRY_INTERVAL_MINUTE_CNT = ? WHERE BATCH_JOB_ID = ?",
                    saved.get("AUTO_RETRY_CNT"), saved.get("AUTO_RETRY_INTERVAL_MINUTE_CNT"), job);
        }
    }

    private long insertRun(long job, String status, LocalDateTime started) {
        boolean running = status.equals("RUNNING");
        jdbc.update("INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, ENDED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, ATTEMPT_SN,"
                + " ONCE_PER_BASE_DATE_YN, TARGET_CNT, SUCCESS_CNT, FAILURE_CNT, SKIP_CNT, EXECUTION_SERVER_NM, APPLICATION_VER, LOG_TRACE_KEY_VAL,"
                + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, ?, ?, ?, 'SCHEDULED', 1, 'N', 1, 0, ?, 0, 'test', 'test', 'batch-test', 'BATCH', 'test', ?)",
                job, status, started, running ? null : started.plusSeconds(30), started, running ? 0 : 1, started);
        return jdbc.queryForObject("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN", Long.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> checks(BatchRunRow run) {
        Map<String, Object> m = JSON.readValue(run.resultSummaryJson, Map.class);
        Map<String, Long> out = new LinkedHashMap<>();
        for (Map<String, Object> c : (List<Map<String, Object>>) m.get("checks"))
            if (c.containsKey("violations")) out.put((String) c.get("rule"), ((Number) c.get("violations")).longValue());
        return out;
    }

    private static Map<String, String> states(BatchRunRow run) { return states(run.resultSummaryJson); }

    @SuppressWarnings("unchecked")
    private static Map<String, String> states(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map<String, Object> c : (List<Map<String, Object>>) JSON.readValue(json, Map.class).get("checks")) out.put((String) c.get("rule"), (String) c.get("status"));
        return out;
    }
}
