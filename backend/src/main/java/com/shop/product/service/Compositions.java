package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/** 혼용률 [{"fiber":"WOOL","rate":70}, …]: 검사하고, 많은 것부터 적고, 견준다 */
public final class Compositions {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX = 10;

    public record Part(String fiber, Integer rate) {}

    private Compositions() {}

    static List<Part> read(String json) {
        return JSON.readValue(json, new TypeReference<List<Part>>() {});
    }

    /** @param fibers 공통코드 FIBER의 값 */
    static String write(List<Part> in, Set<String> fibers) {
        if (in == null || in.isEmpty() || in.size() > MAX) throw bad("혼용률을 적어 주세요. " + MAX + "가지까지입니다.");
        int sum = 0;
        Set<String> seen = new HashSet<>();
        for (Part p : in) {
            if (p == null || p.fiber == null || !fibers.contains(p.fiber)) throw bad("소재를 골라 주세요.");
            if (p.rate == null || p.rate < 1 || p.rate > 100) throw bad("비율은 1부터 100까지입니다.");
            if (!seen.add(p.fiber)) throw bad("같은 소재를 두 번 적었습니다.");
            sum += p.rate;
        }
        if (sum != 100) throw bad("비율의 합이 100이 아닙니다: " + sum);
        return JSON.writeValueAsString(in.stream().sorted(Comparator.comparing(Part::rate).reversed()).map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("fiber", p.fiber);
            m.put("rate", p.rate);
            return m;
        }).toList());
    }

    /** 적은 순서가 달라도 같은 혼용률인가 */
    static boolean same(String a, String b) {
        return new HashSet<>(read(a)).equals(new HashSet<>(read(b)));
    }

    private static BusinessException bad(String message) {
        return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, message);
    }
}
