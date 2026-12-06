package com.shop.order.domain;

/** 잠근 주문 상품 상세 행 (상태, 행 버전). */
public class OrderItemState {
    public long orderItemId;
    public String orderItemStatusCd;
    public int orderQty;
    public long rowVersionNo;
}
