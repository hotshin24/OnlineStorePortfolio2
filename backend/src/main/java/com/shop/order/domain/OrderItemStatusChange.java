package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;

/** 주문 상품 상세 상태 변경 (조건: 이전 상태·행 버전). 결제 완료면 공급 조치 기한을 함께 채운다. */
public class OrderItemStatusChange extends Audited {
    public long orderItemId;
    public String previousStatusCd;
    public String newStatusCd;
    public long rowVersionNo;
    public LocalDate supplyActionDueDt;
}
