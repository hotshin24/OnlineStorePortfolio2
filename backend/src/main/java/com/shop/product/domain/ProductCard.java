package com.shop.product.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 목록 카드 1개. 가격은 캐시 컬럼 그대로 (IM-34 A): 판매가 = 컬러 중 최저가, 없으면 스타일 판매가. */
public class ProductCard {
    public Long styleId;
    public String styleNo;
    public String styleNm;
    public String brandNm;
    public BigDecimal listPriceAmt;
    public BigDecimal salePriceAmt;
    public Integer discountRt;
    public String thumbnailUrl;
    public LocalDateTime firstDisplayedAt;
    /** 보이는 컬러의 보이는 사이즈가 모두 품절 (IM-41 A) */
    public boolean soldOut;
    public List<ColorChip> colors = new ArrayList<>();

    public static class ColorChip {
        public Long styleId;
        public Long styleColorId;
        public String colorDisplayNm;
        public String swatchImageUrl;
        public String swatchHexVal;
    }
}
