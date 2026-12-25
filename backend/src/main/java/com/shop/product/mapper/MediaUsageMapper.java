package com.shop.product.mapper;

import com.shop.product.domain.MediaUsage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface MediaUsageMapper {

    /** scopes가 null이면 모든 브랜드 */
    record Filter(List<Long> scopes, Long styleId, String styleNo, String status, String channel, String source, String due, LocalDateTime rightsFrom, LocalDateTime rightsTo, LocalDateTime now, LocalDateTime soon) {}

    List<MediaUsage> search(@Param("f") Filter f, @Param("offset") int offset, @Param("limit") int limit);
    int count(@Param("f") Filter f);
    MediaUsage find(@Param("id") long id);
    MediaUsage lock(@Param("id") long id);
    /** 쓸 수 있는 상품 사진인지와 그 기한. 사진을 멈추거나 지우는 일과 줄을 선다 */
    Map<String, Object> lockStyleMedia(@Param("id") long id);
    /** 상품평 사진의 상품평. 잠그지 않고 번호만 */
    Long findReviewId(@Param("reviewMediaId") long reviewMediaId);
    /** 동의를 거두는 일은 상품평 행을 먼저 잡는다. 같은 순서로 잡아야 거둔 뒤에 올리는 일이 없다 */
    Map<String, Object> lockReviewPhoto(@Param("reviewId") long reviewId, @Param("reviewMediaId") long reviewMediaId);
    int insert(MediaUsage u);
    int update(MediaUsage u);
    /** 그 상품평 사진들의 아직 끝나지 않은 기록. 번호 순으로 잠근다 */
    List<MediaUsage> lockOpenOfReviewPhotos(@Param("ids") List<Long> ids);

    List<Long> findToTakeDown(@Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    List<Long> findToNotify(@Param("now") LocalDateTime now, @Param("soon") LocalDateTime soon, @Param("after") long after, @Param("limit") int limit);
    /** 곧 끝나는 매거진·룩북: ID, 이름, 끝나는 때 */
    List<Map<String, Object>> findContentsToNotify(@Param("now") LocalDateTime now, @Param("soon") LocalDateTime soon);
    /** 내린 뒤, 또는 올리지 않고 취소한 뒤 보관 기한이 지난 기록 */
    List<Long> findToPurge(@Param("before") LocalDateTime before, @Param("after") long after, @Param("limit") int limit);
    int purge(@Param("id") long id, @Param("before") LocalDateTime before);
}
