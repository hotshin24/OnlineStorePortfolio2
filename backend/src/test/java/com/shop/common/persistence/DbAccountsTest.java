package com.shop.common.persistence;

import com.shop.AppAccount;
import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** DB 계정 나누기 (STB-117): 작업 계정이 정리·집계의 주인이 되고 그 일만 할 수 있는지, 조회 계정이 개인정보를 못 보는지 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("testdata")
@AppAccount
class DbAccountsTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired MySQLContainer mysql;
    @Autowired DbAccounts accounts;

    // V94 리뷰 집계, V212 할인 실적, V237 재고 스냅샷, V275 장바구니 정리로 20개에서 24개가 됨.
    @Test
    @DisplayName("모든 프로시저와 이벤트의 주인이 작업 계정이고, 켜진 이벤트 수와 시간대는 그대로다")
    void ownerIsJobAccount() {
        assertThat(jdbc.queryForList("SELECT DISTINCT DEFINER FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = 'shop'", String.class)).containsExactly(AppAccount.JOB + "@%");
        assertThat(jdbc.queryForList("SELECT DISTINCT DEFINER FROM information_schema.EVENTS WHERE EVENT_SCHEMA = 'shop'", String.class)).containsExactly(AppAccount.JOB + "@%");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = 'shop' AND STATUS = 'ENABLED'", Integer.class)).isEqualTo(24);
        assertThat(jdbc.queryForList("SELECT DISTINCT TIME_ZONE FROM information_schema.EVENTS WHERE EVENT_SCHEMA = 'shop'", String.class)).hasSize(1);
        assertThat(jdbc.queryForList("SELECT DISTINCT SECURITY_TYPE FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = 'shop'", String.class)).containsExactly("DEFINER");
    }

    @Test
    @DisplayName("작업 24개가 모두 작업 계정의 권한만으로 끝까지 돈다")
    void everyJobRuns() {
        List<String> jobs = jdbc.queryForList("SELECT ROUTINE_NAME FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = 'shop' AND ROUTINE_NAME LIKE '%\\_RUN' ORDER BY ROUTINE_NAME", String.class);
        assertThat(jobs).hasSize(24);
        List<String> bad = new ArrayList<>();
        for (String j : jobs) {
            jdbc.update("CALL " + j + "('MANUAL', 1, " + (j.contains("AGGREGATE") ? "CURDATE() - INTERVAL 1 DAY" : "CURDATE()") + ", NULL)");
            var r = jdbc.queryForMap("SELECT r.BATCH_RUN_STATUS_CD s, r.ERROR_SUMMARY_CN e FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB b ON b.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE b.JOB_CD = ? ORDER BY r.BATCH_RUN_ID DESC LIMIT 1", j.replaceFirst("_RUN$", ""));
            if (!"SUCCEEDED".equals(r.get("s"))) bad.add(j + " " + r);
        }
        assertThat(bad).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE INV_STOCK_LEDGER SET NORMAL_DELTA_QTY = 0 WHERE 1 = 0", "DELETE FROM INV_STOCK_LEDGER WHERE 1 = 0", "UPDATE INV_STOCK SET NORMAL_QTY = 0 WHERE 1 = 0",
            "SELECT 1 FROM PRD_PRICE_HIST LIMIT 1", "SELECT 1 FROM MBR_LOGIN_ACCOUNT LIMIT 1", "DELETE FROM MBR_MEMBER WHERE 1 = 0", "INSERT INTO ORD_ORDER (ORDER_ID) VALUES (1)",
            "CREATE TABLE ZZ_X (A INT)", "DROP TABLE ORD_ORDER", "DROP PROCEDURE ORD_PII_PURGE_RUN", "CREATE PROCEDURE ZZ_P() SELECT 1", "GRANT SELECT ON shop.ORD_ORDER TO 'reader_flow_test'@'%'"})
    @DisplayName("작업 계정은 재고 원장을 고치지 못하고, 맡은 일 밖의 표와 구조는 건드리지 못한다")
    void jobDenied(String sql) {
        denied(AppAccount.JOB, sql);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT MEMBER_NM FROM MBR_MEMBER LIMIT 1", "SELECT * FROM MBR_MEMBER LIMIT 1", "SELECT PASSWORD_HASH FROM MBR_LOGIN_ACCOUNT LIMIT 1", "SELECT RECIPIENT_NM FROM ORD_ORDER_DETAIL LIMIT 1",
            "SELECT ROAD_ADDR FROM DLV_SHIPMENT LIMIT 1", "SELECT PUSH_TOKEN_VAL FROM MBR_DEVICE_SESSION LIMIT 1", "UPDATE ORD_ORDER SET ORDER_NO = 'x' WHERE 1 = 0", "INSERT INTO SYS_CODE (CODE_ID) VALUES (1)",
            "DELETE FROM SYS_BATCH_RUN WHERE 1 = 0", "CALL ORD_PII_PURGE_RUN('MANUAL', 1, CURDATE(), NULL)"})
    @DisplayName("운영 조회 계정은 개인정보 칸을 읽지 못하고 아무것도 바꾸지 못한다")
    void readerDenied(String sql) {
        denied(AppAccount.READER, sql);
    }

    @Test
    @DisplayName("운영 조회 계정은 주문·재고·실행 이력을 읽는다")
    void readerReads() throws SQLException {
        try (Connection c = as(AppAccount.READER); Statement s = c.createStatement()) {
            for (String q : List.of("SELECT MEMBER_ID, MEMBER_NO, MEMBER_STATUS_CD FROM MBR_MEMBER LIMIT 1", "SELECT * FROM INV_STOCK LIMIT 1", "SELECT COUNT(*) FROM ORD_ORDER_DETAIL",
                    "SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN LIMIT 1")) s.executeQuery(q);
        }
    }

    @Test
    @DisplayName("V 파일이 프로시저를 다시 만들어 주인이 소유 계정이 되어도 다음 마이그레이션이 되돌리고, 두 번 돌려도 같다")
    void takesBackAfterMigration() throws SQLException {
        try (Connection owner = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()); Statement s = owner.createStatement()) {
            s.execute("CREATE PROCEDURE ZZ_MOVE() SELECT COUNT(*) FROM SYS_CODE");
            // 예전에 더 많이 준 권한도 거둔다
            s.execute("GRANT UPDATE, DELETE ON shop.INV_STOCK_LEDGER TO '" + AppAccount.JOB + "'@'%'");
            s.execute("GRANT SELECT ON shop.MBR_MEMBER TO '" + AppAccount.READER + "'@'%'");
            s.execute("CREATE EVENT EV_ZZ_MOVE ON SCHEDULE EVERY 1 DAY STARTS '2030-01-01 03:00:00' DO CALL ZZ_MOVE()");
            try {
                assertThat(definers("ZZ_MOVE")).doesNotContain(AppAccount.JOB + "@%");
                accounts.apply(owner);
                accounts.apply(owner);
                assertThat(definers("ZZ_MOVE")).containsOnly(AppAccount.JOB + "@%").hasSize(2);
            } finally {
                s.execute("DROP EVENT EV_ZZ_MOVE");
                s.execute("DROP PROCEDURE ZZ_MOVE");
            }
        }
        denied(AppAccount.JOB, "CREATE PROCEDURE ZZ_P() SELECT 1");
        denied(AppAccount.JOB, "UPDATE INV_STOCK_LEDGER SET NORMAL_DELTA_QTY = 0 WHERE 1 = 0");
        denied(AppAccount.JOB, "DELETE FROM INV_STOCK_LEDGER WHERE 1 = 0");
        denied(AppAccount.READER, "SELECT MEMBER_NM FROM MBR_MEMBER LIMIT 1");
        ownerIsJobAccount();
    }

    @Test
    @DisplayName("다시 만들기가 중간에 실패하면 앞 주인의 것이 같은 본문으로 남고, 사라진 작업이 있으면 마이그레이션이 실패한다")
    void failureKeepsTheOldOne() throws SQLException {
        try (Connection owner = DriverManager.getConnection(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()); Statement s = owner.createStatement()) {
            s.execute("CREATE PROCEDURE ZZ_KEEP() SELECT COUNT(*) FROM SYS_CODE");
            s.execute("CREATE EVENT EV_ZZ_KEEP ON SCHEDULE EVERY 1 DAY STARTS '2030-01-01 03:00:00' COMMENT '남아야 한다' DO CALL ZZ_KEEP()");
            try (Connection cannot = as(AppAccount.READER)) {   // 만들 권한이 없는 계정으로 바꾸려 한다
                assertThatThrownBy(() -> DbAccounts.move(owner, cannot, "PROCEDURE", "ZZ_KEEP", "Create Procedure")).isInstanceOf(SQLException.class).hasMessageContaining("denied");
                assertThatThrownBy(() -> DbAccounts.move(owner, cannot, "EVENT", "EV_ZZ_KEEP", "Create Event")).isInstanceOf(SQLException.class).hasMessageContaining("denied");
            }
            assertThat(definers("ZZ_KEEP")).hasSize(2).containsOnly(mysql.getUsername() + "@%");
            s.execute("CALL ZZ_KEEP()");
            assertThat(jdbc.queryForMap("SELECT EVENT_COMMENT c, STATUS s FROM information_schema.EVENTS WHERE EVENT_NAME = 'EV_ZZ_KEEP'")).containsEntry("c", "남아야 한다").containsEntry("s", "ENABLED");
            s.execute("DROP EVENT EV_ZZ_KEEP");
            s.execute("DROP PROCEDURE ZZ_KEEP");

            // 비밀번호가 틀리면 아무것도 지우기 전에 멈춘다
            s.execute("CREATE PROCEDURE ZZ_KEEP() SELECT 1");
            assertThatThrownBy(() -> new DbAccounts(new DbAccounts.Account(AppAccount.JOB, "wrong"), new DbAccounts.Account("", null)).apply(owner)).isInstanceOf(SQLException.class);
            assertThat(definers("ZZ_KEEP")).containsExactly(mysql.getUsername() + "@%");
            s.execute("DROP PROCEDURE ZZ_KEEP");

            // 지우고 만드는 사이에 서버가 꺼진 것과 같은 상태
            String event = jdbc.queryForObject("SELECT EVENT_NAME FROM information_schema.EVENTS WHERE EVENT_SCHEMA = 'shop' ORDER BY EVENT_NAME LIMIT 1", String.class);
            String body;
            try (var r = s.executeQuery("SHOW CREATE EVENT " + event)) {
                r.next();
                body = r.getString("Create Event").replaceFirst("DEFINER=`[^`]*`@`[^`]*` ", "");
            }
            s.execute("DROP EVENT " + event);
            assertThatThrownBy(() -> accounts.apply(owner)).hasMessageContaining("DB에 없는 작업").hasMessageContaining(event);
            s.execute(body);
            accounts.apply(owner);
        }
        ownerIsJobAccount();
    }

    @Test
    @DisplayName("서버가 마이그레이션을 하지 않을 때 DB의 판이 다르면 켜지지 않는다")
    void schemaVersion() throws Exception {
        new SchemaVersionCheck(jdbc, true).afterPropertiesSet();
        new SchemaVersionCheck(jdbc, false).afterPropertiesSet();
        assertThatThrownBy(() -> SchemaVersionCheck.check(43, 41)).hasMessageContaining("서버 V43, DB V41");
        assertThatThrownBy(() -> SchemaVersionCheck.check(41, 43)).isInstanceOf(IllegalStateException.class);
    }

    private List<String> definers(String name) {
        return jdbc.queryForList("SELECT DEFINER FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = 'shop' AND ROUTINE_NAME = '" + name + "'"
                + " UNION ALL SELECT DEFINER FROM information_schema.EVENTS WHERE EVENT_SCHEMA = 'shop' AND EVENT_NAME = 'EV_" + name + "'", String.class);
    }

    private void denied(String user, String sql) {
        assertThatThrownBy(() -> {
            try (Connection c = as(user); Statement s = c.createStatement()) {
                s.execute(sql);
            }
        }).as(user + ": " + sql).isInstanceOf(SQLException.class).hasMessageContaining("denied");
    }

    private Connection as(String user) throws SQLException {
        return DriverManager.getConnection(mysql.getJdbcUrl(), user, AppAccount.PASSWORD);
    }
}
