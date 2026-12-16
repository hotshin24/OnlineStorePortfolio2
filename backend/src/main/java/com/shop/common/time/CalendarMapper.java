package com.shop.common.time;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 영업일 달력 읽기 (SYS_BUSINESS_CALENDAR, 구현 IM-548 A). column은 BusinessCalendar.Kind의 고정 컬럼 이름만 */
@Mapper
public interface CalendarMapper {

    List<Map<String, Object>> findBetween(@Param("from") LocalDate from, @Param("to") LocalDate to, @Param("column") String column);

    long countBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
