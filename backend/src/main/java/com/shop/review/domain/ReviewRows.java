package com.shop.review.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 상품평 표의 행과 조회 결과. 아직 쓰지 않는 칸(체형, 답글, 베스트)은 넣지 않는다 */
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
        public String detailRatingJson;
        public String reviewBodyCn;
        public String photoReviewYn = "N";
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
        public String sellerReplyCn;
        public LocalDateTime sellerRepliedAt;
        public LocalDateTime sellerReplyUpdatedAt;
        public Long sellerRepliedByAdminUserId;
        public int rowVer;
        /** 이전 상태 (상태를 바꾸는 UPDATE의 조건) */
        public String beforeStatusCd;
    }

    /** PRM_REVIEW_WRITER_SNAPSHOT. 키와 평소 사이즈는 saveBody가 따로 적는다 */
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
        /** REVIEW, MEDIA, SELLER_REPLY. 답글의 제한은 상품평의 상태와 별점에 영향이 없다 */
        public String moderationTargetCd;
        public int moderationSn;
        public String moderationTriggerCd;
        public String hiddenReasonCd;
        public String hiddenReasonCn;
        public LocalDateTime hiddenAt;
        public Long hiddenByAdminUserId;
        public int reportCnt;
        public LocalDateTime writerNotifiedAt;
        public LocalDateTime rightsRequestReceivedAt;
        public LocalDateTime rightsApplicantNotifiedAt;
        public LocalDateTime tempMeasureEndAt;
        public LocalDateTime objectionAt;
        public String objectionCn;
        public String objectionResultCd;
        public String objectionResultCn;
        public LocalDateTime objectionProcessedAt;
        public Long objectionProcessedByAdminUserId;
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
        /** 답글 신고만: 신고한 때 보던 답글의 마지막 수정 때와 그 답글을 쓰거나 마지막으로 고친 관리자 */
        public LocalDateTime reportedReplyWrittenAt;
        public Long reportedReplyWriterAdminUserId;
        public String salesChannelCd;
        public String reportResultCd;
        public Long reviewModerationId;
        public String processCommentCn;
        public String falseReportYn = "N";
        public LocalDateTime processedAt;
        public Long processedByAdminUserId;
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
        /** 배송 완료된 박스로 실제 받은 수량 (확정 미수령을 뺌) */
        public int receivedQty;
        public int returnedQty;
        public LocalDateTime deliveredAt;
        public String colorDisplayNm;
        public String sizeNm;
        public String sizeSystemCd;
        public String largeCategoryCd;
        public Long reviewId;
        public boolean employeePurchase;
        // 목록 화면용
        public String styleNo;
        public String styleNm;
        public String productImageUrl;
    }

    public static class Writer {
        public String memberStatusCd;
        public Long gradeId;
        public String gradeCd;
        public String gradeNm;
    }

    /** PRM_REVIEW_MEDIA. 사진만 (영상은 받지 않는다, PM-415 A 조건 2) */
    public static class Media extends Audited {
        public Long reviewMediaId;
        public long reviewId;
        public int sortSn;
        public String fileUrl;
        public byte[] fileSha256Hash;
        public long fileSizeByteVal;
        public int widthPixelVal;
        public int heightPixelVal;
        public String scanStatusCd = "PASSED";
        public LocalDateTime scannedAt;
        public String marketingUseConsentYn = "N";
        public LocalDateTime marketingUseConsentedAt;
        public LocalDateTime marketingUseRevokedAt;
        public String mediaDisplayStatusCd = "PUBLISHED";
        public String hiddenReasonCd;
        public LocalDateTime hiddenAt;
        public Long hiddenByAdminUserId;
        public LocalDateTime fileDeleteDueAt;
        public LocalDateTime objectionAt;
        public String objectionResultCd;
        public String objectionResultCn;
    }

    /** 내 상품평 한 건 */
    public static class Mine {
        public Integer heightCmVal;
        public String usualSizeCd;
        public String bodyDisclosedYn;
        public boolean replyUnderReview;
        public String sellerReplyCn;
        public LocalDateTime sellerRepliedAt;
        public LocalDateTime sellerReplyUpdatedAt;
        public long reviewId;
        public int rowVer;
        public String orderNo;
        public String orderItemNo;
        public String styleNo;
        public String styleNm;
        public String colorDisplayNm;
        public String sizeDisplayNm;
        public String productImageUrl;
        public String largeCategoryCd;
        public String sizeSystemCd;
        public int ratingVal;
        public String sizeFeedbackCd;
        public String detailRatingJson;
        public String reviewBodyCn;
        public String reviewStatusCd;
        public String hiddenReasonCd;
        public LocalDateTime hiddenAt;
        public LocalDateTime objectionAt;
        public String objectionResultCd;
        public String objectionResultCn;
        public LocalDateTime deliveredAt;
        public LocalDateTime createdAt;
        public LocalDateTime lastEditedAt;
    }

    /** 상품 화면의 한 줄 */
    public static class Listed {
        /** 공개한 것만 온다 */
        public Integer heightCmVal;
        public String usualSizeCd;
        public String sellerReplyCn;
        public LocalDateTime sellerRepliedAt;
        public LocalDateTime sellerReplyUpdatedAt;
        public long reviewId;
        public boolean tempMeasure;
        public String nicknameNm;
        public boolean writerWithdrawn;
        public int ratingVal;
        public String sizeFeedbackCd;
        public String colorDisplayNm;
        public String sizeDisplayNm;
        public String gradeNm;
        public String detailRatingJson;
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
        public boolean replyReportedByMe;
        /** 담당자가 아직 처리하지 않아 거둘 수 있는 신고가 있다 */
        public boolean reportCancelable;
        public boolean replyReportCancelable;
        /** 쉼표로 이은 사진 번호. 없으면 null */
        public String cancelablePhotoIdList;
        public long reviewId;
        public boolean mine;
        public boolean reportedByMe;
        public boolean helpfulByMe;
    }
}
