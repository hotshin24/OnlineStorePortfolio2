package com.shop.product.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 공개 시작 배치·노출 전환이 읽는 원천 행 (IM-169 A~IM-174 A) */
public final class DisplaySource {

    private DisplaySource() {}

    /** 스타일 + 콘텐츠·판매 상세·브랜드·관리 분류에서 표시 내용을 만드는 값 */
    public static class Style {
        public Long styleId;
        public String styleNm;
        public String styleStageCd;
        public String saleStatusCd;
        public LocalDateTime firstRegistrationApprovedAt;
        public LocalDateTime displayStartAt;
        public LocalDateTime saleStartAt;
        public LocalDateTime firstDisplayedAt;
        public String pcExposureYn;
        public String mobileWebExposureYn;
        public String appExposureYn;
        public Long responsibleMdAdminUserId;
        // 콘텐츠 (PC-93 A)
        public String manufacturerNm;
        public String importerNm;
        public String manufacturingCountryJson;
        public String earliestStockManufacturedYm;
        public String itemNoticeJson;
        public String sizeMeasurementJson;
        public String summaryDesc;
        public String designerNoteCn;
        public String stylingTipCn;
        public Long contentRowVersionNo;
        // 판매 상세 (PC-294 A)
        public String consumerWithdrawalRestrictionCd;
        public String consumerWithdrawalRestrictionNoticeCn;
        // 브랜드 고시 기본값 (L16 B, PC-230 A)
        public String qualityAssuranceStandardCn;
        public String afterServiceManagerNm;
        public String afterServicePhoneNo;
        public Integer noticeDefaultVer;
        // 관리 분류 (PC-210 A)
        public String itemNoticeGroupCd;
        // 확인한 원단에서 만든 소재 글과 그 줄, 게시 중인 기능성 표시 (PC-401 A). MaterialDisplay가 채운다. 글이 null이면 고시에 적은 소재를 그대로 쓴다
        public String materialText;
        public java.util.List<Long> materialRowIds = java.util.List.of();
        public java.util.List<FabricRows.Claim> claims = java.util.List.of();

        /** 단종한 상품은 쇼핑몰에 보이지 않으므로 표시 기록을 새로 만들지 않는다 (STB-122) */
        public boolean discontinued() {
            return "DISCONTINUED".equals(saleStatusCd);
        }

        /** 공개 일정: 공개 시작, 없으면 판매 시작 (PC-61 A) */
        public LocalDateTime scheduleAt() {
            return displayStartAt != null ? displayStartAt : saleStartAt;
        }

        /** 처음 공개할 수 있는가: 판매 등록·최초 승인·판매 준비 또는 판매 중·공개 일정이 됨·한 채널 이상 노출 (PC-304 A, PC-305 A) */
        public boolean publishable(LocalDateTime at) {
            return "SALES_REGISTRATION".equals(styleStageCd) && firstRegistrationApprovedAt != null
                    && ("READY".equals(saleStatusCd) || "ON_SALE".equals(saleStatusCd))
                    && scheduleAt() != null && !scheduleAt().isAfter(at)
                    && ("Y".equals(pcExposureYn) || "Y".equals(mobileWebExposureYn) || "Y".equals(appExposureYn));
        }
    }

    public static class Color {
        public Long styleColorId;
        public String colorDisplayNm;
        public LocalDateTime firstApprovedAt;
        public String displayYn;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public LocalDateTime firstDisplayedAt;
        public LocalDate shipmentExpectedStartDt;
        public LocalDate shipmentExpectedEndDt;
        public LocalDateTime shipmentScheduleDisplayStartAt;
        public Long rowVer;

        /** 컬러 첫 공개 조건: 승인, 노출 Y, 게시 시각이 컬러 공개 기간 안 (PC-305 A, PC-308 A). 스타일 공개 여부는 호출자가 본다 */
        public boolean publishable(Style s, LocalDateTime at) {
            LocalDateTime start = displayStartAt != null ? displayStartAt : s.scheduleAt();
            return firstApprovedAt != null && "Y".equals(displayYn) && start != null && !start.isAfter(at)
                    && (displayEndAt == null || displayEndAt.isAfter(at));
        }
    }

    public static class Sku {
        public Long skuId;
        public Long styleColorId;
        public String sizeCd;
        public String displayYn;
        public LocalDate shipmentExpectedStartDt;
        public LocalDate shipmentExpectedEndDt;
        public LocalDateTime shipmentScheduleDisplayStartAt;
        public String sizeMeasurementOverrideJson;
        public Long rowVer;
    }

    /** 진행 중 표시 버전 (교체 비교용, IM-194 A) */
    public static class OpenHist {
        public Long styleDisplayContentHistId;
        public Long styleColorId;
        public String styleDisplayContentTypeCd;
        public String contentJson;
        public byte[] contentHash;
        public String mediaEvidenceJson;
        public LocalDateTime displayStartAt;
    }

    /** 쇼핑몰에 놓는 미디어 (보이는 조건은 매퍼 visibleMedia 조각) */
    public static class Media {
        public Long styleMediaId;
        public Long styleColorId;
        public String mediaTypeCd;
        public String alternativeTextCn;
        public Integer sortSn;
        public String mediaUrl;
        public byte[] fileSha256Hash;
        public String storageObjectVersionVal;
        public String mallDisplayChannelCd;
    }
}
