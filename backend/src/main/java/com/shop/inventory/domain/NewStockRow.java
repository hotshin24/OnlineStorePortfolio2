package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 수량 0인 현재고 행을 만드는 인자. warehouseId가 없으면 사용 중인 창고 모두 (재고 2-2 A, 구현 IM-620 A) */
public class NewStockRow extends Audited {
    public long skuId;
    public Long warehouseId;
    public LocalDate baseDt;
    public LocalDateTime now;
}
