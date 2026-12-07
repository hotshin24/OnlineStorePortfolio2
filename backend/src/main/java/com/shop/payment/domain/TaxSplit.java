package com.shop.payment.domain;

/** 과세 공급가액·부가세·면세 (6-8 A) */
public record TaxSplit(long taxable, long vat, long taxFree) {
    public long total() {
        return taxable + vat + taxFree;
    }
}
