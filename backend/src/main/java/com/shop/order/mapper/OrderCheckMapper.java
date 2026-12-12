package com.shop.order.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 주문 매일 검증 규칙 (구현 IM-248 A·IM-250 A) */
@Mapper
public interface OrderCheckMapper {

    List<String> check(@Param("rule") String rule, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule);
}
