package com.shop.production.domain;

import com.shop.common.persistence.Audited;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 스타일 목표 원가 버전 (WC-415 A). 고치지 않고 새 버전을 만든다 */
public class StyleTargetCostRow extends Audited {
    public Long styleTargetCostId;
    public Long styleId;
    public Integer costVer;
    public String productionMethodCd;
    public String versionReasonCn;
    public BigDecimal targetSalePriceAmt;
    public BigDecimal fabricCostAmt;
    public BigDecimal trimCostAmt;
    public BigDecimal laborCostAmt;
    public BigDecimal expectedLandedCostAmt;
    public BigDecimal otherCostAmt;
    public BigDecimal targetCostAmt;
    public Long approvedByAdminUserId;
    public LocalDateTime approvedAt;
    public Long requestedByAdminUserId;
    public String memoCn;
}
