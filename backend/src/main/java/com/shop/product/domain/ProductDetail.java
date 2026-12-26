package com.shop.product.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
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
    /** 경로 표시에 쓸 고객 메뉴의 주소. 없으면 화면은 All만 보인다 */
    public String menuPathKey;
    public String categoryNm;
    /** 대상 성별 (MALE·FEMALE·UNISEX), 상세 아래 추천 줄의 성별 조건 (구현 IM-416 A) */
    public String targetGenderCd;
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
    @JsonProperty("withdrawalRestrictionCd")   // 고객 API 기존 키 유지
    public String consumerWithdrawalRestrictionCd;
    @JsonProperty("withdrawalRestrictionNoticeCn")
    public String consumerWithdrawalRestrictionNoticeCn;
    public String deliveryTypeCd;
    /** 묶음 배송 가능 여부 (PC-298 A, IM-168 A) */
    public String bundleDeliveryYn;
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
    /** 검색 노출 제목·설명의 최종 값: 관리자가 적은 값, 없으면 상품명·요약 설명 (상품 결정 40 B, 구현 IM-857 A) */
    public String metaTitle;
    public String metaDescription;
    public String designerNoteCn;
    public String stylingTipCn;
    /** 상품정보제공고시: 진행 중 고시 버전 행 ID와 그 내용 JSON (항목 이름 → 값, 구현 IM-413 A). 없으면 null */
    public Long itemNoticeHistId;
    @JsonRawValue public String itemNotice;
    /** 게시 중인 기능성 표시와 시험 결과 (PC-401 A) */
    public List<com.shop.product.service.FunctionalClaimService.PublicClaim> functionalClaims = List.of();
    /** 상세 이야기 콘텐츠 `STORY_JSON` 그대로 (상품 PC-357 A, 구현 IM-438 A). 없으면 null */
    @JsonRawValue public String story;
    /** STYLE INFO 품번 → 지금 보이는 상품의 이름·대분류 영문 이름·첫 컬러 이름 (구현 IM-439 B). 안 보이는 품번은 빠짐 */
    public List<StoryStyle> storyStyles = new ArrayList<>();

    /**
     * 세트 구성 (상품 PC-109 A, PC-157 A): 이 상품의 세트 SKU마다 확인된 구성품. 화면은 고른 SKU의 setSkuId로 거른다.
     * 낱개 구매 링크 Y이고 그 낱개 상품이 고객에게 보일 때만 linkStyleNo가 있다. 품절은 그 낱개 SKU의 재고
     */
    public List<SetComponent> setComponents = new ArrayList<>();
    /** 이 상품이 든 세트 중 세트 구매 링크 Y이고 고객에게 보이는 것 (PC-157 A) */
    public List<StoryStyle> partOfSets = new ArrayList<>();

    public static class SetComponent {
        public long setSkuId;
        public long componentSkuId;
        public int componentQty;
        public int pieceSn;
        public String componentRoleCd;
        public String displayNm;
        public int sortSn;
        public String linkStyleNo;
        public String colorCd;
        public String colorDisplayNm;
        public String sizeCd;
        public String previewImageUrl;
        public boolean soldOut;
    }

    public static class StoryStyle {
        public String styleNo;
        public String styleNm;
        public String categoryNm;
        public String colorCd;
        public String colorDisplayNm;
    }

    /** 판매 상태 표시: COMING_SOON(판매 시작 전), ON_SALE, SUSPENDED, ENDED(판매 기간 끝). 재고 품절은 soldOut으로 따로 (IM-41 A) */
    public String saleState;
    /** 보이는 모든 컬러가 품절 (IM-41 A, 5-3 A) */
    public boolean soldOut;
    /** 가격 가까이에 보일 배송비 조건 (PC-330 A, IM-166 A). 문구는 화면이 만든다 */
    public DeliveryFee deliveryFee;
    public List<Color> colors = new ArrayList<>();
    public List<Media> media = new ArrayList<>();

    /**
     * 배송비 조건 값 (PC-330 A). 컬럼 없이 주문 정책값과 판매 상세의 배송 유형·묶음 여부로 만든다.
     *
     * @param freeShippingThresholdAmt 무료배송 기준 금액. null이면 기준 없음
     * @param baseDeliveryFeeAmt       기본 배송비
     * @param returnDeliveryFeeAmt     단순 변심 반품 배송비 편도
     * @param remoteAreaExtraFee       제주·도서산간 추가 배송비 있음 (금액은 주문서에서 확정)
     * @param separateCharge           단독 배송이거나 묶음 배송 불가라 배송비가 따로 붙음 (IM-168 A)
     */
    public record DeliveryFee(Long freeShippingThresholdAmt, long baseDeliveryFeeAmt, long returnDeliveryFeeAmt,
                              boolean remoteAreaExtraFee, boolean separateCharge) {

        public static DeliveryFee of(Long freeShippingThreshold, long baseDeliveryFee, long returnDeliveryFee,
                                     String deliveryTypeCd, String bundleDeliveryYn) {
            boolean separate = "SEPARATE".equals(deliveryTypeCd) || "N".equals(bundleDeliveryYn);
            return new DeliveryFee(freeShippingThreshold, baseDeliveryFee, returnDeliveryFee, true, separate);
        }
    }

    public static class Color {
        public Long styleColorId;
        public String colorCd;
        public String colorDisplayNm;
        @JsonIgnore public String saleStatusCd;
        @JsonIgnore public LocalDateTime saleStartAt;
        @JsonIgnore public LocalDateTime saleEndAt;
        public BigDecimal salePriceAmt;
        /** 줄 그은 가격: 비교 기준가(지금 표시 가격 전 20일 안 최저 판매가)와 그 기간 시작. 정가 대비 할인율은 내보내지 않는다 (PC-320 A, IM-144 C) */
        @JsonProperty("compareBasePriceAmt")   // 고객 API 기존 키 유지
        public BigDecimal comparisonBasePriceAmt;
        @JsonProperty("compareBaseFromAt")
        public LocalDateTime comparisonPeriodStartAt;
        /** 비교 기준가 대비 할인율 (%), 내림. 비교 기준가가 없거나 표시가 이상이면 0 */
        public Integer discountRt;
        public String swatchImageUrl;
        public String swatchHexVal;
        public String preorderYn;
        /** 지금 가격이 끝나는 일시와 그 뒤 가격. 종료가 정해지지 않았으면 둘 다 null (구현 IM-418 A) */
        public LocalDateTime priceApplyEndAt;
        public BigDecimal nextSalePriceAmt;
        /** 착용 모델 키·몸무게·착용 사이즈 (화면 ⑬) */
        public Integer fittingModelHeightCmVal;
        public Integer fittingModelWeightKgVal;
        public String fittingSizeCd;
        public String saleState;
        /** 이 컬러만의 실측표: 스타일 실측에 사이즈별 예외를 합친 전체. 예외가 없으면 null이고 스타일의 sizeMeasurementJson을 쓴다 (PC-148 A, STB-74) */
        @JsonRawValue public String sizeMeasurementJson;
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
        /** 이 사이즈를 골랐을 때만 보이는 안내 (PC-148 A) */
        public String sizeNoticeCn;
        @JsonIgnore public String sizeMeasurementOverrideJson;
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
