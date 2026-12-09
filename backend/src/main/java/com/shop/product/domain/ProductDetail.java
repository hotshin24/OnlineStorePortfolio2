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

    /** 판매 상태 표시: COMING_SOON(판매 시작 전), ON_SALE, SUSPENDED, ENDED(판매 기간 끝). 재고 품절은 soldOut으로 따로 (IM-41 A) */
    public String saleState;
    /** 보이는 모든 컬러가 품절 (IM-41 A, 5-3 A) */
    public boolean soldOut;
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
        /** 줄 그은 가격: 비교 기준가(지금 표시 가격 전 20일 안 최저 판매가)와 그 기간 시작. 정가 대비 할인율은 내보내지 않는다 (PC-320 A, IM-144 C) */
        public BigDecimal compareBasePriceAmt;
        public LocalDateTime compareBaseFromAt;
        /** 비교 기준가 대비 할인율 (%), 내림. 비교 기준가가 없거나 표시가 이상이면 0 */
        public Integer discountRt;
        public String swatchImageUrl;
        public String swatchHexVal;
        public String preorderYn;
        public String saleState;
        /** 보이는 모든 사이즈가 품절 */
        public boolean soldOut;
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
        /** SKU의 모든 창고 일반 주문 가능 수량 합계가 0 (현재고 행이 없어도 품절, 5-3 A, IC-355 B) */
        public boolean soldOut;
        /** 남은 수량: 합계가 임계값 이하일 때만, 아니면 NULL (5-4 A, IM-42 A) */
        public Integer remainingQty;
        /** 판매 중이고 가격이 있고 품절이 아님 */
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
