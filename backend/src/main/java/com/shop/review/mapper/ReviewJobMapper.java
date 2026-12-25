package com.shop.review.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 도움돼요, 1차와의 연결, 정리와 감시 */
@Mapper
public interface ReviewJobMapper {

    // ---- 알림
    String findStyleNm(@Param("styleId") long styleId);
    int markWriterNotified(@Param("reviewModerationId") long reviewModerationId, @Param("at") LocalDateTime at);

    // ---- 1차와의 연결
    List<Long> findIdsByOrderItems(@Param("orderItemIds") List<Long> orderItemIds);
    List<Long> findIdsOfMember(@Param("memberId") long memberId);
    int deleteReportsOf(@Param("reviewId") long reviewId, @Param("memberId") long memberId);
    int deleteHelpfulOf(@Param("reviewId") long reviewId, @Param("memberId") long memberId);
    int clearObjections(@Param("reviewId") long reviewId);
    int deidentify(@Param("reviewId") long reviewId, @Param("at") LocalDateTime at);
    /** table은 코드의 상수만 */
    int maskActor(@Param("table") String table, @Param("reviewId") long reviewId, @Param("memberId") long memberId);
    int maskHistory(@Param("reviewId") long reviewId, @Param("memberId") long memberId);

    // ---- 도움돼요
    int pressHelpful(@Param("reviewId") long reviewId, @Param("memberId") long memberId, @Param("groupStyleId") long groupStyleId, @Param("channel") String channel, @Param("now") LocalDateTime now);
    int cancelHelpful(@Param("reviewId") long reviewId, @Param("memberId") long memberId, @Param("now") LocalDateTime now);
    List<Long> findHelpfulChanged(@Param("after") long after, @Param("limit") int limit);
    int recountHelpful(@Param("reviewId") long reviewId);
    int markHelpfulApplied(@Param("reviewId") long reviewId, @Param("now") LocalDateTime now);
    int countBurst(@Param("reviewId") long reviewId, @Param("from") LocalDateTime from, @Param("joinedAfter") LocalDateTime joinedAfter);
    List<Long> findBurst(@Param("reviewId") long reviewId, @Param("from") LocalDateTime from, @Param("joinedAfter") LocalDateTime joinedAfter);
    int excludeToggling(@Param("reviewId") long reviewId, @Param("limit") int limit, @Param("now") LocalDateTime now, @Param("runId") long runId);
    List<Long> findOverDaily(@Param("reviewId") long reviewId, @Param("limit") int limit, @Param("dayStart") LocalDateTime dayStart);
    int excludeHelpful(@Param("reviewId") long reviewId, @Param("memberIds") List<Long> memberIds, @Param("reason") String reason, @Param("now") LocalDateTime now, @Param("runId") long runId);
    Long findMemberId(@Param("memberNo") String memberNo);
    int releaseHelpful(@Param("reviewId") long reviewId, @Param("memberId") Long memberId, @Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);
    List<Map<String, Object>> findExcludedHelpful(@Param("reviewId") long reviewId);

    // ---- 정리
    List<Long> findDuePhotos(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    List<Long> findOldPhotos(@Param("orderedBefore") LocalDateTime orderedBefore, @Param("after") long after, @Param("limit") int limit);
    Long findReviewIdOfMedia(@Param("reviewMediaId") long reviewMediaId);
    int refreshPhotoYnById(@Param("reviewId") long reviewId);
    int closePhotoModeration(@Param("reviewId") long reviewId, @Param("reviewMediaId") long reviewMediaId, @Param("now") LocalDateTime now);
    List<Long> findContentDue(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    int purgeContent(@Param("reviewId") long reviewId, @Param("now") LocalDateTime now);

    // ---- 감시와 검증
    List<OpenRights> findOpenRights();
    List<Long> findSuperAdmins(@Param("now") LocalDateTime now);
    long countCheck(@Param("rule") String rule, @Param("now") LocalDateTime now, @Param("falseSince") LocalDateTime falseSince, @Param("falseLimit") int falseLimit);
    List<String> check(@Param("rule") String rule, @Param("now") LocalDateTime now, @Param("falseSince") LocalDateTime falseSince, @Param("falseLimit") int falseLimit, @Param("limit") int limit);

    class OpenRights {
        public long reviewModerationId;
        public LocalDateTime hiddenAt;
        public Long hiddenByAdminUserId;
        public LocalDateTime tempMeasureEndAt;
    }
}
