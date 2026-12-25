package com.shop.landedcost.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 입고 원가 조회 */
@Mapper
public interface ReceiptCostMapper {

    Long findIdOfLine(@Param("receiptLineId") long receiptLineId);

    /** 처음 입고와 그 정정에서, 되돌려지지 않은 줄의 원가 */
    List<Long> findLiveIds(@Param("rootReceiptId") long rootReceiptId, @Param("inboundPlanId") long inboundPlanId);
}
