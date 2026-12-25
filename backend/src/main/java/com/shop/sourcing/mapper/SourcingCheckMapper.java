package com.shop.sourcing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 발주·입고 매일 검증 규칙 (4차 핵심) */
@Mapper
public interface SourcingCheckMapper {

    /** @param noticeBefore 이 시각보다 먼저 받고 아직 알리지 않았으면 통지 기한이 지난 것 */
    List<String> check(@Param("rule") String rule, @Param("limit") int limit, @Param("noticeBefore") LocalDateTime noticeBefore);

    long countCheck(@Param("rule") String rule, @Param("noticeBefore") LocalDateTime noticeBefore);
}
