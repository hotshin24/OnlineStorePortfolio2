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
    List<Purchase> findWritable(@Param("memberId") long memberId, @Param("deliveredAfter") LocalDateTime deliveredAfter,
                                @Param("beforeId") Long beforeId, @Param("limit") int limit);
    Writer findWriter(@Param("memberId") long memberId);

    // ---- 쓰기, 고치기, 상태
    Long findIdByOrderItem(@Param("orderItemId") long orderItemId);
    Review find(@Param("reviewId") long reviewId);
    Review lock(@Param("reviewId") long reviewId);
    void insert(Review r);
    void insertSnapshot(Snapshot s);
    int updateContent(Review r);
    int updateSnapshot(Snapshot s);
    int updateStatus(Review r);
    int updateOpenReportCnt(Review r);

    // ---- 노출 제한
    int nextModerationSn(@Param("reviewId") long reviewId);
    void insertModeration(Moderation m);
    Moderation findModeration(@Param("reviewModerationId") long reviewModerationId);
    int closeModeration(Moderation m);

    // ---- 신고
    void insertReport(Report r);
    int countReporters(@Param("reviewId") long reviewId, @Param("target") String target, @Param("reviewMediaId") Long reviewMediaId);

    // ---- 조회
    List<Mine> findMine(@Param("memberId") long memberId, @Param("reviewId") Long reviewId, @Param("beforeId") Long beforeId, @Param("limit") int limit);
    VisibleStyle findVisibleStyle(@Param("styleNo") String styleNo, @Param("channel") String channel, @Param("now") LocalDateTime now);
    List<Long> findSkuIds(@Param("groupStyleId") long groupStyleId, @Param("sizeCd") String sizeCd);
    List<Listed> findList(ListQuery q);
    int countList(ListQuery q);
    Summary findSummary(@Param("styleId") long styleId);
    List<Reaction> findReactions(@Param("memberId") long memberId, @Param("reviewIds") List<Long> reviewIds);

    /** 목록 조건. skuIds는 사이즈를 고르지 않았으면 null */
    record ListQuery(long groupStyleId, long styleId, String sort, Long styleColorId, List<Long> skuIds,
                     String afterVal, Long afterId, int limit) {
        /** 가려진 자리의 안내는 최신순이고 거르지 않을 때만 준다. 별점순이나 사이즈로 거른 목록에 끼면 가린 글의 별점·사이즈가 드러난다 */
        public boolean isWithNotice() {
            return "NEW".equals(sort) && styleColorId == null && skuIds == null;
        }
    }
}
