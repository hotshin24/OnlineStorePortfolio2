package com.shop.delivery.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 고객 배송 조회 한 줄: 운송장 × 출고 요청 상품 (구현 IM-511 A) */
public class CustomerWaybillLine {
    public long shipmentWaybillId;
    public String trackingNo;
    public String shipmentWaybillStatusCd;
    public LocalDateTime shippedAt;
    public LocalDate expectedDeliveryDt;
    public LocalDateTime deliveredAt;
    public String receiptMethodCd;
    /** 가장 새로운 기록이 배송 실패일 때의 사유와 재배송 예정일 */
    public String failureReasonCd;
    public LocalDate redeliveryDt;
    public boolean hasHistory;
    /** 주문 상품 ID. 재발송 줄은 원래 운송장 상품의 주문 상품 */
    public Long orderItemId;
    public int packedQty;
}
