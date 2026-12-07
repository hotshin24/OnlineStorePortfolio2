package com.shop.payment.domain;

/** 결품 환불 금액 근거 (IM-85 A, IM-86 A, IM-91 B): 출고 요청 상품 → 주문 상품 → 주문 */
public class OutOfStockBasis {
    public long orderId;
    public long orderItemId;
    public long itemPaymentAmt;
    public int orderQty;
    public String taxationTypeCd;
    /** 순 배송비 = 기본 + 도서산간 − 배송비 할인 */
    public long netDeliveryFeeAmt;
}
