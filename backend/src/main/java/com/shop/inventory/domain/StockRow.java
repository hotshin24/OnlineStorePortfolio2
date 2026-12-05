package com.shop.inventory.domain;

/** 확보 판단용 현재고 행 (잠근 뒤 읽은 값). 일반 주문 가능 수량 = GREATEST(정상 − 예약 − 할당 − 안전 재고, 0) (IC-23 A). */
public class StockRow {
    public Long stockId;
    public Long skuId;
    public Long warehouseId;
    /** FULFILLMENT(출고 센터) / STORAGE(보관 센터) (IC-351 B) */
    public String warehouseRoleCd;
    public int generalOrderableQty;
}
