package com.shop.order.domain;

import com.shop.order.discount.PaymentChoice;

/** 이 주문이 받은 결제 수단 할인의 조건과 이름, 금액. 이 조건에 맞는 수단으로만 낼 수 있다 (PYC-254 A) */
public class PaymentCondition {
    public String methodCd;
    public String easyPayProviderCd;
    public String cardCompanyCd;
    public String discountNm;
    public long discountAmt;

    public PaymentChoice choice() { return new PaymentChoice(methodCd, easyPayProviderCd, cardCompanyCd); }
}
