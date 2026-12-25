package com.shop.system.schema;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** 기준 구조와 실제 DB의 구조를 견준 결과. 견주지 못한 것은 맞음으로 세지 않는다 (검토-3 A, 12-25 지시 6번) */
public record SchemaComparison(int examined, int matched, List<Finding> findings) {

    /** kind: MISMATCH 다름, NOT_CHECKED 견주지 못함. table과 column은 없으면 빈 글 */
    public record Finding(String kind, String item, String table, String column, String expected, String actual, String note) {}

    /** 이 종류는 권한이 없으면 오류 없이 한 줄도 보이지 않는다 */
    private static final List<String> MAY_BE_HIDDEN = List.of("ROUTINE", "EVENT", "TRIGGER");

    public static SchemaComparison of(Map<String, String> expected, Map<String, String> actual) {
        List<Finding> out = new ArrayList<>();
        // 기준보다 새 마이그레이션이 들어간 DB면, 다른 것이 결함인지 새 변경인지 이 기준으로는 알 수 없다
        List<String> newer = actual.keySet().stream().filter(k -> k.startsWith(SchemaStructure.FLYWAY) && !expected.containsKey(k)).toList();
        Map<String, Integer> seen = new TreeMap<>();
        actual.keySet().forEach(k -> seen.merge(kind(k), 1, Integer::sum));
        int matched = 0;
        TreeSet<String> keys = new TreeSet<>(expected.keySet());
        keys.addAll(actual.keySet());
        for (String k : keys) {
            String e = expected.get(k), a = actual.get(k);
            if (e != null && e.equals(a)) { matched++; continue; }
            String name = k.substring(k.indexOf(' ') + 1), table = kind(k).equals("FLYWAY") || MAY_BE_HIDDEN.contains(kind(k)) ? "" : name.split("\\.")[0], column = name.contains(".") ? name.substring(name.indexOf('.') + 1) : table.isEmpty() ? name : "";
            boolean hidden = a != null && a.contains(SchemaStructure.HIDDEN) || a == null && MAY_BE_HIDDEN.contains(kind(k)) && !seen.containsKey(kind(k));
            String note = hidden ? "이 DB 계정으로는 보이지 않아 견주지 못함" : !newer.isEmpty() ? "기준보다 새 마이그레이션이 들어간 DB라 견줄 수 없음: " + String.join(", ", newer) : e == null ? "실제 DB에만 있음" : a == null ? "실제 DB에 없음" : "내용이 다름";
            out.add(new Finding(hidden || !newer.isEmpty() ? "NOT_CHECKED" : "MISMATCH", kind(k), table, column, e, a, note));
        }
        return new SchemaComparison(keys.size(), matched, List.copyOf(out));
    }

    private static String kind(String key) { return key.substring(0, key.indexOf(' ')); }
}
