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

    List<ShipmentRequestItemRow> findRequestItems(@Param("requestIds") Collection<Long> requestIds);

    List<ShipmentRequestItemRow> findRequestItemsByIds(@Param("ids") Collection<Long> ids);

    /** 담은 수량 더하기 (id = 요청 상품) */
    int addPackedQty(ItemQtyChange change);

    /** 결품 반영 (DC-107 A). 0행이면 행 버전이 바뀌었거나 남은 수량을 넘음 */
    int addOutOfStock(ItemShortageChange change);

    /** 출고 수량 더하기 (id = 요청 상품) */
    int addShippedQty(ItemQtyChange change);

    // ---- 출고·운송장

    void insertShipment(ShipmentRow row);

    ShipmentRow findShipment(@Param("shipmentId") long shipmentId);

    ShipmentRow lockShipment(@Param("shipmentId") long shipmentId);

    int updateShipment(ShipmentRow row);

    int countWaybills(@Param("shipmentId") long shipmentId);

    void insertWaybill(WaybillRow row);

    void insertWaybillItem(WaybillItemRow row);

    List<WaybillRow> findValidWaybills(@Param("shipmentId") long shipmentId);

    WaybillRow lockWaybill(@Param("waybillId") long waybillId);

    int updatePackVerified(WaybillRow row);

    /** 유효 운송장에 담긴 줄 (id = 운송장, id2 = 요청 상품, refId = 확보 ID) */
    List<ShipmentLine> findShipmentLines(@Param("shipmentId") long shipmentId);

    List<Long> findShipmentRequestIds(@Param("shipmentId") long shipmentId);

    int setWaybillItemCommitment(ItemQtyChange change);

    // ---- 상태 이력

    void insertHist(DeliveryStatusHistRow row);
}
