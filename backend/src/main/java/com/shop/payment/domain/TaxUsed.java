package com.shop.payment.domain;

/** 결제의 취소 행이 이미 쓴 과세 공급가액·부가세·면세 합계 */
public class TaxUsed {
    public long taxable;
    public long vat;
    public long taxFree;
}
