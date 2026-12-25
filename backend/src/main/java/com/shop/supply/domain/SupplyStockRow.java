package com.shop.supply.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 창고별 운영자재 현재고 1행 (INV_SUPPLY_STOCK, 재고 IC-601 A) */
public class SupplyStockRow extends Audited {
    public Long supplyStockId;
    public long warehouseId;
    public long supplyItemId;
    public String supplyItemTypeCd;
    public int normalQty;
    public Integer reorderPointQty;
    public Integer orderLotQty;
    public Long warehouseLocationId;
    public long rowVer;
    /** UPDATE 증감과 함께 고칠 시각 */
    public int delta;
    public LocalDateTime usedAt;
    public LocalDateTime countedAt;
}
