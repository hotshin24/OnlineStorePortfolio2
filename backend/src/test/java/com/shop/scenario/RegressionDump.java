package com.shop.scenario;

import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.time.temporal.TemporalAccessor;
import java.util.*;

/** 4번 세션 회귀 검증용: 지금 DB의 모든 테이블 행·컬럼·PK·FK를 JSON으로 (이름과 상관없이 information_schema로 읽음) */
final class RegressionDump {
    static final JsonMapper JSON = JsonMapper.builder().build();

    static void dump(JdbcTemplate jdbc, File dir) {
        File rows = new File(dir, "rows");
        rows.mkdirs();
        ObjectNode schema = JSON.createObjectNode();
        List<String> tables = jdbc.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'"
                + " AND TABLE_NAME <> 'flyway_schema_history' ORDER BY TABLE_NAME", String.class);
        for (String t : tables) {
            ObjectNode tn = schema.putObject(t);
            ArrayNode cols = tn.putArray("columns");
            jdbc.query("SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, EXTRA, COLLATION_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION",
                    (ResultSet r) -> { cols.addObject().put("name", r.getString(1)).put("type", r.getString(2)).put("nullable", r.getString(3)).put("extra", r.getString(4))
                            .put("collation", r.getString(5)); }, t);
            List<String> pk = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?"
                    + " AND CONSTRAINT_NAME = 'PRIMARY' ORDER BY ORDINAL_POSITION", String.class, t);
            ArrayNode pka = tn.putArray("pk");
            pk.forEach(pka::add);
            ArrayNode fks = tn.putArray("fks");
            jdbc.query("SELECT CONSTRAINT_NAME, REFERENCED_TABLE_NAME, GROUP_CONCAT(COLUMN_NAME ORDER BY ORDINAL_POSITION), GROUP_CONCAT(REFERENCED_COLUMN_NAME ORDER BY ORDINAL_POSITION)"
                    + " FROM information_schema.KEY_COLUMN_USAGE WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND REFERENCED_TABLE_NAME IS NOT NULL GROUP BY 1, 2 ORDER BY 1",
                    (ResultSet r) -> { ObjectNode f = fks.addObject().put("name", r.getString(1)).put("ref", r.getString(2));
                        ArrayNode a = f.putArray("cols"), b = f.putArray("refCols");
                        Arrays.stream(r.getString(3).split(",")).forEach(a::add); Arrays.stream(r.getString(4).split(",")).forEach(b::add); }, t);
            String order = pk.isEmpty() ? "" : " ORDER BY " + String.join(", ", pk.stream().map(c -> "`" + c + "`").toList());
            ArrayNode out = JSON.createArrayNode();
            jdbc.query("SELECT * FROM `" + t + "`" + order, (ResultSet r) -> {
                ResultSetMetaData md = r.getMetaData();
                ObjectNode row = out.addObject();
                for (int i = 1; i <= md.getColumnCount(); i++) {
                    Object v = r.getObject(i);
                    String k = md.getColumnLabel(i);
                    if (v == null) row.putNull(k);
                    else if (v instanceof byte[] b) row.put(k, "0x" + HexFormat.of().formatHex(b));
                    else if (v instanceof BigDecimal d) row.put(k, d.stripTrailingZeros().toPlainString());
                    else if (v instanceof Number n) row.put(k, new BigDecimal(n.toString()).toPlainString());
                    else if (v instanceof Boolean x) row.put(k, x ? "1" : "0");
                    else if (v instanceof TemporalAccessor || v instanceof java.util.Date) row.put(k, v.toString().replace('T', ' '));
                    else row.put(k, v.toString());
                }
            });
            JSON.writeValue(new File(rows, t + ".json"), out);
        }
        JSON.writeValue(new File(dir, "schema.json"), schema);
    }
}
