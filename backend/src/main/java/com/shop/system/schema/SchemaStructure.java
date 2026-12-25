package com.shop.system.schema;

import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * 지금 연결된 DB의 구조만 읽는다 (설계 검토 에이전트, 검토-3 A). INFORMATION_SCHEMA와 Flyway 이력 말고는 읽지 않고 업무 자료는 한 행도 보지 않는다.
 * 기준(V 파일만 넣은 빈 DB)과 견줄 DB를 이 코드 하나로 읽으므로 MySQL이 식을 바꿔 적는 차이가 생기지 않는다.
 * 넣지 않는 것: 자동 증가의 지금 값, 행 수, 만든 시각, 달마다 늘어나는 파티션의 이름. 설명과 본문은 길어 해시로 견준다.
 * 열쇠는 "종류 이름"이고 값은 사람이 읽을 수 있는 한 줄이다. 권한이 없어 읽지 못한 본문은 {@link #HIDDEN}이다.
 */
public final class SchemaStructure {

    public static final String HIDDEN = "(권한이 없어 보이지 않음)";
    static final String FLYWAY = "FLYWAY ";
    private static final String NOT_FLYWAY = " AND TABLE_NAME <> 'flyway_schema_history'";

    private SchemaStructure() {}

    public static Map<String, String> read(JdbcTemplate jdbc) {
        Map<String, String> m = new TreeMap<>();
        rows(jdbc, m, "SELECT CONCAT('TABLE ', TABLE_NAME), CONCAT_WS(' | ', ENGINE, TABLE_COLLATION), TABLE_COMMENT FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'" + NOT_FLYWAY);
        rows(jdbc, m, "SELECT CONCAT('COLUMN ', TABLE_NAME, '.', COLUMN_NAME), CONCAT_WS(' | ', COLUMN_TYPE, IF(IS_NULLABLE = 'YES', 'NULL', 'NOT NULL'), CONCAT('기본값 ', COALESCE(COLUMN_DEFAULT, '없음')), NULLIF(EXTRA, ''), NULLIF(GENERATION_EXPRESSION, ''), COLLATION_NAME, CONCAT(ORDINAL_POSITION, '번째')), COLUMN_COMMENT"
                + " FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE()" + NOT_FLYWAY);
        rows(jdbc, m, "SELECT CONCAT('INDEX ', TABLE_NAME, '.', INDEX_NAME), CONCAT(IF(MIN(NON_UNIQUE) = 0, 'UNIQUE ', ''), '(', GROUP_CONCAT(COALESCE(COLUMN_NAME, EXPRESSION) ORDER BY SEQ_IN_INDEX SEPARATOR ', '), ')'), NULL"
                + " FROM INFORMATION_SCHEMA.STATISTICS WHERE TABLE_SCHEMA = DATABASE()" + NOT_FLYWAY + " GROUP BY TABLE_NAME, INDEX_NAME");
        rows(jdbc, m, "SELECT CONCAT('FK ', k.TABLE_NAME, '.', k.CONSTRAINT_NAME), CONCAT('(', GROUP_CONCAT(k.COLUMN_NAME ORDER BY k.ORDINAL_POSITION SEPARATOR ', '), ') → ', MAX(k.REFERENCED_TABLE_NAME), ' (', GROUP_CONCAT(k.REFERENCED_COLUMN_NAME ORDER BY k.ORDINAL_POSITION SEPARATOR ', '), ') ', MAX(r.UPDATE_RULE), ' / ', MAX(r.DELETE_RULE)), NULL"
                + " FROM INFORMATION_SCHEMA.KEY_COLUMN_USAGE k JOIN INFORMATION_SCHEMA.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA = k.CONSTRAINT_SCHEMA AND r.TABLE_NAME = k.TABLE_NAME AND r.CONSTRAINT_NAME = k.CONSTRAINT_NAME"
                + " WHERE k.TABLE_SCHEMA = DATABASE() AND k.REFERENCED_TABLE_NAME IS NOT NULL GROUP BY k.TABLE_NAME, k.CONSTRAINT_NAME");
        rows(jdbc, m, "SELECT CONCAT('CHECK ', t.TABLE_NAME, '.', t.CONSTRAINT_NAME), CONCAT(IF(t.ENFORCED = 'YES', '', '(꺼짐) '), c.CHECK_CLAUSE), NULL FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS t"
                + " JOIN INFORMATION_SCHEMA.CHECK_CONSTRAINTS c ON c.CONSTRAINT_SCHEMA = t.CONSTRAINT_SCHEMA AND c.CONSTRAINT_NAME = t.CONSTRAINT_NAME WHERE t.TABLE_SCHEMA = DATABASE() AND t.CONSTRAINT_TYPE = 'CHECK'");
        rows(jdbc, m, "SELECT CONCAT('PARTITION ', TABLE_NAME), CONCAT(MAX(PARTITION_METHOD), ' ', MAX(PARTITION_EXPRESSION)), NULL FROM INFORMATION_SCHEMA.PARTITIONS WHERE TABLE_SCHEMA = DATABASE() AND PARTITION_NAME IS NOT NULL GROUP BY TABLE_NAME");
        rows(jdbc, m, "SELECT CONCAT('ROUTINE ', ROUTINE_NAME), CONCAT_WS(' | ', ROUTINE_TYPE, SECURITY_TYPE, IF(ROUTINE_DEFINITION IS NULL, '" + HIDDEN + "', NULL)), ROUTINE_DEFINITION FROM INFORMATION_SCHEMA.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE()");
        rows(jdbc, m, "SELECT CONCAT('EVENT ', EVENT_NAME), CONCAT_WS(' | ', CONCAT(INTERVAL_VALUE, ' ', INTERVAL_FIELD), TIME(STARTS), STATUS), EVENT_DEFINITION FROM INFORMATION_SCHEMA.EVENTS WHERE EVENT_SCHEMA = DATABASE()");
        rows(jdbc, m, "SELECT CONCAT('TRIGGER ', TRIGGER_NAME), CONCAT_WS(' ', ACTION_TIMING, EVENT_MANIPULATION, EVENT_OBJECT_TABLE), ACTION_STATEMENT FROM INFORMATION_SCHEMA.TRIGGERS WHERE TRIGGER_SCHEMA = DATABASE()");
        if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'flyway_schema_history'", Boolean.class)))
            rows(jdbc, m, "SELECT CONCAT('" + FLYWAY + "V', `version`), CONCAT('체크섬 ', checksum, IF(success, '', ' (실패)')), NULL FROM flyway_schema_history WHERE `version` IS NOT NULL");
        return m;
    }

    private static void rows(JdbcTemplate jdbc, Map<String, String> m, String sql) {
        jdbc.query(sql, r -> {
            String text = r.getString(3);
            m.put(r.getString(1), (r.getString(2) == null ? "" : r.getString(2).replaceAll("\\s+", " ")) + (text == null || text.isEmpty() ? "" : " | 글 " + hash(text)));
        });
    }

    private static String hash(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)), 0, 6);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
