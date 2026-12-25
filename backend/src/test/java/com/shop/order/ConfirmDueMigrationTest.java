package com.shop.order;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V47이 이미 배송 완료된 상품의 자동 구매 확정 예정일을 채우는 규칙 (주문 OC-396 A). V47 파일의 SET·UPDATE 문장을 그대로 읽어 여러 상황에서 다시 실행한다.
 * 기록이 있으면 그때의 일수로, 모르면 가장 긴 30일로 정하고 근거를 예외로 적는다 (OC-397 A, OC-398 A).
 * V47이 이미 들어간 표에는 "배송 완료면 예정일이 있다" 검사가 있어 빈 행을 만들 수 없으므로, 채우는 문장은 검사가 없는 임시 복사본(PRE_V47, PRE_V47_SRC)에서 돌린다. 테스트 데이터 주문 상품 3(출고)을 쓴다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class ConfirmDueMigrationTest {

    private static final long ITEM = 3;
    private static final String DELIVERED = "2026-12-01 13:40:00";

    @Autowired JdbcTemplate jdbc;
    private long code;

    @BeforeEach
    void delivered() {
        code = jdbc.queryForObject("SELECT CODE_ID FROM SYS_CODE WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = 'AUTO_PURCHASE_CONFIRM_DAYS'", Long.class);
        for (String t : List.of("PRE_V47", "PRE_V47_SRC")) {
            jdbc.execute("DROP TEMPORARY TABLE IF EXISTS " + t);
            jdbc.execute("CREATE TEMPORARY TABLE " + t + " AS SELECT * FROM ORD_ORDER_ITEM_DETAIL");
            assertThat(jdbc.update("UPDATE " + t + " SET ORDER_ITEM_STATUS_CD = 'DELIVERED', DELIVERED_AT = ? WHERE ORDER_ITEM_ID = ?", DELIVERED, ITEM)).isEqualTo(1);
        }
        policy("7", "2026-01-01 00:00:00", null);
    }

    @Test
    @DisplayName("변경 기록이 없고 값이 한 번도 고쳐지지 않았으면 지금 값: 12-01 도착, 7일 → 12-09")
    void unchangedPolicy() {
        assertThat(backfill()).isEqualTo("2026-12-09 POLICY_AT_DELIVERY");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRE_V47 WHERE ORDER_ITEM_STATUS_CD <> 'DELIVERED' AND AUTO_PURCHASE_CONFIRM_DUE_DT IS NOT NULL", Integer.class))
                .as("확정됐거나 반품·취소된 상품은 손대지 않는다").isZero();
    }

    @Test
    @DisplayName("배송 완료 앞뒤로 기준이 바뀌었으면 배송 완료 때의 값. 지금 값이 7일이어도 10일로 받은 고객은 12-12")
    void changedPolicy() {
        policy("7", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        change("2026-11-01 09:00:00", "7", "14");
        change("2026-11-20 09:00:00", "14", "10");
        change("2026-12-05 09:00:00", "10", "7");
        assertThat(backfill()).isEqualTo("2026-12-12 POLICY_AT_DELIVERY");
    }

    @Test
    @DisplayName("배송 완료 뒤의 기록만 있으면 그 기록의 바꾸기 전 값: 10일 → 12-12")
    void onlyLaterChange() {
        policy("14", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        change("2026-12-05 09:00:00", "10", "14");
        assertThat(backfill()).isEqualTo("2026-12-12 POLICY_AT_DELIVERY");
    }

    @Test
    @DisplayName("근거가 없으면 30일(12-01 → 01-01)로 정하고 예외로 적는다: 기록 없이 고쳐진 값, 정책값이 생기기 전의 배송 완료, 허용 범위 밖의 값")
    void unknownIsException() {
        policy("7", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        assertThat(backfill()).as("기록 없이 고쳐짐").isEqualTo("2027-01-01 MAX_PERIOD_EXCEPTION");
        policy("7", "2026-12-03 00:00:00", null);
        assertThat(backfill()).as("정책값이 생기기 전").isEqualTo("2027-01-01 MAX_PERIOD_EXCEPTION");
        policy("7", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        change("2026-12-05 09:00:00", "0", "7");
        assertThat(backfill()).as("범위 밖").isEqualTo("2027-01-01 MAX_PERIOD_EXCEPTION");
    }

    @Test
    @DisplayName("늦게 안 배송 완료 (DC-277 B): 안 때부터 48시간이 지난 다음 날까지 미룬다. 제때 알았으면 그대로, 기준을 모르는 예외는 31일과 견주어 늦은 날")
    void lateNotice() {
        Map<String, Object> h = jdbc.queryForMap("SELECT ORDER_ITEM_STATUS_HIST_ID AS ID, ORDER_ITEM_ID AS ITEM FROM ORD_ORDER_ITEM_STATUS_HIST h WHERE AFTER_STATUS_CD = 'DELIVERED'"
                + " AND NOT EXISTS (SELECT 1 FROM ORD_ORDER_ITEM_STATUS_HIST c WHERE c.ORDER_ITEM_ID = h.ORDER_ITEM_ID AND c.STATUS_CORRECTION_TYPE_CD = 'ADMIN_ENTRY_ERROR')"
                + " AND 1 = (SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST c WHERE c.ORDER_ITEM_ID = h.ORDER_ITEM_ID AND c.AFTER_STATUS_CD = 'DELIVERED') ORDER BY 1 LIMIT 1");
        long item = ((Number) h.get("ITEM")).longValue(), hist = ((Number) h.get("ID")).longValue();
        for (String t : List.of("PRE_V47", "PRE_V47_SRC"))
            jdbc.update("UPDATE " + t + " SET ORDER_ITEM_STATUS_CD = 'DELIVERED', DELIVERED_AT = (SELECT STATUS_CHANGED_AT FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_STATUS_HIST_ID = ?) WHERE ORDER_ITEM_ID = ?", hist, item);
        LocalDate arrived = jdbc.queryForObject("SELECT DATE(STATUS_CHANGED_AT) FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_STATUS_HIST_ID = ?", LocalDate.class, hist);
        known(hist, arrived.plusDays(1).atTime(10, 0));
        assertThat(backfill(item)).as("다음 날 알았음").isEqualTo(arrived.plusDays(8) + " POLICY_AT_DELIVERY");
        known(hist, arrived.plusDays(15).atTime(10, 0));
        assertThat(backfill(item)).as("15일 뒤 10시에 알았음: 12-10 도착이면 12-28").isEqualTo(arrived.plusDays(18) + " POLICY_AT_DELIVERY");
        policy("7", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        assertThat(backfill(item)).as("기준을 모르면 31일이 더 늦다").isEqualTo(arrived.plusDays(31) + " MAX_PERIOD_EXCEPTION");
        known(hist, arrived.plusDays(40).atTime(10, 0));
        assertThat(backfill(item)).as("40일 뒤에 알았으면 예외여도 더 늦은 날").isEqualTo(arrived.plusDays(43) + " MAX_PERIOD_EXCEPTION");
    }

    private void known(long hist, LocalDateTime at) {
        jdbc.update("UPDATE ORD_ORDER_ITEM_STATUS_HIST SET CREATED_AT = ? WHERE ORDER_ITEM_STATUS_HIST_ID = ?", at, hist);
    }

    @Test
    @DisplayName("DB가 막는다: 예정일 없는 배송 완료, 근거 없는 예정일, 이른 예정일, 31일보다 이른 예외, 예정일보다 이른 자동 확정")
    void checks() {
        blocked("BASIS", DELIVER, DELIVERED, null, null, ITEM);
        blocked("BASIS", DELIVER, DELIVERED, "2026-12-09", null, ITEM);
        blocked("BASIS", DELIVER, DELIVERED, "2026-12-31", "MAX_PERIOD_EXCEPTION", ITEM);
        blocked("BASIS", DELIVER, DELIVERED, "2026-12-09", "SOMETHING_ELSE", ITEM);
        blocked("DUE", DELIVER, DELIVERED, "2026-12-08", "POLICY_AT_DELIVERY", ITEM);
        assertThat(jdbc.update(DELIVER, DELIVERED, "2027-01-01", "MAX_PERIOD_EXCEPTION", ITEM)).isEqualTo(1);
        assertThat(jdbc.update(DELIVER, DELIVERED, "2026-12-26", "HOLD_EXTENDED", ITEM)).as("보류로 미룬 날 (OC-400 A)").isEqualTo(1);
        assertThat(jdbc.update(DELIVER, DELIVERED, "2026-12-12", "POLICY_AT_DELIVERY", ITEM)).isEqualTo(1);
        String confirm = "UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED', PURCHASE_CONFIRMATION_METHOD_CD = 'AUTO',"
                + " PURCHASE_CONFIRMED_AT = ?, FINAL_STATUS_REACHED_AT = ? WHERE ORDER_ITEM_ID = ?";
        blocked("DUE", confirm, "2026-12-11 02:00:00", "2026-12-11 02:00:00", ITEM);
        assertThat(jdbc.update(confirm, "2026-12-12 02:00:00", "2026-12-12 02:00:00", ITEM)).isEqualTo(1);
    }

    @Test
    @DisplayName("V49: 끝난 상품만 지금 상태로 바뀐 이력의 시각으로 채우고, 이력이 없거나 끝나지 않았으면 비워 둔다. 두 번 돌려도 같다 (STB-130)")
    void finalStatusBackfill() throws IOException {
        String file = new ClassPathResource("db/migration/V49__ord_final_status_reached_at.sql").getContentAsString(StandardCharsets.UTF_8);
        String update = file.substring(file.indexOf("    UPDATE ORD_ORDER_ITEM_DETAIL"), file.indexOf("    COMMIT;")).replace("v_from", "0").strip().replaceAll(";$", "");
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET FINAL_STATUS_REACHED_AT = NULL");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = 4 AND AFTER_STATUS_CD = 'CANCELED'");
        jdbc.execute(update);
        String all = "SELECT CONCAT(ORDER_ITEM_ID, ' ', FINAL_STATUS_REACHED_AT) FROM ORD_ORDER_ITEM_DETAIL WHERE FINAL_STATUS_REACHED_AT IS NOT NULL ORDER BY ORDER_ITEM_ID";
        assertThat(jdbc.queryForList(all, String.class)).containsExactly("1 2026-11-18 09:00:00.000000", "2 2026-11-20 16:00:00.000000", "7 2026-11-28 10:00:00.000000",
                "8 2026-11-27 14:00:00.000000", "9 2026-11-30 02:00:10.000000");
        assertThat(jdbc.update(update)).isZero();
    }

    private static final String DELIVER = "UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'DELIVERED', DELIVERED_AT = ?, AUTO_PURCHASE_CONFIRM_DUE_DT = ?,"
            + " AUTO_PURCHASE_CONFIRM_BASIS_CD = ? WHERE ORDER_ITEM_ID = ?";

    private void blocked(String check, String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).rootCause().hasMessageContaining("CK_ORD_ORDER_ITEM_DETAIL_AUTO_CONFIRM_" + check);
    }

    /** 정책값 행의 지금 값, 생긴 때, 고친 때 */
    private void policy(String days, String createdAt, String updatedAt) {
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ?, CREATED_AT = ?, UPDATED_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ? WHERE CODE_ID = ?",
                days, createdAt, updatedAt, updatedAt == null ? null : "ADMIN", updatedAt == null ? null : "1", code);
    }

    private void change(String at, String before, String after) {
        jdbc.update("INSERT INTO SYS_DATA_CHANGE_LOG (LOGGED_AT, TARGET_TABLE_NM, TARGET_ROW_ID, CHANGED_COLUMN_JSON, BEFORE_VALUE_JSON, AFTER_VALUE_JSON, CHANGE_CHANNEL_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 'SYS_CODE', ?, '[\"ATTR1_VAL\"]', JSON_OBJECT('ATTR1_VAL', ?), JSON_OBJECT('ATTR1_VAL', ?), 'SCREEN', 'ADMIN', '1')", at, code, before, after);
    }

    /** V47의 SET 3개와 UPDATE 3개를 임시 복사본에서 실행하고 그 상품의 "예정일 근거"를 돌려준다 */
    private String backfill() {
        return backfill(ITEM);
    }

    private String backfill(long item) {
        jdbc.update("UPDATE PRE_V47 SET AUTO_PURCHASE_CONFIRM_DUE_DT = NULL, AUTO_PURCHASE_CONFIRM_BASIS_CD = NULL");
        List<String> sql;
        try {
            String file = new ClassPathResource("db/migration/V47__ord_auto_purchase_confirm_due.sql").getContentAsString(StandardCharsets.UTF_8);
            sql = Arrays.stream(file.replaceAll("(?m)^--.*$", "").split(";\\s*\\n")).map(String::strip).filter(s -> s.startsWith("SET @") || s.startsWith("UPDATE "))
                    .map(s -> s.replace("FROM ORD_ORDER_ITEM_DETAIL x", "FROM PRE_V47_SRC x").replace("UPDATE ORD_ORDER_ITEM_DETAIL", "UPDATE PRE_V47")).toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        assertThat(sql).hasSize(6);
        sql.forEach(jdbc::execute);
        return jdbc.queryForObject("SELECT CONCAT(AUTO_PURCHASE_CONFIRM_DUE_DT, ' ', AUTO_PURCHASE_CONFIRM_BASIS_CD) FROM PRE_V47 WHERE ORDER_ITEM_ID = ?", String.class, item);
    }
}
