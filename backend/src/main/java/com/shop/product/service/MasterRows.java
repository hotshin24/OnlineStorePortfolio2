package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 상품 마스터 관리자 API의 칸 허용 목록과 값 변환 (구현 IM-481 A).
 * 본문 키는 화면 이름(camelCase), 저장은 컬럼 이름. 허용 목록 밖 키는 400이다.
 */
final class MasterRows {

    static final JsonMapper JSON = JsonMapper.builder().build();

    enum Kind { STR, INT, DEC, DATE, JSON, YN, ID }

    record Field(String column, Kind kind) {}

    private MasterRows() {}

    static Map<String, Field> fields(Object... pairs) {
        Map<String, Field> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            String col = (String) pairs[i];
            m.put(camel(col), new Field(col, (Kind) pairs[i + 1]));
        }
        return m;
    }

    /** 본문에서 허용 칸만 컬럼 → 저장 값으로. 없는 키는 건너뛰고, 모르는 키는 400 */
    static LinkedHashMap<String, Object> pick(Map<String, Object> body, Map<String, Field> allowed, java.util.Set<String> ignore) {
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : body.entrySet()) {
            if (ignore.contains(e.getKey())) continue;
            Field f = allowed.get(e.getKey());
            if (f == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "이 화면에서 바꿀 수 없는 칸입니다: " + e.getKey());
            out.put(f.column(), convert(e.getKey(), e.getValue(), f.kind()));
        }
        return out;
    }

    static Object convert(String key, Object v, Kind kind) {
        if (v == null) return null;
        if (v instanceof String s && s.isBlank() && kind != Kind.JSON) return null;
        try {
            return switch (kind) {
                case STR -> v.toString().strip();
                case INT -> v instanceof Number n ? n.intValue() : Integer.valueOf(v.toString().strip());
                case DEC -> new BigDecimal(v.toString().strip());
                case ID -> v instanceof Number n ? n.longValue() : Long.valueOf(v.toString().strip());
                case DATE -> LocalDate.parse(v.toString().strip());
                case YN -> {
                    String s = v.toString().strip();
                    if (!s.equals("Y") && !s.equals("N")) throw new IllegalArgumentException();
                    yield s;
                }
                case JSON -> v instanceof String s ? JSON.writeValueAsString(JSON.readTree(s)) : JSON.writeValueAsString(v);
            };
        } catch (NumberFormatException | DateTimeParseException | ClassCastException e) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "값 형식이 맞지 않습니다: " + key);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "값 형식이 맞지 않습니다: " + key);
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "JSON 값을 읽을 수 없습니다: " + key);
        }
    }

    /** DB 행(대문자 컬럼) → 응답(camelCase). 날짜는 java.time으로, JSON 칸은 객체로 */
    static Map<String, Object> view(Map<String, Object> row, java.util.Set<String> jsonColumns) {
        if (row == null) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : row.entrySet()) {
            Object v = norm(e.getValue());
            if (v instanceof String s && jsonColumns.contains(e.getKey())) v = JSON.readTree(s);
            out.put(camel(e.getKey()), v);
        }
        return out;
    }

    static List<Map<String, Object>> views(List<Map<String, Object>> rows, java.util.Set<String> jsonColumns) {
        return rows.stream().map(r -> view(r, jsonColumns)).toList();
    }

    static Object norm(Object v) {
        if (v instanceof Date d) return d.toLocalDate();
        if (v instanceof Timestamp t) return t.toLocalDateTime();
        if (v instanceof BigDecimal b && b.scale() == 0) return b.longValue();
        return v;
    }

    /** 값 비교 (DB 행 값과 저장할 값) */
    static boolean same(Object a, Object b) {
        a = norm(a);
        b = norm(b);
        if (a instanceof Number x && b instanceof Number y) return new BigDecimal(x.toString()).compareTo(new BigDecimal(y.toString())) == 0;
        if (a instanceof String x && b instanceof String y) {
            if ((x.startsWith("[") || x.startsWith("{")) && (y.startsWith("[") || y.startsWith("{"))) {
                try {
                    return JSON.readTree(x).equals(JSON.readTree(y));
                } catch (RuntimeException e) {
                    return x.equals(y);
                }
            }
            return x.equals(y);
        }
        if (a != null && b != null) return a.toString().equals(b.toString());
        return Objects.equals(a, b);
    }

    static String str(Map<String, Object> row, String col) {
        Object v = row.get(col);
        return v == null ? null : v.toString();
    }

    static Long id(Map<String, Object> row, String col) {
        Object v = row.get(col);
        return v == null ? null : ((Number) v).longValue();
    }

    static LocalDateTime at(Map<String, Object> row, String col) {
        Object v = norm(row.get(col));
        return (LocalDateTime) v;
    }

    static LocalDate date(Map<String, Object> row, String col) {
        Object v = norm(row.get(col));
        return (LocalDate) v;
    }

    static JsonNode tree(Object v) {
        return v == null ? null : JSON.readTree(v.toString());
    }

    static String camel(String col) {
        StringBuilder b = new StringBuilder();
        boolean up = false;
        for (char c : col.toLowerCase().toCharArray()) {
            if (c == '_') { up = true; continue; }
            b.append(up ? Character.toUpperCase(c) : c);
            up = false;
        }
        return b.toString();
    }
}
