package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

/** 결제 수단 상세 PAY_PAYMENT_METHOD_DETAIL (결제와 1:1, PYC-87 B). 이번 범위는 승인된 카드·간편결제 안 카드 행만 만든다 (IM-55 A). */
public class PaymentMethodDetailRow extends Audited {
    public long paymentId;
    public String cardCompanyCd;
    public String cardAcquirerCd;
    public String pgCardCompanyRawVal;
    public String maskedCardNumberVal;
    public String cardTypeCd;
    public String cardApprovalNo;
    public String cardOwnerTypeCd;
    public String cardPointUsedYn;
    public Integer installmentMonthsCnt;
    public String interestFreeTypeCd;
    public String interestFreeFunderCd;
    public String identityVerifierCd;
    public String identityVerificationMethodCd;
}
