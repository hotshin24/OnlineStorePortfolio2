package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

/** 결제 수단 상세 PAY_PAYMENT_METHOD_DETAIL (결제와 1:1, PYC-87 B). 카드 결제는 승인을 요청하기 전에 카드 식별 값만으로 먼저 만들고(IM-876 A) 승인 응답이 나머지를 채운다 (PYC-90 B). */
public class PaymentMethodDetailRow extends Audited {
    public long paymentId;
    public String cardCompanyCd;
    public String cardAcquirerCd;
    public String pgCardCompanyRawVal;
    public String maskedCardNo;
    public String cardTypeCd;
    public String cardApprovalNo;
    public String pgCardIdentifierVal;
    public String cardOwnerTypeCd;
    public String cardPointUsedYn;
    public Integer installmentMonthCnt;
    public String interestFreeTypeCd;
    public String interestFreeFunderCd;
    public String paymentAuthenticationProviderCd;
    public String paymentAuthenticationMethodCd;
}
