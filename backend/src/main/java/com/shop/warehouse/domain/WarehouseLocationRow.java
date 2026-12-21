package com.shop.warehouse.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 로케이션 1행. 구역·열·단·칸은 등록한 뒤 바꾸지 않는다 (구현 IM-624 A) */
public class WarehouseLocationRow extends Audited {
    public Long warehouseLocationId;
    public long warehouseId;
    public String zoneCd;
    public String aisleCd;
    public String levelCd;
    public String binCd;
    public String locationUsageCd;
    public String useYn;
    public LocalDateTime useStatusChangedAt;
    public String locationStopReasonCd;
    public String locationStopReasonCn;

    public String code() {
        return zoneCd + "-" + aisleCd + "-" + levelCd + (binCd == null ? "" : "-" + binCd);
    }
}
