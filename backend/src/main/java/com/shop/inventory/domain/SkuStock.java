package com.shop.inventory.domain;

/** SKU의 모든 창고 현재고 행 일반 주문 가능 수량 합계 (품절·남은 수량 판정, 5-3 A, IC-355 B). 현재고 행이 없는 SKU는 결과에 없고 0으로 본다. */
public class SkuStock {
    public Long skuId;
    public Integer orderableQty;
}
