package com.shop.review.mapper;

import com.shop.review.domain.ReviewRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ReviewMapper {

    // ---- 주문에서 읽는 것
    Long lockOrderShared(@Param("memberId") long memberId, @Param("orderNo") String orderNo);
    Long lockOrderOfItemShared(@Param("orderItemId") long orderItemId);
    Purchase lockPurchase(@Param("orderId") long orderId, @Param("orderItemNo") String orderItemNo, @Param("orderItemId") Long orderItemId);
    Purchase findPurchaseById(@Param("orderItemId") long orderItemId);
    Purchase findPurchase(@Param("memberId") long memberId, @Param("orderNo") String orderNo, @Param("orderItemNo") String orderItemNo);
    List<Purchase> findWritable(@Param("memberId") long memberId, @Param("deliveredAfter") LocalDateTime deliveredAfter, @Param("orderNo") String orderNo,
                                @Param("orderItemNo") String orderItemNo, @Param("beforeId") Long beforeId, @Param("limit") int limit);
    int countWritable(@Param("memberId") long memberId, @Param("deliveredAfter") LocalDateTime deliveredAfter);
    /** 그 주문에서 이미 쓴 것 (지운 것도) */
    List<Purchase> findWritten(@Param("memberId") long memberId, @Param("orderNo") String orderNo);
    Writer findWriter(@Param("memberId") long memberId);

    // ---- 쓰기, 고치기, 상태
    Long findIdByOrderItem(@Param("orderItemId") long orderItemId);
    Review find(@Param("reviewId") long reviewId);
    /** 답글 칸만 바꾼다 */
    int saveReply(Review r);
    Review lock(@Param("reviewId") long reviewId);
    void insert(Review r);
    void insertSnapshot(Snapshot s);
    int updateContent(Review r);
    int updateSnapshot(Snapshot s);

    /** @param column 사이즈 체계에 맞는 칸 하나. 코드가 정한 이름만 온다 */
    int saveBody(@Param("reviewId") long reviewId, @Param("consentId") long consentId, @Param("heightCm") Integer heightCm, @Param("column") String column, @Param("usualSize") String usualSize, @Param("shown") String shown);

    /** 상품평 하나 또는 그 회원의 모든 상품평. 적은 것이 없는 행은 그대로 둔다 */
    int purgeBody(@Param("reviewId") Long reviewId, @Param("memberId") Long memberId, @Param("reason") String reason, @Param("now") LocalDateTime now);
    int updateStatus(Review r);
    int updateOpenReportCnt(Review r);

    // ---- 노출 제한
    int nextModerationSn(@Param("reviewId") long reviewId);
    void insertModeration(Moderation m);
    Moderation findModeration(@Param("reviewModerationId") long reviewModerationId);
    int closeModeration(Moderation m);
    List<Moderation> findModerations(@Param("reviewId") long reviewId);
    int saveObjection(Moderation m);
    int judgeObjection(Moderation m);
    int updateCurrentModeration(Review r);
    int notifyApplicant(Moderation m);

    // ---- 사진
    void insertMedia(Media m);
    List<Media> findMedia(@Param("reviewIds") List<Long> reviewIds);
    Media findOneMedia(@Param("reviewId") long reviewId, @Param("reviewMediaId") long reviewMediaId);
    int nextSortSn(@Param("reviewId") long reviewId);
    int removeMedia(Media m);
    int hideMedia(Media m);
    int showMedia(Media m);
    int updateFileDue(Media m);
    /** 처리가 끝난 뺀 사진의 삭제 예정을 지금으로 당긴다 (PM-434 A) */
    int expediteRemoved(Media m);
    /** 뺀 사진(증거로 남긴 것)까지. 관리자 화면용 */
    List<Media> findAllMedia(@Param("reviewId") long reviewId);
    Media findAnyMedia(@Param("reviewId") long reviewId, @Param("reviewMediaId") long reviewMediaId);
    int updateMarketing(Media m);
    int refreshPhotoYn(Review r);
    Moderation findActiveMediaModeration(@Param("reviewId") long reviewId, @Param("reviewMediaId") long reviewMediaId);
    List<Media> findRemovedMedia(@Param("due") LocalDateTime due, @Param("reviewId") Long reviewId, @Param("limit") int limit);
    int deleteMedia(@Param("reviewMediaId") long reviewMediaId);

    // ---- 신고
    void insertReport(Report r);
    List<Report> findPendingReports(@Param("reviewId") long reviewId);
    int processReport(Report r);
    /** 그 제한에 이어진 인정된 신고가 있는가. adminUserId를 주면 그 관리자가 인정한 것만 (PM-433 A) */
    boolean acceptedReport(@Param("reviewModerationId") long reviewModerationId, @Param("adminUserId") Long adminUserId);
    Long findActiveReplyModeration(@Param("reviewId") long reviewId);
    int countReplyReporters(@Param("reviewId") long reviewId, @Param("writtenAt") LocalDateTime writtenAt, @Param("joinedBefore") LocalDateTime joinedBefore,
                            @Param("falseSince") LocalDateTime falseSince, @Param("falseLimit") int falseLimit);
    Long findReplyEditor(@Param("reviewId") long reviewId, @Param("since") LocalDateTime since);
    /** 자동 숨김에 세는 회원 수. editCnt는 글 신고일 때 지금 판 */
    int countReporters(@Param("reviewId") long reviewId, @Param("target") String target, @Param("reviewMediaId") Long reviewMediaId, @Param("editCnt") int editCnt,
                       @Param("falseSince") LocalDateTime falseSince, @Param("falseLimit") int falseLimit);
    /** 이 사진을 바로 지우면 안 되는가: 권리침해로 가렸거나 처리 전 신고·이의가 있음 (PM-434 A) */
    boolean isPreserved(@Param("reviewId") long reviewId, @Param("reviewMediaId") long reviewMediaId);

    // ---- 조회
    List<Mine> findMine(@Param("memberId") long memberId, @Param("reviewId") Long reviewId, @Param("beforeId") Long beforeId, @Param("limit") int limit);
    int countMine(@Param("memberId") long memberId);
    VisibleStyle findVisibleStyle(@Param("styleNo") String styleNo, @Param("channel") String channel, @Param("now") LocalDateTime now);
    List<Long> findSkuIds(@Param("groupStyleId") long groupStyleId, @Param("sizeCd") String sizeCd);
    List<Listed> findList(ListQuery q);
    int countList(ListQuery q);
    Summary findSummary(@Param("styleId") long styleId);
    List<Reaction> findReactions(@Param("memberId") long memberId, @Param("reviewIds") List<Long> reviewIds);

    /** 목록 조건. afterVal·afterId는 최신순(값이 바뀌지 않음), seen은 그 밖의 정렬에서 이미 보여 준 번호. skuIds는 사이즈를 고르지 않았으면 null */
    record ListQuery(long groupStyleId, long styleId, String sort, Long styleColorId, List<Long> skuIds, boolean photoOnly,
                     String afterVal, Long afterId, List<Long> seen, int limit) {
        /** 가려진 자리의 안내는 최신순이고 거르지 않을 때만 준다. 별점순이나 사이즈로 거른 목록에 끼면 가린 글의 별점·사이즈가 드러난다 */
        public boolean withNotice() {
            return "NEW".equals(sort) && styleColorId == null && skuIds == null && !photoOnly;
        }
    }
}
