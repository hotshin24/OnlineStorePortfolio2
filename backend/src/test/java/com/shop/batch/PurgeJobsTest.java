package com.shop.batch;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 1차 정리 작업 V26 (구현 IM-607 A·IM-608 A·IM-610 A, 재고 BT-76 A, 회원 BT-78 A)와 V14의 동의 행·분리 보관 단계 (C-305 C, SY-80 A): 작업마다 지울 행과 남길 행의 경계.
 * 프로시저가 안에서 커밋하므로, 시작 전에 건드리는 테이블을 통째로 복사해 두고 끝나면 되돌린다. 날짜는 DB의 CURDATE() 기준 상대 값.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class PurgeJobsTest {

    static final List<String> TABLES = List.of("ORD_ORDER", "ORD_ORDER_DETAIL", "ORD_MEMBER_ORDER_DETAIL", "ORD_ORDER_ITEM", "ORD_ORDER_ITEM_DETAIL",
            "ORD_ORDER_ITEM_STATUS_HIST", "ORD_ORDER_RECORD", "PAY_PAYMENT", "PAY_PAYMENT_PROCESSING", "PAY_PAYMENT_METHOD_DETAIL", "PAY_PAYMENT_REFUND",
            "PAY_PAYMENT_REFUND_DETAIL", "PAY_REFUND_REQUEST", "PAY_PG_WEBHOOK_INBOX", "DLV_SHIPMENT_REQUEST", "DLV_SHIPMENT_REQUEST_ITEM", "DLV_SHIPMENT",
            "DLV_SHIPMENT_WAYBILL", "DLV_SHIPMENT_WAYBILL_ITEM", "DLV_SHIPMENT_STATUS_HIST", "INV_STOCK_COMMITMENT", "INV_STOCK_COMMITMENT_EVENT", "INV_STOCK_LEDGER", "INV_STOCK_EXCEPTION",
            "INV_RECONCILIATION_RUN", "INV_INBOUND_PLAN", "SYS_STATUS_HIST", "SYS_NOTIFICATION_SEND",
            "PAY_PAYMENT_SUPPLEMENT", "PAY_CASH_RECEIPT", "MBR_MEMBER", "MBR_CONSENT", "MBR_DEVICE_SESSION", "SYS_PII_ARCHIVE", "SYS_VERIFICATION_CODE",
            "SYS_RETIRED_KEY", "SYS_BATCH_RUN", "SYS_BATCH_JOB");

    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void copy() {
        for (String t : TABLES) {
            jdbc.execute("DROP TABLE IF EXISTS ZZ_" + t);
            jdbc.execute("CREATE TABLE ZZ_" + t + " AS SELECT * FROM " + t);
        }
    }

    @AfterEach
    void restore() {
        jdbc.execute((ConnectionCallback<Void>) c -> {
            try (Statement s = c.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
                try {
                    for (String t : TABLES) {
                        String cols;
                        try (var rs = s.executeQuery("SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION) FROM information_schema.COLUMNS"
                                + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '" + t + "' AND EXTRA NOT IN ('VIRTUAL GENERATED', 'STORED GENERATED')")) {
                            rs.next();
                            cols = rs.getString(1);
                        }
                        s.execute("DELETE FROM " + t);
                        s.execute("INSERT INTO " + t + " (" + cols + ") SELECT " + cols + " FROM ZZ_" + t);
                        s.execute("DROP TABLE ZZ_" + t);
                    }
                } finally {
                    s.execute("SET FOREIGN_KEY_CHECKS = 1");
                }
            }
            return null;
        });
    }

    private String run(String job) {
        // 기준 일자마다 한 번만 도는 작업 (BT-14 A): 같은 테스트 안에서 다시 돌릴 수 있게 앞 실행을 지운다
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = ? AND r.BASE_DT = CURDATE()", job);
        jdbc.execute("CALL " + job + "_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> r = jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE j.JOB_CD = ? ORDER BY r.BATCH_RUN_ID DESC LIMIT 1", job);
        assertThat(r.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(r.get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
        return String.valueOf(r.get("RESULT_SUMMARY_JSON"));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    @DisplayName("요청 IP: 주문 3개월·결제 6개월이 된 날은 남기고 다음 날 지움, 처리 기록의 IP·기기 값도 (IM-607 A)")
    void requestIp() {
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET ORDER_REQUEST_IP = '10.0.0.1' WHERE ORDER_ID IN (1, 2)");
        jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = CURDATE() - INTERVAL 3 MONTH - INTERVAL 1 SECOND WHERE ORDER_ID = 1");
        jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = CURDATE() - INTERVAL 3 MONTH WHERE ORDER_ID = 2");
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_REQUEST_IP = '10.0.0.2', CREATED_AT = CURDATE() - INTERVAL 6 MONTH");
        long old = jdbc.queryForObject("SELECT MIN(PAYMENT_ID) FROM PAY_PAYMENT", Long.class);
        jdbc.update("UPDATE PAY_PAYMENT SET CREATED_AT = CURDATE() - INTERVAL 6 MONTH - INTERVAL 1 SECOND WHERE PAYMENT_ID = ?", old);
        long rec = jdbc.queryForObject("SELECT MIN(ORDER_RECORD_ID) FROM ORD_ORDER_RECORD WHERE REQUEST_CHANNEL_CD IS NOT NULL", Long.class);
        jdbc.update("UPDATE ORD_ORDER_RECORD SET REQUEST_CHANNEL_CD = 'CUSTOMER_SCREEN', REQUEST_IP = '10.0.0.3', REQUEST_DEVICE_IDENTIFIER_VAL = 'dev',"
                + " CREATED_AT = CURDATE() - INTERVAL 4 MONTH WHERE ORDER_RECORD_ID = ?", rec);

        String s = run("ORD_REQUEST_IP_PURGE");
        assertThat(s).contains("\"payments\": 1").contains("\"orderRecords\": 1");
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID = 1 AND ORDER_REQUEST_IP IS NULL")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID = 2 AND ORDER_REQUEST_IP IS NOT NULL")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM PAY_PAYMENT WHERE PAYMENT_REQUEST_IP IS NULL")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_RECORD WHERE ORDER_RECORD_ID = ? AND REQUEST_IP IS NULL AND REQUEST_DEVICE_IDENTIFIER_VAL IS NULL", rec)).isEqualTo(1);
    }

    @Test
    @DisplayName("웹훅 수신함: 1년이 지나고 처리가 끝난 행만 지우고 미처리 행은 남겨 건수를 적음 (PYC-152 A)")
    void webhookInbox() {
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET RECEIVED_AT = CURDATE() - INTERVAL 12 MONTH - INTERVAL 1 SECOND WHERE PG_WEBHOOK_INBOX_ID IN (1, 3)");
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET RECEIVED_AT = CURDATE() - INTERVAL 12 MONTH WHERE PG_WEBHOOK_INBOX_ID IN (2, 4)");
        assertThat(run("PAY_WEBHOOK_INBOX_PURGE")).contains("\"deletedWebhooks\": 1").contains("\"keptUnprocessed\": 1");
        assertThat(jdbc.queryForList("SELECT PG_WEBHOOK_INBOX_ID FROM PAY_PG_WEBHOOK_INBOX ORDER BY 1", Long.class)).contains(2L, 3L, 4L).doesNotContain(1L);
    }

    @Test
    @DisplayName("취소된 출고 요청: 취소 + 5년이 지나고 운송장에 담긴 적 없는 요청만, 이력·요청 상품과 함께 (DC-173 A)")
    void canceledRequests() {
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET REQUESTED_AT = '2019-01-01', CANCELED_AT = CURDATE() - INTERVAL 5 YEAR WHERE SHIPMENT_REQUEST_ID = 5");
        assertThat(run("DLV_CANCELED_REQUEST_PURGE")).contains("\"deletedRequests\": 0");
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET CANCELED_AT = CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 SECOND WHERE SHIPMENT_REQUEST_ID = 5");
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET SHIPMENT_REQUEST_ITEM_ID = 7 WHERE SHIPMENT_WAYBILL_ID = 2 AND SHIPMENT_REQUEST_ITEM_ID = 4");   // 운송장에 담긴 적이 있으면 남김
        assertThat(run("DLV_CANCELED_REQUEST_PURGE")).contains("\"deletedRequests\": 0");
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET SHIPMENT_REQUEST_ITEM_ID = 4 WHERE SHIPMENT_WAYBILL_ID = 2 AND SHIPMENT_REQUEST_ITEM_ID = 7");
        assertThat(run("DLV_CANCELED_REQUEST_PURGE")).contains("\"deletedRequests\": 1");
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = 5")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = 5")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID IN (1, 2, 3, 4, 6)")).isEqualTo(5);
    }

    @Test
    @DisplayName("재고 확보: 확보 일시 + 5년이 지난 종결 확보만 이력과 함께, 진행 중이면 오래돼도 남김 (IC-403 A)")
    void commitments() {
        long withEvent = jdbc.queryForObject("SELECT MIN(e.STOCK_COMMITMENT_ID) FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c"
                + " ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.STOCK_COMMITMENT_STATUS_CD = 'CLOSED'", Long.class);
        long edge = jdbc.queryForObject("SELECT MIN(STOCK_COMMITMENT_ID) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_STATUS_CD = 'CLOSED' AND STOCK_COMMITMENT_ID <> ?", Long.class, withEvent);
        long open = jdbc.queryForObject("SELECT MIN(STOCK_COMMITMENT_ID) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED'", Long.class);
        jdbc.update("UPDATE INV_STOCK_COMMITMENT SET COMMITTED_AT = CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 SECOND WHERE STOCK_COMMITMENT_ID IN (?, ?)", withEvent, open);
        jdbc.update("UPDATE INV_STOCK_COMMITMENT SET COMMITTED_AT = CURDATE() - INTERVAL 5 YEAR WHERE STOCK_COMMITMENT_ID = ?", edge);
        assertThat(run("INV_COMMITMENT_PURGE")).contains("\"deletedCommitments\": 1").contains("\"keptOpen\": 1");
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID = ?", withEvent)).isZero();
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT_EVENT WHERE STOCK_COMMITMENT_ID = ?", withEvent)).isZero();
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID IN (?, ?)", edge, open)).isEqualTo(2);
    }

    @Test
    @DisplayName("재고 보관 정리 (BT-76 A): 재고 예외 1년·대사 실행 5년·입고 예정 5년이 지난 날만, 가리키는 행이 있으면 남기고, 예외 → 실행, 이월한 차수 → 받은 차수 순, 상태 이력도 함께")
    void inventoryRetention() {
        // 다른 행이 가리키지 않는 새 행으로: 대사 실행 3개, 그 실행을 가리키는 예외 2개, 이월로 이어진 입고 예정 2개와 기한 하루 전 1개
        long expired = reconRun("CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 DAY", "A"), edgeRun = reconRun("CURDATE() - INTERVAL 5 YEAR", "B"),
                heldRun = reconRun("CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 DAY", "C");
        long ex = exception(expired, "CURDATE() - INTERVAL 1 YEAR - INTERVAL 1 SECOND"), exEdge = exception(heldRun, "CURDATE() - INTERVAL 1 YEAR");
        long src = jdbc.queryForObject("SELECT MIN(ROLLED_TO_INBOUND_PLAN_ID) FROM INV_INBOUND_PLAN", Long.class);
        long from = jdbc.queryForObject("SELECT INBOUND_PLAN_ID FROM INV_INBOUND_PLAN WHERE ROLLED_TO_INBOUND_PLAN_ID = ?", Long.class, src);
        String close = "UPDATE INV_INBOUND_PLAN SET INBOUND_PLAN_STATUS_CD = 'CANCELED', INBOUND_PLAN_CLOSE_REASON_CD = 'PLAN_REVOKED', CLOSED_AT = %s WHERE INBOUND_PLAN_ID = ?";

        // 원장이 가리키는 예외·입고 예정은 기한이 지나도 남는다 (1차에는 원장을 지우지 않음, IC-548 A)
        int ledgerEx = count("SELECT COUNT(DISTINCT STOCK_EXCEPTION_ID) FROM INV_STOCK_LEDGER WHERE STOCK_EXCEPTION_ID IS NOT NULL");
        jdbc.update("UPDATE INV_STOCK_EXCEPTION SET PROCESSED_AT = CURDATE() - INTERVAL 2 YEAR WHERE STOCK_EXCEPTION_STATUS_CD <> 'CHECKING' AND STOCK_EXCEPTION_ID NOT IN (?, ?)", ex, exEdge);
        int old = count("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_STATUS_CD <> 'CHECKING' AND PROCESSED_AT < CURDATE() - INTERVAL 1 YEAR");
        int keptEx = count("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION e WHERE STOCK_EXCEPTION_STATUS_CD <> 'CHECKING' AND EXISTS (SELECT 1 FROM INV_STOCK_LEDGER l WHERE l.STOCK_EXCEPTION_ID = e.STOCK_EXCEPTION_ID)");
        assertThat(ledgerEx).isPositive();

        // 이월로 이어진 두 차수를 가리키는 다른 행을 떼고 5년 전에 닫는다
        for (long id : new long[]{from, src}) {
            jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE INBOUND_PLAN_ID = ? ORDER BY STOCK_LEDGER_ID DESC", id);
            assertThat(count("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE INBOUND_PLAN_ID = ? OR INITIAL_INBOUND_PLAN_ID = ?", id, id)).isZero();
        }
        jdbc.update("UPDATE INV_INBOUND_PLAN SET QTY_SETTLED_AT = CURDATE() WHERE INBOUND_PLAN_ID = ?", from);
        jdbc.update("UPDATE INV_INBOUND_PLAN SET CLOSED_AT = CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 SECOND WHERE INBOUND_PLAN_ID = ?", from);
        jdbc.update(String.format(close, "CURDATE() - INTERVAL 5 YEAR"), src);
        jdbc.update("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('INV_INBOUND_PLAN', ?, 'PREORDER_SUSPENSION_REASON_CD', 'NONE', 'SUSPENDED', NOW(6), 'ADMIN', '7')", src);

        String s = run("INV_RETENTION_PURGE");
        assertThat(s).contains("\"deletedExceptions\": " + (old - keptEx)).contains("\"keptExceptions\": " + keptEx)
                .contains("\"deletedReconciliationRuns\": 1").contains("\"keptReconciliationRuns\": 1").contains("\"deletedInboundPlans\": 1").contains("\"deletedStatusHists\": 0");
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID = ?", ex)).isZero();
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID = ?", exEdge)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT RECONCILIATION_RUN_ID FROM INV_RECONCILIATION_RUN", Long.class)).contains(edgeRun, heldRun).doesNotContain(expired);
        assertThat(jdbc.queryForList("SELECT INBOUND_PLAN_ID FROM INV_INBOUND_PLAN", Long.class)).contains(src).doesNotContain(from);

        // 받은 차수도 하루가 더 지나면 상태 이력과 함께 지워진다
        jdbc.update("UPDATE INV_INBOUND_PLAN SET CLOSED_AT = CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 SECOND WHERE INBOUND_PLAN_ID = ?", src);
        assertThat(run("INV_RETENTION_PURGE")).contains("\"deletedInboundPlans\": 1").contains("\"deletedStatusHists\": 1");
        assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'INV_INBOUND_PLAN' AND TARGET_ROW_ID = ?", src)).isZero();
    }

    private long reconRun(String dt, String key) {
        jdbc.update("INSERT INTO INV_RECONCILIATION_RUN (RECONCILIATION_TYPE_CD, RECONCILIATION_TARGET_CD, RECONCILIATION_DT, RECONCILIATION_SCOPE_CD, RECONCILIATION_RUN_KEY_VAL,"
                + " RECONCILIATION_RUN_STATUS_CD, STARTED_AT, ENDED_AT, COMPARISON_RULE_VER, EXECUTION_TRIGGER_CD, BATCH_RUN_ID, FAILURE_REASON_CD, FAILURE_CN, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('INTERNAL_RECONCILIATION_COMMITMENT', 'STOCK', " + dt + ", 'ALL', ?, 'FAILED', NOW(6), NOW(6), 'T', 'SCHEDULED', 1, 'OTHER', 'test', 'BATCH', 'INV_RECON')", "TEST:" + key);
        return jdbc.queryForObject("SELECT MAX(RECONCILIATION_RUN_ID) FROM INV_RECONCILIATION_RUN", Long.class);
    }

    private long exception(long runId, String processedAt) {
        jdbc.update("INSERT INTO INV_STOCK_EXCEPTION (STOCK_EXCEPTION_TYPE_CD, STOCK_ID, STOCK_EXCEPTION_STATUS_CD, DETECTED_AT, FIRST_RECONCILIATION_RUN_ID, LAST_RECONCILIATION_RUN_ID,"
                + " RECONCILIATION_BUCKET_CD, RECONCILIATION_DT, FIRST_BOOK_QTY, FIRST_COMPARED_QTY, LAST_BOOK_QTY, LAST_COMPARED_QTY, PROCESSED_BY_ADMIN_USER_ID, PROCESSED_AT, HANDLING_CN, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('INTERNAL_RECONCILIATION_COMMITMENT', 2, 'NO_ADJUSTMENT', NOW(6), ?, ?, 'RESERVED', '2020-01-01', 1, 0, 1, 0, 21, " + processedAt + ", 'test', 'BATCH', 'INV_RECON')", runId, runId);
        return jdbc.queryForObject("SELECT MAX(STOCK_EXCEPTION_ID) FROM INV_STOCK_EXCEPTION", Long.class);
    }

    private long insertRun(String job, String startedAtExpr, Long rerunOf) {
        jdbc.update("INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, ENDED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, EXECUTED_BY_ADMIN_USER_ID,"
                + " RERUN_OF_BATCH_RUN_ID, ATTEMPT_SN, ONCE_PER_BASE_DATE_YN, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT BATCH_JOB_ID, 'FAILED', " + startedAtExpr + ", " + startedAtExpr + ", " + startedAtExpr + ", ?, ?, ?, ?, 'N', 'test', 'BATCH', JOB_CD FROM SYS_BATCH_JOB WHERE JOB_CD = ?",
                rerunOf == null ? "SCHEDULED" : "RERUN", rerunOf == null ? null : 1L, rerunOf, rerunOf == null ? 1 : 2, job);
        return jdbc.queryForObject("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN", Long.class);
    }

    @Test
    @DisplayName("배치 실행 이력: 일반 12개월, 개인정보 파기 작업 36개월, 지울 실행을 가리키는 재실행은 기한 전이어도 함께 (BT-23 A, BT-26 A)")
    void batchRuns() {
        long old = insertRun("PAY_DAILY_CHECK", "CURDATE() - INTERVAL 12 MONTH - INTERVAL 1 SECOND", null);
        long rerun = insertRun("PAY_DAILY_CHECK", "CURDATE() - INTERVAL 12 MONTH + INTERVAL 1 HOUR", old);
        long edge = insertRun("PAY_DAILY_CHECK", "CURDATE() - INTERVAL 12 MONTH", null);
        long pii = insertRun("ORD_PII_PURGE", "CURDATE() - INTERVAL 35 MONTH", null);
        long piiOld = insertRun("ORD_PII_PURGE", "CURDATE() - INTERVAL 36 MONTH - INTERVAL 1 SECOND", null);
        assertThat(run("BATCH_RUN_PURGE")).contains("\"deletedRuns\": 3");
        assertThat(jdbc.queryForList("SELECT BATCH_RUN_ID FROM SYS_BATCH_RUN", Long.class)).contains(edge, pii).doesNotContain(old, rerun, piiOld);
    }

    private void age(long orderId, String orderedAtExpr, boolean purged) {
        jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = " + orderedAtExpr + " WHERE ORDER_ID = ?", orderId);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_PURGED_AT = " + (purged ? "NOW(6)" : "NULL") + " WHERE ORDER_ID = ?", orderId);
    }

    private int orderRows(long orderId) {
        return count("SELECT (SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID = ?) + (SELECT COUNT(*) FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?)"
                + " + (SELECT COUNT(*) FROM PAY_PAYMENT WHERE ORDER_ID = ?) + (SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?)"
                + " + (SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?)", orderId, orderId, orderId, orderId, orderId);
    }

    @Test
    @DisplayName("주문 10년: 10년이 된 날은 남기고 다음 날 주문·결제·환불·출고 행을 함께 지우고 번호 3종을 보관, 개인정보 파기 전·알림이 가리키는 주문은 건너뜀 (IM-608 A)")
    void tenYears() {
        List<String> payNos = jdbc.queryForList("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = 7", String.class);
        List<String> cancelNos = jdbc.queryForList("SELECT c.CANCEL_NO FROM PAY_PAYMENT_REFUND c JOIN PAY_PAYMENT p ON p.PAYMENT_ID = c.PAYMENT_ID WHERE p.ORDER_ID = 7", String.class);
        String orderNo = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = 7", String.class);
        assertThat(cancelNos).isNotEmpty();
        // 송장을 재발번한 출고(새 운송장이 이전 운송장을 가리킴, IM-798 A)도 한 번에 지운다
        jdbc.update("INSERT INTO DLV_SHIPMENT_WAYBILL (SHIPMENT_ID, LABEL_ADDRESS_VER, TRACKING_NO, EXTERNAL_VENDOR_ID, COURIER_CUSTOMER_CD, SHIPMENT_WAYBILL_STATUS_CD, WAYBILL_ISSUED_AT,"
                + " BOX_SIZE_CD, REISSUED_FROM_SHIPMENT_WAYBILL_ID, ROW_VER, CREATED_BY_TYPE_CD, CREATED_BY) SELECT SHIPMENT_ID, LABEL_ADDRESS_VER, '699999999999', EXTERNAL_VENDOR_ID,"
                + " COURIER_CUSTOMER_CD, 'WAYBILL_CANCELED', WAYBILL_ISSUED_AT, BOX_SIZE_CD, SHIPMENT_WAYBILL_ID, 0, 'ADMIN', '7' FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = 4");
        // 현금영수증 발급 → 부분 취소 → 재발급이 서로를 가리켜도 한 번에 지운다 (PYC-224 A)
        long pay = jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = 7", Long.class);
        long issue = receipt(pay, "ISSUE", null, null);
        receipt(pay, "PARTIAL_CANCEL", issue, null);
        receipt(pay, "ISSUE", null, issue);
        age(7, "CURDATE() - INTERVAL 10 YEAR", true);
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 0");

        age(7, "CURDATE() - INTERVAL 10 YEAR - INTERVAL 1 SECOND", true);
        age(1, "CURDATE() - INTERVAL 11 YEAR", false);   // 개인정보 파기 전
        age(2, "CURDATE() - INTERVAL 11 YEAR", true);    // 알림 5·7·8이 가리킴
        int before = orderRows(1) + orderRows(2);
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 1").contains("\"deletedShipments\": 1")
                .contains("\"skippedReferencedOrders\": 1").contains("\"skippedPersonalInfoNotPurged\": 1");
        assertThat(orderRows(7)).isZero();
        assertThat(count("SELECT (SELECT COUNT(*) FROM PAY_CASH_RECEIPT WHERE PAYMENT_ID = ?) + (SELECT COUNT(*) FROM PAY_PAYMENT_SUPPLEMENT WHERE PAYMENT_ID = ?)", pay, pay)).isZero();
        assertThat(orderRows(1) + orderRows(2)).isEqualTo(before);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 4")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = 4")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = 4 OR SHIPMENT_REQUEST_ID = 6")).isZero();
        assertThat(count("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIREMENT_REASON_CD = 'RETENTION_EXPIRED' AND CREATED_BY = 'ORD_TEN_YEAR_PURGE'"))
                .isEqualTo(1 + payNos.size() + cancelNos.size());
        assertThat(count("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'ORDER_NO' AND RETIRED_KEY_VAL = ?", orderNo)).isEqualTo(1);
    }

    @Test
    @DisplayName("주문 10년, 합포장: 먼저 기한이 된 주문은 자기 줄만 지우고 출고·운송장은 묶인 주문까지 지울 때 지움 (IM-608 A)")
    void tenYearsMergedShipment() {
        // 주문 7의 줄 하나를 주문 1의 운송장 1로 옮겨 합포장을 만든다 (줄 9는 운송장 4에 남아 주문 7은 출고 1·4에 걸친다)
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET SHIPMENT_WAYBILL_ID = 1 WHERE SHIPMENT_WAYBILL_ID = 4 AND SHIPMENT_REQUEST_ITEM_ID = 8");
        long claim = jdbc.queryForObject("SELECT MIN(CLAIM_ID) FROM CLM_CLAIM WHERE ORDER_ID = 1", Long.class);
        String claimNo = jdbc.queryForObject("SELECT CLAIM_NO FROM CLM_CLAIM WHERE CLAIM_ID = ?", String.class, claim);
        jdbc.update("INSERT INTO CLM_CLAIM_STATUS_HIST (CLAIM_ID, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, OCCURRED_AT, CLAIM_ROW_VER, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, NULL, 'REQUESTED', 'REQUESTED', NOW(6), 99, 'SYSTEM', 'TEST')", claim);
        age(1, "CURDATE() - INTERVAL 11 YEAR", true);
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 1").contains("\"deletedShipments\": 0");
        assertThat(orderRows(1)).isZero();
        // 반품 신청(클레임)도 함께 지우고 번호는 재사용 금지로 남긴다 (클레임 CL-40 A·CL-107 A, 배치 BT-41 A)
        assertThat(claimNo).isNotNull();
        assertThat(count("SELECT (SELECT COUNT(*) FROM CLM_CLAIM WHERE CLAIM_NO = ?) + (SELECT COUNT(*) FROM CLM_CLAIM_ITEM WHERE CLAIM_ID = ?) + (SELECT COUNT(*) FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ID = ?)", claimNo, claim, claim)).isZero();
        assertThat(count("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'CLAIM_NO' AND RETIRED_KEY_VAL = ?", claimNo)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = 1", Long.class)).containsExactly(8L);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 1")).isEqualTo(1);
        assertThat(orderRows(7)).isPositive();

        age(7, "CURDATE() - INTERVAL 11 YEAR", true);
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 1").contains("\"deletedShipments\": 2");
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID IN (1, 4)")).isZero();
    }

    private long receipt(long paymentId, String action, Long original, Long previous) {
        jdbc.update("INSERT INTO PAY_CASH_RECEIPT (PAYMENT_ID, ORIGINAL_CASH_RECEIPT_ID, PREVIOUS_CASH_RECEIPT_ID, CASH_RECEIPT_ACTION_CD, CASH_RECEIPT_ISSUE_TYPE_CD,"
                + " CASH_RECEIPT_PROCESS_STATUS_CD, CASH_RECEIPT_ISSUE_ROUTE_CD, PG_CD, TOTAL_AMT, TAXABLE_SUPPLY_AMT, VAT_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, ?, 'SELF_ISSUED', 'REQUESTED', 'PG_AGENT', 'TOSS_PAYMENTS', 11000, 10000, 1000, 'SYSTEM', 'TEST')", paymentId, original, previous, action);
        return jdbc.queryForObject("SELECT MAX(CASH_RECEIPT_ID) FROM PAY_CASH_RECEIPT", Long.class);
    }

    private long device(String ident, String channel, String lastAccessed) {
        jdbc.update("INSERT INTO MBR_DEVICE_SESSION (DEVICE_SESSION_TYPE_CD, MEMBER_ID, DEVICE_IDENTIFIER_VAL, SALES_CHANNEL_CD, LAST_ACCESSED_AT, OS_NOTIFICATION_ALLOWED_YN, BIOMETRIC_REGISTERED_YN,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('DEVICE', 1, ?, ?, " + lastAccessed + ", 'N', 'N', 'MEMBER', '1')", ident, channel);
        return jdbc.queryForObject("SELECT MAX(DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION", Long.class);
    }

    private void token(long device, String family, int sn, String expires, String revoked) {
        jdbc.update("INSERT INTO MBR_DEVICE_SESSION (DEVICE_SESSION_TYPE_CD, MEMBER_ID, PARENT_DEVICE_SESSION_ID, PARENT_DEVICE_SESSION_TYPE_CD, REFRESH_TOKEN_HASH, REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL,"
                + " REFRESH_TOKEN_ISSUED_AT, REFRESH_TOKEN_EXPIRES_AT, REFRESH_TOKEN_REVOKED_AT, REFRESH_TOKEN_REVOCATION_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('REFRESH_TOKEN', 1, ?, 'DEVICE', UNHEX(SHA2(?, 256)), ?,"
                + " " + expires + " - INTERVAL 14 DAY, " + expires + ", " + revoked + ", " + (revoked.equals("NULL") ? "NULL" : "'LOGOUT'") + ", 'MEMBER', '1')",
                device, family + sn, family);
    }

    private int tokens(String family) {
        return count("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL = ?", family);
    }

    @Test
    @DisplayName("회원 보관 정리: 계열의 마지막 토큰이 끝난 지 30일이 지나면 계열째 지우고, 토큰이 남지 않은 웹 기기만 지움 (C-305 C, C-113 A, C-119 C)")
    void memberRetention() {
        String old = "NOW(6) - INTERVAL 31 DAY", recent = "NOW(6) - INTERVAL 29 DAY", longAgo = "NOW(6) - INTERVAL 90 DAY", future = "NOW(6) + INTERVAL 10 DAY";
        run("MBR_RETENTION_PURGE");   // 테스트 데이터의 오래된 기기·토큰을 먼저 정리해 아래 건수가 날짜에 따라 바뀌지 않게 한다
        long pc = device("zz-pc", "PC", longAgo), mobile = device("zz-mobile", "MOBILE_WEB", longAgo), app = device("zz-app", "APP", longAgo),
                live = device("zz-live", "PC", "NOW(6)"), fresh = device("zz-fresh", "PC", "NOW(6)");
        token(pc, "zz-expired", 1, longAgo, "NULL");
        token(pc, "zz-expired", 2, old, "NULL");
        token(app, "zz-app", 1, future, old);          // 만료 전에 폐기: 폐기 시각이 끝난 시각
        token(mobile, "zz-recent", 1, longAgo, "NULL");
        token(mobile, "zz-recent", 2, recent, "NULL");  // 마지막 토큰이 끝난 지 29일
        token(live, "zz-live", 1, longAgo, "NULL");     // 재발급으로 쓴 옛 토큰은 살아 있는 계열과 함께 남는다
        token(live, "zz-live", 2, future, "NULL");

        assertThat(run("MBR_RETENTION_PURGE")).contains("\"tokenFamilies\": 2").contains("\"tokens\": 3").contains("\"webDevices\": 1");
        assertThat(tokens("zz-expired") + tokens("zz-app")).isZero();
        assertThat(tokens("zz-recent")).isEqualTo(2);
        assertThat(tokens("zz-live")).isEqualTo(2);
        // 앱 기기와 방금 접속한 웹 기기(토큰이 아직 보이지 않음)는 남는다
        assertThat(jdbc.queryForList("SELECT DEVICE_IDENTIFIER_VAL FROM MBR_DEVICE_SESSION WHERE DEVICE_IDENTIFIER_VAL LIKE 'zz-%' ORDER BY 1", String.class))
                .containsExactly("zz-app", "zz-fresh", "zz-live", "zz-mobile");
        assertThat(fresh).isPositive();
        assertThat(run("MBR_RETENTION_PURGE")).contains("\"tokenFamilies\": 0").contains("\"webDevices\": 0");
    }

    @Test
    @DisplayName("동의 행: 탈퇴 확정 + 5년이 된 날은 남기고 다음 날 그 회원의 행만 지움, 주문이 가리키는 행은 남김 (C-305 C, 28-13 C)")
    void withdrawnConsents() {
        long member = jdbc.queryForObject("SELECT MIN(MEMBER_ID) FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN'", Long.class);
        jdbc.update("DELETE FROM MBR_CONSENT WHERE MEMBER_ID = ?", member);
        for (String item : List.of("TERMS_OF_SERVICE", "BODY_INFORMATION"))
            jdbc.update("INSERT INTO MBR_CONSENT (MEMBER_ID, CONSENT_ITEM_CD, CURRENT_YN, AGREED_YN, TERMS_VER, CONSENT_CHANGED_AT, CONSENT_PATH_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " VALUES (?, ?, 'N', 'Y', '2020.01', '2020-01-01', 'JOIN', 'MEMBER', '1')", member, item);
        int others = count("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID <> ?", member);
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT = CURDATE() - INTERVAL 6 YEAR, WITHDRAWAL_SCHEDULED_AT = CURDATE() - INTERVAL 6 YEAR + INTERVAL 7 DAY,"
                + " WITHDRAWN_AT = CURDATE() - INTERVAL 5 YEAR WHERE MEMBER_ID = ?", member);
        assertThat(run("MBR_PII_PURGE")).contains("\"consents\": 0");

        long body = jdbc.queryForObject("SELECT CONSENT_ID FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'BODY_INFORMATION'", Long.class, member);
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT = CURDATE() - INTERVAL 6 YEAR, WITHDRAWAL_SCHEDULED_AT = CURDATE() - INTERVAL 6 YEAR + INTERVAL 7 DAY,"
                + " WITHDRAWN_AT = CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 SECOND WHERE MEMBER_ID = ?", member);
        jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL SET BODY_SNAPSHOT_PURGED_AT = NULL, ORDER_BODY_CONSENT_ID = ? ORDER BY ORDER_ID LIMIT 1", body);
        assertThat(run("MBR_PII_PURGE")).contains("\"consents\": 1");
        assertThat(jdbc.queryForList("SELECT CONSENT_ID FROM MBR_CONSENT WHERE MEMBER_ID = ?", Long.class, member)).containsExactly(body);
        assertThat(count("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID <> ?", member)).isEqualTo(others);
    }

    @Test
    @DisplayName("분리 보관: 파기 예정일 다음 날 행째 지우고, 예정일이 없는 행은 남김 (SY-13 A, SY-80 A)")
    void piiArchive() {
        for (String end : List.of("CURDATE() - INTERVAL 1 DAY", "CURDATE()", "NULL"))
            jdbc.update("INSERT INTO SYS_PII_ARCHIVE (MEMBER_ID, ARCHIVE_REASON_CD, SOURCE_TABLE_NM, SOURCE_ROW_ID, ARCHIVED_PAYLOAD_ENC, ENCRYPTION_KEY_VER, PAYLOAD_SCHEMA_VER, ARCHIVED_AT,"
                    + " PII_RETENTION_REASON_CD, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 'WITHDRAWN_ORDER', 'ORD_ORDER_DETAIL', 1, 'x', '1', 'ORD_ORDER_DETAIL.v1',"
                    + " NOW(6), 'ORDER_TRANSACTION', " + end + ", 'BATCH', 'TEST')");
        assertThat(run("SYS_RETENTION_PURGE")).contains("\"piiArchives\": 1");
        assertThat(count("SELECT COUNT(*) FROM SYS_PII_ARCHIVE WHERE PII_RETENTION_END_DT IS NULL OR PII_RETENTION_END_DT = CURDATE()")).isEqualTo(2);
    }
}
