package com.shop.common;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.mysql.MySQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * V42, V43, V46, V48, V49를 문장과 문장 사이마다 멈춘 뒤의 상태와 다시 올리는 법. 실제 Flyway로 본다.
 * 멈추는 법: V 파일의 사본에서 정한 문장 뒤에 없는 표를 읽는 문장(실패)이나 오래 자는 문장(그때 연결을 죽임)을 끼운다. 다시 올릴 때는 원래 파일이다.
 * 마지막으로 "모두 끝났는데 Flyway 기록만 없음"도 본다. 절차는 docs/db/stabilization/마이그레이션_중단과다시올리기.md.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MigrationStopTest {

    /** 그대로 다시 올릴 수 없을 때 먼저 돌리는 SQL */
    static final Map<Integer, String> UNDO = Map.of(
            42, "CREATE PROCEDURE IF NOT EXISTS PRD_SALES_CALC() DO 0; CREATE PROCEDURE IF NOT EXISTS PRD_SALES_AGGREGATE_RUN() DO 0",
            43, "DELETE FROM SYS_NOTIFICATION_TEMPLATE WHERE CREATED_BY = 'FLYWAY:V43'; DELETE FROM SYS_CODE WHERE CODE_ID IN (104653, 104654, 104655);"
                    + " UPDATE SYS_NOTIFICATION_TEMPLATE SET USE_END_AT = NULL WHERE UPDATED_BY = 'FLYWAY:V43'",
            46, "DELETE FROM SYS_CODE_GROUP_COLUMN WHERE CREATED_BY = 'FLYWAY:V46'; DELETE FROM SYS_CODE WHERE CREATED_BY = 'FLYWAY:V46'; DELETE FROM SYS_CODE_GROUP WHERE CREATED_BY = 'FLYWAY:V46';"
                    + " DROP TABLE IF EXISTS PRD_DISCOUNT_LIMIT_CHANGE_REQUEST; ALTER TABLE PRD_STYLE DROP CHECK CK_PRD_STYLE_DISCOUNT_LIMIT_APPLY_END_AT, DROP COLUMN DISCOUNT_LIMIT_APPLY_END_AT",
            48, "", 49, "");

    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("shop").withUsername("root").withPassword("test").withConfigurationOverride("mysql-conf")
            .withEnv("TZ", "Asia/Seoul").withUrlParam("characterEncoding", "UTF-8").withUrlParam("connectionTimeZone", "Asia/Seoul");

    @TempDir Path tmp;
    private int seq;

    @BeforeAll
    void start() throws Exception {
        MYSQL.start();
        create("base");
        Flyway.configure().dataSource(url("base"), "root", "test").target("41").locations("classpath:db/migration", "classpath:db/testdata").load().migrate();
        for (int v : new int[]{42, 43, 46, 48, 49}) {
            Flyway.configure().dataSource(url("base"), "root", "test").target((v - 1) + "?").locations("classpath:db/migration").load().migrate();   // 바로 앞까지 (V45는 없음)
            if (v == 49) run("base", "UPDATE ORD_ORDER_ITEM_DETAIL SET FINAL_STATUS_REACHED_AT = NULL");   // 채울 것이 있게
            sh("mysqldump -uroot -ptest --routines --events --hex-blob base > /tmp/before" + v + ".sql");
        }
    }

    @AfterAll
    static void stop() { MYSQL.stop(); }

    @Test @DisplayName("V42: 통계 프로시저를 지운 뒤 만들기 전에 끊기면 그대로는 못 올린다. 빈 프로시저를 만들어 두고 다시 올리면 같다")
    void v42() throws Exception { everywhere(42); }

    @Test @DisplayName("V43: 어디서 끊겨도 옛 유출 안내만 끝나고 새 안내가 없는 상태는 남지 않는다. 다시 올리면 같다")
    void v43() throws Exception { everywhere(43); }

    @Test @DisplayName("V46: 칸이나 표가 생긴 뒤 끊기면 그대로는 못 올린다. 되돌리고 다시 올리면 같다")
    void v46() throws Exception { everywhere(46); }

    @Test @DisplayName("V48: 어디서 끊겨도, 기록만 없어도 다시 올리면 같다. 설명이 두 번 붙지 않는다")
    void v48() throws Exception { everywhere(48); }

    @Test @DisplayName("V49: 어디서 끊겨도, 기록만 없어도 다시 올리면 같다")
    void v49() throws Exception { everywhere(49); }

    private void everywhere(int v) throws Exception {
        String source = Files.readString(file(v));
        List<String> stmts = split(source);
        String before = restored(v), clean = restored(v);
        flyway(clean, "classpath:db/migration", v).migrate();
        assertThat(changed(before, clean)).as("이 파일이 바꾸는 것이 있어야 시험이 된다").isNotEmpty();
        List<String> bad = new ArrayList<>();
        int inserts = 0;
        for (int k = 1; k <= stmts.size() + 1; k++) {
            boolean done = k > stmts.size();   // 모두 끝났는데 기록만 없음
            if (!done && v == 43 && stmts.get(k - 1).contains("INSERT INTO SYS_NOTIFICATION_TEMPLATE") && inserts++ > 0 && k < stmts.size()) continue;   // 같은 모양의 INSERT 12개는 처음과 마지막만
            for (boolean kill : done ? new boolean[]{true} : new boolean[]{false, true}) {
                String at = "V" + v + (done ? " 끝난 뒤 기록만 없음" : " 문장 " + k + "/" + stmts.size() + (kill ? " 뒤 끊김" : " 뒤 실패") + " [" + head(stmts.get(k - 1)) + "]");
                String db = stopped(v, stmts, k, kill, done);
                System.out.println("[멈춤] " + at + " | 바뀐 것 " + changed(before, db) + " | 기록 " + history(db, v));
                if (!done) flyway(db, "classpath:db/migration", v).repair();
                Throwable t = catchThrowable(() -> flyway(db, "classpath:db/migration", v).migrate());
                List<String> diff = t == null ? changed(clean, db) : List.of();
                if (t == null && diff.isEmpty()) { System.out.println("[멈춤]    → 그대로 다시 올리면 됨"); continue; }
                System.out.println("[멈춤]    → 그대로는 안 됨: " + (t == null ? "다른 곳 " + diff : cause(t)));
                String again = stopped(v, stmts, k, kill, done);
                run(again, UNDO.get(v));
                flyway(again, "classpath:db/migration", v).repair();
                Throwable t2 = catchThrowable(() -> flyway(again, "classpath:db/migration", v).migrate());
                List<String> diff2 = t2 == null ? changed(clean, again) : List.of(cause(t2));
                System.out.println("[멈춤]    → 되돌리는 SQL 뒤: " + (diff2.isEmpty() ? "한 번에 올린 것과 같음" : diff2));
                if (!diff2.isEmpty()) bad.add(at + " " + diff2);
            }
        }
        assertThat(bad).as("되돌리는 SQL로도 같아지지 않는 자리").isEmpty();
    }

    /** 정한 자리에서 멈춘 DB를 새로 만든다 */
    private String stopped(int v, List<String> stmts, int k, boolean kill, boolean done) throws Exception {
        String db = restored(v);
        if (done) {
            flyway(db, "classpath:db/migration", v).migrate();
            run(db, "DELETE FROM flyway_schema_history WHERE version = '" + v + "'");
            return db;
        }
        Path dir = Files.createDirectories(tmp.resolve("m" + ++seq));
        try (var fs = Files.list(file(v).getParent())) { for (Path f : fs.filter(x -> x.toString().endsWith(".sql")).toList()) Files.copy(f, dir.resolve(f.getFileName())); }
        StringBuilder s = new StringBuilder("DELIMITER $$\n");
        for (int i = 0; i < stmts.size(); i++) {
            s.append(stmts.get(i)).append("$$\n");
            if (i == k - 1) s.append(kill ? "DO SLEEP(120)$$\n" : "SELECT * FROM STOP_HERE_FOR_TEST$$\n");
        }
        Files.writeString(dir.resolve(file(v).getFileName()), s.append("DELIMITER ;\n").toString());
        Flyway f = flyway(db, "filesystem:" + dir, v);
        CompletableFuture<Throwable> r = CompletableFuture.supplyAsync(() -> catchThrowable(f::migrate));
        if (kill) {
            boolean slept = false;
            for (int i = 0; i < 300 && !r.isDone() && !slept; i++) {
                Thread.sleep(100);
                try (Connection c = connect("shop"); Statement st = c.createStatement()) {
                    if (first(st, "SELECT COUNT(*) FROM information_schema.PROCESSLIST WHERE DB = '" + db + "' AND INFO LIKE 'DO SLEEP%'").equals("0")) continue;
                    slept = true;
                    List<String> ids = new ArrayList<>();
                    try (ResultSet q = st.executeQuery("SELECT ID FROM information_schema.PROCESSLIST WHERE DB = '" + db + "'")) { while (q.next()) ids.add(q.getString(1)); }
                    for (String id : ids) try { st.execute("KILL " + id); } catch (SQLException gone) { /* 이미 끝남 */ }
                }
            }
            assertThat(slept).as("정한 자리까지 가야 한다: " + (r.isDone() ? r.get() : "아직 도는 중")).isTrue();
        }
        Throwable t = r.get(120, TimeUnit.SECONDS);
        assertThat(t).as("멈춰야 한다").isNotNull();
        if (!kill) assertThat(cause(t)).contains("STOP_HERE_FOR_TEST");
        Thread.sleep(300);   // 죽인 연결의 되돌리기가 끝나게
        return db;
    }

    /** 표 모양, 프로시저, 자료가 다른 것의 이름. 시각 칸, 자동 번호의 다음 값, 아무도 가리키지 않는 CODE_GROUP_COLUMN_ID(되돌아간 INSERT만큼 건너뛴다)는 견주지 않는다 */
    private List<String> changed(String a, String b) throws SQLException {
        Map<String, String> x = picture(a), y = picture(b);
        TreeSet<String> names = new TreeSet<>(x.keySet());
        names.addAll(y.keySet());
        return names.stream().filter(n -> !java.util.Objects.equals(x.get(n), y.get(n))).toList();
    }

    private static Map<String, String> picture(String db) throws SQLException {
        Map<String, String> m = new TreeMap<>();
        try (Connection c = connect(db); Statement s = c.createStatement()) {
            Map<String, List<String>> cols = new TreeMap<>();
            s.execute("SET SESSION group_concat_max_len = 1000000");
            try (ResultSet r = s.executeQuery("SELECT c.TABLE_NAME, c.COLUMN_NAME FROM information_schema.COLUMNS c JOIN information_schema.TABLES t USING (TABLE_SCHEMA, TABLE_NAME)"
                    + " WHERE c.TABLE_SCHEMA = DATABASE() AND t.TABLE_TYPE = 'BASE TABLE' AND c.TABLE_NAME <> 'flyway_schema_history' ORDER BY c.TABLE_NAME, c.ORDINAL_POSITION")) {
                while (r.next()) { var l = cols.computeIfAbsent(r.getString(1), z -> new ArrayList<>()); if (!r.getString(2).endsWith("_AT") || r.getString(2).equals("FINAL_STATUS_REACHED_AT")) if (!r.getString(2).equals("CODE_GROUP_COLUMN_ID")) l.add(r.getString(2)); }
            }
            for (var e : cols.entrySet()) {
                m.put("표 모양 " + e.getKey(), first(s, 2, "SHOW CREATE TABLE " + e.getKey()).replaceAll("AUTO_INCREMENT=\\d+ ", ""));
                StringBuilder q = new StringBuilder("SELECT CONCAT(COUNT(*), ':', COALESCE(SUM(CRC32(CONCAT_WS('|'");
                for (String col : e.getValue()) q.append(", COALESCE(HEX(CAST(`").append(col).append("` AS BINARY)), '-')");
                m.put("자료 " + e.getKey(), first(s, 1, q + "))), 0)) FROM " + e.getKey()));
            }
            try (ResultSet r = s.executeQuery("SELECT ROUTINE_NAME, MD5(ROUTINE_DEFINITION) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()")) { while (r.next()) m.put("프로시저 " + r.getString(1), r.getString(2)); }
            // 끝나는 시각이 있는지는 유출 안내가 끊겼는지를 가른다
            m.put("쓰는 중인 유출 안내", first(s, 1, "SELECT COALESCE(GROUP_CONCAT(CONCAT(NOTIFICATION_TYPE_CD, '/', NOTIFICATION_CHANNEL_CD, '/v', TEMPLATE_VER) ORDER BY 1), '없음') FROM SYS_NOTIFICATION_TEMPLATE"
                    + " WHERE NOTIFICATION_TYPE_CD LIKE 'SYS_PII_BREACH%' AND TEMPLATE_APPROVAL_STATUS_CD = 'APPROVED' AND USE_END_AT IS NULL"));
        }
        return m;
    }

    private String restored(int v) throws Exception {
        String db = "s" + v + "_" + ++seq;
        create(db);
        sh("mysql -uroot -ptest " + db + " < /tmp/before" + v + ".sql");
        return db;
    }

    private static void create(String db) throws SQLException {
        try (Connection c = connect("shop"); Statement s = c.createStatement()) { s.execute("CREATE DATABASE " + db + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"); }
    }

    private static void sh(String cmd) throws Exception {
        var r = MYSQL.execInContainer("sh", "-c", cmd);
        assertThat(r.getExitCode()).as(r.getStderr()).isZero();
    }

    private static Flyway flyway(String db, String location, int target) {
        return Flyway.configure().dataSource(url(db), "root", "test").target(String.valueOf(target)).locations(location).load();
    }

    private static Path file(int v) throws Exception {
        var url = MigrationStopTest.class.getClassLoader().getResource("db/migration/V1__sys_code.sql");
        try (var fs = Files.list(Path.of(url.toURI()).getParent())) { return fs.filter(f -> f.getFileName().toString().startsWith("V" + v + "__")).findFirst().orElseThrow(); }
    }

    /** 따옴표와 주석을 지키며 문장으로 나눈다. DELIMITER 줄을 따른다. 문장 앞의 주석은 뺀다 */
    static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        Pattern skip = Pattern.compile("\\G(?:--[^\\n]*|/\\*.*?\\*/|'(?:[^'\\\\]|\\\\.|'')*'|\"(?:[^\"\\\\]|\\\\.)*\"|`[^`]*`)", Pattern.DOTALL);
        Pattern delim = Pattern.compile("\\GDELIMITER[ \\t]+(\\S+)[^\\n]*\\n?");
        Matcher sk = skip.matcher(s), dl = delim.matcher(s);
        StringBuilder b = new StringBuilder();
        String d = ";";
        for (int i = 0; i < s.length(); ) {
            if ((i == 0 || s.charAt(i - 1) == '\n') && dl.find(i)) { d = dl.group(1); i = dl.end(); continue; }
            if (sk.find(i)) { if (!(sk.group().startsWith("--") && b.toString().isBlank())) b.append(sk.group()); i = sk.end(); continue; }
            if (s.startsWith(d, i)) { if (!b.toString().isBlank()) out.add(b.toString().strip()); b.setLength(0); i += d.length(); continue; }
            b.append(s.charAt(i++));
        }
        if (!b.toString().isBlank()) out.add(b.toString().strip());
        return out;
    }

    private static String head(String stmt) { String h = stmt.replaceAll("\\s+", " "); return h.substring(0, Math.min(60, h.length())); }

    private static String cause(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        return String.valueOf(t.getMessage()).lines().findFirst().orElse("");
    }

    private static String history(String db, int v) throws SQLException {
        try (Connection c = connect(db); Statement s = c.createStatement()) { return first(s, 1, "SELECT COALESCE(MAX(CONCAT('success=', success)), '없음') FROM flyway_schema_history WHERE version = '" + v + "'"); }
    }

    private static void run(String db, String sql) throws SQLException {
        try (Connection c = connect(db); Statement s = c.createStatement()) { for (String q : sql.split(";")) if (!q.isBlank()) s.execute(q); }
    }

    private static String first(Statement s, String sql) throws SQLException { return first(s, 1, sql); }

    private static String first(Statement s, int col, String sql) throws SQLException { try (ResultSet r = s.executeQuery(sql)) { r.next(); return r.getString(col); } }

    private static String url(String db) { return MYSQL.getJdbcUrl().replace("/shop", "/" + db); }

    private static Connection connect(String db) throws SQLException { return DriverManager.getConnection(url(db), "root", "test"); }
}
