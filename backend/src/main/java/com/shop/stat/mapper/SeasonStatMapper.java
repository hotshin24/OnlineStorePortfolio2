package com.shop.stat.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 시즌의 목표와 실적 (경영 통계 대시보드). 읽기만 한다 */
@Mapper
public interface SeasonStatMapper {

    List<Map<String, Object>> findSeasons(@Param("limit") int limit);

    /** 저장된 집계에서 storedTo까지. returnsSince = 반품을 세기 시작한 때(없으면 null) */
    List<Map<String, Object>> sumStored(@Param("seasonIds") List<Long> seasonIds, @Param("storedTo") LocalDate storedTo, @Param("returnsSince") LocalDateTime returnsSince);

    /** 아직 저장되지 않은 날. 같은 트랜잭션에서 StatMapper.prepareProductCalc를 먼저 부른다 */
    List<Map<String, Object>> sumLive(@Param("seasonIds") List<Long> seasonIds, @Param("returns") boolean returns);

    LocalDate findFirstRecordedDate();

    /** 상품 판매 일 집계가 반품과 못 받은 상품의 환불을 세기 시작한 때 = V42(stat_missing_refund)를 올린 때 */
    LocalDateTime findReturnsSince();
}
