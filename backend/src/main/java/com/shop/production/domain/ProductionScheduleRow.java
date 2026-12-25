package com.shop.production.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 공정 일정 (발주 × 단계) (4차, WC-415 A) */
public class ProductionScheduleRow extends Audited {
    public Long productionScheduleId;
    public Long purchaseOrderId;
    public String productionStepCd;
    public Integer stepSortSn;
    public Long stepSupplierVendorId;
    public LocalDate plannedDt;
    public LocalDate initialPlannedDt;
    public LocalDate actualDt;
    public Integer completedQty;
    public String delayReasonCd;
    public LocalDateTime lastCheckedAt;
    public Long checkedByAdminUserId;
    public String memoCn;
    public Long rowVer;
}
