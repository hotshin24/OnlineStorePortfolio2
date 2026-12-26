package com.shop.inventory.domain;

/** 대사 비교 한 건 (대상, 수량 구분)의 장부·비교 수량. 대상은 판매 상품·사은품 현재고 또는 입고 예정 하나 (구현 IM-297 A) */
public class ReconDiff {
    public Long stockId;
    public Long freebieStockId;
    public Long inboundPlanId;
    public String bucketCd;
    public int firstBookQty;
    public int firstComparedQty;
}
