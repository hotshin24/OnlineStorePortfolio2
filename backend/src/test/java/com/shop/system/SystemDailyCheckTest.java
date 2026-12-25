package com.shop.system;

import com.shop.TestcontainersConfiguration;
import com.shop.system.service.SystemDailyCheckService;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static com.shop.system.service.SystemDailyCheckService.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 시스템 매일 검증의 설계 규칙 (구현 IM-735 A~IM-738 A): 처음에는 위반 0, 규칙마다 잘못된 행을 만들면 그 규칙만 찾고, 규칙대로 지운 대상과 오래된 로그는 찾지 않는다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SystemDailyCheckTest.Clocks.class})
class SystemDailyCheckTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 5, 50);
    static final String BY = "'SYSTEM', 'test'";

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SystemDailyCheckService checks;

    private List<String> violated() {
        List<String> out = new ArrayList<>();
        for (String r : RULES) {
            if (r.startsWith("STAT_")) continue;   // 테스트 데이터의 통계 행은 예시 며칠뿐이라 stats()에서 집계를 돌려 따로 본다
            List<String> rows = checks.sample(r, 20);
            if (!rows.isEmpty()) out.add(r + rows);
        }
        return out;
    }

    private void only(String rule, int n) {
        assertThat(violated()).as("위반 규칙").hasSize(1).first().asString().startsWith(rule + "[");
        assertThat(checks.count(rule)).isEqualTo(n);
    }

    private void hist(String table, long id, String col, String before, String after, String at) {
        jdbc.update("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, BEFORE_STATUS_CD, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, ?, ?, ?, ?, " + BY + ", ?)", table, id, col, before, after, at, at);
    }

    private void change(String table, long id, Long actionLogId, String at) {
        jdbc.update("INSERT INTO SYS_DATA_CHANGE_LOG (LOGGED_AT, TARGET_TABLE_NM, TARGET_ROW_ID, CHANGED_COLUMN_JSON, CHANGE_CHANNEL_CD, ADMIN_ACTION_LOG_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, ?, '[\"X\"]', 'SCREEN', ?, " + BY + ", ?)", at, table, id, actionLogId, at);
    }

    private void reserved(String type, String val, String table, long id, String at) {
        jdbc.update("INSERT INTO SYS_RETIRED_KEY (RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL, SOURCE_TABLE_NM, SOURCE_ROW_ID, RETIREMENT_REASON_CD, SOURCE_CREATED_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, ?, ?, 'PRE_APPROVAL_DELETE', ?, " + BY + ", ?)", type, val, table, id, at, at);
    }

    private static final String D5 = "2026-12-05 10:00:00";

    @Test
    @DisplayName("테스트 데이터는 통계 말고 위반 0")
    void clean() {
        assertThat(violated()).isEmpty();
    }

    @Test
    @Transactional
    @DisplayName("상태 이력 대상: 없는 스타일·없는 테이블은 위반, 승인 전 삭제한 스타일과 그 컬러·8일 넘은 행은 아님 (SY-1 B, IM-736 A, IM-737 A)")
    void statusHistTarget() {
        hist("PRD_STYLE", 990001, "SALE_STATUS_CD", "READY", "ON_SALE", "2026-11-27 23:59:59");   // 8일 전 0시보다 이름
        reserved("STYLE_NO", "ZZ26STS001", "PRD_STYLE", 990002, "2026-12-05 11:00:00");
        hist("PRD_STYLE", 990002, "STYLE_STAGE_CD", null, "PLANNING", D5);
        hist("PRD_STYLE_COLOR", 990003, "SALE_STATUS_CD", "READY", "ON_SALE", D5);   // 뒤에 스타일 삭제가 있었다
        assertThat(checks.sample(STATUS_HIST_TARGET, 20)).isEmpty();
        hist("PRD_STYLE", 990004, "SALE_STATUS_CD", "READY", "ON_SALE", D5);
        hist("PRD_STYLE_COLOR", 990005, "SALE_STATUS_CD", "READY", "ON_SALE", "2026-12-05 12:00:00");   // 스타일 삭제보다 뒤에 남은 기록
        hist("PRD_NOT_EXISTS", 1, "X", null, "Y", D5);
        assertThat(checks.sample(STATUS_HIST_TARGET, 20)).hasSize(3).anyMatch(s -> s.endsWith("PRD_STYLE:990004"))
                .anyMatch(s -> s.endsWith("PRD_STYLE_COLOR:990005")).anyMatch(s -> s.endsWith("PRD_NOT_EXISTS:1"));
    }

    @Test
    @Transactional
    @DisplayName("상태 값: 그 컬럼의 코드 그룹에 없는 값, 코드 컬럼이 아닌 이력은 보지 않음 (SY-2 A)")
    void statusValue() {
        hist("PRD_STYLE", 1, "SALE_STATUS_CD", "READY", "ON_SALE", D5);
        hist("PRD_STYLE_COLOR", 1, "FIRST_APPROVED_AT", null, "APPROVED", D5);
        assertThat(violated()).isEmpty();
        hist("PRD_STYLE", 1, "SALE_STATUS_CD", "READY", "ONSALE", D5);
        hist("PRD_STYLE", 1, "SALE_STATUS_CD", "REDY", "ON_SALE", D5);
        only(STATUS_HIST_VALUE, 2);
    }

    @Test
    @Transactional
    @DisplayName("변경 로그 대상: 탈퇴 회원의 상세·로그인 계정·세트 SKU는 아님, 없는 회원 상세와 없는 창고는 위반. 없는 작업 로그 (SY-8 A)")
    void changeLog() {
        Long withdrawn = jdbc.queryForObject("SELECT MIN(MEMBER_ID) FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'WITHDRAWN'", Long.class);
        assertThat(withdrawn).isNotNull();
        change("MBR_MEMBER_DETAIL", withdrawn, null, D5);
        change("MBR_LOGIN_ACCOUNT", 990001, null, D5);
        change("PRD_SET_COMPONENT", jdbc.queryForObject("SELECT MIN(SKU_ID) FROM PRD_SKU", Long.class), null, D5);
        assertThat(violated()).isEmpty();
        change("MBR_MEMBER_DETAIL", 990002, null, D5);
        change("SCM_WAREHOUSE", 990003, null, D5);
        only(CHANGE_LOG_TARGET, 2);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE TARGET_ROW_ID IN (990002, 990003)");
        change("SCM_WAREHOUSE", 1, 99999999L, D5);
        only(ACTION_LOG_REF, 1);
    }

    @Test
    @Transactional
    @DisplayName("작업 로그의 대상 행과 작업 관리자 (SY-8 A)")
    void actionLog() {
        String sql = "INSERT INTO SYS_ADMIN_ACTION_LOG (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, RESULT_CD, REQUEST_IP, TARGET_TABLE_NM, TARGET_ROW_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, 'UPDATE', 'ORD_ORDER', 'SUCCESS', '10.0.0.1', ?, ?, " + BY + ", ?)";
        jdbc.update(sql, D5, 7, "ORD_ORDER", 1, D5);
        assertThat(violated()).isEmpty();
        jdbc.update(sql, D5, 7, "ORD_ORDER", 990001, D5);
        only(ACTION_LOG_TARGET, 1);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_ROW_ID = 990001");
        jdbc.update(sql, D5, 990001, "ORD_ORDER", 1, D5);
        only(LOG_ADMIN, 1);
    }

    @Test
    @Transactional
    @DisplayName("재사용 금지 값이 지금 테이블에 다시 쓰임 (SY-14 A)")
    void reusedKey() {
        reserved("STYLE_NO", "ZZ26STS009", "PRD_STYLE", 990001, D5);
        assertThat(violated()).isEmpty();
        reserved("STYLE_NO", jdbc.queryForObject("SELECT MIN(STYLE_NO) FROM PRD_STYLE", String.class), "PRD_STYLE", 990002, D5);
        reserved("ORDER_NO", jdbc.queryForObject("SELECT MIN(ORDER_NO) FROM ORD_ORDER", String.class), "ORD_ORDER", 990003, D5);
        reserved("SEASON_ABBREVIATION", jdbc.queryForObject("SELECT MIN(SEASON_CD) FROM PRD_SEASON", String.class), "PRD_SEASON", 990004, D5);
        only(RESERVED_KEY_REUSED, 3);
    }

    @Test
    @Transactional
    @DisplayName("데이터 변경 대상 목록: 중복과 없는 컬럼 (SY-6 A), 조회 권한 없는 역할 (AD-39 A)")
    void listsAndRoles() {
        jdbc.update("UPDATE SYS_CODE SET ATTR2_VAL = 'NOT_A_COLUMN' WHERE CODE_GROUP_CD = 'DATA_CHANGE_TARGET' AND CODE_CD = 'DCT_0001'");
        jdbc.update("UPDATE SYS_CODE a JOIN SYS_CODE b ON b.CODE_GROUP_CD = a.CODE_GROUP_CD AND b.CODE_CD = 'DCT_0002' SET a.ATTR1_VAL = b.ATTR1_VAL, a.ATTR2_VAL = b.ATTR2_VAL"
                + " WHERE a.CODE_GROUP_CD = 'DATA_CHANGE_TARGET' AND a.CODE_CD = 'DCT_0003'");
        only(CHANGE_TARGET_LIST, 2);
        jdbc.update("DELETE rp FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_ROLE r ON r.ADMIN_ROLE_ID = rp.ADMIN_ROLE_ID JOIN SYS_ADMIN_PERMISSION p ON p.ADMIN_PERMISSION_ID = rp.ADMIN_PERMISSION_ID"
                + " WHERE r.ROLE_CD = 'LOGISTICS' AND p.MENU_CD = 'DLV_SHIPMENT' AND p.PERMISSION_ACTION_CD = 'READ'");
        assertThat(checks.sample(ROLE_READ, 20)).containsExactly("LOGISTICS:DLV_SHIPMENT");
    }

    @Test
    @Transactional
    @DisplayName("배치 실행 참조·자기 재실행 (BT-21 A, BT-13 A), 대체 발송 짝 (NT-6 A), PG 코드 (SY-20 A)")
    void batchNotificationPg() {
        jdbc.update("UPDATE INV_RECONCILIATION_RUN SET BATCH_RUN_ID = 99999999, CREATED_AT = ? ORDER BY RECONCILIATION_RUN_ID LIMIT 1", D5);
        only(BATCH_RUN_REF, 1);
        jdbc.update("UPDATE SYS_BATCH_RUN SET RERUN_OF_BATCH_RUN_ID = BATCH_RUN_ID, STARTED_AT = ? WHERE EXECUTION_TRIGGER_CD = 'RERUN' ORDER BY BATCH_RUN_ID LIMIT 1", D5);
        assertThat(checks.count(BATCH_SELF_RERUN)).isEqualTo(1);
        Long fallback = jdbc.queryForObject("SELECT MIN(NOTIFICATION_SEND_ID) FROM SYS_NOTIFICATION_SEND WHERE FALLBACK_OF_NOTIFICATION_SEND_ID IS NOT NULL", Long.class);
        assertThat(fallback).isNotNull();
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET SEND_KEY_VAL = 'X:OTHER', CREATED_AT = ? WHERE NOTIFICATION_SEND_ID = ?", D5, fallback);
        assertThat(checks.sample(NOTIFICATION_FALLBACK, 20)).containsExactly(String.valueOf(fallback));
        jdbc.update("UPDATE PAY_PAYMENT SET PG_CD = 'TOSS_PAYMENT', CREATED_AT = ? ORDER BY PAYMENT_ID LIMIT 1", D5);
        assertThat(checks.sample(PG_VENDOR, 20)).hasSize(1).first().asString().endsWith("TOSS_PAYMENT");
    }

    @Test
    @DisplayName("상품 판매 집계와 매출 집계의 날짜별 합계 (STB-57): 정상 0건, 상품 집계만 빠진 날·금액이 다른 날·매출 집계가 빠진 날을 8일 밖까지 찾고, 집계가 늦으면 통과가 아니라 미검증")
    void productSumByDay() {
        long maxRun = jdbc.queryForObject("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN", Long.class);
        List<String> tables = List.of("SYS_STAT_DAILY_SALES", "SYS_STAT_DAILY_MEMBER", "PRD_SKU_SALES_DAILY_STAT");
        for (String t : tables) {
            jdbc.execute("CREATE TABLE ZZ_" + t + " AS SELECT * FROM " + t);
            jdbc.update("DELETE FROM " + t);   // 예시 행은 두 집계의 날짜가 서로 다르다
        }
        jdbc.execute("CREATE TABLE ZZ_PAID AS SELECT ORDER_ID, PAYMENT_COMPLETED_AT FROM ORD_ORDER");
        try {
            jdbc.update("UPDATE SYS_BATCH_RUN SET BASE_DT = '2026-11-01' WHERE BATCH_RUN_ID = 16");   // 예시 실행의 기준 일자(12-09)가 시험의 오늘보다 뒤다
            assertThatThrownBy(() -> checks.count(STAT_PRODUCT_SUM)).as("집계한 적이 없으면 미검증").hasMessageContaining("끝나지 않음");
            List<Long> paid = jdbc.queryForList("SELECT o.ORDER_ID FROM ORD_ORDER o LEFT JOIN ORD_MEMBER_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID"
                    + " WHERE o.PAYMENT_COMPLETED_AT IS NOT NULL AND COALESCE(d.ORDER_TEST_ACCOUNT_YN, 'N') = 'N' ORDER BY 1 LIMIT 3", Long.class);
            String[] days = {"2026-11-15", "2026-12-01", "2026-12-04"};
            for (int i = 0; i < 3; i++) jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = ? WHERE ORDER_ID = ?", days[i] + " 10:00:00", paid.get(i));
            for (String base : List.of("2026-11-20", "2026-11-28", "2026-12-04")) aggregate("SYS_STAT_DAILY_AGGREGATE_RUN", base);
            for (String base : List.of("2026-11-20", "2026-11-28", "2026-12-04")) aggregate("PRD_SALES_AGGREGATE_RUN", base);

            // 늦음: 두 작업 모두 12-04까지만. 그때까지는 맞지만 통과로 적지 않는다. 그 안에서 찾은 위반은 위반이다
            assertThatThrownBy(() -> checks.count(STAT_PRODUCT_SUM)).hasMessageContaining("2026-12-05").hasMessageContaining("2026-12-04");
            aggregate("SYS_STAT_DAILY_AGGREGATE_RUN", "2026-12-05");
            assertThatThrownBy(() -> checks.count(STAT_PRODUCT_SUM)).as("한쪽만 끝남").hasMessageContaining("2026-12-04");
            jdbc.update("UPDATE PRD_SKU_SALES_DAILY_STAT SET ORDER_AMT = ORDER_AMT + 1 WHERE SALES_DT = '2026-12-01' LIMIT 1");
            assertThat(checks.sample(STAT_PRODUCT_SUM, 20)).containsExactly("2026-12-01");
            jdbc.update("UPDATE PRD_SKU_SALES_DAILY_STAT SET ORDER_AMT = ORDER_AMT - 1 WHERE SALES_DT = '2026-12-01' AND ORDER_AMT % 10 = 1");

            aggregate("PRD_SALES_AGGREGATE_RUN", "2026-12-05");
            assertThat(checks.sample(STAT_PRODUCT_SUM, 20)).as("정상").isEmpty();
            jdbc.update("DELETE FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = '2026-12-01'");
            jdbc.update("UPDATE PRD_SKU_SALES_DAILY_STAT SET ORDER_AMT = ORDER_AMT + 1000 WHERE SALES_DT = '2026-12-04' LIMIT 1");
            assertThat(checks.sample(STAT_PRODUCT_SUM, 20)).containsExactly("2026-12-01", "2026-12-04");
            aggregate("PRD_SALES_AGGREGATE_RUN", "2026-12-05");
            jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE SALES_DT = '2026-12-01'");
            assertThat(checks.sample(STAT_PRODUCT_SUM, 20)).as("매출 집계 쪽이 빠짐").containsExactly("2026-12-01");
            aggregate("SYS_STAT_DAILY_AGGREGATE_RUN", "2026-12-05");
            // 다시 계산하는 규칙이 보지 않는 8일 밖
            jdbc.update("UPDATE PRD_SKU_SALES_DAILY_STAT SET ORDER_AMT = ORDER_AMT + 1000 WHERE SALES_DT = '2026-11-15' LIMIT 1");
            assertThat(checks.sample(STAT_PRODUCT, 20)).isEmpty();
            assertThat(checks.sample(STAT_PRODUCT_SUM, 20)).containsExactly("2026-11-15");
        } finally {
            jdbc.update("UPDATE ORD_ORDER o JOIN ZZ_PAID z ON z.ORDER_ID = o.ORDER_ID SET o.PAYMENT_COMPLETED_AT = z.PAYMENT_COMPLETED_AT");
            jdbc.execute("DROP TABLE ZZ_PAID");
            for (String t : tables) {
                jdbc.update("DELETE FROM " + t);
                jdbc.update("INSERT INTO " + t + " SELECT * FROM ZZ_" + t);
                jdbc.execute("DROP TABLE ZZ_" + t);
            }
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
            jdbc.update("UPDATE SYS_BATCH_RUN SET BASE_DT = '2026-12-09' WHERE BATCH_RUN_ID = 16");
        }
    }

    private void aggregate(String procedure, String base) {
        jdbc.update("UPDATE SYS_BATCH_RUN SET ONCE_PER_BASE_DATE_YN = 'N' WHERE BATCH_RUN_ID > 17");   // 같은 기준 일자를 다시 돌린다
        jdbc.execute("CALL " + procedure + "('SCHEDULED', NULL, '" + base + "', NULL)");
        assertThat(jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN ORDER BY BATCH_RUN_ID DESC LIMIT 1", String.class)).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("통계 = 다시 계산한 값 (ST-35 A, IM-738 A): 집계 직후 0, 값이 틀리거나 행이 빠지거나 남으면 위반, 8일 밖은 보지 않음")
    void stats() {
        long maxRun = jdbc.queryForObject("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN", Long.class);
        for (String t : List.of("SYS_STAT_DAILY_SALES", "SYS_STAT_DAILY_MEMBER", "PRD_SKU_SALES_DAILY_STAT")) jdbc.execute("CREATE TABLE ZZ_" + t + " AS SELECT * FROM " + t);
        List<Long> moved = jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE PAYMENT_COMPLETED_AT IS NOT NULL ORDER BY ORDER_ID LIMIT 2", Long.class);
        jdbc.execute("CREATE TABLE ZZ_PAID AS SELECT ORDER_ID, PAYMENT_COMPLETED_AT FROM ORD_ORDER");
        try {
            for (long id : moved) jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = '2026-12-04 10:00:00' WHERE ORDER_ID = ?", id);   // 대조 기간 안에 매출이 있게
            jdbc.execute("CALL SYS_STAT_DAILY_AGGREGATE_RUN('SCHEDULED', NULL, '2026-12-05', NULL)");
            jdbc.execute("CALL PRD_SALES_AGGREGATE_RUN('SCHEDULED', NULL, '2026-12-05', NULL)");
            assertThat(jdbc.queryForList("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", String.class, maxRun)).containsOnly("SUCCEEDED").hasSize(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = '2026-12-04'", Integer.class)).isPositive();
            for (String r : List.of(STAT_SALES, STAT_MEMBER, STAT_PRODUCT, STAT_GRADE_SUM)) assertThat(checks.sample(r, 20)).as(r).isEmpty();

            jdbc.update("UPDATE SYS_STAT_DAILY_SALES SET REFUND_REQUEST_COMPLETED_CNT = REFUND_REQUEST_COMPLETED_CNT + 1 WHERE SALES_DT IN ('2026-12-04', '2026-11-27') AND SALES_CHANNEL_CD = 'APP'");
            jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE SALES_DT = '2026-11-28' AND SALES_CHANNEL_CD = 'PC'");
            assertThat(checks.sample(STAT_SALES, 20)).containsExactly("2026-11-28:PC", "2026-12-04:APP");
            jdbc.update("UPDATE SYS_STAT_DAILY_MEMBER SET JOIN_CNT = JOIN_CNT + 1 WHERE STAT_DT = '2026-12-05' AND JOIN_CHANNEL_CD = 'PC'");
            jdbc.update("UPDATE SYS_STAT_DAILY_MEMBER SET ACTIVE_MEMBER_CNT = ACTIVE_MEMBER_CNT + 1 WHERE STAT_DT = '2026-12-05' AND JOIN_CHANNEL_CD = 'APP'");
            assertThat(checks.sample(STAT_MEMBER, 20)).containsExactly("2026-12-05:PC");   // 상태별 회원 수는 다시 계산하지 않음
            assertThat(checks.sample(STAT_GRADE_SUM, 20)).containsExactly("2026-12-05:APP");
            long sku = jdbc.queryForObject("SELECT MIN(SKU_ID) FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = '2026-12-04'", Long.class);
            jdbc.update("UPDATE PRD_SKU_SALES_DAILY_STAT SET ORDER_AMT = ORDER_AMT + 1000 WHERE SALES_DT = '2026-12-04' AND SKU_ID = ?", sku);
            jdbc.update("INSERT INTO PRD_SKU_SALES_DAILY_STAT (SALES_DT, SKU_ID, STYLE_ID, STYLE_COLOR_ID, ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCELED_AMT, RETURNED_QTY, RETURNED_AMT, AGGREGATED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " SELECT '2026-12-03', SKU_ID, STYLE_ID, STYLE_COLOR_ID, 1, 1000, 0, 0, 0, 0, NOW(6), " + BY + " FROM PRD_SKU_SALES_DAILY_STAT WHERE SALES_DT = '2026-12-04' AND SKU_ID = ?", sku);
            assertThat(checks.sample(STAT_PRODUCT, 20)).containsExactly("2026-12-04:" + sku, "2026-12-03:" + sku);
        } finally {
            jdbc.update("UPDATE ORD_ORDER o JOIN ZZ_PAID z ON z.ORDER_ID = o.ORDER_ID SET o.PAYMENT_COMPLETED_AT = z.PAYMENT_COMPLETED_AT");
            jdbc.execute("DROP TABLE ZZ_PAID");
            for (String t : List.of("SYS_STAT_DAILY_SALES", "SYS_STAT_DAILY_MEMBER", "PRD_SKU_SALES_DAILY_STAT")) {
                jdbc.update("DELETE FROM " + t);
                jdbc.update("INSERT INTO " + t + " SELECT * FROM ZZ_" + t);
                jdbc.execute("DROP TABLE ZZ_" + t);
            }
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        }
    }
}
