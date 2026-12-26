package com.shop.member.tag;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;

/**
 * 구매 관심 태그의 자동 부여 조건 (C-401 A). 볼 수 있는 것은 구매 확정한 주문의 분류, 브랜드, 시즌, 기간, 주문 수뿐이다.
 * DB는 JSON 안을 막지 못하므로 여기에 없는 이름이 하나라도 있으면 조건 전체를 받지 않는다: 쓴 금액, 사이즈, 성별, 나이, 주소, 상담, 반품으로 나누지 않게.
 */
public record TagRule(int days, int orderCnt, String categoryPath, String brandCd, String seasonCd) {

    private static final Set<String> ALLOWED = Set.of("days", "orderCnt", "categoryPath", "brandCd", "seasonCd");
    private static final int ORDER_CNT_MAX = 100;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** @throws IllegalArgumentException 읽을 수 없거나 허용하지 않은 재료가 있음 */
    public static TagRule parse(String json) {
        JsonNode n;
        try {
            n = JSON.readTree(json == null ? "" : json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("조건을 읽을 수 없습니다.", e);
        }
        if (n == null || !n.isObject()) throw new IllegalArgumentException("조건은 이름과 값의 묶음이어야 합니다.");
        for (String k : n.propertyNames()) if (!ALLOWED.contains(k)) throw new IllegalArgumentException("조건에 쓸 수 없는 항목입니다: " + k);
        return new TagRule(number(n, "days", Integer.MAX_VALUE), number(n, "orderCnt", ORDER_CNT_MAX), text(n, "categoryPath"), text(n, "brandCd"), text(n, "seasonCd"));
    }

    private static int number(JsonNode n, String k, int max) {
        JsonNode v = n.get(k);
        if (v == null || !v.isInt() || v.intValue() < 1 || v.intValue() > max) throw new IllegalArgumentException(k + "는 1 이상의 정수여야 합니다.");
        return v.intValue();
    }

    private static String text(JsonNode n, String k) {
        JsonNode v = n.get(k);
        if (v == null) return null;
        if (!v.isString() || !v.stringValue().matches("[A-Z0-9/_-]{1,32}")) throw new IllegalArgumentException(k + "의 값을 확인해 주세요.");
        return v.stringValue();
    }
}
