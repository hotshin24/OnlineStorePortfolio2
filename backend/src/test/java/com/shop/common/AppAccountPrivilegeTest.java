package com.shop.common;

import com.shop.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.testcontainers.mysql.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 앱 DB 계정 권한 (시스템 결정 SY-29 A): 콜백 db/callback/afterMigrate__app_grants.sql이 준 권한만으로 되는 일과 막히는 일 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AppAccountPrivilegeTest {

    private static final String APP = "app_priv_test";
    private static final String PW = "App-priv-1!";

    private String before;

    @Autowired
    MySQLContainer mysql;

    @BeforeAll
    void grant() throws SQLException {
        // 예전처럼 DB 전체 권한을 가진 계정에서 시작해도 콜백이 거두는지 함께 본다
        root("CREATE USER '" + APP + "'@'%' IDENTIFIED BY '" + PW + "'", "GRANT ALL PRIVILEGES ON shop.* TO '" + APP + "'@'%'");
        // 이미 쓰던 DB: 원장의 수정·삭제까지 주던 앞의 콜백(12-25까지 main에 있던 파일 그대로)으로 권한을 받은 계정에 새 콜백을 올린다. 옛 권한이 정말 있었는지도 본다
        for (String callback : new String[]{"db/callback_before", "db/callback", "db/callback"}) {   // 마이그레이션 뒤마다 다시 실행돼도 된다
            if (callback.equals("db/callback")) before = before == null ? grants() : before;
            Flyway.configure().dataSource(mysql.getJdbcUrl(), "root", mysql.getPassword())
                    .locations("classpath:db/migration", "classpath:" + callback).placeholders(java.util.Map.of("appUser", APP)).load().migrate();
        }
    }

    @AfterAll
    void drop() throws SQLException {
        root("DROP USER '" + APP + "'@'%'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SYS_PII_ACCESS_LOG", "SYS_PII_ACCESS_LOG_SUBJECT", "SYS_ADMIN_ACTION_LOG", "SYS_DATA_CHANGE_LOG"})
    @DisplayName("로그 테이블은 조회만 되고 수정·삭제·비우기는 막힌다")
    void logsAreAppendOnly(String table) throws SQLException {
        app("SELECT COUNT(*) FROM " + table);
        denied("UPDATE " + table + " SET CREATED_BY = 'x' WHERE 1 = 0");
        denied("DELETE FROM " + table + " WHERE 1 = 0");
        denied("TRUNCATE TABLE " + table);
        denied("ALTER TABLE " + table + " DROP PARTITION pmax");
    }

    @Test
    @DisplayName("재고 원장은 추가와 조회만 되고 수정·삭제·잠금 조회·비우기는 막힌다 (STB-117)")
    void stockLedgerIsAppendOnly() throws SQLException {
        app("SELECT COUNT(*) FROM INV_STOCK_LEDGER");
        denied("UPDATE INV_STOCK_LEDGER SET NORMAL_DELTA_QTY = 0 WHERE 1 = 0");
        denied("DELETE FROM INV_STOCK_LEDGER WHERE 1 = 0");
        denied("SELECT STOCK_LEDGER_ID FROM INV_STOCK_LEDGER WHERE 1 = 0 FOR UPDATE");
        denied("TRUNCATE TABLE INV_STOCK_LEDGER");
        assertThat(before).contains("GRANT INSERT, UPDATE, DELETE ON `shop`.`INV_STOCK_LEDGER`");
        assertThat(grants()).contains("GRANT INSERT ON `shop`.`INV_STOCK_LEDGER`").contains("GRANT INSERT, UPDATE, DELETE ON `shop`.`INV_STOCK`");
    }

    private String grants() throws SQLException {
        try (Connection c = connect(); Statement s = c.createStatement(); var r = s.executeQuery("SHOW GRANTS")) {
            StringBuilder b = new StringBuilder();
            while (r.next()) b.append(r.getString(1)).append('\n');
            return b.toString();
        }
    }

    @Test
    @DisplayName("업무 테이블은 추가·수정·삭제가 되고 로그에는 추가 권한이 있다")
    void businessTables() throws SQLException {
        app("UPDATE ORD_ORDER SET ROW_VER = ROW_VER WHERE 1 = 0", "DELETE FROM ORD_ORDER WHERE 1 = 0",
                "SELECT ORDER_ID FROM ORD_ORDER WHERE 1 = 0 FOR UPDATE");
        try (Connection c = connect(); Statement s = c.createStatement();
             var r = s.executeQuery("SHOW GRANTS")) {
            StringBuilder b = new StringBuilder();
            while (r.next()) b.append(r.getString(1)).append('\n');
            assertThat(b.toString()).contains("GRANT INSERT ON `shop`.`SYS_PII_ACCESS_LOG`")
                    .doesNotContain("ALL PRIVILEGES").doesNotContain("GRANT OPTION");
        }
    }

    @Test
    @DisplayName("테이블 구조, Flyway 이력, 계정 정보는 건드릴 수 없다")
    void noSchemaChange() throws SQLException {
        denied("DROP TABLE ORD_ORDER");
        denied("CREATE TABLE X_HACK (A INT)");
        denied("DROP PROCEDURE SYS_BATCH_RUN_START");
        denied("CREATE EVENT X_HACK ON SCHEDULE AT NOW() DO SELECT 1");   // 자동 작업은 소유 계정만 만든다
        denied("UPDATE flyway_schema_history SET checksum = 0 WHERE 1 = 0");
        denied("SELECT * FROM mysql.user");
    }

    private void denied(String sql) {
        // 1142 테이블 권한 없음, 1044·1370·1227 DB·프로시저·전역 권한 없음
        assertThatThrownBy(() -> app(sql)).as(sql).isInstanceOfSatisfying(SQLException.class,
                e -> assertThat(e.getErrorCode()).as(sql + " → " + e.getMessage()).isIn(1142, 1044, 1370, 1227));
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(mysql.getJdbcUrl(), APP, PW);
    }

    private void app(String... sql) throws SQLException {
        run(connect(), sql);
    }

    private void root(String... sql) throws SQLException {
        run(DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword()), sql);
    }

    private static void run(Connection c, String... sql) throws SQLException {
        try (c; Statement s = c.createStatement()) {
            for (String q : sql) s.execute(q);
        }
    }
}
