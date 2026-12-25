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
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V47이 이미 배송 완료된 상품의 자동 구매 확정 예정일을 채우는 규칙 (주문 OC-396 A). V47 파일의 SET·UPDATE 문장을 그대로 읽어 여러 상황에서 다시 실행한다.
 * 근거가 있을 때만 채우고, 모르면 비워 둔다. 테스트 데이터 주문 상품 3(출고)을 배송 완료로 바꿔 쓰고 되돌린다.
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
        assertThat(jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'DELIVERED', DELIVERED_AT = ? WHERE ORDER_ITEM_ID = ?", DELIVERED, ITEM)).isEqualTo(1);
        policy("7", "2026-01-01 00:00:00", null);
    }

    @Test
    @DisplayName("변경 기록이 없고 값이 한 번도 고쳐지지 않았으면 지금 값: 12-01 도착, 7일 → 12-09")
    void unchangedPolicy() {
        assertThat(backfill()).isEqualTo("2026-12-09");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_STATUS_CD <> 'DELIVERED' AND AUTO_PURCHASE_CONFIRM_DUE_DT IS NOT NULL", Integer.class))
                .as("확정됐거나 반품·취소된 상품은 손대지 않는다").isZero();
    }

    @Test
    @DisplayName("배송 완료 앞뒤로 기준이 바뀌었으면 배송 완료 때의 값. 지금 값이 7일이어도 10일로 받은 고객은 12-12")
    void changedPolicy() {
        policy("7", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        change("2026-11-01 09:00:00", "7", "14");
        change("2026-11-20 09:00:00", "14", "10");
        change("2026-12-05 09:00:00", "10", "7");
        assertThat(backfill()).isEqualTo("2026-12-12");
    }

    @Test
    @DisplayName("배송 완료 뒤의 기록만 있으면 그 기록의 바꾸기 전 값: 10일 → 12-12")
    void onlyLaterChange() {
        policy("14", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        change("2026-12-05 09:00:00", "10", "14");
        assertThat(backfill()).isEqualTo("2026-12-12");
    }

    @Test
    @DisplayName("근거가 없으면 비워 둔다: 기록 없이 고쳐진 값, 정책값이 생기기 전의 배송 완료, 허용 범위 밖의 값")
    void unknownStaysEmpty() {
        policy("7", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        assertThat(backfill()).as("기록 없이 고쳐짐").isNull();
        policy("7", "2026-12-03 00:00:00", null);
        assertThat(backfill()).as("정책값이 생기기 전").isNull();
        policy("7", "2026-01-01 00:00:00", "2026-12-05 09:00:00");
        change("2026-12-05 09:00:00", "0", "7");
        assertThat(backfill()).as("범위 밖").isNull();
    }

    @Test
    @DisplayName("DB가 막는다: 배송 완료 + 8일보다 이른 예정일, 예정일보다 이른 자동 확정")
    void checks() {
        assertThatThrownBy(() -> jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = '2026-12-08' WHERE ORDER_ITEM_ID = ?", ITEM))
                .rootCause().hasMessageContaining("CK_ORD_ORDER_ITEM_DETAIL_AUTO_CONFIRM_DUE");
        String confirm = "UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = '2026-12-12', ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED', PURCHASE_CONFIRMATION_METHOD_CD = 'AUTO',"
                + " PURCHASE_CONFIRMED_AT = ?, FINAL_STATUS_REACHED_AT = ? WHERE ORDER_ITEM_ID = ?";
        assertThatThrownBy(() -> jdbc.update(confirm, "2026-12-11 02:00:00", "2026-12-11 02:00:00", ITEM)).rootCause().hasMessageContaining("CK_ORD_ORDER_ITEM_DETAIL_AUTO_CONFIRM_DUE");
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

    /** 정책값 행의 지금 값, 생긴 때, 고친 때 */
    private void policy(String days, String createdAt, String updatedAt) {
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ?, CREATED_AT = ?, UPDATED_AT = ?, UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ? WHERE CODE_ID = ?",
                days, createdAt, updatedAt, updatedAt == null ? null : "ADMIN", updatedAt == null ? null : "1", code);
    }

    private void change(String at, String before, String after) {
        jdbc.update("INSERT INTO SYS_DATA_CHANGE_LOG (LOGGED_AT, TARGET_TABLE_NM, TARGET_ROW_ID, CHANGED_COLUMN_JSON, BEFORE_VALUE_JSON, AFTER_VALUE_JSON, CHANGE_CHANNEL_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 'SYS_CODE', ?, '[\"ATTR1_VAL\"]', JSON_OBJECT('ATTR1_VAL', ?), JSON_OBJECT('ATTR1_VAL', ?), 'SCREEN', 'ADMIN', '1')", at, code, before, after);
    }

    /** V47의 SET 3개와 UPDATE를 실행하고 상품 3의 예정일을 돌려준다 */
    private String backfill() {
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = NULL");
        List<String> sql;
        try {
            String file = new ClassPathResource("db/migration/V47__ord_auto_purchase_confirm_due.sql").getContentAsString(StandardCharsets.UTF_8);
            sql = Arrays.stream(file.replaceAll("(?m)^--.*$", "").split(";\\s*\\n")).map(String::strip).filter(s -> s.startsWith("SET @") || s.startsWith("UPDATE ")).toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        assertThat(sql).hasSize(4);
        sql.forEach(jdbc::execute);
        return jdbc.queryForObject("SELECT CAST(AUTO_PURCHASE_CONFIRM_DUE_DT AS CHAR) FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", String.class, ITEM);
    }
}
