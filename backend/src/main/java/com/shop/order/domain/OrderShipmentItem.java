package com.shop.order.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 배송·구매 확정이 잠그고 읽는 주문 상품 (상세 행을 잠근 값) */
public class OrderShipmentItem {
    public long orderItemId;
    public String orderItemNo;
    public long skuId;
    public String orderItemStatusCd;
    public int orderQty;
    public int canceledQty;
    public int returnedQty;
    public long rowVersionNo;
    public String deliveryServiceTypeCd;
    public LocalDate guaranteedArrivalDt;
    public LocalDate currentPromisedSupplyDt;
    public LocalDateTime shippedAt;
    public LocalDateTime deliveredAt;
    public LocalDateTime purchaseConfirmedAt;
}
