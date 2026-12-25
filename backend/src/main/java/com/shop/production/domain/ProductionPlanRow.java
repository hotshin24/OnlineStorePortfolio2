package com.shop.production.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 생산 계획 (스타일 × 생산 차수, WC-415 A) */
public class ProductionPlanRow extends Audited {
    public Long productionPlanId;
    public Long styleId;
    public Integer productionRoundSn;
    public Long seasonId;
    public String productionPlanStatusCd;
    public Integer plannedQty;
    public LocalDate targetInboundDt;
    public Integer initialPlannedQty;
    public LocalDate initialTargetInboundDt;
    public String reorderYn;
    public String planReasonCn;
    public String reorderDeadlinePassedYn;
    public Long responsibleAdminUserId;
    public Long approvedByAdminUserId;
    public LocalDateTime approvedAt;
    public Long rowVer;
}
