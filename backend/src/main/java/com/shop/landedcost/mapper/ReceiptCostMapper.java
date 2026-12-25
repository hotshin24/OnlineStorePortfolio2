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
     * 이 예정의 다음 입고가 어느 선적의 것인가: 먼저 출항한 선적부터 채운다. 지금까지 받은 수량(되돌린 줄 제외)이 채우고 남은 첫 선적 상품.
     * 한 입고 줄이 두 선적에 걸치면 앞 선적으로 본다 (원가 행의 선적 칸이 하나). CARGO_SHIPMENT_ITEM_ID, DEPARTED_AT
     */
    Map<String, Object> findShipmentOf(@Param("inboundPlanId") long inboundPlanId);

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
