package com.shop.product.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonRawValue;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** 상품 상세: 스타일 + 판매 상세 + 콘텐츠 + 보이는 컬러·SKU·미디어 (IM-32 B). JSON 컬럼은 저장된 JSON 그대로 내보낸다. */
public class ProductDetail {
    public Long styleId;
    public String styleNo;
    public String styleNm;
    public String brandNm;
    public String categoryPathKeyVal;
    public String categoryNm;
    @JsonIgnore public String styleSaleStatusCd;
    @JsonIgnore public LocalDateTime styleSaleStartAt;
    @JsonIgnore public LocalDateTime styleSaleEndAt;
    @JsonIgnore public LocalDateTime styleDisplayStartAt;
    public BigDecimal listPriceAmt;
    public BigDecimal currentSalePriceAmt;
    public Integer currentDiscountRt;
    public String taxationTypeCd;

    // 판매 상세 (PC-294 A)
    public String purchaseTargetCd;
    public String minPurchaseGradeCd;
    public Integer perOrderLimitQty;
    public Integer dailyLimitQty;
    public Integer perMemberTotalLimitQty;
    public String couponExcludedYn;
    public String pointUseExcludedYn;
    public String withdrawalRestrictionCd;
    public String withdrawalRestrictionNoticeCn;
    public String deliveryTypeCd;
    public Integer reviewCnt;
    public BigDecimal reviewAverageRatingVal;

    // 콘텐츠 (PC-93 A)
    public String manufacturerNm;
    public String importerNm;
    @JsonRawValue public String manufacturingCountryJson;
    @JsonRawValue public String itemNoticeJson;
    @JsonRawValue public String careSymbolJson;
    @JsonRawValue public String sizeMeasurementJson;
    public String fitCd;
    public String summaryDesc;
    public String designerNoteCn;
    public String stylingTipCn;

    /** 판매 상태 표시: COMING_SOON(판매 시작 전), ON_SALE, SUSPENDED, ENDED(판매 기간 끝) — 재고 품절은 재고 도메인 구현 뒤 */
    public String saleState;
    public List<Color> colors = new ArrayList<>();
    public List<Media> media = new ArrayList<>();

    public static class Color {
        public Long styleColorId;
        public String colorCd;
        public String colorDisplayNm;
        @JsonIgnore public String saleStatusCd;
        @JsonIgnore public LocalDateTime saleStartAt;
        @JsonIgnore public LocalDateTime saleEndAt;
        public BigDecimal salePriceAmt;
        public String swatchImageUrl;
        public String swatchHexVal;
        public String preorderYn;
        public String saleState;
        public List<Sku> skus = new ArrayList<>();
    }

    public static class Sku {
        @JsonIgnore public Long styleColorId;
        public Long skuId;
        public String sizeCd;
        @JsonIgnore public String saleStatusCd;
        @JsonIgnore public LocalDateTime saleStartAt;
        @JsonIgnore public LocalDateTime saleEndAt;
        public BigDecimal extraPriceAmt;
        public Integer perOrderLimitQty;
        public String sizeNoticeCn;
        /** 최종가 = 컬러 판매가 + SKU 추가 금액 (상품 결정 8 B, PC-65 A) */
        public BigDecimal salePriceAmt;
        public String saleState;
        public boolean purchasable;
    }

    public static class Media {
        public Long styleMediaId;
        public Long styleColorId;
        public String mediaKindCd;
        public String mediaTypeCd;
        public String mediaUrl;
        public String videoThumbnailUrl;
        public String alternativeTextCn;
        public Integer sortSn;
    }
}
