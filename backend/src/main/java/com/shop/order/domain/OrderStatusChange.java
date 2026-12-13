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
    /** 끝 상태로 바뀌면 걸린 주문 보류를 같은 UPDATE로 자동 해제 ORDER_CLOSED (주문 OC-79 A, 구현 IM-402 A) */
    public boolean closeHold;
}
