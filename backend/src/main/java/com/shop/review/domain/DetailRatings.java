package com.shop.review.domain;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/**
 * 두께·신축성 같은 세부 평가 (PM-114 A, IM-1353 A). 항목은 공통코드 REVIEW_DETAIL_RATING_ITEM: ATTR1 = 묻는 대분류, ATTR2 = 고를 수 있는 값.
 * DB는 JSON 안의 값을 보지 않으므로 여기서만 막는다. 모두 고르지 않아도 된다.
 */
@Component
public class DetailRatings {

    private static final String GROUP = "REVIEW_DETAIL_RATING_ITEM";

    private final CodeCache codes;
    private final JsonMapper json;

    public DetailRatings(CodeCache codes, JsonMapper json) {
        this.codes = codes;
        this.json = json;
    }

    /** 그 대분류에 묻는 항목 (정렬 순서대로) */
    public List<String> items(String largeCategoryCd) {
        return codes.values(GROUP).values().stream().filter(v -> "Y".equals(v.useYn) && list(v.attr1Val).contains(largeCategoryCd)).map(v -> v.codeCd).toList();
    }

    /** 저장할 JSON. 고른 것이 없으면 null */
    public String toJson(String largeCategoryCd, Map<String, String> in) {
        if (in == null || in.isEmpty()) return null;
        List<String> items = items(largeCategoryCd);
        Map<String, String> sorted = new TreeMap<>();
        in.forEach((k, v) -> {
            CodeRows.Value c = items.contains(k) ? codes.find(GROUP, k) : null;
            if (c == null || v == null || !list(c.attr2Val).contains(v))
                throw new BusinessException(ErrorCode.REVIEW_INPUT_INVALID, "세부 평가 값이 올바르지 않습니다.", Map.of("field", "detailRatings"));
            sorted.put(k, v);
        });
        return json.writeValueAsString(sorted);
    }

    public Map<String, String> read(String stored) {
        return stored == null ? Map.of() : json.readValue(stored, new TypeReference<TreeMap<String, String>>() {});
    }

    private static List<String> list(String v) {
        return v == null ? List.of() : List.of(v.split(","));
    }
}
