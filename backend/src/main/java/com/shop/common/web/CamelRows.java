package com.shop.common.web;

import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 조회 결과의 컬럼 이름(PURCHASE_ORDER_NO)을 응답 이름(purchaseOrderNo)으로. _JSON 칸은 글자가 아니라 풀어서 준다(이름에서 Json을 뺌) */
public final class CamelRows {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private CamelRows() {}

    public static List<Map<String, Object>> all(List<Map<String, Object>> rows) {
        return rows.stream().map(CamelRows::one).toList();
    }

    public static Map<String, Object> one(Map<String, Object> row) {
        Map<String, Object> out = new LinkedHashMap<>();
        row.forEach((k, v) -> {
            if (k.endsWith("_JSON") && v != null) out.put(name(k.substring(0, k.length() - 5)), JSON.readTree(v.toString()));
            else out.put(name(k), v);
        });
        return out;
    }

    static String name(String column) {
        StringBuilder b = new StringBuilder();
        boolean up = false;
        for (char c : column.toLowerCase(java.util.Locale.ROOT).toCharArray()) {
            if (c == '_') { up = true; continue; }
            b.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        return b.toString();
    }
}
