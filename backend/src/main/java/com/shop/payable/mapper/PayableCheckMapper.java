package com.shop.payable.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

/** 매입, 지급, 입고 원가, 업체 반품의 매일 검증 규칙 (4차) */
@Mapper
public interface PayableCheckMapper {

    /** @param dueDays 하도급 대금의 법정 지급 일수, noticeDays 검사 결과 통지 일수 */
    List<String> check(@Param("rule") String rule, @Param("limit") int limit, @Param("today") LocalDate today, @Param("dueDays") int dueDays, @Param("noticeDays") int noticeDays);

    long countCheck(@Param("rule") String rule, @Param("today") LocalDate today, @Param("dueDays") int dueDays, @Param("noticeDays") int noticeDays);
}
