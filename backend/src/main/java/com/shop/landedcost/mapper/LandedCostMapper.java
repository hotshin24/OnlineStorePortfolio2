package com.shop.landedcost.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 부대비 배분이 읽는 것 */
@Mapper
public interface LandedCostMapper {

    /** 이 원가의 선적이나 발주에 붙은 청구, 번호 순 (취소와 늦은 청구 빼고) */
    List<Long> findChargeIds(@Param("shipmentItemId") Long shipmentItemId, @Param("orderLineId") long orderLineId);

    /** PART_ID, QTY, WEIGHT. 통관을 끝낸 선적만 */
    List<Map<String, Object>> findShipmentParts(@Param("shipmentId") long shipmentId, @Param("duty") boolean duty);

    List<Map<String, Object>> findOrderParts(@Param("orderId") long orderId);

    /** 되돌리지 않은 입고의 원가: RECEIPT_COST_ID, PART_ID, RECEIPT_QTY, LANDED_COST_JSON */
    List<Map<String, Object>> findLiveCosts(@Param("shipmentId") Long shipmentId, @Param("orderId") Long orderId);

    boolean existsCanceledInCost(@Param("shipmentId") Long shipmentId, @Param("orderId") Long orderId);
}
