package com.shop.review.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 상품평 조회. 화면이 바로 쓰는 이름으로 돌려준다 (18번_상품평/04_관리자_응답예시.md) */
@Mapper
public interface ReviewAdminMapper {

    List<Map<String, Object>> findPage(Filter f);
    long count(Filter f);
    Map<String, Object> findDetail(@Param("reviewId") long reviewId);
    Long findBrandId(@Param("reviewId") long reviewId);
    List<Map<String, Object>> findReports(@Param("reviewId") long reviewId, @Param("falseSince") LocalDateTime falseSince, @Param("falseLimit") int falseLimit);
    List<Map<String, Object>> findHistory(@Param("reviewId") long reviewId);
    List<Map<String, Object>> findPreservedViews(@Param("memberId") long memberId, @Param("conditions") List<String> conditions, @Param("since") LocalDateTime since);
    String findAdminNm(@Param("adminUserId") long adminUserId);

    /** brandIds가 null이면 모든 브랜드 */
    record Filter(String status, String hiddenReason, Integer rating, String styleNo, LocalDateTime from, LocalDateTime to, boolean reported, String reportTarget,
                  boolean objectionPending, boolean rightsOpen, LocalDateTime tempMeasureEndBefore, List<Long> brandIds, String sort, int offset, int size) {}
    boolean wroteReply(@Param("reviewId") long reviewId, @Param("actor") String actor, @Param("since") LocalDateTime since);
    List<Map<String, Object>> findReplyHistory(@Param("reviewId") long reviewId);
}
