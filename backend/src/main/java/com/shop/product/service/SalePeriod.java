package com.shop.product.service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;

/**
 * 판매 기간 = 스타일 ∩ 컬러 ∩ SKU (PC-126 A, PC-139 A). 시작은 가장 늦은 값, 종료는 가장 이른 값이고 빈 값은 제한이 없다.
 * 가장 안쪽 값 하나만 보면 상품 판매를 먼저 끝내도 컬러에 따로 넣은 종료일까지 팔린다 (STB-81, 구현 IM-1111).
 * 고객 화면과 주문이 모두 이것을 쓴다. 결제 직전 검사(STB-69)도 이것을 써야 한다. 판매 시작 배치의 SQL(ProductDisplayMapper.xml)도 같은 규칙이다.
 */
public final class SalePeriod {

    private SalePeriod() {}

    /** 값이 하나도 없으면 null */
    public static LocalDateTime start(LocalDateTime... starts) { return Arrays.stream(starts).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null); }

    /** 값이 하나도 없으면 null (끝이 없음) */
    public static LocalDateTime end(LocalDateTime... ends) { return Arrays.stream(ends).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null); }

    /** 컬러나 SKU의 기간이 상위 기간 안인가. 저장할 때만 본다 */
    public static boolean within(LocalDateTime start, LocalDateTime end, LocalDateTime outerStart, LocalDateTime outerEnd) {
        if (start != null && (outerStart != null && start.isBefore(outerStart) || outerEnd != null && !start.isBefore(outerEnd))) return false;
        return end == null || (outerEnd == null || !end.isAfter(outerEnd)) && (outerStart == null || end.isAfter(outerStart));
    }
}
