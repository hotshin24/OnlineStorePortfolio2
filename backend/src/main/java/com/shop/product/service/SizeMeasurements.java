package com.shop.product.service;

import com.shop.product.domain.ProductDetail;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 실측표에 SKU 실측 예외를 합치는 규칙 한 곳 (PC-148 A: SKU 예외 → 스타일 실측 순). 고객 상세 API(STB-74)와 표시 내용 기록(STB-106)이 같이 써서 화면과 기록이 어긋나지 않는다.
 * 예외는 다른 부위만 담으므로 나머지 부위는 스타일 값 그대로다. 단품은 {"M":{부위:cm}}, 세트는 {"1":{"M":{부위:cm}}} (PC-96 A).
 * 세트의 예외도 구성품 번호로 나눠 적은 것만 합친다. 나누지 않은 예외는 어느 구성품인지 알 수 없어 쓰지 않는다.
 */
public final class SizeMeasurements {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SizeMeasurements() {}

    /** 이 컬러에 보이는 사이즈의 예외가 있을 때만 그 컬러의 실측표 전체. 없으면 null (스타일 실측표를 쓴다) */
    public static String ofColor(String styleJson, ProductDetail.Color color) {
        Map<String, Object> table = table(styleJson, color.skus.stream().map(k -> new SizeOverride(k.sizeCd, k.sizeMeasurementOverrideJson)).toList());
        return table == null ? null : JSON.writeValueAsString(table);
    }

    /** 사이즈 하나의 예외. json이 null이면 예외가 없다 */
    record SizeOverride(String sizeCd, String json) {}

    /** 한 컬러의 실측표 전체. 스타일 실측표와 같으면 null */
    static Map<String, Object> table(String styleJson, List<SizeOverride> overrides) {
        Map<String, Object> table = read(styleJson);
        for (SizeOverride o : overrides) if (o.json() != null) merge(table, o.sizeCd(), read(o.json()));
        return table.equals(read(styleJson)) ? null : table;
    }

    static void merge(Map<String, Object> table, String sizeCd, Map<String, Object> override) {
        boolean set = table.values().stream().anyMatch(v -> v instanceof Map<?, ?> m && m.values().stream().anyMatch(x -> x instanceof Map));
        boolean byPiece = override.values().stream().anyMatch(v -> v instanceof Map);
        if (!table.isEmpty() && set != byPiece) return;
        if (!byPiece) {
            put(table, sizeCd, override);
            return;
        }
        override.forEach((piece, parts) -> {
            if (!(parts instanceof Map<?, ?> p)) return;
            Map<String, Object> sizes = copy(table.get(piece));
            put(sizes, sizeCd, copy(p));
            table.put(piece, sizes);
        });
    }

    private static void put(Map<String, Object> sizes, String sizeCd, Map<String, Object> parts) {
        if (parts.isEmpty()) return;
        Map<String, Object> merged = copy(sizes.get(sizeCd));
        merged.putAll(parts);
        sizes.put(sizeCd, merged);
    }

    private static Map<String, Object> copy(Object v) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (v instanceof Map<?, ?> m) m.forEach((k, x) -> out.put(k.toString(), x));
        return out;
    }

    /** 목록이나 글처럼 표가 아닌 값은 빈 표로 본다 */
    static Map<String, Object> read(String json) { return json == null || json.isBlank() ? new LinkedHashMap<>() : copy(JSON.readValue(json, Object.class)); }
}
