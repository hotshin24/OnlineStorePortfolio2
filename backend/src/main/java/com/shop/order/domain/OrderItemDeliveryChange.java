package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 주문 상품 상세의 배송 완료·되돌림·구매 확정 (IM-101 A). 바꿀 칸 세 개(배송 완료 일시, 구매 확정 일시·방식)는 새 값을 그대로 쓰고,
 * 이전 상태·행 버전·배송 완료 일시(expectDeliveredAt, NULL이면 NULL과 비교)가 읽은 그대로일 때만 바꾼다.
 * 자동 확정은 이 조건으로 "배송 완료 일시가 배치가 읽은 값 그대로일 때만" 확정한다 (OC-301 A).
 */
public class OrderItemDeliveryChange extends Audited {
    public long orderItemId;
    public String beforeStatusCd;
    public String afterStatusCd;
    public long rowVer;
    public LocalDateTime expectDeliveredAt;
    public LocalDateTime deliveredAt;
    /** 자동 구매 확정 예정일. 배송 완료를 되돌리거나 확정할 때는 있던 값을 그대로 넘긴다 (OC-396 A) */
    public java.time.LocalDate autoPurchaseConfirmDueDt;
    public String autoPurchaseConfirmBasisCd;
    public LocalDateTime purchaseConfirmedAt;
    public String purchaseConfirmationMethodCd;
}
