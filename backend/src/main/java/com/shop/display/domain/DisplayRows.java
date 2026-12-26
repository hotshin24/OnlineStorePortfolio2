package com.shop.display.domain;

import com.shop.common.persistence.Audited;
import com.shop.common.web.ErrorCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public final class DisplayRows {

    private DisplayRows() {}

    /** 상태가 바뀌는 길을 함께 쓰는 네 테이블 (확정표 3장). 이름은 SQL에 그대로 들어가므로 여기 적은 것만 쓴다 */
    public enum Kind {
        EXHIBITION("PRM_EXHIBITION", "EXHIBITION_ID", "EXHIBITION_NO", "EXHIBITION_TYPE_CD", "DISPLAY_START_AT", "DISPLAY_END_AT", "E:", "기획전", ErrorCode.EXHIBITION_NOT_FOUND, "기획전이 없습니다."),
        NOTICE("PRM_NOTICE", "NOTICE_ID", null, "NOTICE_TYPE_CD", "POST_START_AT", "POST_END_AT", "N:", "공지", ErrorCode.NOTICE_NOT_FOUND, "공지가 없습니다."),
        CONTENT("PRM_DISPLAY_CONTENT", "DISPLAY_CONTENT_ID", "CONTENT_NO", "CONTENT_TYPE_CD", "DISPLAY_START_AT", "DISPLAY_END_AT", "C:", "콘텐츠", ErrorCode.STORY_NOT_FOUND, "콘텐츠가 없습니다."),
        /** 메인 화면의 판. 승인한 행을 고치지 않으므로 게시 버전이 없다 */
        PAGE("PRM_DISPLAY_PAGE", "DISPLAY_PAGE_ID", null, "PAGE_TYPE_CD", "DISPLAY_START_AT", "DISPLAY_END_AT", "P:", "메인", ErrorCode.HOME_PAGE_NOT_FOUND, "메인 화면의 판이 없습니다.");

        /** 게시 버전을 만드는 것 */
        public static final List<Kind> VERSIONED = List.of(EXHIBITION, NOTICE, CONTENT);

        public final String table, idColumn, noColumn, typeColumn, startColumn, endColumn, keyPrefix, label, notFoundMessage;
        public final ErrorCode notFound;

        Kind(String table, String idColumn, String noColumn, String typeColumn, String startColumn, String endColumn, String keyPrefix, String label, ErrorCode notFound, String notFoundMessage) {
            this.noColumn = noColumn;
            this.typeColumn = typeColumn;
            this.label = label;
            this.table = table;
            this.idColumn = idColumn;
            this.startColumn = startColumn;
            this.endColumn = endColumn;
            this.keyPrefix = keyPrefix;
            this.notFound = notFound;
            this.notFoundMessage = notFoundMessage;
        }

        /** MyBatis가 읽는 이름 */
        public String getTable() { return table; }
        public String getIdColumn() { return idColumn; }
        public String getNoColumn() { return noColumn; }
        public String getTypeColumn() { return typeColumn; }
        public String getKeyPrefix() { return keyPrefix; }
        public String getStartColumn() { return startColumn; }
        public String getEndColumn() { return endColumn; }
    }

    /** 상태와 승인 칸. 셋이 같다 */
    public static class Flow extends Audited {
        public Long id;
        public String status;
        public LocalDateTime startAt;
        public LocalDateTime endAt;
        public LocalDateTime statusChangedAt;
        public String revocationReason;
        public long writtenBy;
        public LocalDateTime reviewRequestedAt;
        public String rejectionReason;
        public Long approvedBy;
        public LocalDateTime approvedAt;
        public int rowVer;
        /** 공지, 기획전, 콘텐츠의 유형 */
        public String typeCd;
        /** 읽었을 때의 상태. UPDATE의 조건 */
        public String expectStatus;
        /** 관리자 처리면 1, 배치면 0 */
        public int versionStep = 1;
    }

    public static class Exhibition extends Audited {
        public Long exhibitionId;
        public String exhibitionNo;
        public String exhibitionTypeCd;
        public Long campaignId;
        public String exhibitionNm;
        public String customerDisplayNm;
        public String summaryDesc;
        public String benefitNoticeDesc;
        public BigDecimal benefitMaxDiscountRt;
        public String pcBannerImageUrl;
        public String mobileBannerImageUrl;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String displayChannelJson;
        public String detailPageDisplayYn;
        public Integer detailPagePrioritySn;
        public Long writtenByAdminUserId;
        public int rowVer;
        public List<com.shop.display.audience.AudienceMapper.TargetRow> targets = List.of();
        public List<Section> sections = new ArrayList<>();
    }

    public static class Section extends Audited {
        public Long exhibitionSectionId;
        public long exhibitionId;
        public String sectionNm;
        public String sectionDesc;
        public String pcImageUrl;
        public String mobileImageUrl;
        public String alternativeTextCn;
        public int sortSn;
        public String defaultSortMethodCd;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String displayChannelJson;
        public String useYn;
        public List<Item> items = new ArrayList<>();
    }

    public static class Item extends Audited {
        public Long displayExceptionId;
        public long exhibitionSectionId;
        public long styleId;
        public Long styleColorId;
        public int manualSortSn;
        public Integer pinSn;
        public LocalDateTime pinStartAt;
        public LocalDateTime pinEndAt;
        public LocalDateTime applyEndAt;
        public String exceptionReasonCn;
        public String styleNo;
        public String styleNm;
        public String colorNm;
    }

    public static class Notice extends Audited {
        public Long noticeId;
        public String noticeTypeCd;
        public String piiBreachIncidentNo;
        public String noticeTitleNm;
        public String noticeBodyCn;
        public String topFixedYn;
        public LocalDateTime postStartAt;
        public LocalDateTime postEndAt;
        public Long writtenByAdminUserId;
        public int rowVer;
    }

    /** 코디, 룩북, 매거진 (PM-404 B) */
    public static class Content extends Audited {
        public Long displayContentId;
        public String contentNo;
        public String contentTypeCd;
        public Long campaignId;
        public String contentTitleNm;
        public String summaryDesc;
        public String thumbnailImageUrl;
        public String thumbnailAlternativeTextCn;
        public String bodyBlockJson;
        public LocalDateTime usageAllowedUntilAt;
        public String usageConditionMemoCn;
        public String sponsoredYn;
        public String sponsorshipDisclosureDesc;
        public LocalDateTime displayStartAt;
        public LocalDateTime displayEndAt;
        public String displayChannelJson;
        public Long writtenByAdminUserId;
        public int rowVer;
    }

    /** 본문 블록에 나온 상품. 사진 위 자리는 사진 크기에 대한 % */
    public static class ContentProduct extends Audited {
        public String bodyBlockKeyVal;
        public long styleId;
        public long styleColorId;
        public Long wornSkuId;
        public BigDecimal tagPositionXRt;
        public BigDecimal tagPositionYRt;
        public int sortSn;
        public String styleNo;
        public String styleNm;
        public String colorNm;
        public String wornSizeCd;
    }

    /** 게시 버전 */
    public static class Version extends Audited {
        public Long displayPublishHistId;
        public Long exhibitionId;
        public Long noticeId;
        public Long displayContentId;
        public int publishVer;
        public LocalDateTime publishStartAt;
        public LocalDateTime publishEndAt;
        public String publishChangeReasonCd;
        public String publishChangeReasonCn;
        public String changedItemKeyJson;
        public String publishEndReasonCd;
        public String contentJson;
        public int contentSchemaVer;
        public byte[] contentHash;
        public long writtenByAdminUserId;
        public long approvedByAdminUserId;
        public LocalDateTime approvedAt;
        public LocalDateTime retainUntilAt;
        public String writtenByNm;
        public String approvedByNm;
        /** 첫 버전의 시작 */
        public LocalDateTime firstStartAt;
    }
}
