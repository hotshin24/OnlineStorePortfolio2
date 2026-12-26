package com.shop.promotion.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 할인·쿠폰 매일 검증 규칙. 규칙 이름은 PromotionBatchService.RULES */
@Mapper
public interface PromotionCheckMapper {

    List<String> check(@Param("rule") String rule, @Param("now") LocalDateTime now, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule, @Param("now") LocalDateTime now);
}
