package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고 차감 한 건: 확보 출고 수량 증가 또는 현재고 정상·할당 감소 (1-5 A) */
public class ShipmentStockChange extends Audited {
    public long id;
    public int qty;
    public LocalDateTime now;

    public ShipmentStockChange(long id, int qty, LocalDateTime now) {
        this.id = id;
        this.qty = qty;
        this.now = now;
    }
}
