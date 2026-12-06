package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 주문 상태 변경 (조건: 이전 상태·행 버전). */
public class OrderStatusChange extends Audited {
    public long orderId;
    public String previousStatusCd;
    public String newStatusCd;
    public long rowVersionNo;
    public LocalDateTime paymentCompletedAt;
    public LocalDateTime paymentExpiredAt;
}
