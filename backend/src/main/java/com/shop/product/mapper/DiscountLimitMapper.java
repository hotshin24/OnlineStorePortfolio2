package com.shop.product.mapper;

import com.shop.product.domain.DiscountLimitChangeRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 상품별 할인 한도와 변경 요청 (STB-123). 쓰는 메서드는 스타일 행을 잠근 뒤에 부른다 */
@Mapper
public interface DiscountLimitMapper {

    record AppliedChange(long discountLimitChangeRequestId, String limitChangeDirectionCd, Integer beforeDiscountLimitRt, LocalDateTime beforeLimitApplyEndAt, int companyDefaultLimitRt,
                         int specialDiscountBasisLimitRt, Long requestedByAdminUserId, Long decidedByAdminUserId) {}

    /** 적용된 변경, 새 것부터 */
    List<AppliedChange> findApplied(@Param("styleId") long styleId);

    DiscountLimitChangeRow find(@Param("id") long id);

    int countPending(@Param("styleId") long styleId);

    int maxSn(@Param("styleId") long styleId);

    int insert(DiscountLimitChangeRow row);

    /** 승인 대기인 행만 고친다. 0이면 이미 결정되거나 철회됐다 */
    int decide(DiscountLimitChangeRow row);

    /** 스타일의 한도와 끝나는 때. 화면의 행 버전은 올리지 않는다(상품 내용이 아니다) */
    int updateStyleLimit(@Param("styleId") long styleId, @Param("rt") Integer rt, @Param("endAt") LocalDateTime endAt, @Param("adminId") String adminId, @Param("now") LocalDateTime now);

    /** 화면: 한 스타일의 변경 이력, 새 것부터 */
    List<Map<String, Object>> findHistory(@Param("styleId") long styleId);

    /** 화면: 승인을 기다리는 요청. 담당 브랜드 것만 */
    List<Map<String, Object>> findPendingList(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);

    Map<String, Object> findStyle(@Param("styleId") long styleId);
}
