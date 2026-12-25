package com.shop.supply.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 운영자재 구매 입고 예정 1행 (INV_INBOUND_PLAN, SUPPLY_STOCK_ID가 있는 행) */
public class SupplyPurchaseRow extends Audited {
    public Long inboundPlanId;
    public long supplyStockId;
    public int inboundRoundSn;
    public String inboundPlanStatusCd;
    public String inboundPlanCloseReasonCd;
    public LocalDate plannedDt;
    public LocalDate initialPlannedDt;
    public String delayReasonCd;
    public LocalDateTime lastPlannedDtChangedAt;
    public int plannedQty;
    public int receivedQty;
    public LocalDateTime firstReceivedAt;
    public LocalDateTime lastReceivedAt;
    public LocalDateTime closedAt;
    public Integer unreceivedCanceledQty;
    public long rowVer;

    public boolean open() { return "PLANNED".equals(inboundPlanStatusCd) || "PARTIALLY_RECEIVED".equals(inboundPlanStatusCd); }
}
