package com.shop.delivery;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 비주문 출고 정리와 그 뒤에 생긴 참조: 배송 사고(2차, DC-212 A)와 창고 입고(4차, WC-193 A).
 * 고치기 전 프로시저(V39)와 고친 프로시저를 같은 자료에 차례로 깔아 부른다. 고친 파일은 이름의 뒷부분으로 찾아 번호가 정해지기 전에도 돈다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class NonOrderPurgeAccidentTest {

    @Autowired JdbcTemplate jdbc;

    private static final List<String> TABLES = List.of("DLV_SHIPMENT_REQUEST", "DLV_SHIPMENT_REQUEST_ITEM", "DLV_SHIPMENT", "DLV_SHIPMENT_WAYBILL", "DLV_SHIPMENT_WAYBILL_ITEM",
            "DLV_SHIPMENT_STATUS_HIST", "DLV_WAYBILL_ACCIDENT", "DLV_ACCIDENT_APPROVAL_REQUEST", "SCM_RECEIPT", "SYS_STATUS_HIST", "SYS_BATCH_RUN");
    private String original;

    @BeforeEach
    void prepare() throws Exception {
        original = (String) jdbc.queryForMap("SHOW CREATE PROCEDURE DLV_NON_ORDER_PURGE_RUN").get("Create Procedure");
        for (String t : TABLES) {
            jdbc.execute("DROP TABLE IF EXISTS ZZ_" + t);
            jdbc.execute("CREATE TABLE ZZ_" + t + " AS SELECT * FROM " + t);
        }
        install(file("*__dlv_non_order_purge_accident.sql"));
        // 협찬 출고 3을 2019년에 배송 완료한 것으로 (행 삭제 기한 2025-04-30이 지남)
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_STATUS_CD = 'DELIVERED', DELIVERED_WAYBILL_CNT = VALID_WAYBILL_CNT, SHIPPED_AT = '2019-03-01 10:00:00', DELIVERED_AT = '2019-03-02 10:00:00', CLOSED_AT = '2019-03-02 10:00:00' WHERE SHIPMENT_ID = 3");
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET SHIPMENT_REQUEST_STATUS_CD = 'SHIPPED', REQUEST_COMPLETED_AT = NOW(6) WHERE SHIPMENT_REQUEST_ID = 3");
    }

    @AfterEach
    void restore() {
        jdbc.execute((ConnectionCallback<Void>) c -> {
            try (java.sql.Statement s = c.createStatement()) {
                s.execute("SET FOREIGN_KEY_CHECKS = 0");
                try {
                    for (String t : TABLES) {
                        String cols = String.join(", ", columns(t));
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
        install(original);
    }

    @Test
    @DisplayName("끝난 사고: 고치기 전에는 사고 하나 때문에 같은 날 지울 다른 출고까지 남음. 고친 뒤에는 승인 요청, 이력, 사고, 출고 순으로 모두 지움")
    void closedAccidentGoesWithShipment() throws Exception {
        long other = anotherShipment();
        long accident = accident(waybill(3), "CLOSED");
        long hist = insert("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('DLV_WAYBILL_ACCIDENT', " + accident + ", 'ACCIDENT_STATUS_CD', 'CLOSED', '2019-04-01', 'ADMIN', '7')");
        approval(accident, hist);

        install(file("V39__purge_skip_locked.sql"));
        Map<String, Object> before = purge();
        assertThat(before.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
        assertThat(before.get("RESULT_SUMMARY_JSON").toString()).contains("\"deletedShipments\": 0").contains("\"referencedRolledBack\": 2");
        assertThat(shipments(3, other)).as("사고가 없는 출고도 남음").isEqualTo(2);

        install(file("*__dlv_non_order_purge_accident.sql"));
        Map<String, Object> after = purge();
        assertThat(after.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(after.get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
        assertThat(after.get("RESULT_SUMMARY_JSON").toString()).contains("\"deletedShipments\": 2").contains("\"deletedAccidents\": 1").contains("\"referencedRolledBack\": 0");
        assertThat(shipments(3, other)).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_WAYBILL_ACCIDENT WHERE WAYBILL_ACCIDENT_ID = " + accident)).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_ACCIDENT_APPROVAL_REQUEST WHERE WAYBILL_ACCIDENT_ID = " + accident)).isZero();
        assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE STATUS_HIST_ID = " + hist)).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_WAYBILL_ACCIDENT WHERE WAYBILL_ACCIDENT_ID IN (1, 2)")).as("주문 출고의 사고는 그대로").isEqualTo(2);
    }

    @Test
    @DisplayName("끝나지 않은 사고가 달린 출고와 창고 입고가 가리키는 출고는 남기고 세며, 다른 출고는 지움. 사고를 끝내고 입고가 지워지면 그다음 실행에서 지움")
    void keepsOpenAccidentAndReceipt() {
        long returned = anotherShipment(), plain = anotherShipment();
        long accident = accident(waybill(3), "RECEIVED");
        long receipt = receipt(waybill(returned));
        Map<String, Object> run = purge();
        assertThat(run.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(run.get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
        assertThat(run.get("RESULT_SUMMARY_JSON").toString()).contains("\"deletedShipments\": 1").contains("\"skippedReferencedShipments\": 2")
                .contains("\"skippedOpenAccidentShipments\": 1").contains("\"skippedReceiptShipments\": 1");
        assertThat(shipments(3, returned)).isEqualTo(2);
        assertThat(shipments(plain, plain)).isZero();
        assertThat(count("SELECT COUNT(*) FROM SCM_RECEIPT WHERE RECEIPT_ID = " + receipt)).as("입고는 이 작업이 지우지 않음").isEqualTo(1);

        jdbc.update("UPDATE DLV_WAYBILL_ACCIDENT SET ACCIDENT_STATUS_CD = 'CLOSED', ACCIDENT_CLOSE_REASON_CD = 'NO_LOSS' WHERE WAYBILL_ACCIDENT_ID = ?", accident);
        jdbc.update("DELETE FROM SCM_RECEIPT WHERE RECEIPT_ID = ?", receipt);
        assertThat(purge().get("RESULT_SUMMARY_JSON").toString()).contains("\"deletedShipments\": 2").contains("\"deletedAccidents\": 1");
    }

    @Test
    @DisplayName("요청 하나를 두 출고로 나눠 보냈고 한쪽만 남겨야 하면 둘 다 남김. 이어지지 않은 출고는 지움")
    void keepsShipmentsSharingRequest() {
        long second = shipment(3), plain = anotherShipment();
        long wb = waybill(second);
        copy("DLV_SHIPMENT_WAYBILL_ITEM", "SHIPMENT_WAYBILL_ID = 3", Map.of("SHIPMENT_WAYBILL_ID", "" + wb));
        // 요청의 이력이 두 번째 출고를 원인으로 가리킨다 (출발 확정이 남기는 모양)
        jdbc.update("INSERT INTO DLV_SHIPMENT_STATUS_HIST (SHIPMENT_REQUEST_ID, AFTER_TARGET_ROW_VER, HISTORY_EVENT_TYPE_CD, BEFORE_STATUS_CD, AFTER_STATUS_CD, STATUS_CHANGE_REASON_CD, CHANGED_AT, SOURCE_SHIPMENT_ID,"
                + " AFTER_REQUEST_SHIPPED_QTY, AFTER_REQUEST_REMAINING_SHIP_QTY, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (3, 90, 'STATUS_CHANGED', 'PARTIALLY_SHIPPED', 'SHIPPED', 'SHIPPED', '2019-03-02', ?, 2, 0, 'ADMIN', '21')", second);
        receipt(waybill(3));
        Map<String, Object> run = purge();
        assertThat(run.get("BATCH_RUN_STATUS_CD")).as(String.valueOf(run.get("ERROR_SUMMARY_CN"))).isEqualTo("SUCCEEDED");
        assertThat(run.get("RESULT_SUMMARY_JSON").toString()).contains("\"deletedShipments\": 1").contains("\"deletedRequests\": 1").contains("\"skippedReferencedShipments\": 2");
        assertThat(shipments(3, second)).isEqualTo(2);
        assertThat(shipments(plain, plain)).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID IN (3, " + wb + ")")).as("일부만 지워지지 않음").isEqualTo(2);
    }

    @Test
    @DisplayName("이 작업이 지우는 표를 가리키는 외래 키는 아래가 전부다. 새 표가 늘면 여기서 실패해, 정리 작업을 함께 고치게 한다")
    void knowsEveryReference() {
        List<String> refs = jdbc.queryForList("SELECT DISTINCT CONCAT(TABLE_NAME, '.', COLUMN_NAME) FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE()"
                + " AND REFERENCED_TABLE_NAME IN ('DLV_SHIPMENT', 'DLV_SHIPMENT_WAYBILL', 'DLV_WAYBILL_ACCIDENT', 'DLV_ACCIDENT_APPROVAL_REQUEST')"
                + " AND TABLE_NAME <> 'DLV_SHIPMENT_STATUS_HIST'", String.class);
        assertThat(refs).containsExactlyInAnyOrder("DLV_SHIPMENT_WAYBILL.SHIPMENT_ID", "DLV_SHIPMENT_WAYBILL.REISSUED_FROM_SHIPMENT_WAYBILL_ID", "DLV_SHIPMENT_WAYBILL_ITEM.SHIPMENT_WAYBILL_ID",
                "DLV_SHIPMENT_WAYBILL_ITEM.WAYBILL_ACCIDENT_ID", "DLV_SHIPMENT_REQUEST.SOURCE_SHIPMENT_WAYBILL_ID", "DLV_SHIPMENT_REQUEST.SOURCE_WAYBILL_ACCIDENT_ID",
                "DLV_WAYBILL_ACCIDENT.SHIPMENT_WAYBILL_ID", "DLV_ACCIDENT_APPROVAL_REQUEST.WAYBILL_ACCIDENT_ID", "DLV_ACCIDENT_APPROVAL_REQUEST.PREVIOUS_WAYBILL_ACCIDENT_ID",
                "SCM_RECEIPT.RETURNED_SHIPMENT_WAYBILL_ID", "SCM_RECEIPT_LINE.RELEASED_SHIPMENT_WAYBILL_ID");
    }

    // ---- 자료 만들기

    private static int seq = 0;

    /** 협찬 요청 3과 출고 3을 본떠 따로 이어진 한 벌을 만든다 */
    private long anotherShipment() {
        long request = copy("DLV_SHIPMENT_REQUEST", "SHIPMENT_REQUEST_ID = 3", Map.of("SHIPMENT_REQUEST_KEY_VAL", "'NON_ORDER:PURGE-" + (++seq) + "'"), "SHIPMENT_REQUEST_ID");
        long item = copy("DLV_SHIPMENT_REQUEST_ITEM", "SHIPMENT_REQUEST_ID = 3", Map.of("SHIPMENT_REQUEST_ID", "" + request), "SHIPMENT_REQUEST_ITEM_ID");
        long id = shipment(3);
        copy("DLV_SHIPMENT_WAYBILL_ITEM", "SHIPMENT_WAYBILL_ID = 3", Map.of("SHIPMENT_WAYBILL_ID", "" + waybill(id), "SHIPMENT_REQUEST_ITEM_ID", "" + item));
        return id;
    }

    /** 출고와 운송장만 (상품 줄은 부르는 쪽이 넣는다) */
    private long shipment(long from) {
        int n = ++seq;
        long id = copy("DLV_SHIPMENT", "SHIPMENT_ID = " + from, Map.of("SHIPMENT_NO", "'20190301-PRGX" + (char) ('A' + n / 8) + (char) ('A' + n % 8) + "'"), "SHIPMENT_ID");
        copy("DLV_SHIPMENT_WAYBILL", "SHIPMENT_ID = " + from, Map.of("SHIPMENT_ID", "" + id, "TRACKING_NO", "'6777777" + String.format("%05d", n) + "'"), "SHIPMENT_WAYBILL_ID");
        return id;
    }

    private long accident(long waybillId, String status) {
        return insert("INSERT INTO DLV_WAYBILL_ACCIDENT (SHIPMENT_WAYBILL_ID, ACCIDENT_TYPE_CD, ACCIDENT_STATUS_CD, DETECTION_METHOD_CD, DETECTED_AT, ACCIDENT_CLOSE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (" + waybillId + ", 'DELAY', '" + status + "', 'INTERNAL_CHECK', '2019-03-02', " + (status.equals("CLOSED") ? "'NO_LOSS'" : "NULL") + ", 'ADMIN', '7')");
    }

    private void approval(long accidentId, long histId) {
        insert("INSERT INTO DLV_ACCIDENT_APPROVAL_REQUEST (APPROVAL_REQUEST_KEY_VAL, WAYBILL_ACCIDENT_ID, ACCIDENT_ROW_VER, APPROVAL_TYPE_CD, APPROVAL_STATUS_CD, STATUS_CHANGED_AT, MAX_CLAIM_AMT, CURRENT_CLAIM_AMT, AGREED_AMT,"
                + " ACCIDENT_CLOSE_REASON_CD, REQUEST_REASON_CN, EVIDENCE_JSON, REQUESTED_BY_ADMIN_USER_ID, REQUESTED_AT, DECIDED_BY_ADMIN_USER_ID, DECIDED_AT, DECISION_REASON_CN, ACCIDENT_STATUS_HIST_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('purge-test-1', " + accidentId + ", 0, 'CLAIM_WITHDRAWAL', 'APPROVED', '2019-03-21', 10000, 10000, 0, 'CLAIM_WITHDRAWN', '손해 없음', JSON_ARRAY('확인서'), 7, '2019-03-20', 1, '2019-03-21', '확인', "
                + histId + ", 'ADMIN', '7')");
    }

    /** 택배 반송 입고 */
    private long receipt(long waybillId) {
        return insert("INSERT INTO SCM_RECEIPT (RECEIPT_NO, WAREHOUSE_ID, RECEIPT_TYPE_CD, WORK_STATUS_CD, RETURNED_SHIPMENT_WAYBILL_ID, ARRIVED_AT, ARRIVED_BOX_CNT, WORK_PRIORITY_CD, COMPLETED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('RC190305-" + String.format("%04d", 9000 + ++seq) + "', 1, 'CARRIER_RETURN', 'COMPLETED', " + waybillId + ", '2019-03-05', 1, 'NORMAL', '2019-03-05 01:00:00', 'ADMIN', '21')");
    }

    private long waybill(long shipmentId) {
        return jdbc.queryForObject("SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ?", Long.class, shipmentId);
    }

    private int shipments(long a, long b) { return count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID IN (" + a + ", " + b + ")"); }

    private int count(String sql) { return jdbc.queryForObject(sql, Integer.class); }

    private List<String> columns(String table) {
        return jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND EXTRA NOT IN ('VIRTUAL GENERATED', 'STORED GENERATED') ORDER BY ORDINAL_POSITION", String.class, table);
    }

    /** 한 행을 칸 몇 개만 바꿔 복사한다. skip은 자동 번호 칸 */
    private long copy(String table, String where, Map<String, String> change, String... skip) {
        List<String> cols = columns(table).stream().filter(c -> !List.of(skip).contains(c)).toList();
        return insert("INSERT INTO " + table + " (" + String.join(", ", cols) + ") SELECT " + String.join(", ", cols.stream().map(c -> change.getOrDefault(c, c)).toList()) + " FROM " + table + " WHERE " + where);
    }

    private long insert(String sql) {
        return jdbc.execute((ConnectionCallback<Long>) c -> {
            try (java.sql.Statement s = c.createStatement()) {
                assertThat(s.executeUpdate(sql)).isEqualTo(1);
                try (java.sql.ResultSet rs = s.executeQuery("SELECT LAST_INSERT_ID()")) {
                    rs.next();
                    return rs.getLong(1);
                }
            }
        });
    }

    /** 정기 실행은 하루 한 번이라 앞 실행을 지우고 부른다 */
    private Map<String, Object> purge() {
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'DLV_NON_ORDER_PURGE' AND r.BASE_DT = CURDATE()");
        jdbc.execute("CALL DLV_NON_ORDER_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        return jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = 'DLV_NON_ORDER_PURGE' ORDER BY r.BATCH_RUN_ID DESC LIMIT 1");
    }

    /** 마이그레이션 파일에서 이 프로시저의 본문만 꺼낸다 */
    private static String file(String name) throws Exception {
        Resource[] found = new PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/" + name);
        assertThat(found).as(name).hasSize(1);
        String sql = found[0].getContentAsString(StandardCharsets.UTF_8);
        int from = sql.indexOf("CREATE PROCEDURE DLV_NON_ORDER_PURGE_RUN"), to = sql.indexOf("\nEND$$", from);
        assertThat(from).isNotNegative();
        return sql.substring(from, to) + "\nEND";
    }

    private void install(String create) {
        jdbc.execute("DROP PROCEDURE DLV_NON_ORDER_PURGE_RUN");
        jdbc.execute(create);
    }
}
