package com.shop.delivery;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.test.context.transaction.BeforeTransaction;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 비주문 출고 정리 DLV_NON_ORDER_PURGE (배송 DC-229 A, 재고 IC-291 A, 구현 IM-326 A·IM-329 A).
 * 테스트 데이터 출고 요청 3(협찬) → 출고 3 → 운송장 3을 쓰고, 프로시저를 직접 부른 뒤 건드린 테이블을 되돌린다 (V39부터 프로시저가 안에서 커밋한다).
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class NonOrderPurgeTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txm;
    @Autowired org.testcontainers.mysql.MySQLContainer mysql;

    private static final List<String> TABLES = List.of("DLV_SHIPMENT_REQUEST", "DLV_SHIPMENT_REQUEST_ITEM", "DLV_SHIPMENT", "DLV_SHIPMENT_WAYBILL", "DLV_SHIPMENT_WAYBILL_ITEM",
            "DLV_SHIPMENT_STATUS_HIST", "SYS_BATCH_RUN");

    /** V39부터 프로시저가 안에서 커밋하므로 테스트 트랜잭션으로는 되돌아가지 않는다. 시작 전에 복사해 두고 끝나면 되돌린다 */
    @BeforeTransaction
    void copy() {
        for (String t : TABLES) {
            jdbc.execute("DROP TABLE IF EXISTS ZZ_" + t);
            jdbc.execute("CREATE TABLE ZZ_" + t + " AS SELECT * FROM " + t);
        }
    }

    @AfterTransaction
    void restore() {
        jdbc.execute((ConnectionCallback<Void>) c -> {
            try (java.sql.Statement s = c.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
                s.execute("SET SESSION group_concat_max_len = 100000");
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

    /** 출고 3을 배송 완료로 바꾸고 출고·종결 일시를 준다 (오늘 기준 상대 날짜는 DB의 CURDATE()) */
    private void delivered(String shippedAtExpr, String closedAtExpr) {
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_STATUS_CD = 'DELIVERED', DELIVERED_WAYBILL_CNT = VALID_WAYBILL_CNT, SHIPPED_AT = " + shippedAtExpr
                + ", DELIVERED_AT = " + closedAtExpr + ", CLOSED_AT = " + closedAtExpr + " WHERE SHIPMENT_ID = 3");
        // 테스트 데이터의 요청 3은 일부 출고라 그대로면 끝나지 않은 일이다
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'SHIPPED', REQUEST_COMPLETED_AT = NOW(6) WHERE SHIPMENT_REQUEST_ID = 3");
    }

    private Map<String, Object> lastRun() {
        return jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE j.JOB_CD = 'DLV_NON_ORDER_PURGE' ORDER BY r.BATCH_RUN_ID DESC LIMIT 1");
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    @DisplayName("종결 + 1년이 지나면 수령인 정보만 비우고 행은 남김 (사업연도 신고기한 + 5년 전), 다시 돌려도 그대로")
    void purgesPiiAfterOneYear() {
        delivered("CURDATE() - INTERVAL 13 MONTH", "CURDATE() - INTERVAL 13 MONTH + INTERVAL 1 DAY");
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> run = lastRun();
        assertThat(run.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(run.get("RESULT_SUMMARY_JSON").toString()).contains("\"piiPurgedShipments\": 1").contains("\"deletedShipments\": 0");
        Map<String, Object> s = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3");
        assertThat(s.get("RECIPIENT_NM")).isNull();
        assertThat(s.get("RECIPIENT_MOBILE_PHONE_NUMBER_ENC")).isNull();
        assertThat(s.get("ROAD_ADDR")).isNull();
        assertThat(s.get("DETAIL_ADDRESS_ENC")).isNull();
        assertThat(s.get("PII_PURGED_AT")).isNotNull();
        assertThat(s.get("UPDATED_BY")).isEqualTo("DLV_NON_ORDER_PURGE");
        // 주문 출고는 건드리지 않음
        assertThat(jdbc.queryForObject("SELECT RECIPIENT_NM FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 1", String.class)).isNotNull();

        Object purgedAt = s.get("PII_PURGED_AT");
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(jdbc.queryForObject("SELECT PII_PURGED_AT FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3", Object.class)).isEqualTo(purgedAt);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = 3")).isEqualTo(1);
    }

    /** 출고 1을 본떠 송장 없는 출고를 만든다 */
    private long empty(String no, String status, int days) {
        boolean canceled = status.equals("CANCELED_BEFORE_DISPATCH");
        String at = "CURDATE() - INTERVAL " + days + " DAY";
        jdbc.update("INSERT INTO DLV_SHIPMENT (SHIPMENT_NO, SHIPMENT_STATUS_CD, STATUS_CHANGED_AT, CLOSED_AT, CANCEL_REQUESTED_AT, CANCELED_AT, SHIPMENT_CANCEL_REASON_CD, RECIPIENT_NM, RECIPIENT_MOBILE_PHONE_NUMBER_ENC,"
                + " POSTAL_CODE_VAL, ROAD_ADDR, DETAIL_ADDRESS_ENC, DELIVERY_PLACE_CD, REMOTE_AREA_CD, WAREHOUSE_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT ?, ?, " + at + ", " + (canceled ? at + ", " + at + ", " + at + ", 'OTHER'" : "NULL, NULL, NULL, NULL") + ", '홍길동', X'01', '04524', '세종대로 110', X'02', 'DOOR', 'NONE', WAREHOUSE_ID, 'ADMIN', '7' FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 1", no, status);
        return jdbc.queryForObject("SELECT SHIPMENT_ID FROM DLV_SHIPMENT WHERE SHIPMENT_NO = ?", Long.class, no);
    }

    @Test
    @DisplayName("송장을 받지 못한 빈 출고: 7일이 지나면 받는 사람 정보를 비우고 행은 남김. 7일째와 상품이 담긴 출고는 그대로 (V36)")
    void purgesEmptyShipments() {
        long waiting = empty("20261101-AAAAAA", "AWAITING_DISPATCH", 8), canceled = empty("20261101-BBBBBB", "CANCELED_BEFORE_DISPATCH", 8), recent = empty("20261101-CCCCCC", "AWAITING_DISPATCH", 7);
        int others = count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE RECIPIENT_NM IS NOT NULL") - 2;
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> run = lastRun();
        assertThat(run.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(run.get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
        assertThat(run.get("RESULT_SUMMARY_JSON").toString()).contains("\"piiPurgedEmptyShipments\": 2");
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID IN (?, ?) AND RECIPIENT_NM IS NULL AND RECIPIENT_MOBILE_PHONE_NUMBER_ENC IS NULL AND POSTAL_CODE_VAL IS NULL AND ROAD_ADDR IS NULL AND DETAIL_ADDRESS_ENC IS NULL AND PII_PURGED_AT IS NOT NULL", waiting, canceled)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND RECIPIENT_NM IS NOT NULL AND PII_PURGED_AT IS NULL", recent)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE RECIPIENT_NM IS NOT NULL")).as("상품이 담긴 출고는 그대로").isEqualTo(others);
        jdbc.update("CALL DLV_NON_ORDER_PURGE_RUN('RERUN', 7, CURDATE(), ?)", run.get("BATCH_RUN_ID"));   // 정기 실행은 하루 한 번이라 같은 날 다시는 재실행으로 (BT-14 A)
        assertThat(lastRun().get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(lastRun().get("RESULT_SUMMARY_JSON").toString()).contains("\"piiPurgedEmptyShipments\": 0");
    }

    @Test
    @DisplayName("끝나지 않은 일이 있으면 남김: 빈 출고의 열린 예외와 출발 전 취소 요청, 비주문 출고의 열린 예외(출고, 운송장, 출고 요청)와 끝나지 않은 요청. 끝내면 지움 (V36)")
    void keepsUnfinishedWork() {
        long flagged = empty("20261101-DDDDDD", "AWAITING_DISPATCH", 30), canceling = empty("20261101-EEEEEE", "AWAITING_DISPATCH", 30);
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_MANUAL_CHECK_REASON_CD = 'OTHER', MANUAL_CHECK_FLAGGED_AT = NOW(6) WHERE SHIPMENT_ID = ?", flagged);
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_CANCEL_REASON_CD = 'OTHER', CANCEL_REQUESTED_AT = NOW(6) WHERE SHIPMENT_ID = ?", canceling);
        delivered("CURDATE() - INTERVAL 13 MONTH", "CURDATE() - INTERVAL 13 MONTH + INTERVAL 1 DAY");
        String open = "SHIPMENT_MANUAL_CHECK_REASON_CD = 'OTHER', MANUAL_CHECK_FLAGGED_AT = NOW(6), MANUAL_CHECK_RESOLVED_AT = NULL";
        kept("출고의 열린 예외", "UPDATE DLV_SHIPMENT SET " + open + " WHERE SHIPMENT_ID = 3");
        jdbc.update("UPDATE DLV_SHIPMENT SET MANUAL_CHECK_RESOLVED_AT = NOW(6) WHERE SHIPMENT_ID = 3");
        kept("운송장의 열린 예외", "UPDATE DLV_SHIPMENT_WAYBILL SET SHIPMENT_WAYBILL_" + open.substring("SHIPMENT_".length()) + " WHERE SHIPMENT_ID = 3");
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET MANUAL_CHECK_RESOLVED_AT = NOW(6) WHERE SHIPMENT_ID = 3");
        kept("출고 요청의 열린 예외", "UPDATE DLV_SHIPMENT_REQUEST SET REQUEST_MANUAL_CHECK_REASON_CD = 'OTHER', MANUAL_CHECK_FLAGGED_AT = NOW(6) WHERE SHIPMENT_REQUEST_ID = 3");
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET MANUAL_CHECK_RESOLVED_AT = NOW(6) WHERE SHIPMENT_REQUEST_ID = 3");
        kept("끝나지 않은 요청", "UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'PARTIALLY_SHIPPED', REQUEST_COMPLETED_AT = NULL WHERE SHIPMENT_REQUEST_ID = 3");
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID IN (?, ?) AND PII_PURGED_AT IS NULL AND RECIPIENT_NM IS NOT NULL", flagged, canceling)).isEqualTo(2);

        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'SHIPPED', REQUEST_COMPLETED_AT = NOW(6) WHERE SHIPMENT_REQUEST_ID = 3");
        jdbc.update("UPDATE DLV_SHIPMENT SET MANUAL_CHECK_RESOLVED_AT = NOW(6) WHERE SHIPMENT_ID = ?", flagged);
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_CANCEL_REASON_CD = NULL, CANCEL_REQUESTED_AT = NULL WHERE SHIPMENT_ID = ?", canceling);
        purge();
        assertThat(lastRun().get("RESULT_SUMMARY_JSON").toString()).contains("\"piiPurgedShipments\": 1").contains("\"piiPurgedEmptyShipments\": 2").contains("\"keptUnfinishedShipments\": 0");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("겹침: 빈 출고를 고른 뒤 잠그기 전에 첫 송장을 받으면 받는 사람을 지우지 않음 (V36, V39)")
    void firstWaybillWhilePurging() throws Exception {
        copy();
        // 고르기와 잠그기 사이에 시험에서만 멈춤을 넣는다. 멈춘 동안 두 번째 출고가 첫 송장을 받는다
        long first = empty("20261101-EEEEEE", "AWAITING_DISPATCH", 30), id = empty("20261101-FFFFFF", "AWAITING_DISPATCH", 30);
        String original = (String) jdbc.queryForMap("SHOW CREATE PROCEDURE DLV_NON_ORDER_PURGE_RUN").get("Create Procedure"), mark = "-- 여기서 잠그기 전에 ";
        assertThat(original.split(mark, -1)).hasSize(2);
        try {
            install(original.replace(mark, "DO SLEEP(4);\n    " + mark));
            CompletableFuture<Void> f = CompletableFuture.runAsync(this::purge);
            waitFor(f, "SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE STATE = 'User sleep'");
            new TransactionTemplate(txm).executeWithoutResult(st -> waybill(id));
            f.get(30, TimeUnit.SECONDS);
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND PII_PURGED_AT IS NULL AND RECIPIENT_NM IS NOT NULL", id)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND PII_PURGED_AT IS NOT NULL AND RECIPIENT_NM IS NULL", first)).as("계속 빈 출고는 비움").isEqualTo(1);
        } finally {
            install(original);
            restore();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("다른 처리가 쥔 출고는 기다리지 않고 건너뛰어 일부 실패로 남기고, 풀린 뒤 다음 실행에서 비움. 행 삭제도 같음 (V39, STB-44)")
    void lockedShipmentIsPurgedNextTime() throws Exception {
        copy();
        try {
            long first = empty("20261101-GGGGGG", "AWAITING_DISPATCH", 30), id = empty("20261101-HHHHHH", "AWAITING_DISPATCH", 30);
            Map<String, Object> run = whileLocked(id);
            assertThat(run.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
            assertThat(run.get("RESULT_SUMMARY_JSON").toString()).contains("\"piiPurgedEmptyShipments\": 1").contains("\"lockedSkipped\": 1");
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND RECIPIENT_NM IS NULL", first)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND RECIPIENT_NM IS NOT NULL AND PII_PURGED_AT IS NULL", id)).isEqualTo(1);
            purge();
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND RECIPIENT_NM IS NULL AND PII_PURGED_AT IS NOT NULL", id)).isEqualTo(1);

            delivered("'2019-03-01 10:00:00'", "'2019-03-02 10:00:00'");
            Map<String, Object> del = whileLocked(3);
            assertThat(del.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
            assertThat(del.get("RESULT_SUMMARY_JSON").toString()).contains("\"deletedShipments\": 0").contains("\"piiPurgedShipments\": 0");
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL_ITEM i JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = i.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID = 3")).as("일부만 지워지지 않음").isPositive();
            purge();
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3") + count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = 3")).isZero();
        } finally {
            restore();
        }
    }

    private Map<String, Object> whileLocked(long shipmentId) {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'DLV_NON_ORDER_PURGE' AND r.BASE_DT = CURDATE()");
        new TransactionTemplate(txm).executeWithoutResult(st -> {
            jdbc.queryForObject("SELECT SHIPMENT_ID FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? FOR UPDATE", Long.class, shipmentId);
            CompletableFuture.runAsync(() -> jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)")).orTimeout(20, TimeUnit.SECONDS).join();   // 기다리면 여기서 실패
        });
        return lastRun();
    }

    /** 출고가 첫 송장을 받음 */
    private void waybill(long id) {
        jdbc.queryForObject("SELECT SHIPMENT_ID FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? FOR UPDATE", Long.class, id);
        String cols = "LABEL_ADDRESS_VER, EXTERNAL_VENDOR_ID, COURIER_CUSTOMER_CD, SHIPMENT_WAYBILL_STATUS_CD, WAYBILL_ISSUED_AT, BOX_SIZE_CD, CREATED_BY_TYPE_CD, CREATED_BY";
        jdbc.update("INSERT INTO DLV_SHIPMENT_WAYBILL (SHIPMENT_ID, TRACKING_NO, " + cols + ") SELECT ?, '688888888888', LABEL_ADDRESS_VER, EXTERNAL_VENDOR_ID, COURIER_CUSTOMER_CD, 'WAYBILL_ISSUED',"
                + " WAYBILL_ISSUED_AT, BOX_SIZE_CD, CREATED_BY_TYPE_CD, CREATED_BY FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = 1", id);
        jdbc.update("INSERT INTO DLV_SHIPMENT_WAYBILL_ITEM (SHIPMENT_WAYBILL_ID, SHIPMENT_REQUEST_ITEM_ID, PACKED_QTY, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT (SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ?), MIN(SHIPMENT_REQUEST_ITEM_ID), 1, 'ADMIN', '7' FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = 1", id);
        jdbc.update("UPDATE DLV_SHIPMENT SET VALID_WAYBILL_CNT = VALID_WAYBILL_CNT + 1 WHERE SHIPMENT_ID = ?", id);
    }

    private void install(String create) {
        jdbc.execute("DROP PROCEDURE DLV_NON_ORDER_PURGE_RUN");
        jdbc.execute(create);
    }

    /** 정리 연결이 그 자리에 올 때까지 root로 본다(다른 연결의 상태는 PROCESS 권한이 있어야 읽힌다). 먼저 끝나거나 10초가 지나면 실패 */
    private void waitFor(CompletableFuture<Void> f, String sql) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        try (java.sql.Connection c = java.sql.DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword())) {
            while (true) {
                try (java.sql.Statement q = c.createStatement(); java.sql.ResultSet rs = q.executeQuery(sql)) {
                    rs.next();
                    if (rs.getInt(1) > 0) return;
                }
                assertThat(f.isDone()).as("기다리지 않고 끝남").isFalse();
                assertThat(System.nanoTime()).as("그 상태를 보지 못함: " + sql).isLessThan(end);
                Thread.sleep(150);
            }
        } catch (java.sql.SQLException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private void kept(String why, String sql) {
        assertThat(jdbc.update(sql)).as(why).isPositive();
        purge();
        assertThat(lastRun().get("RESULT_SUMMARY_JSON").toString()).as(why).contains("\"piiPurgedShipments\": 0").contains("\"piiPurgedEmptyShipments\": 0").contains("\"keptUnfinishedShipments\": 1");
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3 AND PII_PURGED_AT IS NULL")).as(why).isEqualTo(1);
    }

    /** 정기 실행은 하루 한 번이라 앞 실행을 지우고 다시 부른다 */
    private void purge() {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'DLV_NON_ORDER_PURGE' AND r.BASE_DT = CURDATE()");
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(lastRun().get("BATCH_RUN_STATUS_CD")).as(String.valueOf(lastRun().get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("1년이 안 되면 아무것도 바꾸지 않음")
    void keepsWithinOneYear() {
        delivered("CURDATE() - INTERVAL 2 MONTH", "CURDATE() - INTERVAL 2 MONTH + INTERVAL 1 DAY");
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(lastRun().get("RESULT_SUMMARY_JSON").toString()).contains("\"piiPurgedShipments\": 0");
        assertThat(jdbc.queryForObject("SELECT RECIPIENT_NM FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3", String.class)).isNotNull();
    }

    @Test
    @DisplayName("출고 사업연도 법인세 신고기한 + 5년이 지나면 상태 이력 → 운송장 상품 → 운송장 → 요청 상품 → 요청 → 출고를 지움")
    void deletesRowsAfterTaxDeadlinePlusFiveYears() {
        delivered("'2019-03-01 10:00:00'", "'2019-03-02 10:00:00'");   // 2019 사업연도 신고기한 2020-03-31 + 5년 = 2025-03-31
        List<Long> waybills = jdbc.queryForList("SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = 3", Long.class);
        assertThat(waybills).isNotEmpty();
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> run = lastRun();
        assertThat(run.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(run.get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
        assertThat(run.get("RESULT_SUMMARY_JSON").toString()).contains("\"deletedShipments\": 1").contains("\"deletedRequests\": 1");
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = 3")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = 3")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = 3")).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = 3 OR SHIPMENT_ID = 3")).isZero();
        // 주문 출고·요청은 그대로
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID IN (1, 2)")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID IN (1, 2, 4)")).isEqualTo(3);
    }

    @Test
    @DisplayName("신고기한은 04-30 (공통코드 CM-52 A, 구현 IM-331 A): 2019년 출고는 2025-04-30까지 남고 그다음 날 지움")
    void taxDeadlineIsApril30() {
        delivered("'2019-03-01 10:00:00'", "'2019-03-02 10:00:00'");
        try {
            // 세션 시각을 바꿔 CURDATE()를 정한다 (테스트 트랜잭션과 같은 연결)
            jdbc.execute("SET TIMESTAMP = UNIX_TIMESTAMP('2025-04-15 05:00:00')");   // 03-31 + 5년은 지났지만 04-30 + 5년 전
            jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3")).isEqualTo(1);
            jdbc.execute("SET TIMESTAMP = UNIX_TIMESTAMP('2025-05-01 05:00:00')");
            jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3")).isZero();
        } finally {
            jdbc.execute("SET TIMESTAMP = DEFAULT");
        }
    }

    @Test
    @DisplayName("주문 요청과 합포장된 비주문 출고는 개인정보도 행도 건드리지 않음 (주문 쪽 기한, 구현 IM-326 A)")
    void skipsShipmentMergedWithOrder() {
        delivered("'2019-03-01 10:00:00'", "'2019-03-02 10:00:00'");
        // 주문 요청 2의 요청 상품 4를 운송장 3에도 담는다 (생성 컬럼은 빼고 복사)
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()"
                + " AND TABLE_NAME = 'DLV_SHIPMENT_WAYBILL_ITEM' AND EXTRA NOT LIKE '%GENERATED%' ORDER BY ORDINAL_POSITION", String.class);
        String list = String.join(", ", cols);
        jdbc.update("INSERT INTO DLV_SHIPMENT_WAYBILL_ITEM (" + list + ") SELECT " + selectWith3(cols) + " FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = 2 AND SHIPMENT_REQUEST_ITEM_ID = 4");
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> run = lastRun();
        assertThat(run.get("RESULT_SUMMARY_JSON").toString()).contains("\"mergedWithOrderShipments\": 1").contains("\"deletedShipments\": 0")
                .contains("\"piiPurgedShipments\": 0");
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = 3 AND RECIPIENT_NM IS NOT NULL")).isEqualTo(1);
    }

    private static String selectWith3(List<String> cols) {
        return String.join(", ", cols.stream().map(c -> c.equals("SHIPMENT_WAYBILL_ID") ? "3" : c).toList());
    }
}
