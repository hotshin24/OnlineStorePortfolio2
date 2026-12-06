package com.shop.order.domain;

import java.time.LocalDate;

/** 배송이 출고 요청을 만들 때 읽는 주문 상품 (상세 행을 잠근 값) */
public class OrderShipmentItem {
    public long orderItemId;
    public long skuId;
    public String orderItemStatusCd;
    public int orderQty;
    public int canceledQty;
    public long rowVersionNo;
    public String deliveryServiceTypeCd;
    public LocalDate guaranteedArrivalDt;
    public LocalDate currentPromisedSupplyDt;
}
