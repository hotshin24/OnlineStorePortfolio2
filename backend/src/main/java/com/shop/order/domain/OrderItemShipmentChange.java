package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 주문 상품 상세의 배송 상태 변경 (출고 요청 일시는 같은 값, 출고 일시는 첫 출고만, 1-5 A·1-7 A) */
public class OrderItemShipmentChange extends Audited {
    public long orderItemId;
    public String previousStatusCd;
    public String newStatusCd;
    public long rowVersionNo;
    public LocalDateTime shipmentRequestedAt;
    public LocalDateTime shippedAt;
}
