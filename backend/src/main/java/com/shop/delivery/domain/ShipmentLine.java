package com.shop.delivery.domain;

/** 출고의 유효 운송장에 담긴 줄 (운송장 상품 → 요청 상품 → 요청, DC-24 B) */
public class ShipmentLine {
    public long shipmentWaybillId;
    public long shipmentRequestItemId;
    public long shipmentRequestId;
    /** 비주문 출고 줄은 주문·주문 상품이 NULL (DC-40 A) */
    public Long orderId;
    public Long orderItemId;
    public Long skuId;
    public Long freebieOrderId, freebieItemId;
    public int packedQty;
    /** 요청 원인 (ORDER / MISSING_ITEM_RESHIPMENT 등). 출발 때 원장 사유와 확보 찾는 방법을 가른다 (IC-169 A) */
    public String shipmentRequestReasonCd;
    /** 출발 때 출고 수량을 줄인 재고 확보 (DC-75 A). 출발 전이면 NULL */
    public Long stockCommitmentId;
}
