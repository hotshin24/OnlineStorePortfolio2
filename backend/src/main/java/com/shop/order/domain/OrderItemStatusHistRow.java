package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 주문 상품 상태 이력 ORD_ORDER_ITEM_STATUS_HIST. 주문 생성은 첫 행(이전 상태 NULL → 결제 대기, 사유 ORDER_CREATED)만 쓴다. */
public class OrderItemStatusHistRow extends Audited {
    public Long orderItemStatusHistId;
    public Long orderItemId;
    public long orderItemRowVer;
    public String previousStatusCd;
    public String newStatusCd;
    public String statusChangeReasonCd;
    public LocalDateTime statusChangedAt;
}
