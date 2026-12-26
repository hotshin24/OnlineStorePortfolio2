package com.shop.common.persistence;

import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * DB 계정 나누기 (STB-117, 2026-12-25 사용자 승인 원장권한 A). 마이그레이션이 끝날 때마다 소유 계정의 연결로 돈다.
 * <ul>
 * <li>작업 계정: 정리·집계 프로시저와 이벤트의 주인. 그 프로시저들이 쓰는 표의 권한만 있다(db/accounts/job_grants.tsv). 재고 원장은 읽기만 한다.
 * <li>운영 조회 계정: 읽기만. 암호문, 해시, 토큰, 이름·주소·IP, 자유롭게 적은 글은 칸 단위로 뺀다.
 * </ul>
 * 프로시저를 만드는 V 파일은 소유 계정으로 실행되므로 주인이 소유 계정이다. 여기서 작업 계정으로 접속해 같은 본문으로 다시 만들어 주인을 바꾼다.
 * 남의 이름으로 프로시저를 만드는 전역 권한(SET_ANY_DEFINER)은 아무에게도 주지 않는다. 계정 이름은 배포 설정에서만 온다.
 */
public class DbAccounts implements Callback {

    /** 운영 조회 계정이 읽지 못하는 칸 */
    static final Pattern HIDDEN = Pattern.compile("(_ENC|_HASH|_HASH_JSON|_ADDR|_IP|_CN|_JSON)$|TOKEN\\w*_VAL$|^BIRTH_DT$|^GENDER_CD$"
            + "|(^|_)(MEMBER|RECIPIENT|HOLDER|DEPOSITOR|ADMIN|NICKNAME|SENDER|ORDERER|APPLICANT|GUARDIAN|WRITER)_NM$");
    private static final List<String> TABLE_RIGHTS = List.of("SELECT", "INSERT", "UPDATE", "DELETE", "CREATE", "DROP", "REFERENCES", "INDEX", "ALTER", "CREATE VIEW", "SHOW VIEW", "TRIGGER");
    private static final String GRANTS = "/db/accounts/job_grants.tsv", LOCK = "shop-db-accounts";

    /** 계정 하나. 이름이 비어 있으면 그 계정을 쓰지 않는다 */
    public record Account(String user, String password) {
        boolean used() {
            return user != null && !user.isBlank();
        }
    }

    private final Account job;
    private final Account reader;

    public DbAccounts(Account job, Account reader) {
        this.job = job;
        this.reader = reader;
    }

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.AFTER_MIGRATE && (job.used() || reader.used());
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return false;
    }

    @Override
    public String getCallbackName() {
        return "db accounts";
    }

    @Override
    public void handle(Event event, Context context) {
        try {
            apply(context.getConnection());
        } catch (SQLException e) {
            throw new IllegalStateException("DB 계정 권한을 맞추지 못함: " + e.getMessage(), e);
        }
    }

    void apply(Connection owner) throws SQLException {
        // 서버 두 대가 함께 켜져도 프로시저를 지우고 만드는 사이에 끼어들지 않는다
        if (!"1".equals(one(owner, "SELECT GET_LOCK('" + LOCK + "', 60)"))) throw new SQLException("다른 서버가 60초 넘게 DB 계정을 맞추고 있음");
        try {
            String db = one(owner, "SELECT DATABASE()");
            if (job.used()) {
                Map<String, String> file = grantFile(), grants = new LinkedHashMap<>(file);
                grants.keySet().removeIf(k -> k.contains(" "));
                tableGrants(owner, db, job.user(), grants);
                run(owner, "GRANT EXECUTE, CREATE TEMPORARY TABLES, EVENT ON `" + db + "`.* TO " + name(job.user()));   // 이벤트는 돌 때도 주인의 EVENT 권한을 본다
                takeOver(owner, db);
                present(owner, file);
            }
            if (reader.used()) readerGrants(owner, db);
        } finally {
            one(owner, "SELECT RELEASE_LOCK('" + LOCK + "')");
        }
    }

    /** 프로시저와 이벤트의 주인을 작업 계정으로. 이미 작업 계정의 것이면 건드리지 않는다 */
    private void takeOver(Connection owner, String db) throws SQLException {
        String mine = job.user() + "@%";
        List<String> procs = list(owner, "SELECT ROUTINE_NAME FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE() AND ROUTINE_TYPE = 'PROCEDURE' AND DEFINER <> '" + mine + "' ORDER BY ROUTINE_NAME");
        List<String> events = list(owner, "SELECT EVENT_NAME FROM information_schema.EVENTS WHERE EVENT_SCHEMA = DATABASE() AND DEFINER <> '" + mine + "' ORDER BY EVENT_NAME");
        if (procs.isEmpty() && events.isEmpty()) return;
        run(owner, "GRANT CREATE ROUTINE ON `" + db + "`.* TO " + name(job.user()));
        try (Connection as = DriverManager.getConnection(owner.getMetaData().getURL(), job.user(), job.password())) {
            for (String p : procs) {
                move(owner, as, "PROCEDURE", p, "Create Procedure");
                run(owner, "REVOKE ALTER ROUTINE ON PROCEDURE `" + db + "`.`" + p + "` FROM " + name(job.user()));   // 만든 계정에 저절로 붙는다
            }
            for (String e : events) move(owner, as, "EVENT", e, "Create Event");
        } finally {
            run(owner, "REVOKE CREATE ROUTINE ON `" + db + "`.* FROM " + name(job.user()));
        }
    }

    /** 지우고 만드는 사이에 서버가 꺼져 사라진 작업이 있으면 여기서 멈춰 알 수 있게 한다 */
    private static void present(Connection owner, Map<String, String> file) throws SQLException {
        List<String> now = list(owner, "SELECT CONCAT('PROCEDURE ', ROUTINE_NAME) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()"
                + " UNION ALL SELECT CONCAT('EVENT ', EVENT_NAME) FROM information_schema.EVENTS WHERE EVENT_SCHEMA = DATABASE()");
        List<String> gone = file.keySet().stream().filter(k -> k.contains(" ") && !now.contains(k)).toList();
        if (!gone.isEmpty()) throw new SQLException("DB에 없는 작업: " + gone + ". 마지막으로 만든 V 파일의 정의로 되살린다");
    }

    static String body(Map<String, String> created, String column) throws SQLException {
        String ddl = created.get(column);
        if (ddl == null) throw new SQLException("본문을 읽지 못함: " + created.values().stream().findFirst().orElse("?"));
        return ddl.replaceFirst("^CREATE DEFINER=`[^`]*`@`[^`]*` ", "CREATE ");
    }

    /** 하나의 주인을 바꾼다. 만들지 못하거나 만든 본문이 앞의 것과 다르면 소유 계정의 것으로 되살리고 실패한다 */
    static void move(Connection owner, Connection as, String kind, String object, String column) throws SQLException {
        Map<String, String> r = row(owner, "SHOW CREATE " + kind + " `" + object + "`");
        String body = body(r, column);
        for (Connection c : List.of(owner, as)) {   // 처음 만들 때의 설정까지 같게. 소유 계정 쪽은 되살릴 때만 쓴다
            run(c, "SET SESSION sql_mode = '" + r.get("sql_mode") + "'");
            if (r.get("time_zone") != null) run(c, "SET SESSION time_zone = '" + r.get("time_zone") + "'");
        }
        run(as, "SET NAMES " + r.get("character_set_client") + " COLLATE " + r.get("collation_connection"));
        run(owner, "DROP " + kind + " `" + object + "`");
        try {
            run(as, body);
            String made = body(row(as, "SHOW CREATE " + kind + " `" + object + "`"), column);
            if (!made.equals(body)) throw new SQLException(kind + " " + object + "의 본문이 바뀌기 전과 다름");
        } catch (SQLException e) {
            run(owner, "DROP " + kind + " IF EXISTS `" + object + "`");
            run(owner, body);   // 작업이 사라진 채 두지 않는다
            throw e;
        }
    }

    /** 표마다 정한 권한만. 정하지 않은 표의 권한은 거둔다 */
    private static void tableGrants(Connection owner, String db, String user, Map<String, String> grants) throws SQLException {
        List<String> tables = tables(owner);
        for (String t : grants.keySet()) if (!tables.contains(t)) throw new SQLException("권한 파일의 표가 DB에 없음: " + t + " (priv.py --tsv로 다시 만든다)");
        for (String t : tables) {
            String on = " ON `" + db + "`.`" + t + "` ";
            String give = grants.get(t);
            if (give == null || give.contains("(")) {   // 칸 단위 권한(조회 계정)은 표 권한을 거두면 함께 없어지므로 먼저 거둔다. 사람만 쓰는 계정이다
                run(owner, "REVOKE IF EXISTS ALL PRIVILEGES" + on + "FROM " + name(user));
                if (give != null) run(owner, "GRANT " + give + on + "TO " + name(user));
                continue;
            }
            // 먼저 주고 남는 것만 거둔다. 거꾸로 하면 그 사이에 돌던 작업이 권한 오류로 실패한다 (5번이 찾음)
            run(owner, "GRANT " + give + on + "TO " + name(user));
            List<String> keep = List.of(give.split(", "));
            run(owner, "REVOKE IF EXISTS " + String.join(", ", TABLE_RIGHTS.stream().filter(r -> !keep.contains(r)).toList()) + on + "FROM " + name(user));
        }
    }

    private void readerGrants(Connection owner, String db) throws SQLException {
        Map<String, String> grants = new LinkedHashMap<>();
        for (String t : tables(owner)) {
            List<String> all = list(owner, "SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = '" + t + "' ORDER BY ORDINAL_POSITION");
            List<String> open = all.stream().filter(c -> !HIDDEN.matcher(c).find()).toList();
            if (!open.isEmpty()) grants.put(t, open.size() == all.size() ? "SELECT" : "SELECT (`" + String.join("`, `", open) + "`)");
        }
        tableGrants(owner, db, reader.user(), grants);
    }

    private static Map<String, String> grantFile() {
        try (var in = DbAccounts.class.getResourceAsStream(GRANTS)) {
            if (in == null) throw new IllegalStateException(GRANTS + "이 없음");
            Map<String, String> m = new LinkedHashMap<>();
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank() && !l.startsWith("#")).forEach(l -> m.put(l.split("\t")[0], l.split("\t")[1]));
            return m;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> tables(Connection c) throws SQLException {
        return list(c, "SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' ORDER BY TABLE_NAME");
    }

    private static String name(String user) {
        if (!user.matches("[A-Za-z0-9_]{1,32}")) throw new IllegalArgumentException("DB 계정 이름은 영문, 숫자, 밑줄만");
        return "'" + user + "'@'%'";
    }

    private static void run(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.setEscapeProcessing(false);
            s.execute(sql);
        }
    }

    private static String one(Connection c, String sql) throws SQLException {
        List<String> l = list(c, sql);
        return l.isEmpty() ? null : l.getFirst();
    }

    private static List<String> list(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            List<String> l = new ArrayList<>();
            while (r.next()) l.add(r.getString(1));
            return l;
        }
    }

    private static Map<String, String> row(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            Map<String, String> m = new LinkedHashMap<>();
            if (r.next()) for (int i = 1; i <= r.getMetaData().getColumnCount(); i++) m.put(r.getMetaData().getColumnLabel(i), r.getString(i));
            return m;
        }
    }
}
