package com.shop.delivery.mapper;

import com.shop.delivery.domain.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/** 출고 요청 → 출고 → 운송장 (1-1 B). 잠그는 순서는 주문 → 출고 요청(ID 순) → 출고 (DC-148 A) */
@Mapper
public interface DeliveryMapper {

    /** 사용 중인 출고 센터 1곳 (IC-368 A 함수 UK) */
    WarehouseRow findFulfillmentWarehouse();

    WarehouseRow findWarehouse(@Param("warehouseId") long warehouseId);

    // ---- 출고 요청

    ShipmentRequestRow findRequestByKey(@Param("key") String key);

    ShipmentRequestRow findRequest(@Param("shipmentRequestId") long shipmentRequestId);

    /** ID 오름차순으로 잠근다 */
    List<ShipmentRequestRow> lockRequests(@Param("ids") Collection<Long> ids);

    void insertRequest(ShipmentRequestRow row);

    /** 상태·보류 칸을 한 번에 고친다. 이전 상태와 행 버전이 읽은 그대로일 때만 (DC-174 A) */
    int updateRequest(ShipmentRequestRow row);

    void insertRequestItem(ShipmentRequestItemRow row);

    /** 비주문 요청의 받는 사람 암호문 비우기 (DC-234 A) */
    int clearNonOrderRecipient(@Param("shipmentRequestId") long shipmentRequestId, @Param("row") com.shop.common.persistence.Audited row);

    /** 이 요청이 담겼던 마지막 출고 (취소·무효 포함). 없으면 null */
    ShipmentRow findLastShipmentOfRequest(@Param("shipmentRequestId") long shipmentRequestId);

    int setNonOrderRetention(@Param("shipmentId") long shipmentId);

    List<Long> findDelayNoticeTargets(@Param("today") java.time.LocalDate today);

    /** 지연 안내에 쓸 주문번호·회원·적용 기한 */
    java.util.Map<String, Object> findNoticeOrder(@Param("shipmentRequestId") long shipmentRequestId);

    Long findActiveMemberId(@Param("memberNo") String memberNo);

    List<java.util.Map<String, Object>> findNonOrderSkus(@Param("no") String no);

    int markDelayNoticed(@Param("shipmentRequestId") long shipmentRequestId, @Param("at") java.time.LocalDateTime at,
                         @Param("row") com.shop.common.persistence.Audited row);

    List<ShipmentRequestItemRow> findRequestItems(@Param("requestIds") Collection<Long> requestIds);

    List<ShipmentRequestItemRow> findRequestItemsByIds(@Param("ids") Collection<Long> ids);

    /** 담은 수량 더하기 (id = 요청 상품) */
    int addPackedQty(ItemQtyChange change);

    /** 결품 반영 (DC-107 A). 0행이면 행 버전이 바뀌었거나 남은 수량을 넘음 */
    int addOutOfStock(ItemShortageChange change);

    int setExpectedDeliveryDt(@Param("shipmentId") long shipmentId, @Param("dt") java.time.LocalDate dt, @Param("row") com.shop.common.persistence.Audited row);

    List<Long> findRequestIdsByOrder(@Param("orderId") long orderId);

    List<Long> findActiveHoldHists(@Param("shipmentRequestId") long shipmentRequestId, @Param("reasonCd") String reasonCd);

    /** 줄 취소: shipmentRequestItemId, qty, at, reasonCd, expectRowVer (ItemShortageChange 모양을 그대로 쓴다) */
    int cancelRequestItem(ItemShortageChange change);

    List<ShipmentRequestItemRow> findOpenRequestItemsByOrderItems(@Param("ids") Collection<Long> ids);

    List<java.util.Map<String, Object>> findLegalDeadlines(@Param("ids") Collection<Long> ids);

    /** 출고 수량 더하기 (id = 요청 상품) */
    int addShippedQty(ItemQtyChange change);

    // ---- 출고·운송장

    void insertShipment(ShipmentRow row);

    ShipmentRow findShipment(@Param("shipmentId") long shipmentId);

    ShipmentRow lockShipment(@Param("shipmentId") long shipmentId);

    int updateShipment(ShipmentRow row);

    int countWaybills(@Param("shipmentId") long shipmentId);

    void insertWaybill(ShipmentWaybillRow row);

    void insertWaybillItem(WaybillItemRow row);

    /** 재발번: 운송장 상품 줄을 새 운송장으로 옮긴다 (DC-8 A). id = 새 운송장, id2 = 이전 운송장 */
    int moveWaybillItems(ItemQtyChange change);

    List<ShipmentWaybillRow> findValidWaybills(@Param("shipmentId") long shipmentId);

    ShipmentWaybillRow lockWaybill(@Param("waybillId") long waybillId);

    int updatePackVerified(ShipmentWaybillRow row);

    /** 유효 운송장에 담긴 줄 (id = 운송장, id2 = 요청 상품, refId = 확보 ID) */
    List<ShipmentLine> findShipmentLines(@Param("shipmentId") long shipmentId);

    List<Long> findShipmentRequestIds(@Param("shipmentId") long shipmentId);

    int setWaybillItemCommitment(ItemQtyChange change);

    // ---- 배송 완료 (IM-101~IM-109)

    ShipmentWaybillRow findWaybill(@Param("waybillId") long waybillId);

    /** 상태·배송 완료 일시·수기 입력 3칸·예외 수동 처리 3칸. 이전 상태·행 버전이 읽은 그대로일 때만 */
    int updateWaybillDelivery(ShipmentWaybillRow row);

    /** 운송장에 담긴 주문 상품 줄 (주문 상품이 있는 줄만, 주문 ID·주문 상품 ID 순) */
    List<ShipmentLine> findWaybillOrderLines(@Param("waybillId") long waybillId);

    /** 그 주문 상품을 가리키는 요청 상품(주문·재발송)의 배송 완료 운송장 상품 줄 (배송 완료 일시·운송장 ID 순) */
    List<DeliveredLine> findDeliveredLines(@Param("orderItemId") long orderItemId);

    Long findLastShipmentHistId(@Param("shipmentId") long shipmentId);

    Long findDispatchedHistId(@Param("shipmentId") long shipmentId);

    java.time.LocalDateTime findFirstShippedAt(@Param("orderItemId") long orderItemId);

    java.time.LocalDateTime findMaxDeliveredAt(@Param("shipmentId") long shipmentId);

    // ---- 미수령 확정·출고 누락 재발송 (IM-126~IM-138)

    /** 운송장 상품 줄을 요청 상품 ID 순으로 잠그고 읽는다 (운송장 행 잠금 뒤) */
    List<WaybillShortageLine> lockWaybillShortageLines(@Param("waybillId") long waybillId);

    /** 확정 칸 7개(수량 3, 일시·관리자·원인 2·근거). 행 버전이 읽은 그대로일 때만 */
    int updateWaybillShortage(WaybillShortageLine row);

    int addShipmentReversed(com.shop.delivery.domain.FoundItemRow row);

    /** 미수령 보충 재발송 수량 캐시 더하기 (id = 운송장, id2 = 요청 상품). 확정 미수령 이하일 때만 (CK_DLV_WAYBILL_ITEM_RESHIPPED_QTY) */
    int addShortageReshippedQty(ItemQtyChange change);

    /** 재발송 대신 취소(환불)한 수량 더하기 (DC-128 A). 재발송과 합쳐 확정 미수령 이하일 때만 */
    int addCanceledInsteadOfReshipment(ItemQtyChange change);

    /** 이 주문 상품의 결품이 있는 주문 출고 요청에 공급 곤란 통지 일시 */
    int markSupplyDifficultyNotified(@Param("orderItemId") long orderItemId, @Param("at") java.time.LocalDateTime at, @Param("audit") com.shop.common.persistence.Audited audit);

    /** 이 운송장을 원인으로 한 출고 누락 재발송 요청 수 (요청 키 순번, IM-133 A) */
    int countMissingReships(@Param("waybillId") long waybillId);

    // ---- 상태 이력

    void insertHist(DeliveryStatusHistRow row);

    // 관리자 담당 창고 검사용 (IM-121 A): 없는 행이면 NULL
    Long findWarehouseOfRequest(long shipmentRequestId);

    Long findWarehouseOfRequestItem(long shipmentRequestItemId);

    Long findWarehouseOfShipment(long shipmentId);

    Long findWarehouseOfWaybill(long waybillId);

    /** 이 출고의 유효한 송장에 온 택배사 기록 가운데 가장 이른 시각. 없으면 null */
    java.time.LocalDateTime findFirstCourierEventAt(@org.apache.ibatis.annotations.Param("shipmentId") long shipmentId);
}
