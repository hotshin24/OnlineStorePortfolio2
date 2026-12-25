package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 생산 입고 예정 1행 (INV_INBOUND_PLAN, 유형 PRODUCTION). 발주 줄마다 하나 (IC-531 A) */
public class ProductionPlanRow extends Audited {
    public Long inboundPlanId;
    public long stockId;
    public long skuId;
    public long warehouseId;
    public int inboundRoundSn;
    public long purchaseOrderLineId;
    public String inboundPlanStatusCd;
    public String inboundPlanCloseReasonCd;
    public LocalDate plannedDt;
    public LocalDate initialPlannedDt;
    public String delayReasonCd;
    public LocalDateTime lastPlannedDtChangedAt;
    public int plannedQty;
    public int receivedQty;
    public int committedQty;
    public int inspectedNormalQty;
    public int inspectedDefectiveQty;
    public LocalDateTime closedAt;
    public Integer unreceivedCanceledQty;
    public Integer rolledOverQty;
    public Integer transferLostQty;
    public LocalDateTime qtySettledAt;
    public LocalDateTime firstReceivedAt;
    public LocalDateTime lastReceivedAt;
    public LocalDateTime inspectionCompletedAt;
    public Long ownerAdminUserId;
    public LocalDateTime ownerAssignedAt;

    public boolean open() {
        return "PLANNED".equals(inboundPlanStatusCd) || "PARTIALLY_RECEIVED".equals(inboundPlanStatusCd);
    }
}
