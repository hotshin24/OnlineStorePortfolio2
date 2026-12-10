package com.shop.product.service;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * 사이즈 체계별 사이즈 값 (상품 결정 3 B, 구현 IM-186 A). 원천은 공통코드 그룹 TOP_SIZE·BOTTOM_SIZE·WAIST_SIZE·SHOE_SIZE(회원 생성기)와
 * FREE_SIZE(상품 생성기)이고, 공통코드 값이 아직 DB에 없어 같은 값을 상수로 둔다 [확인 필요: 공통코드 시드가 생기면 DB를 읽게 바꿈].
 */
final class SizeCodes {

    private SizeCodes() {}

    static final List<String> APPAREL = List.of("XXS", "XS", "S", "M", "L", "XL", "XXL", "3XL");

    static final Map<String, List<String>> BY_SYSTEM = Map.of(
            "TOP_SIZE", APPAREL,
            "BOTTOM_SIZE", APPAREL,
            "WAIST_SIZE", IntStream.rangeClosed(24, 44).mapToObj(n -> "W" + n).toList(),
            "SHOE_SIZE", IntStream.iterate(210, n -> n <= 310, n -> n + 5).mapToObj(n -> "S" + n).toList(),
            "FREE_SIZE", List.of("FREE"));

    static boolean valid(String system, String size) {
        List<String> v = BY_SYSTEM.get(system);
        return v != null && v.contains(size);
    }
}
