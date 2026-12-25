package com.shop.production.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 시즌 생산 계획 (시즌 × 브랜드, WC-415 A) */
public class SeasonPlanRow extends Audited {
    public Long seasonPlanId;
    public Long seasonId;
    public Long brandId;
    public BigDecimal purchaseBudgetAmt;
    public Integer plannedStyleCnt;
    public Integer plannedProductionQty;
    public LocalDate designFreezeTargetDt;
    public LocalDate firstInboundTargetDt;
    public LocalDate reorderRequestDeadlineDt;
    public Long responsibleAdminUserId;
    public Long approvedByAdminUserId;
    public LocalDateTime approvedAt;
    public Long rowVer;
}
