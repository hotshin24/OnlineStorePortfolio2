package com.shop.review.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 상품평 표의 행과 조회 결과. 아직 쓰지 않는 칸(세부 평가, 체형, 답글, 베스트)은 넣지 않는다 */
public final class ReviewRows {

    private ReviewRows() {}

    public static final String PUBLISHED = "PUBLISHED", HIDDEN = "HIDDEN", DELETED_BY_WRITER = "DELETED_BY_WRITER", DELETED_BY_ADMIN = "DELETED_BY_ADMIN";

    /** PRM_REVIEW */
    public static class Review extends Audited {
        public Long reviewId;
        public long orderItemId;
        public Long memberId;
        public long styleId;
        public long styleColorId;
        public long skuId;
        public long reviewGroupStyleId;
        public int ratingVal;
        public String sizeFeedbackCd;
        public String reviewBodyCn;
        public String reviewStatusCd;
        public LocalDateTime statusChangedAt;
        public Long currentReviewModerationId;
        public int openReportCnt;
        public LocalDateTime contentPurgeDueAt;
        public LocalDateTime lastEditedAt;
        public int editCnt;
        public LocalDateTime aggregateChangedAt;
        public String compensationTypeCd = "NONE";
        public String compensationDisclosureDesc;
        public int rowVer;
        /** 이전 상태 (상태를 바꾸는 UPDATE의 조건) */
        public String beforeStatusCd;
    }

    /** PRM_REVIEW_WRITER_SNAPSHOT. 체형은 받지 않는다 (PM-417의 답 전) */
    public static class Snapshot extends Audited {
        public long reviewId;
        public String colorDisplayNm;
        public String sizeDisplayNm;
        public Long gradeId;
        public String gradeNm;
    }

    /** PRM_REVIEW_MODERATION */
    public static class Moderation extends Audited {
        public Long reviewModerationId;
        public long reviewId;
        public Long reviewMediaId;
        public int moderationSn;
        public String moderationTriggerCd;
        public String hiddenReasonCd;
        public String hiddenReasonCn;
        public LocalDateTime hiddenAt;
        public Long hiddenByAdminUserId;
        public int reportCnt;
        public LocalDateTime tempMeasureEndAt;
        public LocalDateTime objectionAt;
        public String objectionResultCd;
        public String moderationStatusCd;
        public LocalDateTime closedAt;
        public int rowVer;
    }

    /** PRM_REVIEW_REPORT */
    public static class Report extends Audited {
        public Long reviewReportId;
        public long reviewId;
        public long reporterMemberId;
        public int reportedEditCnt;
        public String reportReasonCd;
        public String reportDetailCn;
        public String reportTargetCd;
        public Long reviewMediaId;
        public String salesChannelCd;
    }

    /** 쓰거나 고칠 때 필요한 주문 상품의 지금 값 */
    public static class Purchase {
        public long orderItemId;
        public String orderItemNo;
        public String orderNo;
        public long skuId;
        public long styleId;
        public long styleColorId;
        public long reviewGroupStyleId;
        public String orderItemStatusCd;
        public int remainingQty;
        public LocalDateTime deliveredAt;
        public String colorDisplayNm;
        public String sizeNm;
        public String sizeSystemCd;
        public boolean employeePurchase;
        // 목록 화면용
        public String styleNo;
        public String styleNm;
        public String productImageUrl;
    }

    public static class Writer {
        public String memberStatusCd;
        public Long gradeId;
        public String gradeNm;
    }

    /** 내 상품평 한 건 */
    public static class Mine {
        public long reviewId;
        public int rowVer;
        public String orderNo;
        public String orderItemNo;
        public String styleNo;
        public String styleNm;
        public String colorDisplayNm;
        public String sizeDisplayNm;
        public int ratingVal;
        public String sizeFeedbackCd;
        public String reviewBodyCn;
        public String reviewStatusCd;
        public String hiddenReasonCd;
        public LocalDateTime objectionAt;
        public String objectionResultCd;
        public String objectionResultCn;
        public LocalDateTime deliveredAt;
        public LocalDateTime createdAt;
        public LocalDateTime lastEditedAt;
    }

    /** 상품 화면의 한 줄 */
    public static class Listed {
        public long reviewId;
        public boolean tempMeasure;
        public String nicknameNm;
        public boolean writerWithdrawn;
        public int ratingVal;
        public String sizeFeedbackCd;
        public String colorDisplayNm;
        public String sizeDisplayNm;
        public String gradeNm;
        public String reviewBodyCn;
        public LocalDateTime lastEditedAt;
        public int helpfulCnt;
        public String compensationDisclosureDesc;
        public boolean previousGeneration;
        public LocalDateTime createdAt;
    }

    public static class Summary {
        public int reviewCnt;
        public BigDecimal reviewAverageRatingVal;
        public int sizeFeedbackSmallCnt;
        public int sizeFeedbackTrueToSizeCnt;
        public int sizeFeedbackLargeCnt;
        public LocalDateTime reviewCacheUpdatedAt;
    }

    public static class VisibleStyle {
        public long styleId;
        public long reviewGroupStyleId;
    }

    public static class Reaction {
        public long reviewId;
        public boolean mine;
        public boolean reportedByMe;
    }
}
