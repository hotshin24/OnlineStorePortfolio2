package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;
import java.util.List;

/** 기본값을 현재고에 넣는 인자. 출고 센터(고객 출고 Y)와 보관 센터가 다른 값을 쓴다 (재고 IC-459 A) */
public class GradeDefaultChange extends Audited {
    public List<Long> warehouseIds;
    public int safetyQty;
    public Integer reorderQty;
    public LocalDateTime now;

    public GradeDefaultChange(List<Long> warehouseIds, int safetyQty, Integer reorderQty, LocalDateTime now) {
        this.warehouseIds = warehouseIds;
        this.safetyQty = safetyQty;
        this.reorderQty = reorderQty;
        this.now = now;
    }
}
