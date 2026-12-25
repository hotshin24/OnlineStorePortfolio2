package com.shop.member;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/** 시험 준비: 테스트 데이터의 행을 본떠 새 행을 만든다 */
public final class RowCopy {
    private RowCopy() {}

    /** 테스트 데이터의 행을 본떠 새 행을 만든다. 유일해야 하는 글자는 뒤쪽을 새로 짓는다 */
    public static long copy(JdbcTemplate jdbc, AtomicLong SEQ, String table, String where, Map<String, Object> change) {
        Map<String, Object> row = new LinkedHashMap<>(jdbc.queryForList("SELECT * FROM " + table + " WHERE " + where + " LIMIT 1").getFirst());
        List<Map<String, Object>> cols = jdbc.queryForList("SELECT COLUMN_NAME AS C, EXTRA AS E, DATA_TYPE AS D FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?", table);
        Set<String> unique = Set.copyOf(jdbc.queryForList("SELECT DISTINCT COLUMN_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND NON_UNIQUE = 0"
                + " AND COLUMN_NAME IS NOT NULL AND INDEX_NAME <> 'PRIMARY'", String.class, table));
        List<String> names = new ArrayList<>();
        List<Object> vals = new ArrayList<>();
        for (Map<String, Object> c : cols) {
            String n = (String) c.get("C"), extra = String.valueOf(c.get("E")), type = String.valueOf(c.get("D"));
            if (extra.contains("auto_increment") || extra.contains("GENERATED") && !extra.contains("DEFAULT_GENERATED")) continue;
            Object v = change.containsKey(n) ? change.get(n) : row.get(n);
            if (!change.containsKey(n) && v != null && unique.contains(n)) {
                long k = SEQ.incrementAndGet();
                if (v instanceof byte[] b) {
                    byte[] x = b.clone();
                    for (int i = 0; i < 8; i++) x[i] = (byte) (k >> (8 * i));
                    v = x;
                } else if (type.contains("char") && !n.endsWith("_CD")) {
                    String o = v.toString(), d = String.format("%06d", k % 1_000_000);
                    v = o.length() < 6 ? o : o.substring(0, o.length() - 6) + d;
                }
            }
            names.add(n);
            vals.add(v);
        }
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", names) + ") VALUES (" + names.stream().map(x -> "?").collect(Collectors.joining(", ")) + ")", vals.toArray());
        String pk = jdbc.queryForObject("SELECT MIN(COLUMN_NAME) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_KEY = 'PRI'", String.class, table);
        return change.get(pk) instanceof Long l ? l : jdbc.queryForObject("SELECT MAX(" + pk + ") FROM " + table, Long.class);
    }
}
