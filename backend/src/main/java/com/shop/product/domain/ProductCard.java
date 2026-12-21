package com.shop.product.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * 목록 카드 1개. 가격은 캐시 컬럼 그대로 (IM-34 A): 판매가 = 컬러 중 최저가, 없으면 스타일 판매가.
 * 할인율은 정가 대비가 아니라 컬러별 비교 기준가(지금 표시 가격 전 20일 안 최저 판매가) 대비 최대값 (PC-320 A, IM-144 C).
 */
public class ProductCard {
    public Long styleId;
    public String styleNo;
    public String styleNm;
    public String brandNm;
    public BigDecimal listPriceAmt;
    public BigDecimal salePriceAmt;
    /** 컬러별 비교 기준가 대비 할인율의 최대값 (%), 할인 표시가 없으면 0 */
    public Integer discountRt;
    public String thumbnailUrl;
    /** 마우스를 올렸을 때 보일 제품 컷: 보이는 컬러 중 앞 컬러의 메인 이미지 (구현 IM-365 A). 없으면 NULL */
    public String hoverImageUrl;
    public LocalDateTime firstDisplayedAt;
    @JsonIgnore public String saleStatusCd;
    @JsonIgnore public LocalDateTime saleStartAt;
    @JsonIgnore public LocalDateTime saleEndAt;
    /** 보이는 컬러의 보이는 사이즈가 모두 품절 (IM-41 A) */
    public boolean soldOut;
    public List<ColorChip> colors = new ArrayList<>();

    public static class ColorChip {
        public Long styleId;
        public Long styleColorId;
        /** 컬러 코드: 카드 링크에 붙여 상세가 이 컬러를 먼저 고른 채 열림 (`?color=`) */
        public String colorCd;
        public String colorDisplayNm;
        /** 이 컬러의 카드 썸네일·제품 컷. 없으면 NULL (화면은 스타일 값을 씀, IM-364 A·IM-365 A [보완]) */
        public String thumbnailUrl;
        public String hoverImageUrl;
        public String swatchImageUrl;
        public String swatchHexVal;
        public java.math.BigDecimal salePriceAmt;
        /** 줄 그은 가격: 비교 기준가와 그 기간 시작. 없으면 할인 표시를 하지 않는다 (PC-320 A) */
        @JsonProperty("compareBasePriceAmt")   // 고객 API 기존 키 유지
        public java.math.BigDecimal comparisonBasePriceAmt;
        @JsonProperty("compareBaseFromAt")
        public LocalDateTime comparisonPeriodStartAt;
        /** 비교 기준가 대비 할인율 (%), 내림 */
        public Integer discountRt;
        @JsonIgnore public String saleStatusCd;
        @JsonIgnore public LocalDateTime saleStartAt;
        @JsonIgnore public LocalDateTime saleEndAt;
        /** 카드에서 바로 담기용 사이즈 (구현 IM-356 B). 판정은 상세와 같다 */
        public List<Size> sizes = new ArrayList<>();
    }

    /** 카드 사이즈 1개 = SKU 1개 */
    public static class Size {
        public Long skuId;
        public String sizeCd;
        /** 최종가 = 컬러 판매가 + SKU 추가 금액 */
        public java.math.BigDecimal salePriceAmt;
        public boolean soldOut;
        /** 판매 중이고 가격이 있고 품절이 아님 (상세 Sku.purchasable과 같은 판정) */
        public boolean purchasable;
    }
}
