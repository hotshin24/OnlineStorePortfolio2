package com.shop.ai.run;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** AI 기록의 매일 검증 조회. 위반한 행의 번호만 돌려준다 */
@Mapper
interface AiCheckMapper {

    List<String> find(@Param("rule") String rule, @Param("since") LocalDateTime since, @Param("today") LocalDate today, @Param("max") int max);
}
