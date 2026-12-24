package com.shop.product.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 관리자 스타일 등록·검수 API가 쓰는 행 (구현 IM-177 A~IM-188 A). INSERT·UPDATE 행위자 칸은 AuditInterceptor가 채운다 */
public final class StyleAdminRows {

    private StyleAdminRows() {}

    /** 스타일 기본 정보 (생성·수정 공용). 품번·브랜드·시즌은 생성 때만 (PC-22 A) */
    public static class Style extends Audited {
        public Long styleId;
        public String styleNo;
        public Long brandId;
        public Long seasonId;
        public Long categoryId;
        public String styleNm;
        public String targetGenderCd;
        public String styleOperationTypeCd;
        public String styleCompositionTypeCd;
        public Integer pieceQty;
        public String taxationTypeCd;
        public Long responsibleMdAdminUserId;
        public LocalDateTime saleStartAt;
        public LocalDateTime saleEndAt;
        public LocalDateTime displayStartAt;
        public String pcExposureYn;
        public String mobileWebExposureYn;
        public String appExposureYn;
        public Long originalStyleId;
        public Long rowVer;
    }

    /** 상세 콘텐츠·판매 상세를 스타일과 함께 만들 때 (PC-297 A, 박스 규격은 소분류 기본값 PC-220 A) */
    public static class Child extends Audited {
        public long styleId;
        public String boxSizeCd;
    }

    /** 상세 콘텐츠 (PRD_STYLE_CONTENT, 자기 행 버전 PC-102 A). JSON 칸은 문자열 */
    public static class Content extends Audited {
        public long styleId;
        public String manufacturerNm;
        public String importerNm;
        public String manufacturingCountryJson;
        public String earliestStockManufacturedYm;
        public String itemNoticeJson;
        public String careSymbolJson;
        public String sizeMeasurementJson;
        public String certificationTypeCd;
        public String certificationNo;
        public LocalDate certificationValidToDt;
        public String fitCd;
        public String styleMoodCd;
        public String secondaryStyleMoodCd;
        public String thicknessCd;
        public String stretchCd;
        public String sheernessCd;
        public String liningCd;
        public String springFallWearingYn;
        public String summerWearingYn;
        public String winterWearingYn;
        public String detailAttributeJson;
        public String summaryDesc;
        public String designerNoteCn;
        public String stylingTipCn;
        public String tagJson;
        public String metaTitleNm;
        public String metaDesc;
        public long rowVer;
    }

    /** 판매 상세 (PRD_STYLE_SALE_DETAIL, 자기 행 버전 PC-296 A) */
    public static class SaleDetail extends Audited {
        public long styleId;
        public String purchaseTargetCd;
        public String minPurchaseGradeCd;
        public Integer perOrderLimitQty;
        public Integer dailyLimitQty;
        public Integer perMemberTotalLimitQty;
        public String couponExcludedYn;
        public String pointUseExcludedYn;
        public String pointEarnExcludedYn;
        public String employeeDiscountExcludedYn;
        public String gradeDiscountExcludedYn;
        public String consumerWithdrawalRestrictionCd;
        public String consumerWithdrawalRestrictionNoticeCn;
        public String deliveryTypeCd;
        public String bundleDeliveryYn;
        public String boxSizeCd;
        public long rowVer;
    }

    /** 스타일 컬러 (PRD_STYLE_COLOR) */
    public static class Color extends Audited {
        public Long styleColorId;
        public Long styleId;
        public Long colorId;
        public String colorDisplayNm;
        public LocalDateTime saleStatusChangedAt;
        public LocalDateTime saleStartAt;
        public LocalDateTime saleEndAt;
        public String displayYn;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public Integer sortSn;
        public String colorSwatchHexVal;
        public String preorderYn;
        public LocalDateTime preorderStartAt;
        public LocalDateTime preorderEndAt;
        public LocalDate shipmentExpectedStartDt;
        public LocalDate shipmentExpectedEndDt;
        public Integer fittingModelHeightCmVal;
        public Integer fittingModelWeightKgVal;
        public String fittingSizeCd;
        public Long rowVer;
    }

    /** SKU (PRD_SKU) */
    public static class Sku extends Audited {
        public Long skuId;
        public Long styleColorId;
        public String sizeCd;
        public String skuNo;
        public String barcodeNo;
        public LocalDateTime barcodeAssignedAt;
        public LocalDateTime saleStatusChangedAt;
        public LocalDateTime saleStartAt;
        public LocalDateTime saleEndAt;
        public String displayYn;
        public Integer sortSn;
        public LocalDate shipmentExpectedStartDt;
        public LocalDate shipmentExpectedEndDt;
        public Integer perOrderLimitQty;
        public String sizeNoticeCn;
        public String sizeMeasurementOverrideJson;
        public String boxSizeCd;
        public String advertisingFeedItemNo;
        public Long rowVer;
    }

    /** 스타일 미디어 (PRD_STYLE_MEDIA, IM-197 A). 파일 칸은 등록 뒤 고치지 않는다 (PC-171 A) */
    public static class Media extends Audited {
        public Long styleMediaId;
        public Long styleId;
        public Long styleColorId;
        public String mediaKindCd;
        public String mediaTitleNm;
        public String mediaTypeCd;
        public String mallDisplayChannelCd;
        public String alternativeTextCn;
        public Integer sortSn;
        public String mediaUrl;
        public String originalFileNm;
        public String mimeTypeVal;
        public Long fileSizeByteVal;
        public byte[] fileSha256Hash;
        public Integer widthPixelVal;
        public Integer heightPixelVal;
        public String storageObjectVersionVal;
        public LocalDateTime capturedAt;
        public String fileReviewStatusCd;
        public LocalDateTime fileReviewedAt;
        public Long fileReviewedByAdminUserId;
        public LocalDateTime usageStoppedAt;
        public String usageStopReasonCd;
        public LocalDateTime usageValidFromAt;
        public LocalDateTime usageValidToAt;
        public String usageRightsNoteCn;
        public LocalDateTime fileRetainUntilAt;
        public Long sourceStyleMediaId;
        public String derivativeTypeCd;
        public Long replacedStyleMediaId;
        public Integer videoDurationSecondVal;
        public BigDecimal videoFramePerSecondVal;
        public String videoHasAudioYn;
        public BigDecimal focalXRatioVal;
        public BigDecimal focalYRatioVal;
        public LocalDateTime deletedAt;
    }

    /** 상태 전이 UPDATE (단계·검수 상태) */
    public static class Transition extends Audited {
        public long styleId;
        public String fromCd;
        public String toCd;
        public Long rowVer;
        public LocalDateTime at;
    }

    /** 검수·잠금 때 읽는 스타일 상태 */
    public static class State {
        public Long styleId;
        public String styleNo;
        public Long brandId;
        public Long categoryId;
        public String styleStageCd;
        public String registrationStatusCd;
        public String saleStatusCd;
        public String styleCompositionTypeCd;
        public LocalDateTime firstRegistrationApprovedAt;
        public LocalDateTime saleStartAt;
        public LocalDateTime saleEndAt;
        public BigDecimal listPriceAmt;
        public BigDecimal currentSalePriceAmt;
        public BigDecimal lowestSalePriceAmt;
        public Long rowVer;
        // 검수 필수 조건 (IM-182 A)
        public String manufacturerNm;
        public String importerNm;
        public String manufacturingCountryJson;
        public String itemNoticeJson;
        public String detailAttributeJson;
        public String sizeMeasurementJson;
        public String requiredDetailAttributeJson;
        public String sizeMeasurementPartJson;   // 소분류 측정 부위, 없으면 실측을 요구하지 않음 (IM-618 A)
        public String parentCategoryPathKeyVal;
        public String sizeSystemCd;
    }

    /** 관리자 목록 조건 (관리자 07, IM-595 A). 범위 검사는 adminUserId의 담당 브랜드 */
    public static class ListFilter {
        public long adminUserId;
        public LocalDateTime now;
        public Long brandId;
        public Long seasonId;
        public String stage;
        public String status;
        public String saleStatus;
        public Long mdAdminId;
        public String keyword;
    }
}
