package com.shop.delivery.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 배송 매일 검증 규칙 (구현 IM-248 A·IM-250 A) */
@Mapper
public interface DeliveryCheckMapper {

    List<String> check(@Param("rule") String rule, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule);
}
