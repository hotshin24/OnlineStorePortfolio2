package com.shop.delivery.domain;

/** 출고의 유효 운송장에 담긴 줄 (운송장 상품 → 요청 상품 → 요청, DC-24 B) */
public class ShipmentLine {
    public long waybillId;
    public long shipmentRequestItemId;
    public long shipmentRequestId;
    public long orderId;
    public long orderItemId;
    public long skuId;
    public int packedQty;
}
