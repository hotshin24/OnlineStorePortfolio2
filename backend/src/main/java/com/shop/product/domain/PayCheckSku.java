package com.shop.product.domain;

import java.time.LocalDateTime;

/** 결제 시작 때 다시 볼 SKU의 지금 판매 조건. 보임 여부와 관계없이 읽는다 (구현 STB-69) */
public class PayCheckSku {
    public long skuId;
    public long styleColorId;
    public long styleId;
    public String styleNo;
    public String styleStageCd;
    public String styleSaleStatusCd;
    public String colorSaleStatusCd;
    public String skuSaleStatusCd;
    public LocalDateTime styleSaleStartAt;
    public LocalDateTime styleSaleEndAt;
    public LocalDateTime colorSaleStartAt;
    public LocalDateTime colorSaleEndAt;
    public LocalDateTime skuSaleStartAt;
    public LocalDateTime skuSaleEndAt;
    public LocalDateTime styleFirstDisplayedAt;
    public LocalDateTime colorFirstDisplayedAt;
    public LocalDateTime colorDisplayEndAt;
    public Integer skuPerOrderLimitQty;
    public Integer perOrderLimitQty;
}
