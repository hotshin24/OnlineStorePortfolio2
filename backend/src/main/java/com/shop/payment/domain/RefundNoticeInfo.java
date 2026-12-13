package com.shop.payment.domain;

/** 환불 완료 안내에 쓰는 주문·결제 값 (구현 IM-408 A) */
public class RefundNoticeInfo {
    public String orderNo;
    public Long memberId;
    public String paymentMethodCd;
}
