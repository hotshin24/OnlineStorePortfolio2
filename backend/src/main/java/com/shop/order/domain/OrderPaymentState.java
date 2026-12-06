package com.shop.order.domain;

import java.time.LocalDateTime;

/** 결제가 잠근 주문 행 (ORD_ORDER FOR UPDATE). 결제 요청 금액·과세 분할·주문명을 결제 행에 복사한다. */
public class OrderPaymentState {
    public long orderId;
    public String orderNo;
    public Long memberId;
    public String orderStatusCd;
    public LocalDateTime paymentDueAt;
    public long paymentAmt;
    public long pgTaxableAmt;
    public long pgVatAmt;
    public long pgTaxExemptAmt;
    public String representativeProductNm;
    public long rowVersionNo;
}
