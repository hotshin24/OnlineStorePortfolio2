package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 실사 조정·관리자 정정에서 잠근 현재고 행과 증감 인자 (구현 IM-306 A·IM-309 A) */
public class AdjustStockRow extends Audited {
    public Long stockId;
    public Long warehouseId;
    public int normalQty;
    public int defectiveQty;
    public int reservedQty;
    public int allocatedQty;
    public int normalDelta;
    public int defectiveDelta;
    public LocalDateTime now;
}
