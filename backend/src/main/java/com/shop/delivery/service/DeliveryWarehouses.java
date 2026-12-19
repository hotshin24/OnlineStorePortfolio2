package com.shop.delivery.service;

import com.shop.delivery.mapper.DeliveryMapper;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

/** 배송 행의 출고 창고 (관리자 담당 창고 검사 IM-121 A). 없는 행이면 NULL이고, 이어지는 작업 서비스가 404를 낸다 */
@Service
public class DeliveryWarehouses {

    private final DeliveryMapper mapper;

    public DeliveryWarehouses(DeliveryMapper mapper) {
        this.mapper = mapper;
    }

    /** 비주문 출고를 등록할 출고 센터. 사용 중인 곳이 없으면 NULL */
    public Long fulfillment() {
        var w = mapper.findFulfillmentWarehouse();
        return w == null ? null : w.warehouseId;
    }

    public Long ofRequest(long shipmentRequestId) { return mapper.findWarehouseOfRequest(shipmentRequestId); }

    public List<Long> ofRequests(Collection<Long> shipmentRequestIds) {
        return shipmentRequestIds.stream().map(mapper::findWarehouseOfRequest).toList();
    }

    public Long ofRequestItem(long shipmentRequestItemId) { return mapper.findWarehouseOfRequestItem(shipmentRequestItemId); }

    public Long ofShipment(long shipmentId) { return mapper.findWarehouseOfShipment(shipmentId); }

    public Long ofWaybill(long waybillId) { return mapper.findWarehouseOfWaybill(waybillId); }
}
