package com.shop.supply.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 운영자재 품목 1행 (SCM_SUPPLY_ITEM, 창고 WC-101~WC-128 A) */
public class SupplyItemRow extends Audited {
    public Long supplyItemId;
    public String supplyItemCd;
    public String supplyItemNm;
    public String supplyItemTypeCd;
    public String stockUnitCd;
    public Integer inboundPackQty;
    public String boxSizeCd;
    public Long defaultVendorId;
    public String useYn;
    public LocalDateTime useStatusChangedAt;
    public String itemStopReasonCd;
    public String itemStopReasonCn;
    public long rowVer;
}
