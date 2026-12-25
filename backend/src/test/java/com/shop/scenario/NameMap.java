package com.shop.scenario;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 4번 세션 회귀 검증용 (저장소 밖 하니스). 시험이 쓰는 테이블·컬럼·코드값을 "변경 전 이름"으로 적고,
 * -Dregression.names=new 이면 최종 승인 목록(approved_changes.json)으로 변경 뒤 이름을 돌려준다. 그 밖에는 그대로.
 * SQL 틀: ${TABLE} → 테이블, ${TABLE.COL} → 컬럼 이름만.
 */
final class NameMap {
    private static final Map<String, String> TABLE = new HashMap<>(), COLUMN = new HashMap<>(), CODE = new HashMap<>();
    static final boolean NEW = !"old".equals(prop("regression.names", "REGRESSION_NAMES"));

    static String prop(String k, String env) { String v = System.getProperty(k); return v != null ? v : System.getenv(env); }

    static {
        if (NEW) {
            String path = java.util.Objects.requireNonNullElse(prop("regression.approved", "REGRESSION_APPROVED"), "src/test/resources/regression/approved_changes.json");
            JsonNode d = JsonMapper.builder().build().readTree(new File(path));
            for (String part : new String[]{"approved", "linked"})
                for (JsonNode r : d.get(part)) {
                    String kind = r.get("대상 종류").asString();
                    String ot = r.get("현재 테이블명").asString(), nt = r.get("확정 테이블명").asString();
                    String oc = r.get("현재 컬럼명").asString(), nc = r.get("확정 컬럼명").asString();
                    if (kind.equals("테이블") && !ot.equals(nt)) TABLE.put(ot, nt);
                    if ((kind.equals("컬럼") || kind.equals("공통 컬럼")) && !oc.isEmpty() && !oc.equals(nc)) COLUMN.put(ot + "." + oc, nc);
                    if (kind.equals("공통코드 값") || kind.equals("정책 키")) {
                        String cur = r.get("현재 코드값").asString(), fin = r.get("확정 코드값").asString();
                        if (cur.contains(".") && !fin.isEmpty()) CODE.put(cur, fin);
                    }
                }
        }
    }

    static String t(String table) { return TABLE.getOrDefault(table, table); }

    static String c(String table, String col) { return COLUMN.getOrDefault(table + "." + col, col); }

    /** 공통코드 값: 그룹 코드(변경 전) + 값(변경 전) */
    static String v(String group, String value) { return CODE.getOrDefault(group + "." + value, value); }

    private static final Pattern P = Pattern.compile("\\$\\{([A-Z0-9_]+)(?:\\.([A-Z0-9_]+))?}");

    static String sql(String template) {
        Matcher m = P.matcher(template);
        StringBuilder b = new StringBuilder();
        while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement(m.group(2) == null ? t(m.group(1)) : c(m.group(1), m.group(2))));
        m.appendTail(b);
        return b.toString();
    }
}
