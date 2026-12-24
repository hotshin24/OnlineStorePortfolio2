package com.shop.product.domain;

/** 결제 대기 주문의 상품 한 줄: 주문할 때 복사한 값. 결제 시작 때 상품 쪽 원본과 다시 맞춰 본다 (구현 STB-69) */
public class OrderedLine {
    public long skuId;
    public long styleId;
    public int qty;
    public long listPriceAmt;
    public long salePriceAmt;
    public long skuExtraPriceAmt;
    public long priceHistId;
    public long styleDisplayContentHistId;
}
