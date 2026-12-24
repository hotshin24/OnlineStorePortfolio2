package com.shop.ai.agent;

import com.shop.product.service.StyleAdminService;

/** 품번 → 상품. 담당 브랜드 밖의 상품은 없는 품번과 똑같이 null이라, 있는지도 알려 주지 않는다 (AD-44 B) */
final class StyleLookup {

    private final StyleAdminService styles;

    StyleLookup(StyleAdminService styles) { this.styles = styles; }

    Long id(long adminUserId, String styleNo) {
        // 목록 조회가 담당 브랜드(상위 브랜드면 라인까지)로 거른다
        return styles.list(adminUserId, new StyleAdminService.Search(null, null, null, null, null, null, styleNo), 1, 20).items().stream()
                .filter(m -> styleNo.equals(m.get("STYLE_NO"))).map(m -> ((Number) m.get("STYLE_ID")).longValue()).findFirst().orElse(null);
    }
}
