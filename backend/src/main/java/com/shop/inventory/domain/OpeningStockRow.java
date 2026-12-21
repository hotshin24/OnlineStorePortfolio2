package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 기초 재고를 현재고에 더하는 인자 (재고 IC-79 A·IC-82 A). 일시 4개는 이전 시스템 값이고 없으면 null */
public class OpeningStockRow extends Audited {
    public long stockId;
    public int normalQty;
    public int defectiveQty;
    public LocalDateTime lastProductionInboundAt;
    public LocalDateTime lastOutboundAt;
    public LocalDateTime firstGeneralOrderableAt;
    public LocalDateTime soldOutAt;
    public LocalDateTime now;
}
