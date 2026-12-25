package com.shop.landedcost.mapper;

import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

/** 한 행 저장·잠금 (4차 원가·대금). lock은 번호 순으로 잠근다 */
@Mapper
public interface ReceiptCostRowMapper {

    int insertReceiptCost(com.shop.landedcost.domain.ReceiptCostRow row);

    int updateReceiptCost(com.shop.landedcost.domain.ReceiptCostRow row);

    List<com.shop.landedcost.domain.ReceiptCostRow> lockReceiptCosts(@org.apache.ibatis.annotations.Param("ids") Collection<Long> ids);
}
