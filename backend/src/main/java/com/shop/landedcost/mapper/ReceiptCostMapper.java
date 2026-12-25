package com.shop.landedcost.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 입고 원가 조회 */
@Mapper
public interface ReceiptCostMapper {

    Long findIdOfLine(@Param("receiptLineId") long receiptLineId);

    /**
     * 받은 물건이 어느 배의 것인가: 배마다 남은 수량(실은 수량 − 되돌리지 않은 입고)이 이번 수량을 모두 담는 배 가운데 먼저 출항한 것. 없으면 null.
     * 정정이면 되돌린 줄의 배를 먼저 본다. CARGO_SHIPMENT_ITEM_ID, DEPARTED_AT
     */
    Map<String, Object> findShipmentOf(@Param("inboundPlanId") long inboundPlanId, @Param("qty") int qty, @Param("replacedLineId") Long replacedLineId);

    List<Long> findProvisionalIdsOfShipmentItem(@Param("shipmentItemId") long shipmentItemId);

    /** 처음 입고와 그 정정에서, 되돌려지지 않은 줄의 원가 */
    List<Long> findLiveIds(@Param("rootReceiptId") long rootReceiptId, @Param("inboundPlanId") long inboundPlanId);

    long count(@Param("f") Filter f);

    List<Map<String, Object>> find(@Param("f") Filter f, @Param("limit") int limit, @Param("offset") long offset);

    /** 발주 하나의 사이즈·컬러별 평균 원가와 목표 원가 비교. 정정으로 되돌린 줄은 세지 않는다 */
    List<Map<String, Object>> findSummary(@Param("purchaseOrderNo") String purchaseOrderNo);

    /** @param status PROVISIONAL | CONFIRMED, 모두면 null. 정정으로 되돌린 줄도 목록에는 보인다(REVERSED_YN) */
    record Filter(String purchaseOrderNo, String styleNo, String status, LocalDate from, LocalDate to) {}
}
