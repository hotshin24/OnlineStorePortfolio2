package com.shop.product.service;

import com.shop.common.history.DataChangeLog;
import org.springframework.stereotype.Component;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 상품 데이터 변경 로그 (구현 IM-274 A, 시스템 DATA_CHANGE_TARGET 상품 29개, PC-325 A).
 * 저장 경로마다 고치기 전·뒤 행을 넘기면 지정 항목 중 실제로 바뀐 칸만 1행으로 남긴다. 승인 전 초안 저장도 남긴다.
 * 고시 항목 값은 바뀐 사실만(FACT), 나머지는 이전·이후 값(VALUE). JSON 칸은 키 순서·공백을 무시하고 비교한다.
 */
@Component
public class ProductChangeLog {

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    private final DataChangeLog log;
    private final Clock clock;

    public ProductChangeLog(DataChangeLog log, Clock clock) {
        this.log = log;
        this.clock = clock;
    }

    public void styleName(long styleId, Object before, Object after) {
        diff("PRD_STYLE", styleId, Map.of("STYLE_NM", pair(before, after)), null);
    }

    public void content(long styleId, Map<String, Object> before, Map<String, Object> after) {
        diff("PRD_STYLE_CONTENT", styleId, Map.of("ITEM_NOTICE_JSON", pair(json(before.get("ITEM_NOTICE_JSON")), json(after.get("ITEM_NOTICE_JSON")))), null);
    }

    public void saleDetail(long styleId, Map<String, Object> before, Map<String, Object> after) {
        Map<String, Object[]> m = new LinkedHashMap<>();
        for (String c : DataChangeLog.SALE_DETAIL_COLUMNS) m.put(c, pair(before.get(c), after.get(c)));
        diff("PRD_STYLE_SALE_DETAIL", styleId, m, null);
    }

    /** 사이즈 안내 문구와 실측 예외 (PC-148 A) */
    public void sku(long skuId, Map<String, Object> before, Object noticeAfter, Object overrideAfter) {
        Map<String, Object[]> m = new LinkedHashMap<>();
        m.put("SIZE_NOTICE_CN", pair(before.get("SIZE_NOTICE_CN"), noticeAfter));
        m.put("SIZE_MEASUREMENT_OVERRIDE_JSON", pair(json(before.get("SIZE_MEASUREMENT_OVERRIDE_JSON")), json(overrideAfter)));
        diff("PRD_SKU", skuId, m, null);
    }

    /** 미디어 전체 사용 중지·재개 (바뀐 사실만) */
    public void mediaUsage(long mediaId, boolean stopped, String desc) {
        Map<String, Object[]> m = new LinkedHashMap<>();
        m.put("USAGE_STOPPED_AT", new Object[]{null, null});
        log.record("PRD_STYLE_MEDIA", mediaId, m, "SCREEN", null, (stopped ? "사용 중지" : "사용 재개") + (desc == null ? "" : ": " + desc),
                LocalDateTime.now(clock));
    }

    /** 가격 이력 적용 종료 일시 (SY-69 A, 구현 IM-327 A): 종료 변경 반영·스타일 전체 특가 연장·앞당기기·처음 종료 정하기 */
    /** 할인 한도와 끝나는 때 (STB-123) */
    public void discountLimit(long styleId, Integer beforeRt, LocalDateTime beforeEnd, Integer afterRt, LocalDateTime afterEnd) {
        Map<String, Object[]> m = new LinkedHashMap<>();
        m.put("DISCOUNT_LIMIT_RT", pair(beforeRt, afterRt));
        m.put("DISCOUNT_LIMIT_APPLY_END_AT", pair(beforeEnd, afterEnd));
        diff("PRD_STYLE", styleId, m, null);
    }

    public void priceEnd(long priceHistId, Object before, Object after) {
        diff("PRD_PRICE_HIST", priceHistId, Map.of("APPLY_END_AT", pair(before, after)), null);
    }

    private void diff(String table, long id, Map<String, Object[]> pairs, String desc) {
        Map<String, Object[]> changed = new LinkedHashMap<>();
        pairs.forEach((c, p) -> { if (!Objects.equals(p[0], p[1])) changed.put(c, p); });
        if (!changed.isEmpty()) log.record(table, id, changed, "SCREEN", null, desc, LocalDateTime.now(clock));
    }

    private static Object[] pair(Object a, Object b) {
        return new Object[]{norm(a), norm(b)};
    }

    private static Object norm(Object v) {
        if (v instanceof BigDecimal b) return b.stripTrailingZeros().toPlainString();
        if (v instanceof Number n) return n.longValue();
        return v;
    }

    /** JSON 문자열을 정규형으로: 맵 키 순서로 다시 씀 (null이면 null) */
    private static String json(Object v) {
        if (v == null) return null;
        Object tree = JSON.readValue(v.toString(), Object.class);
        return tree == null ? null : JSON.writeValueAsString(tree);
    }
}
