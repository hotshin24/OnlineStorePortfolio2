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
            "SYS_RETIRED_KEY", "SYS_BATCH_RUN", "SYS_BATCH_JOB", "CLM_CLAIM", "SCM_RECEIPT", "SCM_RECEIPT_LINE", "SCM_STOCK_LOT",
            // 2~4차 삭제 단계가 지우거나 시험이 고치는 표. 빠지면 이 시험 뒤에 도는 다른 시험이 순서에 따라 실패한다
            "CLM_CLAIM_ITEM", "CLM_CLAIM_SETTLEMENT", "CLM_CLAIM_STATUS_HIST", "CLM_INQUIRY", "DLV_PICKUP", "DLV_PICKUP_REQUEST", "DLV_PICKUP_REQUEST_ITEM",
            "DLV_PICKUP_STATUS_HIST", "DLV_PICKUP_WAYBILL", "DLV_PICKUP_WAYBILL_ACCIDENT", "DLV_PICKUP_WAYBILL_ITEM", "DLV_WAYBILL_ACCIDENT",
            "MBR_MEMBER_GRADE_CHANGE_HIST", "PAY_CHARGEBACK", "PAY_RECONCILIATION_MISMATCH", "PAY_TAX_INVOICE", "PRM_DISCOUNT_POLICY_BUDGET_LEDGER",
            "PRM_DISCOUNT_POLICY_DAILY_STAT", "PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE", "PRM_DISCOUNT_POLICY_RULE", "PRM_MEMBER_COUPON", "PRM_MEMBER_COUPON_HIST",
            "PRM_REVIEW", "PRM_REVIEW_HELPFUL", "PRM_REVIEW_MEDIA", "PRM_REVIEW_MODERATION", "PRM_REVIEW_REPORT", "PRM_REVIEW_WRITER_SNAPSHOT",
            "ORD_GUEST_ORDER_DETAIL", "ORD_ORDER_SUPPLEMENT", "MBR_SANCTION", "MBR_LEGAL_GUARDIAN_CONSENT", "MBR_ACCOUNT_MERGE_HIST");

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
                s.execute("SET SESSION group_concat_max_len = 100000");   // 칸이 많은 테이블(클레임)의 이름 목록이 1,024자를 넘는다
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
    @DisplayName("회원 2차 표의 파기: 끝난 지 3년 지난 제재와 이력(이어진 제재는 뒤의 것부터), 파기 예정일이 지난 대리인 동의(주문이 가리키면 남김), 10년 지난 병합 이력. 진행 중인 것은 남김 (C-245 A, C-96, C-181 B)")
    void memberPhase2() {
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = '2020-01-01', STATUS_CHANGED_AT = '2020-02-01', SANCTION_END_AT = CURDATE() - INTERVAL 3 YEAR - INTERVAL 1 SECOND WHERE SANCTION_ID = 1");
        jdbc.update("UPDATE MBR_SANCTION SET SANCTION_START_AT = '2020-01-01', STATUS_CHANGED_AT = '2020-02-01', SANCTION_END_AT = '2099-01-01', RELEASED_AT = '2020-02-01', PREVIOUS_SANCTION_ID = 1 WHERE SANCTION_ID = 2");
        jdbc.update("UPDATE MBR_SANCTION SET STATUS_CHANGED_AT = '2020-02-01' WHERE SANCTION_ID = 3");   // 승인 대기는 오래돼도 남긴다
        jdbc.update("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES"
                + " ('MBR_SANCTION', 1, 'SANCTION_STATUS_CD', 'ENDED', '2020-02-01', 'SYSTEM', 'test'), ('MBR_SANCTION', 3, 'SANCTION_STATUS_CD', 'PENDING', '2020-02-01', 'SYSTEM', 'test')");
        jdbc.update("UPDATE MBR_LEGAL_GUARDIAN_CONSENT SET PII_RETENTION_BASE_DT = '2020-01-01', PII_RETENTION_END_DT = CURDATE() - INTERVAL 1 DAY WHERE LEGAL_GUARDIAN_CONSENT_ID = 1");
        jdbc.update("UPDATE MBR_ACCOUNT_MERGE_HIST SET IDENTITY_VERIFIED_AT = '2010-01-01', REQUESTED_AT = '2010-01-01', MERGED_AT = IF(MERGED_AT IS NULL, NULL, '2010-01-01')");
        jdbc.update("UPDATE MBR_ACCOUNT_MERGE_HIST SET EVIDENCE_FILE_URL = 'left.enc', EVIDENCE_FILE_DELETED_AT = NULL WHERE EVIDENCE_FILE_HASH IS NOT NULL");
        int ended = count("SELECT COUNT(*) FROM MBR_ACCOUNT_MERGE_HIST WHERE MERGE_STATUS_CD IN ('COMPLETED', 'FAILED', 'CANCELED')");
        int withFile = count("SELECT COUNT(*) FROM MBR_ACCOUNT_MERGE_HIST WHERE EVIDENCE_FILE_URL IS NOT NULL");
        assertThat(withFile).isPositive();

        assertThat(run("MBR_PII_PURGE")).contains("\"sanctions\": 2").contains("\"guardianConsents\": 0").contains("\"mergeHists\": " + (ended - withFile));
        assertThat(count("SELECT COUNT(*) FROM MBR_SANCTION WHERE SANCTION_ID IN (1, 2)")).isZero();
        assertThat(count("SELECT COUNT(*) FROM MBR_SANCTION WHERE SANCTION_ID = 3")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_SANCTION' AND TARGET_ROW_ID = 1")).isZero();
        assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_SANCTION' AND TARGET_ROW_ID = 3")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM MBR_ACCOUNT_MERGE_HIST WHERE EVIDENCE_FILE_URL IS NOT NULL")).as("증빙 파일이 남은 이력은 지우지 않음 (C-338 A)").isEqualTo(withFile);
        jdbc.update("UPDATE MBR_ACCOUNT_MERGE_HIST SET EVIDENCE_FILE_URL = NULL, EVIDENCE_FILE_DELETED_AT = '2010-02-01' WHERE EVIDENCE_FILE_URL IS NOT NULL");

        // 동의를 근거로 삼은 주문이 지워진 뒤에는 동의도 지운다
        jdbc.update("DELETE FROM ORD_ORDER_SUPPLEMENT WHERE LEGAL_GUARDIAN_CONSENT_ID = 1");
        // 승인된 보관 연장이 살아 있으면 남기고, 승인을 기다리는 요청만으로는 미루지 않는다. 연장 기록은 대상과 함께 지운다. 이어진 연장(1 → 2)도 (C-343 A, C-350 A)
        assertThat(count("SELECT COUNT(*) FROM SYS_EVIDENCE_RETENTION_EXTENSION WHERE PREVIOUS_EVIDENCE_RETENTION_EXTENSION_ID IS NOT NULL")).isPositive();
        jdbc.update("INSERT INTO SYS_EVIDENCE_RETENTION_EXTENSION (TARGET_TABLE_NM, TARGET_ROW_ID, EXTENSION_REASON_CD, EXTENSION_REASON_CN, END_CONDITION_CN, PURGE_DUE_DT, RESPONSIBLE_ADMIN_USER_ID,"
                + " REQUESTED_BY_ADMIN_USER_ID, REQUESTED_AT, APPROVED_BY_ADMIN_USER_ID, APPROVED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('MBR_LEGAL_GUARDIAN_CONSENT', 1, 'OBJECTION', '이의', '심사가 끝난 때', CURDATE(), 7, 7, NOW(6) - INTERVAL 3 DAY, 1, NOW(6) - INTERVAL 2 DAY, 'SYSTEM', 'test')");
        assertThat(run("MBR_PII_PURGE")).contains("\"guardianConsents\": 0").contains("\"mergeHists\": " + withFile);
        assertThat(count("SELECT COUNT(*) FROM SYS_EVIDENCE_RETENTION_EXTENSION e WHERE TARGET_TABLE_NM = 'MBR_ACCOUNT_MERGE_HIST' AND NOT EXISTS (SELECT 1 FROM MBR_ACCOUNT_MERGE_HIST h WHERE h.ACCOUNT_MERGE_HIST_ID = e.TARGET_ROW_ID)")).isZero();
        jdbc.update("UPDATE SYS_EVIDENCE_RETENTION_EXTENSION SET APPROVED_BY_ADMIN_USER_ID = NULL, APPROVED_AT = NULL WHERE TARGET_TABLE_NM = 'MBR_LEGAL_GUARDIAN_CONSENT'");
        assertThat(run("MBR_PII_PURGE")).contains("\"guardianConsents\": 1");
        assertThat(count("SELECT COUNT(*) FROM SYS_EVIDENCE_RETENTION_EXTENSION WHERE TARGET_TABLE_NM = 'MBR_LEGAL_GUARDIAN_CONSENT'")).isZero();
        assertThat(count("SELECT COUNT(*) FROM MBR_ACCOUNT_MERGE_HIST WHERE MERGE_STATUS_CD IN ('COMPLETED', 'FAILED', 'CANCELED')")).isZero();
        assertThat(count("SELECT COUNT(*) FROM MBR_LEGAL_GUARDIAN_CONSENT WHERE LEGAL_GUARDIAN_CONSENT_ID = 1")).isZero();
    }

    @Test
    @DisplayName("주문 개인정보 파기: 비회원 주문자와 본인인증 값, 선물 받는 사람도 같은 트랜잭션에서 지우고 행과 주문 조건은 남김 (OC-133 B)")
    void orderPhase2Pii() {
        long id = jdbc.queryForObject("SELECT MIN(ORDER_ID) FROM ORD_GUEST_ORDER_DETAIL WHERE ORDERER_NM IS NOT NULL", Long.class);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_PURGED_AT = NOW(6) WHERE PII_PURGED_AT IS NULL AND PII_RETENTION_END_DT < CURDATE()");   // 다른 주문은 이번 대상에서 뺀다
        jdbc.update("INSERT IGNORE INTO ORD_ORDER_SUPPLEMENT (ORDER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        jdbc.update("UPDATE ORD_ORDER_SUPPLEMENT SET GIFT_RECIPIENT_NM = '이수령', GIFT_MESSAGE_CN = '생일 축하해', CONDITION_PAYMENT_METHOD_CD = 'CARD' WHERE ORDER_ID = ?", id);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_PURGED_AT = NULL, PII_RETENTION_BASE_DT = '2020-01-01', PII_RETENTION_END_DT = '2025-01-01' WHERE ORDER_ID = ?", id);
        run("ORD_PII_PURGE");
        Map<String, Object> g = jdbc.queryForMap("SELECT * FROM ORD_GUEST_ORDER_DETAIL WHERE ORDER_ID = ?", id);
        g.forEach((c, v) -> { if (c.equals("ORDERER_NM") || c.endsWith("_ENC") || c.endsWith("_HASH")) assertThat(v).as(c).isNull(); });
        assertThat(g.get("GUEST_IDENTITY_VERIFICATION_TRANSACTION_NO")).isNull();
        assertThat(g.get("PII_PURGED_AT")).isNotNull();
        Map<String, Object> s = jdbc.queryForMap("SELECT * FROM ORD_ORDER_SUPPLEMENT WHERE ORDER_ID = ?", id);
        assertThat(s).containsEntry("GIFT_RECIPIENT_NM", null).containsEntry("GIFT_MESSAGE_CN", null).containsEntry("CONDITION_PAYMENT_METHOD_CD", "CARD");
        assertThat(s.get("PII_PURGED_AT")).isNotNull();
        assertThat(count("SELECT COUNT(*) FROM ORD_GUEST_ORDER_DETAIL WHERE ORDERER_NM IS NOT NULL AND ORDER_ID <> ?", id)).isEqualTo(count("SELECT COUNT(*) FROM ZZ_ORD_GUEST_ORDER_DETAIL WHERE ORDERER_NM IS NOT NULL AND ORDER_ID <> ?", id));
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
    @DisplayName("재고 확보: 그 주문의 할인 실적이 확정되지 않았으면 5년이 지나도 남기고, 확정되면 지움 (PM-189 A)")
    void commitmentsWaitForDiscountStat() {
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_DAILY_STAT SET RECALCULATION_CLOSED_AT = NULL");   // 앞선 시험이 마감했을 수 있다
        // 확보 1은 회원 쿠폰 8801(할인 정책 101)을 쓴 주문 상품 1의 것이다. 그 주문의 날에 확정되지 않은 실적이 있다
        jdbc.update("UPDATE INV_STOCK_COMMITMENT SET COMMITTED_AT = CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 SECOND WHERE STOCK_COMMITMENT_ID = 1");
        assertThat(run("INV_COMMITMENT_PURGE")).contains("\"deletedCommitments\": 0").contains("\"keptOpen\": 0").contains("\"keptUnsettledDiscount\": 1");
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID = 1")).isEqualTo(1);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_DAILY_STAT SET RECALCULATION_CLOSED_AT = NOW(6)");
        assertThat(run("INV_COMMITMENT_PURGE")).contains("\"deletedCommitments\": 1").contains("\"keptUnsettledDiscount\": 0");
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID = 1")).isZero();
    }

    @Test
    @DisplayName("재고 보관 정리 (BT-76 A): 재고 예외 1년·대사 실행 5년·입고 예정 5년이 지난 날만, 가리키는 행이 있으면 남기고, 예외 → 실행, 이월한 차수 → 받은 차수 순, 상태 이력도 함께")
    void inventoryRetention() {
        // 다른 행이 가리키지 않는 새 행으로: 대사 실행 3개, 그 실행을 가리키는 예외 2개, 이월로 이어진 입고 예정 2개와 기한 하루 전 1개
        long expired = reconRun("CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 DAY", "A"), edgeRun = reconRun("CURDATE() - INTERVAL 5 YEAR", "B"),
                heldRun = reconRun("CURDATE() - INTERVAL 5 YEAR - INTERVAL 1 DAY", "C");
        long ex = exception(expired, "CURDATE() - INTERVAL 1 YEAR - INTERVAL 1 SECOND"), exEdge = exception(heldRun, "CURDATE() - INTERVAL 1 YEAR");
        long src0 = jdbc.queryForObject("SELECT MIN(ROLLED_TO_INBOUND_PLAN_ID) FROM INV_INBOUND_PLAN", Long.class);
        long from0 = jdbc.queryForObject("SELECT INBOUND_PLAN_ID FROM INV_INBOUND_PLAN WHERE ROLLED_TO_INBOUND_PLAN_ID = ?", Long.class, src0);
        // 테스트 데이터의 차수는 4차의 여러 표(입고 줄, 로트, 원가, 선적, 매입 원장)가 가리킨다. 아무도 가리키지 않는 복제본으로 본다
        clone("INV_INBOUND_PLAN", "INBOUND_PLAN_ID", src0, "(SELECT 1 AS k)", Map.of("INBOUND_ROUND_SN", "90"));
        long src = max("INV_INBOUND_PLAN", "INBOUND_PLAN_ID");
        clone("INV_INBOUND_PLAN", "INBOUND_PLAN_ID", from0, "(SELECT 1 AS k)", Map.of("INBOUND_ROUND_SN", "91", "ROLLED_TO_INBOUND_PLAN_ID", "" + src));
        long from = max("INV_INBOUND_PLAN", "INBOUND_PLAN_ID");
        String close = "UPDATE INV_INBOUND_PLAN SET INBOUND_PLAN_STATUS_CD = 'CANCELED', INBOUND_PLAN_CLOSE_REASON_CD = 'PLAN_REVOKED', CLOSED_AT = %s WHERE INBOUND_PLAN_ID = ?";

        // 원장이 가리키는 예외·입고 예정은 기한이 지나도 남는다 (1차에는 원장을 지우지 않음, IC-548 A)
        int ledgerEx = count("SELECT COUNT(DISTINCT STOCK_EXCEPTION_ID) FROM INV_STOCK_LEDGER WHERE STOCK_EXCEPTION_ID IS NOT NULL");
        jdbc.update("UPDATE INV_STOCK_EXCEPTION SET PROCESSED_AT = CURDATE() - INTERVAL 2 YEAR WHERE STOCK_EXCEPTION_STATUS_CD <> 'CHECKING' AND STOCK_EXCEPTION_ID NOT IN (?, ?)", ex, exEdge);
        int old = count("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_STATUS_CD <> 'CHECKING' AND PROCESSED_AT < CURDATE() - INTERVAL 1 YEAR");
        int keptEx = count("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION e WHERE STOCK_EXCEPTION_STATUS_CD <> 'CHECKING' AND EXISTS (SELECT 1 FROM INV_STOCK_LEDGER l WHERE l.STOCK_EXCEPTION_ID = e.STOCK_EXCEPTION_ID)");
        assertThat(ledgerEx).isPositive();

        // 이월로 이어진 두 차수를 5년 전에 닫는다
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

    @Test
    @DisplayName("재고 보관 정리: 창고 입고 줄과 로트가 가리키는 입고 예정은 5년이 지나도 남기고, 작업은 실패하지 않는다 (V170)")
    void inventoryRetentionKeepsReferencedPlans() {
        long plan = jdbc.queryForObject("SELECT MIN(INBOUND_PLAN_ID) FROM SCM_RECEIPT_LINE WHERE INBOUND_PLAN_ID IN (SELECT ROLLED.INBOUND_PLAN_ID FROM INV_INBOUND_PLAN ROLLED WHERE ROLLED_TO_INBOUND_PLAN_ID IS NOT NULL)", Long.class);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE INBOUND_PLAN_ID = ? ORDER BY STOCK_LEDGER_ID DESC", plan);
        jdbc.update("UPDATE INV_INBOUND_PLAN SET CLOSED_AT = CURDATE() - INTERVAL 6 YEAR WHERE INBOUND_PLAN_ID = ?", plan);
        assertThat(run("INV_RETENTION_PURGE")).contains("\"deletedInboundPlans\": 0").contains("\"keptInboundPlans\": 1");
        assertThat(count("SELECT COUNT(*) FROM INV_INBOUND_PLAN WHERE INBOUND_PLAN_ID = " + plan)).isEqualTo(1);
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
        long oldTarget = insertRun("PAY_DAILY_CHECK", "CURDATE() - INTERVAL 13 MONTH", null);
        long running = insertRun("PAY_DAILY_CHECK", "NOW(6)", oldTarget);   // 오래된 실행을 지금 다시 돌리는 중 (STB-93)
        jdbc.update("UPDATE SYS_BATCH_RUN SET BATCH_RUN_STATUS_CD = 'RUNNING', ENDED_AT = NULL WHERE BATCH_RUN_ID = ?", running);
        assertThat(run("BATCH_RUN_PURGE")).contains("\"deletedRuns\": 3");
        assertThat(jdbc.queryForList("SELECT BATCH_RUN_ID FROM SYS_BATCH_RUN", Long.class)).contains(edge, pii, oldTarget, running).doesNotContain(old, rerun, piiOld);
    }

    private void age(long orderId, String orderedAtExpr, boolean purged) {
        jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = " + orderedAtExpr + " WHERE ORDER_ID = ?", orderId);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_PURGED_AT = " + (purged ? "NOW(6)" : "NULL") + " WHERE ORDER_ID = ?", orderId);
    }

    /** 할인 실적을 모두 확정하고 끝나지 않은 결제 일을 끝낸다. 실제로는 실적 마감 작업과 담당자가 한다 */
    private void settleDiscountAndPayment() {
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE PROCESS_STATUS_CD <> 'APPLIED'");
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_DAILY_STAT SET RECALCULATION_CLOSED_AT = NOW(6)");
        jdbc.update("UPDATE PAY_CHARGEBACK SET CHARGEBACK_RESULT_CD = 'REJECTED', RESULT_AT = NOW(6)");
        jdbc.update("UPDATE PAY_RECONCILIATION_MISMATCH SET MISMATCH_RESOLUTION_STATUS_CD = 'AUTO_RESOLVED', MISMATCH_RESOLUTION_METHOD_CD = 'DATE_BOUNDARY_AUTO', RESOLVED_AT = NOW(6)"
                + " WHERE MISMATCH_RESOLUTION_STATUS_CD IN ('UNRESOLVED', 'IN_PROGRESS')");
        jdbc.update("DELETE FROM PRM_REVIEW_MEDIA");   // 상품평 사진은 파일과 함께 먼저 지운다 (V93의 단계)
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
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET MANUAL_CHECK_RESOLVED_AT = NOW(6) WHERE SHIPMENT_WAYBILL_ID = 2");   // 주문 2 운송장의 열린 예외를 끝내야 알림 때문에 남는지 볼 수 있다 (STB-93)
        // 발급 결과를 모르는 현금영수증이 있으면 남긴다 (PYC-232 A). 결과가 정해지면 지운다
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 0").contains("\"skippedReferencedOrders\": 2");
        jdbc.update("UPDATE PAY_CASH_RECEIPT SET CASH_RECEIPT_PROCESS_STATUS_CD = 'FAILED' WHERE PAYMENT_ID = ? AND CASH_RECEIPT_PROCESS_STATUS_CD = 'REQUESTED'", pay);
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
    @DisplayName("주문 10년: 4차 입고 작업과 입고 줄이 운송장을 참조하면 실패하지 않고 보존한다")
    void tenYearsKeepsWarehouseReceiptReferences() {
        for (String change : List.of(
                "UPDATE SCM_RECEIPT SET RECEIPT_TYPE_CD = 'CARRIER_RETURN', PICKUP_WAYBILL_ID = NULL, RETURNED_SHIPMENT_WAYBILL_ID = 4 WHERE RECEIPT_ID = 503",
                "UPDATE SCM_RECEIPT_LINE SET RELEASED_SHIPMENT_WAYBILL_ID = 4 WHERE RECEIPT_LINE_ID = 1")) {
            age(7, "CURDATE() - INTERVAL 11 YEAR", true);
            jdbc.update("UPDATE PAY_CASH_RECEIPT SET CASH_RECEIPT_PROCESS_STATUS_CD = 'FAILED' WHERE PAYMENT_ID IN (SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = 7) AND CASH_RECEIPT_PROCESS_STATUS_CD = 'REQUESTED'");
            jdbc.update(change);
            int before = orderRows(7);
            assertThat(before).isPositive();
            assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"skippedReferencedOrders\": 1");
            assertThat(orderRows(7)).isEqualTo(before);
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = 4")).isEqualTo(1);
            restore();
            copy();
        }
    }

    @Test
    @DisplayName("주문 10년: 끝나지 않은 환불, 반품 신청, 결제, 웹훅, 예외 처리(결제, 환불, 출고 요청, 출고, 운송장)가 있으면 하나씩 모두 남기고, 끝나면 지움 (STB-93)")
    void tenYearsKeepsUnfinished() {
        age(7, "CURDATE() - INTERVAL 11 YEAR", true);
        String open = "MANUAL_CHECK_REQUIRED_YN = 'Y', MANUAL_CHECK_REASON_CD = 'OTHER'", closed = "MANUAL_CHECK_REQUIRED_YN = 'N', MANUAL_CHECK_REASON_CD = NULL";
        String pay = "(SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = 7)", ship = "MANUAL_CHECK_FLAGGED_AT = NOW(6)", unship = "MANUAL_CHECK_FLAGGED_AT = NULL";
        String[][] cases = {
                {"환불", "UPDATE PAY_REFUND_REQUEST SET REFUND_REQUEST_STATUS_CD = 'PROCESSING', COMPLETED_AT = NULL, PAYMENT_REFUND_COMPLETED_AMT = 0 WHERE ORDER_ID = 7",
                        "UPDATE PAY_REFUND_REQUEST SET REFUND_REQUEST_STATUS_CD = 'COMPLETED', COMPLETED_AT = NOW(6), PAYMENT_REFUND_COMPLETED_AMT = PAYMENT_REFUND_AMT WHERE ORDER_ID = 7"},
                {"결과를 모르는 결제", "UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'UNKNOWN', RESULT_CONFIRM_ROUTE_CD = NULL, RESULT_CONFIRMED_AT = NULL, UNKNOWN_OCCURRED_AT = NOW(6), APPROVED_AMT = 0, CARD_ISSUER_INSTANT_DISCOUNT_AMT = 0,"
                                + " EASY_PAY_PROVIDER_INSTANT_DISCOUNT_AMT = 0, PG_INSTANT_DISCOUNT_AMT = 0, PG_CANCELED_AMT = 0, REFUND_PENDING_AMT = 0, OUTSIDE_PG_REFUNDED_AMT = 0, PG_BALANCE_AMT = NULL, PG_PARTIAL_CANCELABLE_YN = NULL WHERE ORDER_ID = 7",
                        "UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'APPROVED', RESULT_CONFIRM_ROUTE_CD = 'SYNC_RESPONSE', RESULT_CONFIRMED_AT = NOW(6), APPROVED_AMT = REQUEST_AMT WHERE ORDER_ID = 7"},
                {"결제 예외", "UPDATE PAY_PAYMENT_PROCESSING SET " + open + " WHERE PAYMENT_ID IN " + pay, "UPDATE PAY_PAYMENT_PROCESSING SET " + closed + " WHERE PAYMENT_ID IN " + pay},
                {"환불 예외", "UPDATE PAY_PAYMENT_REFUND_DETAIL SET " + open.replace("MANUAL_CHECK_REASON_CD", "REFUND_MANUAL_CHECK_REASON_CD") + " WHERE PAYMENT_REFUND_ID IN (SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN " + pay + ")",
                        "UPDATE PAY_PAYMENT_REFUND_DETAIL SET " + closed.replace("MANUAL_CHECK_REASON_CD", "REFUND_MANUAL_CHECK_REASON_CD") + " WHERE PAYMENT_REFUND_ID IN (SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN " + pay + ")"},
                {"웹훅", "UPDATE PAY_PG_WEBHOOK_INBOX SET MATCHED_PAYMENT_ID = " + pay + " WHERE PG_WEBHOOK_INBOX_ID = 3", "UPDATE PAY_PG_WEBHOOK_INBOX SET MATCHED_PAYMENT_ID = NULL WHERE PG_WEBHOOK_INBOX_ID = 3"},
                {"출고 요청 예외", "UPDATE DLV_SHIPMENT_REQUEST SET REQUEST_MANUAL_CHECK_REASON_CD = 'OTHER', " + ship + " WHERE ORDER_ID = 7",
                        "UPDATE DLV_SHIPMENT_REQUEST SET REQUEST_MANUAL_CHECK_REASON_CD = NULL, " + unship + " WHERE ORDER_ID = 7"},
                {"출고 예외", "UPDATE DLV_SHIPMENT SET SHIPMENT_MANUAL_CHECK_REASON_CD = 'OTHER', " + ship + " WHERE SHIPMENT_ID = 4",
                        "UPDATE DLV_SHIPMENT SET SHIPMENT_MANUAL_CHECK_REASON_CD = NULL, " + unship + " WHERE SHIPMENT_ID = 4"},
                {"운송장 예외", "UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD = 'OTHER', " + ship + " WHERE SHIPMENT_ID = 4",
                        "UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD = NULL, " + unship + " WHERE SHIPMENT_ID = 4"}};
        for (String[] c : cases) {
            assertThat(jdbc.update(c[1])).as(c[0]).isPositive();
            assertThat(run("ORD_TEN_YEAR_PURGE")).as(c[0]).contains("\"deletedOrders\": 0").contains("\"skippedUnfinishedOrders\": 1");
            assertThat(orderRows(7)).as(c[0]).isPositive();
            jdbc.update(c[2]);
        }
        // 반품 신청: 끝난 신청 1을 열어 주문 1로 본다
        age(7, "CURDATE() - INTERVAL 1 YEAR", true);   // 아직 10년이 안 된 주문으로
        age(1, "CURDATE() - INTERVAL 11 YEAR", true);
        jdbc.update("UPDATE CLM_CLAIM SET CLAIM_STATUS_CD = 'PROCESSING', COMPLETED_AT = NULL WHERE ORDER_ID = 1");
        assertThat(run("ORD_TEN_YEAR_PURGE")).as("반품 신청").contains("\"skippedUnfinishedOrders\": 1");
        age(1, "CURDATE() - INTERVAL 1 YEAR", true);
        age(7, "CURDATE() - INTERVAL 11 YEAR", true);
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 1").contains("\"skippedUnfinishedOrders\": 0");
    }

    @Test
    @DisplayName("만료 주문: 승인·결과 불명 결제, 열린 예외 처리, 처리 안 된 웹훅(결제번호로만 아는 것도)이 있으면 남기고, 끝나면 지움 (STB-93)")
    void expiredKeepsUnfinished() {
        List<Long> ids = orders("19990120", 7, true, -1);
        String src = "(SELECT ORDER_ID AS k FROM ORD_ORDER WHERE ORDER_NO LIKE '19990120-%')";
        clone("PAY_PAYMENT", "PAYMENT_ID", 1, src, Map.of("ORDER_ID", "n.k", "PAYMENT_REQUEST_KEY_VAL", "CONCAT('purge-exp-', n.k)", "PG_TRANSACTION_NO", "CONCAT('purge-exp-', n.k)",
                "PAYMENT_NO", "CONCAT((SELECT o.ORDER_NO FROM ORD_ORDER o WHERE o.ORDER_ID = n.k), '001')"));   // 실패로 끝난 결제 1을 본뜬다
        long[] pay = ids.stream().mapToLong(i -> jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = ?", Long.class, i)).toArray();
        clone("PAY_PAYMENT_PROCESSING", "PAYMENT_ID", 1, "(SELECT PAYMENT_ID AS k FROM PAY_PAYMENT WHERE PAYMENT_NO LIKE '19990120-%')", Map.of("PAYMENT_ID", "n.k"));
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'APPROVED', ABNORMAL_APPROVAL_YN = 'Y', PAYMENT_FAILURE_REASON_CD = 'ORDER_EXPIRED', APPROVED_AT = NOW(6), APPROVED_AMT = REQUEST_AMT, FAILED_AT = NULL WHERE PAYMENT_ID = ?", pay[0]);
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'UNKNOWN', PAYMENT_FAILURE_REASON_CD = NULL, RESULT_CONFIRM_ROUTE_CD = NULL, RESULT_CONFIRMED_AT = NULL, UNKNOWN_OCCURRED_AT = NOW(6), FAILED_AT = NULL WHERE PAYMENT_ID = ?", pay[1]);
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET MANUAL_CHECK_REQUIRED_YN = 'Y', MANUAL_CHECK_REASON_CD = 'OTHER' WHERE PAYMENT_ID = ?", pay[2]);
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET MATCHED_PAYMENT_ID = ? WHERE PG_WEBHOOK_INBOX_ID = 3", pay[3]);
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET MATCHED_PAYMENT_ID = NULL, PAYMENT_NO = (SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE PAYMENT_ID = ?) WHERE PG_WEBHOOK_INBOX_ID = 4", pay[4]);
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET MATCHED_PAYMENT_ID = ? WHERE PG_WEBHOOK_INBOX_ID = 1", pay[5]);   // 적용이 끝난 웹훅은 막지 않는다
        Map<String, Object> s = summary(call("ORD_EXPIRED_ORDER_PURGE"));
        assertThat(s).containsEntry("skippedUnfinishedOrders", 5).containsEntry("deletedOrders", 2).containsEntry("skippedReferencedOrders", 0);
        assertThat(jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO LIKE '19990120-%' ORDER BY ORDER_ID", Long.class)).isEqualTo(ids.subList(0, 5));

        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET MANUAL_CHECK_RESOLVED_AT = NOW(6), MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID = 7 WHERE PAYMENT_ID = ?", pay[2]);
        jdbc.update("UPDATE PAY_PG_WEBHOOK_INBOX SET WEBHOOK_PROCESSING_STATUS_CD = 'APPLIED', PROCESSED_AT = NOW(6), NEXT_RETRY_AT = NULL, WEBHOOK_PROCESSING_REASON_CD = NULL,"
                + " VERIFIED_AT = IF(WEBHOOK_VERIFICATION_METHOD_CD = 'NONE', NULL, NOW(6)), SIGNATURE_VERIFICATION_RESULT_CD = IF(WEBHOOK_VERIFICATION_METHOD_CD = 'NONE', 'NOT_APPLICABLE', 'VALID') WHERE PG_WEBHOOK_INBOX_ID IN (3, 4)");
        assertThat(summary(call("ORD_EXPIRED_ORDER_PURGE"))).containsEntry("skippedUnfinishedOrders", 2).containsEntry("deletedOrders", 3);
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
        // 회수 중인 반품(예시 신청 3)이 있으면 10년이 지나도 남긴다 (STB-93). 끝나면 지운다
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 0").contains("\"skippedUnfinishedOrders\": 1");
        jdbc.update("UPDATE CLM_CLAIM SET CLAIM_STATUS_CD = 'COMPLETED', COMPLETED_AT = NOW(6) WHERE ORDER_ID = 1 AND CLAIM_STATUS_CD = 'COLLECTING'");
        // 할인 실적이 확정되지 않았거나 차지백의 결론이 나지 않았으면 기한이 지나도 남긴다 (PM-189 A, PYC-233 A)
        assertThat(run("ORD_TEN_YEAR_PURGE")).contains("\"deletedOrders\": 0");
        assertThat(orderRows(1)).isPositive();
        settleDiscountAndPayment();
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
                + " CASH_RECEIPT_PROCESS_STATUS_CD, CASH_RECEIPT_ISSUE_ROUTE_CD, PG_CD, TOTAL_AMT, TAXABLE_SUPPLY_AMT, VAT_AMT, CREATED_BY_TYPE_CD, CREATED_BY, ISSUE_REQUEST_NO)"
                + " VALUES (?, ?, ?, ?, 'SELF_ISSUED', 'REQUESTED', 'PG_AGENT', 'TOSS_PAYMENTS', 11000, 10000, 1000, 'SYSTEM', 'TEST', CONCAT('CR2612-', UPPER(LEFT(REPLACE(UUID(), '-', ''), 12))))", paymentId, original, previous, action);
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

    // ================================================================ 결제 만료 삭제·주문 개인정보 파기 묶음 반복 (구현 IM-959~IM-962, 2번 설계 확정 2026-12-22, 사례 T1~T18)

    static final String NO_CHARS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    static final String NUMBERS = "(SELECT a.d + b.d * 10 + c.d * 100 + e.d * 1000 + 1 AS k FROM (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3"
            + " UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) a"
            + " CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6"
            + " UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) b CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3"
            + " UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6 UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) c"
            + " CROSS JOIN (SELECT 0 d UNION ALL SELECT 1 UNION ALL SELECT 2 UNION ALL SELECT 3 UNION ALL SELECT 4 UNION ALL SELECT 5 UNION ALL SELECT 6"
            + " UNION ALL SELECT 7 UNION ALL SELECT 8 UNION ALL SELECT 9) e)";   // 1~10,000

    /** 업무 번호 형식(8자리-6글자)의 시험 번호: 그룹 날짜 + k를 31진 6글자로 */
    private static String noExpr(String ymd, String k) {
        StringBuilder b = new StringBuilder("CONCAT('" + ymd + "-'");
        for (int i = 5; i >= 0; i--) b.append(", SUBSTRING('").append(NO_CHARS).append("', FLOOR(").append(k).append(" / POW(31, ").append(i).append(")) MOD 31 + 1, 1)");
        return b.append(")").toString();
    }

    private List<String> cols(String table, String pk) {
        // 생성 컬럼만 뺀다 (기본값 시각 칸의 EXTRA는 DEFAULT_GENERATED라 남김)
        return jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME <> ?"
                + " AND EXTRA NOT IN ('VIRTUAL GENERATED', 'STORED GENERATED') ORDER BY ORDINAL_POSITION", String.class, table, pk);
    }

    /** 템플릿 행 하나를 src의 k마다 복사한다. over: 칸 → 식 (n.k 사용 가능). 새 PK는 k 순으로 커진다 */
    private void clone(String table, String pk, long templateId, String src, Map<String, String> over) {
        List<String> c = new java.util.ArrayList<>(cols(table, pk));
        if (over.containsKey(pk)) c.addFirst(pk);   // 공유 PK(주문 상세 등)는 새 값을 넣는다
        String sel = String.join(", ", c.stream().map(x -> over.getOrDefault(x, "t." + x)).toList());
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", c) + ") SELECT " + sel + " FROM " + table + " t CROSS JOIN " + src + " n WHERE t." + pk + " = "
                + templateId + " ORDER BY n.k");
    }

    private long templateOrder() {
        return jdbc.queryForObject("SELECT MIN(o.ORDER_ID) FROM ORD_ORDER o JOIN ORD_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID WHERE o.GUEST_ORDER_YN = 'N'", Long.class);
    }

    /**
     * 그룹 날짜 ymd로 주문 n건(주문 + 주문 상세)을 만든다. expired면 결제 만료 상태. 주문 상세 파기 예정일 = 오늘 + endDays, 파기 전.
     * @return 만든 주문 ID (오름차순)
     */
    private List<Long> orders(String ymd, int n, boolean expired, int endDays) {
        long t = templateOrder();
        Map<String, String> o = new java.util.HashMap<>();
        o.put("ORDER_NO", noExpr(ymd, "n.k"));
        o.put("ORDER_REQUEST_KEY_VAL", "CONCAT('purge-" + ymd + "-', n.k)");
        o.put("ORDER_STATUS_CD", expired ? "'PAYMENT_EXPIRED'" : "'COMPLETED'");
        o.put("PAYMENT_EXPIRED_AT", expired ? "t.ORDERED_AT + INTERVAL 1 HOUR" : "NULL");
        o.put("PAYMENT_COMPLETED_AT", expired ? "NULL" : "t.ORDERED_AT + INTERVAL 1 MINUTE");
        for (String h : List.of("HOLD_REASON_CD", "HELD_AT", "HOLD_RELEASED_AT", "HOLD_RELEASE_REASON_CD", "HOLD_RELEASED_BY_ADMIN_USER_ID")) o.put(h, "NULL");
        clone("ORD_ORDER", "ORDER_ID", t, "(SELECT k FROM " + NUMBERS + " x WHERE k <= " + n + ")", o);
        List<Long> ids = jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO LIKE '" + ymd + "-%' ORDER BY ORDER_ID", Long.class);
        Map<String, String> d = new java.util.HashMap<>();
        d.put("ORDER_ID", "n.k");
        d.put("PII_RETENTION_REASON_CD", expired ? "'EXPIRED_ORDER'" : "'ORDER_TRANSACTION'");
        d.put("PII_RETENTION_BASE_DT", "CURDATE() - INTERVAL 40 DAY");
        d.put("PII_RETENTION_END_DT", "CURDATE() + INTERVAL " + endDays + " DAY");
        d.put("PII_PURGED_AT", "NULL");
        clone("ORD_ORDER_DETAIL", "ORDER_ID", t, "(SELECT ORDER_ID AS k FROM ORD_ORDER WHERE ORDER_NO LIKE '" + ymd + "-%')", d);
        return ids;
    }

    /** 주문마다 알림 발송 행을 하나 달아 지울 수 없게 한다 (만료 삭제의 건너뛰는 조건) */
    private void referenced(List<Long> orderIds) {
        long t = jdbc.queryForObject("SELECT MIN(NOTIFICATION_SEND_ID) FROM SYS_NOTIFICATION_SEND WHERE ORDER_ID IS NOT NULL", Long.class);
        Map<String, String> o = Map.of("ORDER_ID", "n.k", "SEND_KEY_VAL", "CONCAT('PURGE-REF-', n.k)", "VENDOR_REQUEST_NO", "NULL");
        clone("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID", t, "(SELECT ORDER_ID AS k FROM ORD_ORDER WHERE ORDER_ID BETWEEN " + orderIds.getFirst() + " AND "
                + orderIds.getLast() + ")", o);
    }

    /** 파기 예정일이 지난 출고 n건 */
    private void shipments(String ymd, int n, int endDays) {
        long t = jdbc.queryForObject("SELECT MIN(SHIPMENT_ID) FROM DLV_SHIPMENT", Long.class);
        Map<String, String> o = Map.of("SHIPMENT_NO", noExpr(ymd, "n.k"), "PII_RETENTION_REASON_CD", "'ORDER_TRANSACTION'",
                "PII_RETENTION_BASE_DT", "CURDATE() - INTERVAL 40 DAY", "PII_RETENTION_END_DT", "CURDATE() + INTERVAL " + endDays + " DAY", "PII_PURGED_AT", "NULL");
        clone("DLV_SHIPMENT", "SHIPMENT_ID", t, "(SELECT k FROM " + NUMBERS + " x WHERE k <= " + n + ")", o);
    }

    /** 실행 한 번 (정기, 오늘 기준). 같은 날 앞 실행을 지워 다시 돌릴 수 있게 한다. 실행 행 */
    private Map<String, Object> call(String job) {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = ? AND r.BASE_DT = CURDATE()", job);
        jdbc.execute("CALL " + job + "_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        return lastRun(job);
    }

    private Map<String, Object> lastRun(String job) {
        return jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = ? ORDER BY r.BATCH_RUN_ID DESC LIMIT 1", job);
    }

    private static Map<String, Object> summary(Map<String, Object> run) {
        try {
            return new tools.jackson.databind.ObjectMapper().readValue(String.valueOf(run.get("RESULT_SUMMARY_JSON")), Map.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int alive(List<Long> ids) {
        return count("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID BETWEEN ? AND ?", ids.getFirst(), ids.getLast());
    }

    private void limit(String job, int minutes) {
        jdbc.update("UPDATE SYS_BATCH_JOB SET EXECUTION_LIMIT_MINUTE_CNT = ? WHERE JOB_CD = ?", minutes, job);
    }

    @Test
    @DisplayName("T1·T2·T14 만료 삭제: 앞쪽 지울 수 없는 주문 501건(알림이 가리킴) 뒤의 3건도 같은 실행에서 지움, 건너뜀은 성공·남은 0, 주문번호 앞 10건")
    void expiredSkipsReferencedAndReachesBehind() {
        List<Long> blocked = orders("19990101", 501, true, -1);
        referenced(blocked);
        List<Long> behind = orders("19990102", 3, true, -1);
        Map<String, Object> r = call("ORD_EXPIRED_ORDER_PURGE");
        Map<String, Object> s = summary(r);
        System.out.println("[파기 T1·T2] " + r.get("BATCH_RUN_STATUS_CD") + " " + s);
        assertThat(alive(behind)).as("뒤쪽 지울 수 있는 3건").isZero();
        assertThat(alive(blocked)).isEqualTo(501);
        assertThat(r.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(s).containsEntry("deletedOrders", 3).containsEntry("skippedReferencedOrders", 501).containsEntry("remainingCnt", 0)
                .containsEntry("stoppedByTimeLimit", false).containsEntry("lockTimeoutOrders", 0).containsEntry("batchCnt", 2);
        List<String> firstNos = jdbc.queryForList("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID BETWEEN ? AND ? ORDER BY ORDER_ID LIMIT 10", String.class,
                blocked.getFirst(), blocked.getLast());
        assertThat(s.get("skippedOrderNos")).isEqualTo(firstNos);
        assertThat(count("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIREMENT_REASON_CD = 'PAYMENT_EXPIRED_DELETE' AND RETIRED_KEY_TYPE_CD = 'ORDER_NO'"
                + " AND RETIRED_KEY_VAL LIKE '19990102-%'")).isEqualTo(3);
    }

    @Test
    @DisplayName("T3·T4·T5·T17 만료 삭제 묶음 경계: 499건 1묶음, 500건 2묶음(둘째 0건), 1,001건 3묶음, 진행 건수 누적·남은 0")
    void expiredBatchBoundaries() {
        int[][] cases = {{499, 1}, {500, 2}, {1001, 3}};
        String[] ymd = {"19990103", "19990104", "19990105"};
        for (int i = 0; i < cases.length; i++) {
            List<Long> ids = orders(ymd[i], cases[i][0], true, -1);
            Map<String, Object> r = call("ORD_EXPIRED_ORDER_PURGE");
            Map<String, Object> s = summary(r);
            System.out.println("[파기 T3~T5 만료 " + cases[i][0] + "] " + s);
            assertThat(alive(ids)).isZero();
            assertThat(r.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
            assertThat(s).containsEntry("deletedOrders", cases[i][0]).containsEntry("batchCnt", cases[i][1]).containsEntry("remainingCnt", 0);
            assertThat(((Number) r.get("SUCCESS_CNT")).intValue()).as("묶음마다 진행 기록 합").isEqualTo(cases[i][0]);
            assertThat((java.time.LocalDateTime) r.get("LAST_PROGRESS_AT")).isAfterOrEqualTo((java.time.LocalDateTime) r.get("STARTED_AT"));
        }
    }

    @Test
    @DisplayName("T3·T4·T5·T15 파기 묶음 경계: 주문 499·500·1,001건과 출고 1,201건(500·500·201로 커밋), 남은 0")
    void piiBatchBoundaries() {
        int already = count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL");
        int alreadyShips = count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL");
        assertThat(already + alreadyShips).as("테스트 데이터에 이미 기한 지난 대상이 없어야 경계를 셀 수 있음").isZero();
        int[][] cases = {{499, 1}, {500, 2}, {1001, 3}};
        String[] ymd = {"19990106", "19990107", "19990108"};
        for (int i = 0; i < cases.length; i++) {
            List<Long> ids = orders(ymd[i], cases[i][0], false, -1);
            if (i == 2) shipments("19990109", 1201, -1);
            Map<String, Object> r = call("ORD_PII_PURGE");
            Map<String, Object> s = summary(r);
            System.out.println("[파기 T3~T5 개인정보 " + cases[i][0] + "] " + s);
            assertThat(r.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
            assertThat(s).containsEntry("purgedOrders", cases[i][0]).containsEntry("orderBatchCnt", cases[i][1]).containsEntry("remainingCnt", 0);
            assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID BETWEEN ? AND ? AND PII_PURGED_AT IS NULL AND RECIPIENT_NM IS NULL",
                    ids.getFirst(), ids.getLast())).isZero();
            assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID BETWEEN ? AND ? AND RECIPIENT_NM IS NULL AND DETAIL_ADDRESS_ENC IS NULL",
                    ids.getFirst(), ids.getLast())).isEqualTo(cases[i][0]);
            if (i == 2) {
                assertThat(s).containsEntry("purgedShipments", 1201).containsEntry("shipmentBatchCnt", 3);
                assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_NO LIKE '19990109-%' AND (PII_PURGED_AT IS NULL OR RECIPIENT_NM IS NOT NULL)")).isZero();
            }
        }
    }

    @Test
    @DisplayName("T6·T7 시간 한도와 재실행: 실행 한도 1분이면 단계마다 한 묶음만, PARTIALLY_FAILED·남은 건수, 한도를 되돌려 재실행하면 남은 것만 처리해 합계 = 대상")
    void timeLimitThenRerun() {
        List<Long> exp = orders("19990110", 1001, true, -1);
        limit("ORD_EXPIRED_ORDER_PURGE", 1);
        Map<String, Object> r1 = call("ORD_EXPIRED_ORDER_PURGE");
        Map<String, Object> s1 = summary(r1);
        System.out.println("[파기 T6 만료] " + r1.get("BATCH_RUN_STATUS_CD") + " " + r1.get("ERROR_SUMMARY_CN") + " " + s1);
        assertThat(r1.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(r1.get("ERROR_SUMMARY_CN")).isEqualTo("시간 한도로 멈춤, 남은 501건");
        assertThat(s1).containsEntry("deletedOrders", 500).containsEntry("remainingCnt", 501).containsEntry("stoppedByTimeLimit", true);
        limit("ORD_EXPIRED_ORDER_PURGE", 60);
        jdbc.execute("CALL ORD_EXPIRED_ORDER_PURGE_RUN('RERUN', 7, CURDATE(), " + r1.get("BATCH_RUN_ID") + ")");
        Map<String, Object> r2 = lastRun("ORD_EXPIRED_ORDER_PURGE");
        assertThat(r2.get("RERUN_OF_BATCH_RUN_ID")).isEqualTo(r1.get("BATCH_RUN_ID"));
        assertThat(r2.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(summary(r2)).containsEntry("deletedOrders", 501).containsEntry("remainingCnt", 0);
        assertThat(alive(exp)).isZero();

        List<Long> pii = orders("19990111", 1001, false, -1);
        shipments("19990112", 600, -1);
        limit("ORD_PII_PURGE", 1);
        Map<String, Object> p1 = call("ORD_PII_PURGE");
        Map<String, Object> q1 = summary(p1);
        System.out.println("[파기 T6 개인정보] " + p1.get("BATCH_RUN_STATUS_CD") + " " + p1.get("ERROR_SUMMARY_CN") + " " + q1);
        assertThat(p1.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(q1).containsEntry("purgedOrders", 500).containsEntry("purgedShipments", 500).containsEntry("remainingOrders", 501)
                .containsEntry("remainingShipments", 100).containsEntry("remainingCnt", 601).containsEntry("stoppedByTimeLimit", true);
        String purgedAt = jdbc.queryForObject("SELECT MAX(PII_PURGED_AT) FROM ORD_ORDER_DETAIL WHERE ORDER_ID BETWEEN ? AND ?", String.class, pii.getFirst(), pii.getLast());
        limit("ORD_PII_PURGE", 60);
        jdbc.execute("CALL ORD_PII_PURGE_RUN('RERUN', 7, CURDATE(), " + p1.get("BATCH_RUN_ID") + ")");
        Map<String, Object> q2 = summary(lastRun("ORD_PII_PURGE"));
        assertThat(q2).containsEntry("purgedOrders", 501).containsEntry("purgedShipments", 100).containsEntry("remainingCnt", 0);
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID BETWEEN ? AND ? AND PII_PURGED_AT <= ?", pii.getFirst(), pii.getLast(), purgedAt))
                .as("첫 실행에서 처리한 주문의 파기 일시는 그대로").isEqualTo(500);
    }

    @Test
    @DisplayName("T8 주문 하나의 오류: 묶음 중간 주문에서 오류(재사용 금지 값 중복)면 그 주문만 남고 나머지는 지워지며 PARTIALLY_FAILED, 원인을 치운 뒤 재실행하면 남은 1건 (CL-215 A)")
    void failMidBatchThenRerun() {
        List<Long> ids = orders("19990113", 20, true, -1);
        String tenth = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, ids.get(9));
        jdbc.update("INSERT INTO SYS_RETIRED_KEY (RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL, SOURCE_TABLE_NM, SOURCE_ROW_ID, RETIREMENT_REASON_CD, SOURCE_CREATED_AT,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('ORDER_NO', ?, 'ORD_ORDER', 0, 'PAYMENT_EXPIRED_DELETE', NOW(6), 'SYSTEM', 'TEST')", tenth);
        Map<String, Object> r1 = call("ORD_EXPIRED_ORDER_PURGE");
        System.out.println("[파기 T8] " + r1.get("BATCH_RUN_STATUS_CD") + " " + r1.get("ERROR_SUMMARY_CN") + " " + r1.get("RESULT_SUMMARY_JSON"));
        assertThat(r1.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(alive(ids)).isEqualTo(1);
        assertThat(summary(r1)).containsEntry("deletedOrders", 19).containsEntry("errorOrders", 1);
        jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE CREATED_BY = 'TEST'");
        jdbc.execute("CALL ORD_EXPIRED_ORDER_PURGE_RUN('RERUN', 7, CURDATE(), " + r1.get("BATCH_RUN_ID") + ")");
        assertThat(summary(lastRun("ORD_EXPIRED_ORDER_PURGE"))).containsEntry("deletedOrders", 1);
        assertThat(alive(ids)).isZero();
    }

    @Test
    @DisplayName("T9·T10 중복·동시 실행: 같은 날 정기 실행 두 번째는 건너뜀, 두 연결이 동시에 부르면 하나만 처리, 재사용 금지 값은 주문마다 한 번")
    void duplicateAndConcurrentRuns() throws Exception {
        List<Long> ids = orders("19990114", 300, true, -1);
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'ORD_EXPIRED_ORDER_PURGE' AND r.BASE_DT = CURDATE()");
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<?>> fs = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++)
                fs.add(ex.submit(() -> { go.await(); jdbc.execute("CALL ORD_EXPIRED_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)"); return null; }));
            go.countDown();
            for (var f : fs) f.get(120, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            ex.shutdown();
        }
        List<Map<String, Object>> runs = jdbc.queryForList("SELECT r.BATCH_RUN_STATUS_CD, r.ERROR_SUMMARY_CN FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE j.JOB_CD = 'ORD_EXPIRED_ORDER_PURGE' AND r.BASE_DT = CURDATE() ORDER BY r.BATCH_RUN_ID");
        System.out.println("[파기 T10] " + runs);
        assertThat(runs.stream().map(x -> x.get("BATCH_RUN_STATUS_CD")).toList()).containsExactlyInAnyOrder("SUCCEEDED", "SKIPPED");
        jdbc.execute("CALL ORD_EXPIRED_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(lastRun("ORD_EXPIRED_ORDER_PURGE").get("BATCH_RUN_STATUS_CD")).as("같은 날 세 번째 정기 실행").isEqualTo("SKIPPED");
        assertThat(alive(ids)).isZero();
        assertThat(count("SELECT COUNT(*) FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_TYPE_CD = 'ORDER_NO' AND RETIRED_KEY_VAL LIKE '19990114-%'")).isEqualTo(300);
    }

    @Test
    @DisplayName("T11 대상이 아닌 행은 그대로: 파기 예정일이 오늘인 주문, 결제 만료가 아닌 주문, 이미 파기된 주문, 예정일이 남은 출고")
    void nonTargetsKept() {
        List<Long> today = orders("19990115", 3, true, 0);
        List<Long> notExpired = orders("19990116", 3, false, 5);
        List<Long> purged = orders("19990117", 3, false, -1);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_PURGED_AT = '2020-01-01 00:00:00' WHERE ORDER_ID BETWEEN ? AND ?", purged.getFirst(), purged.getLast());
        shipments("19990118", 3, 0);
        assertThat(summary(call("ORD_EXPIRED_ORDER_PURGE"))).containsEntry("deletedOrders", 0);
        assertThat(summary(call("ORD_PII_PURGE"))).containsEntry("purgedOrders", 0).containsEntry("purgedShipments", 0);
        assertThat(alive(today) + alive(notExpired) + alive(purged)).isEqualTo(9);
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID BETWEEN ? AND ? AND PII_PURGED_AT = '2020-01-01 00:00:00'", purged.getFirst(), purged.getLast())).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID BETWEEN ? AND ? AND PII_PURGED_AT IS NULL", today.getFirst(), notExpired.getLast()))
                .isEqualTo(6);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_NO LIKE '19990118-%' AND PII_PURGED_AT IS NULL")).isEqualTo(3);
    }

    /** 다른 연결이 주문 행 하나를 쥔 동안 파기를 돌린다. 잠금 대기 한도는 호출 연결만 2초로 (기본 50초) */
    private Map<String, Object> runWhileLocked(String job, long lockedOrder, Runnable whileWaiting, long holdMs) throws Exception {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = ? AND r.BASE_DT = CURDATE()", job);
        javax.sql.DataSource ds = jdbc.getDataSource();
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (java.sql.Connection holder = ds.getConnection()) {
            holder.setAutoCommit(false);
            try (Statement st = holder.createStatement()) {
                st.executeQuery("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_ID = " + lockedOrder + " FOR UPDATE").close();
            }
            java.util.concurrent.Future<?> f = ex.submit(() -> jdbc.execute((ConnectionCallback<Void>) c -> {
                try (Statement st = c.createStatement()) {
                    st.execute("SET SESSION innodb_lock_wait_timeout = 2");
                    try {
                        st.execute("CALL " + job + "_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
                    } finally {
                        st.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT");
                    }
                }
                return null;
            }));
            Thread.sleep(500);
            if (whileWaiting != null) {
                try (Statement st = holder.createStatement()) {
                    whileWaiting.run();
                }
            }
            Thread.sleep(holdMs);
            holder.commit();
            f.get(120, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            ex.shutdown();
        }
        return lastRun(job);
    }

    @Test
    @DisplayName("T13 잠금 대기 한도: 잠긴 주문 1건만 되돌리고 lockTimeoutOrders = 1·PARTIALLY_FAILED, 나머지는 처리, 다음 실행에서 그 주문도 처리")
    void lockTimeoutSkipsOneOrder() throws Exception {
        List<Long> ids = orders("19990119", 5, true, -1);
        Map<String, Object> r = runWhileLocked("ORD_EXPIRED_ORDER_PURGE", ids.get(2), null, 3000);
        System.out.println("[파기 T13 만료] " + r.get("BATCH_RUN_STATUS_CD") + " " + r.get("ERROR_SUMMARY_CN") + " " + r.get("RESULT_SUMMARY_JSON"));
        assertThat(r.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(r.get("ERROR_SUMMARY_CN")).isEqualTo("잠금 대기로 건너뜀 1건");
        assertThat(summary(r)).containsEntry("deletedOrders", 4).containsEntry("lockTimeoutOrders", 1);
        assertThat(alive(ids)).isEqualTo(1);
        assertThat(summary(call("ORD_EXPIRED_ORDER_PURGE"))).containsEntry("deletedOrders", 1);
        assertThat(alive(ids)).isZero();

        List<Long> pii = orders("19990120", 5, false, -1);
        Map<String, Object> p = runWhileLocked("ORD_PII_PURGE", pii.get(2), null, 3000);
        assertThat(p.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(summary(p)).containsEntry("purgedOrders", 4).containsEntry("lockTimeoutOrders", 1);
        assertThat(summary(call("ORD_PII_PURGE"))).containsEntry("purgedOrders", 1);
    }

    /** 실제 DB 이벤트로 한 번 돌린다: 이벤트 세션의 격리 수준은 서버 기본(REPEATABLE READ) 그대로 두고, 그동안 lockSql의 행을 다른 연결이 쥔다 */
    private Map<String, Object> runByEvent(String job, String lockSql) throws Exception {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = ? AND r.BASE_DT = CURDATE()", job);
        jdbc.execute("DROP TABLE IF EXISTS ZZ_PURGE_EVENT");
        jdbc.execute("CREATE TABLE ZZ_PURGE_EVENT (SN INT AUTO_INCREMENT PRIMARY KEY, ISOLATION_VAL VARCHAR(40))");
        try (java.sql.Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try (Statement st = holder.createStatement()) {
                st.executeQuery(lockSql).close();
                jdbc.execute("CREATE EVENT EV_ZZ_PURGE ON SCHEDULE AT NOW() DO BEGIN SET SESSION innodb_lock_wait_timeout = 2;"
                        + " INSERT INTO ZZ_PURGE_EVENT (ISOLATION_VAL) VALUES (@@session.transaction_isolation);"
                        + " CALL " + job + "_RUN('SCHEDULED', NULL, CURDATE(), NULL);"
                        + " INSERT INTO ZZ_PURGE_EVENT (ISOLATION_VAL) VALUES ('END'); END");
                long end = System.currentTimeMillis() + 60_000;
                while (count("SELECT COUNT(*) FROM ZZ_PURGE_EVENT") < 2) {
                    assertThat(System.currentTimeMillis()).as(job + " 이벤트가 60초 안에 끝남").isLessThan(end);
                    Thread.sleep(200);
                }
            } finally {
                holder.rollback();
            }
            assertThat(jdbc.queryForObject("SELECT ISOLATION_VAL FROM ZZ_PURGE_EVENT WHERE SN = 1", String.class)).as("이벤트 세션의 처음 격리 수준").isEqualTo("REPEATABLE-READ");
            Map<String, Object> r = lastRun(job);
            System.out.println("[파기 T13 이벤트] " + job + " " + r.get("BATCH_RUN_STATUS_CD") + " " + r.get("ERROR_SUMMARY_CN") + " " + r.get("RESULT_SUMMARY_JSON"));
            return r;
        } finally {
            jdbc.execute("DROP EVENT IF EXISTS EV_ZZ_PURGE");
            jdbc.execute("DROP TABLE IF EXISTS ZZ_PURGE_EVENT");
        }
    }

    @Test
    @DisplayName("T13 실제 이벤트: 주문 상세·출고 1건이 잠겨 있어도 실행 전체가 실패하지 않고 그 주문(묶음)만 건너뜀, 대상이 아닌 행이 잠긴 것은 영향 없음")
    void lockTimeoutInRealEvent() throws Exception {
        for (String table : List.of("ORD_ORDER", "ORD_ORDER_DETAIL")) {
            List<Long> ids = orders("ORD_ORDER".equals(table) ? "19990124" : "19990125", 5, true, -1);
            Map<String, Object> r = runByEvent("ORD_EXPIRED_ORDER_PURGE", "SELECT ORDER_ID FROM " + table + " WHERE ORDER_ID = " + ids.get(2) + " FOR UPDATE");
            assertThat(r.get("BATCH_RUN_STATUS_CD")).as(table).isEqualTo("PARTIALLY_FAILED");
            assertThat(summary(r)).containsEntry("deletedOrders", 4).containsEntry("lockTimeoutOrders", 1);
            assertThat(alive(ids)).isEqualTo(1);
            call("ORD_EXPIRED_ORDER_PURGE");
        }
        List<Long> pii = orders("19990126", 5, false, -1);
        Map<String, Object> p = runByEvent("ORD_PII_PURGE", "SELECT ORDER_ID FROM ORD_ORDER_DETAIL WHERE ORDER_ID = " + pii.get(2) + " FOR UPDATE");
        assertThat(p.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(summary(p)).containsEntry("purgedOrders", 4).containsEntry("lockTimeoutOrders", 1);

        shipments("19990127", 5, -1);
        Map<String, Object> s = runByEvent("ORD_PII_PURGE", "SELECT SHIPMENT_ID FROM DLV_SHIPMENT WHERE SHIPMENT_NO LIKE '19990127-%' LIMIT 1 FOR UPDATE");
        assertThat(s.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(summary(s)).containsEntry("purgedOrders", 1).containsEntry("remainingShipments", 5);   // 앞에서 건너뛴 주문 1건은 처리됨

        List<Long> notYet = orders("19990128", 3, false, 100);
        Map<String, Object> n = runByEvent("ORD_PII_PURGE", "SELECT ORDER_ID FROM ORD_ORDER_DETAIL WHERE ORDER_ID = " + notYet.get(1) + " FOR UPDATE");
        assertThat(n.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(summary(n)).containsEntry("purgedShipments", 5);
    }

    @Test
    @DisplayName("T12 처리 중 상태 변경: 기다리는 동안 다른 연결이 그 주문의 파기 예정일을 늦추면 잠근 뒤 다시 확인해 처리하지 않음")
    void recheckAfterLock() throws Exception {
        List<Long> ids = orders("19990121", 3, true, -1);
        long target = ids.get(1);
        // 쥔 연결이 예정일을 늦추고 커밋한다(대기 한도 2초 안에)
        Map<String, Object> r = runWhileLocked("ORD_EXPIRED_ORDER_PURGE", target, null, 0);
        assertThat(r).isNotNull();
        List<Long> again = orders("19990122", 3, true, -1);
        long t2 = again.get(1);
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'ORD_EXPIRED_ORDER_PURGE' AND r.BASE_DT = CURDATE()");
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
        try (java.sql.Connection holder = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            try (Statement st = holder.createStatement()) {
                st.executeQuery("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_ID = " + t2 + " FOR UPDATE").close();
                java.util.concurrent.Future<?> f = ex.submit(() -> jdbc.execute("CALL ORD_EXPIRED_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)"));
                Thread.sleep(800);
                st.executeUpdate("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_END_DT = CURDATE() + INTERVAL 10 DAY WHERE ORDER_ID = " + t2);
                holder.commit();
                f.get(120, java.util.concurrent.TimeUnit.SECONDS);
            }
        } finally {
            ex.shutdown();
        }
        Map<String, Object> s = summary(lastRun("ORD_EXPIRED_ORDER_PURGE"));
        System.out.println("[파기 T12] " + s);
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID = ?", t2)).as("늦춘 주문은 남음").isEqualTo(1);
        assertThat(s).containsEntry("deletedOrders", 2).containsEntry("lockTimeoutOrders", 0);
    }

    @Test
    @DisplayName("T16 출고 묶음의 잠금 영향: 출고 5,000건 파기 중 마지막 묶음의 대상 출고 행을 계속 고쳐도 한 묶음 이상 기다리지 않음(가장 긴 대기를 기록)")
    void shipmentBatchLockImpact() throws Exception {
        shipments("19990123", 5000, -1);
        long probe = jdbc.queryForObject("SELECT MAX(SHIPMENT_ID) FROM DLV_SHIPMENT WHERE SHIPMENT_NO LIKE '19990123-%'", Long.class);
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'ORD_PII_PURGE' AND r.BASE_DT = CURDATE()");
        java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
        long maxWait = 0;
        int probes = 0;
        long t0 = System.nanoTime();
        try {
            java.util.concurrent.Future<?> f = ex.submit(() -> jdbc.execute("CALL ORD_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)"));
            while (!f.isDone()) {
                long a = System.nanoTime();
                jdbc.update("UPDATE DLV_SHIPMENT SET UPDATED_AT = NOW(6) WHERE SHIPMENT_ID = ?", probe);
                maxWait = Math.max(maxWait, (System.nanoTime() - a) / 1_000_000);
                probes++;
            }
            f.get();
        } finally {
            ex.shutdown();
        }
        long total = (System.nanoTime() - t0) / 1_000_000;
        Map<String, Object> s = summary(lastRun("ORD_PII_PURGE"));
        System.out.println("[파기 T16] 전체 " + total + "ms, 마지막 묶음 대상 출고 UPDATE " + probes + "번 중 가장 긴 대기 " + maxWait + "ms, " + s);
        assertThat(s).containsEntry("purgedShipments", 5000).containsEntry("shipmentBatchCnt", 11);
        assertThat(probes).as("파기가 도는 동안 여러 번 고쳐 봄").isGreaterThan(5);
        assertThat(maxWait).as("목표 1초 이내 (2번 설계 T16)").isLessThan(1000);
    }

    // ---------------------------------------------------------------- 잠긴 행이 있어도 멈추지 않고 빠뜨리지 않음 (V39, STB-44)

    /** 작업 하나의 시험 재료: 지울 행을 만들고, 그 가운데 하나를 쥐고, 남은 대상을 센다. left = 하나가 잠겼을 때 남아야 할 대상 수 */
    private record Locked(String job, String oldFile, Runnable due, java.util.function.Supplier<String> lockSql, String dueCount, int left) {}

    private List<Locked> lockedJobs() {
        String five = "(SELECT k FROM " + NUMBERS + " x WHERE k <= 5)";
        return List.of(
                new Locked("SYS_NOTIFICATION_PURGE", "V14__sys_batch_events.sql", () -> notifications("ZZN-", 5, "'2000-01-01'"),
                        () -> "SELECT 1 FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = 'ZZN-3' FOR UPDATE", "SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE 'ZZN-%'", 1),
                new Locked("ORD_REQUEST_IP_PURGE", "V26__purge_batch_events.sql", () -> {
                    jdbc.update("UPDATE ORD_ORDER SET ORDERED_AT = CURDATE() - INTERVAL 4 MONTH WHERE ORDER_ID IN (1, 2, 3)");
                    jdbc.update("UPDATE ORD_ORDER_DETAIL SET ORDER_REQUEST_IP = '10.0.0.1' WHERE ORDER_ID IN (1, 2, 3)");
                }, () -> "SELECT 1 FROM ORD_ORDER_DETAIL WHERE ORDER_ID = 2 FOR UPDATE", "SELECT COUNT(*) FROM ORD_ORDER_DETAIL WHERE ORDER_ID IN (1, 2, 3) AND ORDER_REQUEST_IP IS NOT NULL", 1),
                new Locked("PAY_WEBHOOK_INBOX_PURGE", "V26__purge_batch_events.sql", () -> clone("PAY_PG_WEBHOOK_INBOX", "PG_WEBHOOK_INBOX_ID", 1, five,
                        Map.of("DEDUPLICATION_KEY_VAL", "CONCAT('zz-lock-', n.k)", "RECEIVED_AT", "CURDATE() - INTERVAL 13 MONTH")),
                        () -> "SELECT 1 FROM PAY_PG_WEBHOOK_INBOX WHERE PG_WEBHOOK_INBOX_ID = " + max("PAY_PG_WEBHOOK_INBOX", "PG_WEBHOOK_INBOX_ID") + " FOR UPDATE",
                        "SELECT COUNT(*) FROM PAY_PG_WEBHOOK_INBOX WHERE DEDUPLICATION_KEY_VAL LIKE 'zz-lock-%'", 1),
                new Locked("DLV_CANCELED_REQUEST_PURGE", "V26__purge_batch_events.sql", () -> clone("DLV_SHIPMENT_REQUEST", "SHIPMENT_REQUEST_ID", 5, five,
                        Map.of("SHIPMENT_REQUEST_KEY_VAL", "CONCAT('zz-lock-', n.k)", "REQUESTED_AT", "'2019-01-01'", "CANCELED_AT", "CURDATE() - INTERVAL 6 YEAR")),
                        () -> "SELECT 1 FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_KEY_VAL = 'zz-lock-3' FOR UPDATE",
                        "SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_KEY_VAL LIKE 'zz-lock-%'", 1),
                new Locked("INV_COMMITMENT_PURGE", "V26__purge_batch_events.sql", () -> {
                    jdbc.update("UPDATE PRM_DISCOUNT_POLICY_DAILY_STAT SET RECALCULATION_CLOSED_AT = COALESCE(RECALCULATION_CLOSED_AT, NOW(6))");   // 할인 실적이 확정되지 않으면 남긴다 (V121). 여기서는 잠금만 본다
                    assertThat(jdbc.update("UPDATE INV_STOCK_COMMITMENT SET COMMITTED_AT = '2015-01-01' WHERE STOCK_COMMITMENT_STATUS_CD = 'CLOSED'")).as("종결 확보").isGreaterThan(1);
                }, () -> "SELECT 1 FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID = (SELECT m FROM (SELECT MAX(STOCK_COMMITMENT_ID) m FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_STATUS_CD = 'CLOSED') x) FOR UPDATE",
                        "SELECT COUNT(*) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_STATUS_CD = 'CLOSED'", 1),
                new Locked("INV_RETENTION_PURGE", "V26__purge_batch_events.sql", () -> {
                    for (String k : List.of("L1", "L2", "L3")) reconRun("'2015-01-01'", k);
                }, () -> "SELECT 1 FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_KEY_VAL = 'TEST:L2' FOR UPDATE", "SELECT COUNT(*) FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_KEY_VAL LIKE 'TEST:L%'", 1),
                new Locked("MBR_RETENTION_PURGE", "V26__purge_batch_events.sql", () -> {
                    String ago = "NOW(6) - INTERVAL 90 DAY";
                    for (String k : List.of("a", "b", "c")) {
                        long d = device("zz-lock-" + k, "PC", ago);
                        token(d, "zz-fam-" + k, 1, ago, "NULL");
                        token(d, "zz-fam-" + k, 2, ago, "NULL");
                    }
                // 계열의 토큰 2개 가운데 하나만 쥔다: 계열과 그 기기가 통째로 남아야 한다 (토큰 2 + 기기 1)
                }, () -> "SELECT 1 FROM MBR_DEVICE_SESSION WHERE REFRESH_TOKEN_HASH = UNHEX(SHA2('zz-fam-b2', 256)) FOR UPDATE",
                        "SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE DEVICE_IDENTIFIER_VAL LIKE 'zz-lock-%' OR REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL LIKE 'zz-fam-%'", 3),
                new Locked("BATCH_RUN_PURGE", "V38__purge_keep_unfinished.sql", () -> {
                    insertRun("PAY_DAILY_CHECK", "'2015-01-01'", null);
                    insertRun("PAY_DAILY_CHECK", "'2015-01-02'", insertRun("PAY_DAILY_CHECK", "'2015-01-01'", null));
                    insertRun("PAY_DAILY_CHECK", "'2015-01-03'", null);
                // 재실행을 쥔다: 그것이 가리키는 원래 실행도 남아야 한다
                }, () -> "SELECT 1 FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = (SELECT m FROM (SELECT MAX(BATCH_RUN_ID) m FROM SYS_BATCH_RUN WHERE STARTED_AT = '2015-01-02') x) FOR UPDATE",
                        "SELECT COUNT(*) FROM SYS_BATCH_RUN WHERE STARTED_AT < '2016-01-01'", 2),
                new Locked("ORD_TEN_YEAR_PURGE", "V38__purge_keep_unfinished.sql", () -> orders("19990201", 5, false, -1).forEach(i -> age(i, "CURDATE() - INTERVAL 11 YEAR", true)),
                        () -> "SELECT 1 FROM ORD_ORDER WHERE ORDER_ID = " + (max("ORD_ORDER", "ORDER_ID") - 2) + " FOR UPDATE", "SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_NO LIKE '19990201-%'", 1));
    }

    private long max(String table, String pk) {
        return jdbc.queryForObject("SELECT MAX(" + pk + ") FROM " + table, Long.class);
    }

    private void notifications(String prefix, int n, String retain) {
        long t = jdbc.queryForObject("SELECT MIN(NOTIFICATION_SEND_ID) FROM SYS_NOTIFICATION_SEND WHERE RETAIN_UNTIL_AT IS NOT NULL AND SEND_ATTEMPT_SN = 1", Long.class);
        clone("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID", t, "(SELECT k FROM " + NUMBERS + " x WHERE k <= " + n + ")",
                Map.of("SEND_KEY_VAL", "CONCAT('" + prefix + "', n.k)", "VENDOR_REQUEST_NO", "NULL", "RETAIN_UNTIL_AT", retain));
    }

    /** V 파일에 적힌 그 판의 프로시저를 잠깐 설치하고 body를 돌린 뒤 되돌린다 (고치기 전과 견주려고) */
    private void withOld(String job, String file, java.util.concurrent.Callable<Void> body) throws Exception {
        String sql = new String(new org.springframework.core.io.ClassPathResource("db/migration/" + file).getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        int from = sql.indexOf("CREATE PROCEDURE " + job + "_RUN(");
        String now = (String) jdbc.queryForMap("SHOW CREATE PROCEDURE " + job + "_RUN").get("Create Procedure");
        try {
            jdbc.execute("DROP PROCEDURE " + job + "_RUN");
            jdbc.execute(sql.substring(from, sql.indexOf("END$$", from) + 3));
            body.call();
        } finally {
            jdbc.execute("DROP PROCEDURE IF EXISTS " + job + "_RUN");
            jdbc.execute(now);
        }
    }

    @Test
    @DisplayName("V39 실제 이벤트: 지울 행 하나가 잠겨 있으면 그것만 남기고 나머지를 지움(일부 실패로 기록), 풀린 뒤 다음 실행에서 남은 것까지 모두 지움. 고치기 전에는 실행 전체가 실패 (STB-44)")
    void lockedRowIsSkippedThenPurged() throws Exception {
        for (Locked j : lockedJobs()) {
            j.due.run();
            int all = count(j.dueCount);
            withOld(j.job, j.oldFile, () -> {
                assertThat(runByEvent(j.job, j.lockSql.get()).get("BATCH_RUN_STATUS_CD")).as(j.job + " 고치기 전").isEqualTo("FAILED");
                return null;
            });
            System.out.println("[V39] " + j.job + " 고치기 전: 실패, 대상 " + all + " 가운데 남은 것 " + count(j.dueCount));
            restore();
            copy();

            j.due.run();
            Map<String, Object> r = runByEvent(j.job, j.lockSql.get());
            assertThat(r.get("BATCH_RUN_STATUS_CD")).as(j.job + " " + r.get("ERROR_SUMMARY_CN")).isEqualTo("PARTIALLY_FAILED");
            assertThat(((Number) summary(r).get("lockedSkipped")).intValue()).as(j.job).isPositive().isEqualTo(((Number) r.get("FAILURE_CNT")).intValue());
            assertThat(count(j.dueCount)).as(j.job + " 잠긴 것만 남음").isEqualTo(j.left);
            Map<String, Object> again = call(j.job);
            assertThat(again.get("BATCH_RUN_STATUS_CD")).as(j.job + " 다음 실행 " + again.get("ERROR_SUMMARY_CN")).isEqualTo("SUCCEEDED");
            assertThat(count(j.dueCount)).as(j.job + " 다음 실행 뒤 빠진 것").isZero();
            // 잠긴 행이 없을 때는 고치기 전과 똑같이 지운다
            restore();
            copy();
            j.due.run();
            List<Map<String, Object>> before = new java.util.ArrayList<>();
            withOld(j.job, j.oldFile, () -> {
                assertThat(call(j.job).get("BATCH_RUN_STATUS_CD")).as(j.job + " 고치기 전, 잠긴 행 없음").isEqualTo("SUCCEEDED");
                before.add(rowCounts());
                return null;
            });
            restore();
            copy();
            j.due.run();
            assertThat(call(j.job).get("BATCH_RUN_STATUS_CD")).as(j.job + " 고친 뒤, 잠긴 행 없음").isEqualTo("SUCCEEDED");
            assertThat(rowCounts()).as(j.job + " 남은 행 수가 고치기 전과 같음").isEqualTo(before.getFirst());
            System.out.println("[V39] " + j.job + " 고친 뒤: 대상 " + all + ", 잠긴 동안 남은 것 " + j.left + ", 다음 실행 뒤 0");
            restore();
            copy();
        }
    }

    @Test
    @DisplayName("V39 실제 이벤트: 알림 정리가 도는 동안 새 알림을 넣어도 기다리지 않음. 고치기 전에는 정리가 읽은 자리마다 잠겨 새 알림이 기다림 (STB-44 조건 2)")
    void newNotificationDoesNotWait() throws Exception {
        String[] oldResult = new String[1];
        withOld("SYS_NOTIFICATION_PURGE", "V14__sys_batch_events.sql", () -> {
            oldResult[0] = insertWhilePurging();
            return null;
        });
        restore();
        copy();
        String now = insertWhilePurging();
        System.out.println("[V39] 정리 중 새 알림: 고치기 전 " + oldResult[0] + " / 고친 뒤 " + now);
        assertThat(oldResult[0]).as("고치기 전").startsWith("1205");
        assertThat(now).as("고친 뒤").startsWith("OK");
        assertThat(Integer.parseInt(now.split(" ")[1])).as("걸린 시간(ms)").isLessThan(1000);
        assertThat(count("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE 'ZZN-%'")).as("지울 알림").isZero();
    }

    /** 정리 이벤트를 띄우고, 기한이 남은 알림 하나(발송 처리 중)를 쥔 채 새 알림을 넣어 본다. "OK 걸린ms" 또는 "오류번호 걸린ms" */
    private String insertWhilePurging() throws Exception {
        notifications("ZZN-", 200, "'2000-01-01'");
        notifications("ZZZ-LIVE-", 1, "NOW(6) + INTERVAL 30 DAY");
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'SYS_NOTIFICATION_PURGE' AND r.BASE_DT = CURDATE()");
        jdbc.execute("DROP TABLE IF EXISTS ZZ_PURGE_EVENT");
        jdbc.execute("CREATE TABLE ZZ_PURGE_EVENT (SN INT AUTO_INCREMENT PRIMARY KEY)");
        List<String> c = cols("SYS_NOTIFICATION_SEND", "NOTIFICATION_SEND_ID");
        String sel = String.join(", ", c.stream().map(x -> x.equals("SEND_KEY_VAL") ? "?" : x).toList());
        long t = jdbc.queryForObject("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = 'ZZZ-LIVE-1'", Long.class);
        // 새 알림의 값은 미리 읽어 둔다: 넣는 문장이 다른 행을 읽느라 기다리는 일이 없게
        jdbc.execute("CREATE TABLE ZZ_NEW_SEND AS SELECT * FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = " + t);
        try (java.sql.Connection holder = jdbc.getDataSource().getConnection(); java.sql.Connection sender = jdbc.getDataSource().getConnection()) {
            holder.setAutoCommit(false);
            sender.setAutoCommit(false);
            try (Statement h = holder.createStatement(); Statement s = sender.createStatement()) {
                h.executeQuery("SELECT 1 FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = " + t + " FOR UPDATE").close();
                jdbc.execute("CREATE EVENT EV_ZZ_PURGE ON SCHEDULE AT NOW() DO BEGIN CALL SYS_NOTIFICATION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL); INSERT INTO ZZ_PURGE_EVENT () VALUES (); END");
                Thread.sleep(3000);   // 고치기 전 판은 쥔 행에서 기다리는 중이고, 고친 판은 이미 끝났다
                s.execute("SET SESSION innodb_lock_wait_timeout = 2");
                long at = System.nanoTime();
                String result;
                try (java.sql.PreparedStatement p = sender.prepareStatement("INSERT INTO SYS_NOTIFICATION_SEND (" + String.join(", ", c) + ") SELECT " + sel + " FROM ZZ_NEW_SEND")) {
                    p.setString(1, "ZZN-1-NEW");   // 정리가 이미 지나간 자리
                    p.executeUpdate();
                    result = "OK";
                } catch (java.sql.SQLException e) {
                    result = String.valueOf(e.getErrorCode());
                }
                result += " " + (System.nanoTime() - at) / 1_000_000;
                sender.rollback();
                s.execute("SET SESSION innodb_lock_wait_timeout = DEFAULT");
                holder.rollback();
                long end = System.currentTimeMillis() + 60_000;
                while (count("SELECT COUNT(*) FROM ZZ_PURGE_EVENT") < 1) {
                    assertThat(System.currentTimeMillis()).as("정리가 60초 안에 끝남").isLessThan(end);
                    Thread.sleep(200);
                }
                return result;
            }
        } finally {
            jdbc.execute("DROP EVENT IF EXISTS EV_ZZ_PURGE");
            jdbc.execute("DROP TABLE IF EXISTS ZZ_PURGE_EVENT");
            jdbc.execute("DROP TABLE IF EXISTS ZZ_NEW_SEND");
        }
    }

    /** 테이블마다 남은 행 수와, 비운 IP를 볼 수 있게 IP가 남은 행 수 */
    private Map<String, Object> rowCounts() {
        Map<String, Object> m = new java.util.TreeMap<>();
        for (String t : TABLES) m.put(t, count("SELECT COUNT(*) FROM " + t));
        m.put("ip", count("SELECT COUNT(ORDER_REQUEST_IP) FROM ORD_ORDER_DETAIL") + count("SELECT COUNT(REQUEST_IP) FROM ORD_ORDER_RECORD") + count("SELECT COUNT(PAYMENT_REQUEST_IP) FROM PAY_PAYMENT"));
        return m;
    }

    @Test
    @DisplayName("V39 겹침: 지울 대사 실행을 고른 뒤 잠그기 전에 새 재고 예외가 그 실행을 가리키면 지우지 않고, 같이 고른 다른 실행은 다음 실행에서 지움 (STB-44)")
    void newReferenceWhilePurging() throws Exception {
        long a = reconRun("'2015-01-01'", "R1"), b = reconRun("'2015-01-01'", "R2");
        String now = (String) jdbc.queryForMap("SHOW CREATE PROCEDURE INV_RETENTION_PURGE_RUN").get("Create Procedure");
        int at = now.indexOf("START TRANSACTION;", now.indexOf("each_run: LOOP"));
        assertThat(at).isPositive();
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'INV_RETENTION_PURGE' AND r.BASE_DT = CURDATE()");
        try {
            jdbc.execute("DROP PROCEDURE INV_RETENTION_PURGE_RUN");
            jdbc.execute(now.substring(0, at) + "DO SLEEP(3); " + now.substring(at));
            java.util.concurrent.CompletableFuture<Void> f = java.util.concurrent.CompletableFuture.runAsync(() -> jdbc.execute("CALL INV_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)"));
            Thread.sleep(1500);
            exception(a, "NOW(6)");
            f.get(60, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            jdbc.execute("DROP PROCEDURE IF EXISTS INV_RETENTION_PURGE_RUN");
            jdbc.execute(now);
        }
        assertThat(lastRun("INV_RETENTION_PURGE").get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(((Number) summary(lastRun("INV_RETENTION_PURGE")).get("referencedRolledBack")).intValue()).as("참조 때문에 되돌린 것은 따로 셈").isPositive();
        assertThat(jdbc.queryForList("SELECT RECONCILIATION_RUN_ID FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_KEY_VAL LIKE 'TEST:R%'", Long.class)).contains(a);
        assertThat(call("INV_RETENTION_PURGE").get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForList("SELECT RECONCILIATION_RUN_ID FROM INV_RECONCILIATION_RUN WHERE RECONCILIATION_RUN_KEY_VAL LIKE 'TEST:R%'", Long.class)).containsExactly(a);
        assertThat(b).isPositive();
    }

    @Test
    @DisplayName("V39 겹침: 지울 토큰 계열을 고른 뒤 잠그기 전에 그 기기가 다시 접속하면 기기를 지우지 않음")
    void deviceComesBackWhilePurging() throws Exception {
        run("MBR_RETENTION_PURGE");
        device("zz-back", "PC", "NOW(6) - INTERVAL 90 DAY");
        device("zz-gone", "PC", "NOW(6) - INTERVAL 90 DAY");
        String now = (String) jdbc.queryForMap("SHOW CREATE PROCEDURE MBR_RETENTION_PURGE_RUN").get("Create Procedure");
        int at = now.indexOf("START TRANSACTION;", now.indexOf("each_device: LOOP"));
        assertThat(at).isPositive();
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'MBR_RETENTION_PURGE' AND r.BASE_DT = CURDATE()");
        try {
            jdbc.execute("DROP PROCEDURE MBR_RETENTION_PURGE_RUN");
            jdbc.execute(now.substring(0, at) + "DO SLEEP(3); " + now.substring(at));
            java.util.concurrent.CompletableFuture<Void> f = java.util.concurrent.CompletableFuture.runAsync(() -> jdbc.execute("CALL MBR_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)"));
            Thread.sleep(1500);
            jdbc.update("UPDATE MBR_DEVICE_SESSION SET LAST_ACCESSED_AT = NOW(6) WHERE DEVICE_IDENTIFIER_VAL = 'zz-back'");
            f.get(60, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            jdbc.execute("DROP PROCEDURE IF EXISTS MBR_RETENTION_PURGE_RUN");
            jdbc.execute(now);
        }
        assertThat(jdbc.queryForList("SELECT DEVICE_IDENTIFIER_VAL FROM MBR_DEVICE_SESSION WHERE DEVICE_IDENTIFIER_VAL LIKE 'zz-%'", String.class)).containsExactly("zz-back");
    }
}
