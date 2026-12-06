package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 주문 상품 상태 이력 ORD_ORDER_ITEM_STATUS_HIST. 주문 생성은 첫 행(이전 상태 NULL → 결제 대기, 사유 ORDER_CREATED),
 * 결제는 결제 완료(PAYMENT_APPROVED, 결제 ID)·승인 직전 기한 경과(PAYMENT_TIMEOUT, 계기 APPROVAL_GATE)·시도 상한 만료(PAYMENT_FAILED, 결제 ID) 행을 쓴다.
 */
public class OrderItemStatusHistRow extends Audited {
    public Long orderItemStatusHistId;
    public Long orderItemId;
    public long orderItemRowVer;
    public String previousStatusCd;
    public String newStatusCd;
    public String statusChangeReasonCd;
    public LocalDateTime statusChangedAt;
    public Long paymentId;
    public String paymentExpiryTriggerCd;
    public Long batchRunId;
    public Long shipmentRequestId;
    public Long shipmentId;
    public Integer changeShippedQty;
    /** 상태 변경 상세 사유 (고객 비노출). 관리자가 넣는 배송 반영이면 필수 (OC-196 C) */
    public String statusChangeReasonCn;
}
