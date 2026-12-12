package com.shop.inventory.mapper;

import com.shop.common.persistence.IdRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 재고 대사의 1차 매일 검증 규칙과 재고 예외 표시 (구현 IM-249 A·IM-251 A) */
@Mapper
public interface InventoryCheckMapper {

    List<String> check(@Param("rule") String rule, @Param("limit") int limit);

    long countCheck(@Param("rule") String rule);

    List<String> allKeys(@Param("rule") String rule);

    int markPickShortageOver(IdRow ledger);
}
