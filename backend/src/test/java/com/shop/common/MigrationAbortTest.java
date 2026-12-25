package com.shop.common;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * 마이그레이션이 중간에 실패하거나 연결이 끊긴 뒤의 상태와 다시 올리는 법 (V44, V47). 실제 Flyway와 실제 V 파일로 본다.
 * 실패: 다른 연결이 표를 잠가 둘째 문장이 잠금 대기 시간을 넘긴다. 끊김: 둘째 문장이 기다리는 동안 Flyway의 연결을 모두 죽인다.
 * 절차는 docs/db/stabilization/마이그레이션_중단과다시올리기.md.
 */
class MigrationAbortTest {

    /** V47을 올리기 전으로 되돌린다. 새 서버가 아직 돌지 않았을 때만 쓴다 (칸의 값은 모두 V47이 셈한 것이라 잃는 자료가 없다) */
    static final String V47_CODES = "DELETE FROM SYS_CODE_GROUP_COLUMN WHERE CODE_GROUP_ID = 2255; DELETE FROM SYS_CODE WHERE CODE_GROUP_ID = 2255; DELETE FROM SYS_CODE_GROUP WHERE CODE_GROUP_ID = 2255";
    static final String V47_RULES = "ALTER TABLE ORD_ORDER_ITEM_DETAIL DROP CHECK CK_ORD_ORDER_ITEM_DETAIL_AUTO_CONFIRM_DUE, DROP CHECK CK_ORD_ORDER_ITEM_DETAIL_AUTO_CONFIRM_BASIS,"
            + " DROP KEY IX_ORD_ORDER_ITEM_DETAIL_ORDER_ITEM_STATUS_CD_CONFIRM_DUE_DT";
    static final String V47_COLUMNS = "ALTER TABLE ORD_ORDER_ITEM_DETAIL DROP COLUMN AUTO_PURCHASE_CONFIRM_DUE_DT, DROP COLUMN AUTO_PURCHASE_CONFIRM_BASIS_CD";

    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("shop").withUsername("root").withPassword("test").withConfigurationOverride("mysql-conf")
            .withEnv("TZ", "Asia/Seoul").withUrlParam("characterEncoding", "UTF-8").withUrlParam("connectionTimeZone", "Asia/Seoul");

    @BeforeAll
    static void start() { MYSQL.start(); }

    @AfterAll
    static void stop() { MYSQL.stop(); }

    @Test
    @DisplayName("V44: 아무것도 바뀌기 전이나 재고 원장만 바뀐 뒤에 실패하거나 끊겨도 자료는 그대로다. 실패한 기록이 있으면 repair가 필요하고, 그 뒤 처음부터 다시 돌리면 한 번에 올린 것과 같다")
    void v44() throws Exception {
        String clean = prepared("a_clean", "43");
        flyway(clean, "44", 0).migrate();
        // 재고 원장은 입고 예정을 가리켜서 입고 예정을 잠그면 첫 문장부터 기다린다. 재고 확보는 입고 예정만의 이웃이라 둘째 문장에서만 기다린다
        for (String table : List.of("INV_INBOUND_PLAN", "INV_STOCK_COMMITMENT")) for (boolean kill : new boolean[]{false, true}) {
            boolean second = table.equals("INV_STOCK_COMMITMENT");
            String db = prepared("a44_" + (second ? "second_" : "first_") + (kill ? "kill" : "fail"), "43");
            Map<String, String> before = sums(db);
            say(db, stopAt(db, "44", table, kill));
            assertThat(sums(db)).isEqualTo(before);
            assertThat(shape(db, "INV_STOCK_LEDGER").equals(shape(clean, "INV_STOCK_LEDGER"))).as("첫 표가 바뀌었나").isEqualTo(second);
            assertThat(shape(db, "INV_INBOUND_PLAN").equals(shape(clean, "INV_INBOUND_PLAN"))).as("둘째 표는 그대로").isFalse();
            again(db, "44");
            assertThat(shape(db, "INV_INBOUND_PLAN")).isEqualTo(shape(clean, "INV_INBOUND_PLAN"));
            assertThat(shape(db, "INV_STOCK_LEDGER")).isEqualTo(shape(clean, "INV_STOCK_LEDGER"));
            assertThat(sums(db)).isEqualTo(before);
        }
    }

    @Test
    @DisplayName("V47: 칸만 생기고 끊기거나 규칙까지 생기고 끊기면 그대로 다시 돌릴 수 없다(이미 있는 칸). 올리기 전으로 되돌린 뒤 다시 돌리면 한 번에 올린 것과 같고, 자료는 그대로다")
    void v47() throws Exception {
        String clean = prepared("b_clean", "44");
        flyway(clean, "47", 0).migrate();
        assertThat(one(clean, "SELECT COUNT(*) FROM ORD_ORDER_ITEM_DETAIL WHERE AUTO_PURCHASE_CONFIRM_DUE_DT IS NOT NULL")).as("채울 상품이 있어야 시험이 된다").isNotEqualTo("0");
        // SYS_DATA_CHANGE_LOG를 잠그면 채우는 첫 UPDATE에서, SYS_CODE_GROUP을 잠그면 규칙을 건 뒤 코드 행을 넣는 곳에서 멈춘다
        for (String table : List.of("SYS_DATA_CHANGE_LOG", "SYS_CODE_GROUP")) for (boolean kill : new boolean[]{false, true}) {
            boolean rules = table.equals("SYS_CODE_GROUP");
            String db = prepared("b47_" + (rules ? "rules_" : "columns_") + (kill ? "kill" : "fail"), "44");
            Map<String, String> before = sums(db);
            say(db, stopAt(db, "47", table, kill));
            assertThat(one(db, "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME LIKE 'AUTO_PURCHASE_CONFIRM_%' AND TABLE_NAME = 'ORD_ORDER_ITEM_DETAIL'")).isEqualTo("2");
            assertThat(one(db, "SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS WHERE TABLE_SCHEMA = DATABASE() AND CONSTRAINT_NAME LIKE 'CK_ORD_ORDER_ITEM_DETAIL_AUTO_CONFIRM_%'")).isEqualTo(rules ? "2" : "0");
            assertThat(one(db, "SELECT COUNT(*) FROM ORD_ORDER_ITEM_DETAIL WHERE AUTO_PURCHASE_CONFIRM_DUE_DT IS NOT NULL").equals("0")).as("채우다 끊기면 채운 것이 모두 되돌아간다").isEqualTo(!rules);
            assertThat(one(db, "SELECT COUNT(*) FROM SYS_CODE WHERE CODE_GROUP_ID = 2255")).isEqualTo("0");

            flyway(db, "47", 0).repair();
            Throwable t = catchThrowable(() -> flyway(db, "47", 0).migrate());
            say(db, "repair만 하고 다시: " + t);
            assertThat(t).isInstanceOf(FlywayException.class).hasMessageContaining("Duplicate column name");

            run(db, V47_CODES);
            if (rules) run(db, V47_RULES);
            run(db, V47_COLUMNS);
            assertThat(sums(db)).as("되돌린 뒤 자료").isEqualTo(before);
            flyway(db, "47", 0).repair();
            flyway(db, "47", 0).migrate();
            assertThat(shape(db, "ORD_ORDER_ITEM_DETAIL")).isEqualTo(shape(clean, "ORD_ORDER_ITEM_DETAIL"));
            assertThat(sums(db).get("ORD_ORDER_ITEM_DETAIL")).isEqualTo(sums(clean).get("ORD_ORDER_ITEM_DETAIL"));
            say(db, "되돌리고 다시: " + history(db));
        }
    }

    // ---------------------------------------------------------------- 도우미

    /** 시험 자료가 든 DB를 target까지 올린다. 구매 확정된 상품을 배송 완료로 돌려 V47이 채울 것을 만든다 */
    private static String prepared(String db, String target) throws SQLException {
        try (Connection c = connect("shop"); Statement s = c.createStatement()) { s.execute("CREATE DATABASE " + db + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"); }
        Flyway.configure().dataSource(url(db), "root", "test").target("43").locations("classpath:db/migration", "classpath:db/testdata").load().migrate();
        run(db, "UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'DELIVERED', PURCHASE_CONFIRMED_AT = NULL, PURCHASE_CONFIRMATION_METHOD_CD = NULL, FINAL_STATUS_REACHED_AT = NULL"
                + " WHERE ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED' AND DELIVERED_AT IS NOT NULL");
        if (!target.equals("43")) flyway(db, target, 0).migrate();
        return db;
    }

    private static Flyway flyway(String db, String target, int waitSeconds) {
        var f = Flyway.configure().dataSource(url(db), "root", "test").target(target).locations("classpath:db/migration");
        if (waitSeconds > 0) f.initSql("SET SESSION lock_wait_timeout = " + waitSeconds + ", SESSION innodb_lock_wait_timeout = " + waitSeconds);
        return f.load();
    }

    /** 표 하나를 잠가 두고 올린다. kill이면 기다리는 동안 그 DB의 다른 연결을 모두 죽인다 */
    private static String stopAt(String db, String target, String lockedTable, boolean kill) throws Exception {
        Throwable t;
        try (Connection hold = connect(db); Statement h = hold.createStatement()) {
            h.execute("LOCK TABLES " + lockedTable + " WRITE");
            long me = Long.parseLong(first(h, "SELECT CONNECTION_ID()"));
            CompletableFuture<Throwable> run = CompletableFuture.supplyAsync(() -> catchThrowable(() -> flyway(db, target, kill ? 60 : 3).migrate()));
            if (kill) {
                List<String> ids = List.of();
                for (int i = 0; i < 100 && !run.isDone(); i++) {
                    Thread.sleep(200);
                    if (!waiting(db)) continue;
                    ids = others(db, me);
                    break;
                }
                assertThat(ids).as("둘째 문장에서 기다리는 연결").isNotEmpty();
                try (Connection c = connect("shop"); Statement s = c.createStatement()) { for (String id : ids) try { s.execute("KILL " + id); } catch (SQLException gone) { /* 이미 끝남 */ } }
            }
            t = run.get(90, TimeUnit.SECONDS);
        }
        assertThat(t).as("멈춰야 한다").isNotNull();
        return (kill ? "끊김: " : "실패: ") + t.toString().replaceAll("\\s+", " ") + "\n   기록: " + history(db);
    }

    private static boolean waiting(String db) throws SQLException {
        try (Connection c = connect("shop"); Statement s = c.createStatement()) {
            return !"0".equals(first(s, "SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE DB = '" + db + "' AND STATE LIKE 'Waiting for table metadata lock%'"));
        }
    }

    private static List<String> others(String db, long me) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (Connection c = connect("shop"); Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT ID FROM information_schema.PROCESSLIST WHERE DB = '" + db + "' AND ID <> " + me)) {
            while (r.next()) ids.add(r.getString(1));
        }
        return ids;
    }

    /** repair 없이 다시 올려 보고, 안 되면 repair 뒤에 올린다 */
    private static void again(String db, String target) throws SQLException {
        Throwable t = catchThrowable(() -> flyway(db, target, 0).migrate());
        say(db, "repair 없이 다시: " + (t == null ? "됨" : t.toString().replaceAll("\\s+", " ")));
        if (t != null) {
            flyway(db, target, 0).repair();
            flyway(db, target, 0).migrate();
        }
        say(db, "다시 올린 뒤 기록: " + history(db));
    }

    private static String history(String db) throws SQLException {
        return one(db, "SELECT GROUP_CONCAT(CONCAT('V', version, ' success=', success) ORDER BY installed_rank SEPARATOR ', ') FROM flyway_schema_history WHERE version + 0 >= 43");
    }

    /** 표마다 자료의 합. V47의 두 칸은 뺄 수 없어 되돌린 뒤에 견준다. 기록 표는 뺀다 */
    private static Map<String, String> sums(String db) throws SQLException {
        Map<String, String> m = new TreeMap<>();
        try (Connection c = connect(db); Statement s = c.createStatement()) {
            List<String> tables = new ArrayList<>();
            try (ResultSet r = s.executeQuery("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_NAME <> 'flyway_schema_history'")) { while (r.next()) tables.add(r.getString(1)); }
            for (String t : tables) try (ResultSet r = s.executeQuery("CHECKSUM TABLE " + t)) { r.next(); m.put(t, r.getString(2)); }
        }
        return m;
    }

    private static String shape(String db, String table) throws SQLException {
        try (Connection c = connect(db); Statement s = c.createStatement(); ResultSet r = s.executeQuery("SHOW CREATE TABLE " + table)) {
            r.next();
            return r.getString(2).replaceAll("AUTO_INCREMENT=\\d+ ", "");
        }
    }

    private static void run(String db, String sql) throws SQLException {
        try (Connection c = connect(db); Statement s = c.createStatement()) { for (String q : sql.split(";")) s.execute(q); }
    }

    private static String one(String db, String sql) throws SQLException {
        try (Connection c = connect(db); Statement s = c.createStatement()) { return first(s, sql); }
    }

    private static String first(Statement s, String sql) throws SQLException {
        try (ResultSet r = s.executeQuery(sql)) { r.next(); return r.getString(1); }
    }

    private static void say(String db, String what) { System.out.println("[중단시험] " + db + " " + what); }

    private static String url(String db) { return MYSQL.getJdbcUrl().replace("/shop", "/" + db); }

    private static Connection connect(String db) throws SQLException { return DriverManager.getConnection(url(db), "root", "test"); }
}
