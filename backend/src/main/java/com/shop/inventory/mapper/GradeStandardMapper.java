package com.shop.inventory.mapper;

import com.shop.common.persistence.Audited;
import com.shop.inventory.domain.GradeDefaultChange;
import com.shop.inventory.domain.GradeStandardRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 재고 등급 기준 조회·발행·취소와 기본값 적용 (구현 IM-632 A~IM-637 A) */
@Mapper
public interface GradeStandardMapper {

    List<Map<String, Object>> findAll(@Param("grade") String grade, @Param("today") LocalDate today, @Param("reviewOverdue") boolean reviewOverdue);

    Map<String, Object> findOne(@Param("id") long id, @Param("today") LocalDate today);

    /** 등급 없음 버전 전부를 시작일 순으로 잠근다 */
    List<GradeStandardRow> lockNone();

    int insertNone(GradeStandardRow row);

    int updateEnd(@Param("id") long id, @Param("endDt") LocalDate endDt, @Param("row") Audited row);

    int cancel(@Param("id") long id, @Param("row") Audited row);

    int markApplied(@Param("id") long id, @Param("at") LocalDateTime at, @Param("cnt") int cnt, @Param("row") Audited row);

    /** 등급 없음 현재고를 ID 순으로 잠근다 (재고 4-12 A) */
    List<Long> lockNoneStocks();

    List<Long> findWarehouseIds(@Param("customerShipmentYn") String customerShipmentYn);

    int applyDefaults(GradeDefaultChange change);

    Map<String, Object> previewCounts(@Param("f") GradeDefaultChange fulfillment, @Param("s") GradeDefaultChange storage);

    List<Map<String, Object>> previewSoldOut(@Param("f") GradeDefaultChange fulfillment, @Param("s") GradeDefaultChange storage, @Param("limit") int limit);
}
