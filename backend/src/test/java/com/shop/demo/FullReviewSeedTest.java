package com.shop.demo;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.mysql.MySQLContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

/** 원래 시험 DB는 고치지 않고, 이 시험이 만든 별도 DB에서 실제 제약과 재실행을 확인한다. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FullReviewSeedTest {
    @Autowired MySQLContainer mysql;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;

    @Test
    void optInSeedKeepsConstraintsAndIsIdempotent() throws Exception {
        String schema = "c33r18_" + UUID.randomUUID().toString().replace("-", "");
        String url = mysql.getJdbcUrl().replace("/" + mysql.getDatabaseName(), "/" + schema);
        try (Connection owner = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword())) {
            owner.createStatement().execute("CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            try {
                Flyway.configure().dataSource(url, "root", mysql.getPassword()).locations("classpath:db/migration").load().migrate();
                owner.setCatalog(schema);
                // 이 DB만의 이벤트를 멈춰 두 실행 사이에 배치가 예시를 고치지 않게 한다.
                var events = new ArrayList<String>();
                try (var q = owner.prepareStatement("SELECT EVENT_NAME FROM information_schema.EVENTS WHERE EVENT_SCHEMA=?")) {
                    q.setString(1, schema);
                    try (var r = q.executeQuery()) { while (r.next()) events.add(r.getString(1)); }
                }
                for (String event : events) owner.createStatement().execute("ALTER EVENT `" + event + "` DISABLE");
                ScriptUtils.executeSqlScript(owner, new FileSystemResource(Path.of("../db/demo/demo.sql")));
                // 기존 DemoSeed와 같은 형태의 가짜 연락처다. 실제 키 파일을 읽거나 새 로그인 계정을 만들지 않는다.
                try (var q = owner.prepareStatement("UPDATE MBR_MEMBER_DETAIL SET MOBILE_PHONE_NUMBER_ENC=?, EMAIL_ENC=?, HASH_KEY_VER=?, MOBILE_PHONE_NUMBER_HASH=?, EMAIL_HASH=? WHERE MEMBER_ID=1")) {
                    q.setBytes(1, cipher.encrypt("01000000000"));
                    q.setBytes(2, cipher.encrypt("review@example.invalid"));
                    q.setString(3, hasher.currentVersion());
                    q.setBytes(4, hasher.hmac(hasher.currentVersion(), "01000000000"));
                    q.setBytes(5, hasher.hmac(hasher.currentVersion(), "review@example.invalid"));
                    assertThat(q.executeUpdate()).isEqualTo(1);
                }
                install(owner);
                assertThatThrownBy(() -> owner.createStatement().execute("CALL C33_REVIEW_018()"))
                        .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("45000"));
                owner.createStatement().execute("SET @c33_review_database=DATABASE(), @c33_review_confirm='C33-018-SYNTHETIC-ONLY'");
                owner.createStatement().execute("CALL C33_REVIEW_018()");
                var first = snapshot(owner);
                assertThat(first).hasSize(179);
                assertThat(first.values().stream().mapToInt(List::size).sum()).isEqualTo(925);
                assertForeignKeys(owner);
                assertDeductionJsonReferences(owner);
                owner.createStatement().execute("CALL C33_REVIEW_018()");
                assertThat(snapshot(owner)).isEqualTo(first);
                assertForeignKeys(owner);
                // 같은 PK가 다른 자료면 덮어쓰거나 다른 예시부터 넣지 않고 전체를 거절한다.
                owner.createStatement().execute("UPDATE PRM_NOTICE SET CREATED_BY='OTHER_REVIEW' WHERE CREATED_BY='C33-018' LIMIT 1");
                var beforeRejected = snapshot(owner);
                assertThatThrownBy(() -> owner.createStatement().execute("CALL C33_REVIEW_018()"))
                        .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("45000"));
                assertThat(snapshot(owner)).isEqualTo(beforeRejected);
            } finally {
                owner.setCatalog(mysql.getDatabaseName());
                owner.createStatement().execute("DROP DATABASE `" + schema + "`");
            }
        }
    }

    private void install(Connection c) throws Exception {
        String sql = Files.readString(Path.of("../db/demo/full_review.sql"));
        int start = sql.indexOf("CREATE PROCEDURE C33_REVIEW_018()");
        int end = sql.indexOf("END$$", start) + "END".length();
        assertThat(start).isGreaterThan(0);
        assertThat(end).isGreaterThan(start);
        c.createStatement().execute("SET NAMES utf8mb4");
        c.createStatement().execute(sql.substring(start, end));
    }

    private Map<String, List<String>> snapshot(Connection c) throws Exception {
        var tables = new ArrayList<String>();
        try (var r = c.createStatement().executeQuery("SELECT TABLE_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND COLUMN_NAME='CREATED_BY' ORDER BY TABLE_NAME")) {
            while (r.next()) tables.add(r.getString(1));
        }
        var out = new TreeMap<String, List<String>>();
        for (String t : tables) {
            var rows = new ArrayList<String>();
            try (var r = c.createStatement().executeQuery("SELECT * FROM `" + t + "` WHERE CREATED_BY='C33-018'")) {
                int count = r.getMetaData().getColumnCount();
                while (r.next()) {
                    var values = new ArrayList<String>();
                    for (int i = 1; i <= count; i++) {
                        Object value = r.getObject(i);
                        values.add(value instanceof byte[] bytes ? HexFormat.of().formatHex(bytes) : Objects.toString(value, "<NULL>"));
                    }
                    rows.add(values.toString());
                }
            }
            if (!rows.isEmpty()) { Collections.sort(rows); out.put(t, rows); }
        }
        return out;
    }

    private void assertForeignKeys(Connection c) throws Exception {
        var keys = new LinkedHashMap<String, List<String[]>>();
        try (var r = c.createStatement().executeQuery("SELECT TABLE_NAME, CONSTRAINT_NAME, COLUMN_NAME, REFERENCED_TABLE_NAME, REFERENCED_COLUMN_NAME FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA=DATABASE() AND REFERENCED_TABLE_NAME IS NOT NULL ORDER BY TABLE_NAME, CONSTRAINT_NAME, ORDINAL_POSITION")) {
            while (r.next()) keys.computeIfAbsent(r.getString(1) + ":" + r.getString(2), k -> new ArrayList<>())
                    .add(new String[]{r.getString(1), r.getString(3), r.getString(4), r.getString(5)});
        }
        for (var entry : keys.entrySet()) {
            var cols = entry.getValue();
            String child = cols.getFirst()[0], parent = cols.getFirst()[2];
            var join = new ArrayList<String>();
            var present = new ArrayList<String>();
            for (String[] col : cols) { join.add("c.`" + col[1] + "`=p.`" + col[3] + "`"); present.add("c.`" + col[1] + "` IS NOT NULL"); }
            String sql = "SELECT COUNT(*) FROM `" + child + "` c LEFT JOIN `" + parent + "` p ON " + String.join(" AND ", join)
                    + " WHERE c.CREATED_BY='C33-018' AND " + String.join(" AND ", present) + " AND p.`" + cols.getFirst()[3] + "` IS NULL";
            try (var r = c.createStatement().executeQuery(sql)) {
                assertThat(r.next()).isTrue();
                assertThat(r.getLong(1)).as(entry.getKey()).isZero();
            }
        }
        try (var r = c.createStatement().executeQuery("SELECT @@foreign_key_checks")) { assertThat(r.next()).isTrue(); assertThat(r.getInt(1)).isEqualTo(1); }
    }

    private void assertDeductionJsonReferences(Connection c) throws Exception {
        for (String[] spec : List.of(
                new String[]{"PAY_POINT_LEDGER", "POINT_DEDUCTION_JSON", "accrualLedgerId", "POINT_LEDGER_ID"},
                new String[]{"PAY_DEPOSIT_LEDGER", "DEPOSIT_DEDUCTION_JSON", "creditLedgerId", "DEPOSIT_LEDGER_ID"})) {
            String sql = "SELECT COUNT(*) FROM `" + spec[0] + "` u JOIN JSON_TABLE(COALESCE(u.`" + spec[1]
                    + "`,JSON_ARRAY()), '$[*]' COLUMNS(ref_id BIGINT PATH '$." + spec[2] + "')) j ON TRUE LEFT JOIN `"
                    + spec[0] + "` p ON p.`" + spec[3] + "`=j.ref_id WHERE u.CREATED_BY='C33-018' AND (p.`"
                    + spec[3] + "` IS NULL OR p.CREATED_BY<>'C33-018')";
            try (var r = c.createStatement().executeQuery(sql)) {
                assertThat(r.next()).isTrue();
                assertThat(r.getLong(1)).as(spec[0] + "의 JSON 차감 대상도 검수 원장이어야 한다").isZero();
            }
        }
    }
}
