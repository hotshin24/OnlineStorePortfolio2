package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 재고 대사 실행 INV_RECONCILIATION_RUN 한 행 (구현 IM-295 A). 1차는 정기 실행·전체 범위만 */
public class ReconRunRow extends Audited {
    public Long reconciliationRunId;
    public String reconciliationTypeCd;
    public String reconciliationTargetCd;
    public LocalDate reconciliationDt;
    public String reconciliationScopeCd;
    public String reconciliationRunKeyVal;
    public String reconciliationRunStatusCd;
    public String runOutcomeCd;
    public LocalDateTime startedAt;
    public LocalDateTime comparisonCutoffAt;
    public LocalDateTime endedAt;
    public Integer expectedComparisonCnt;
    public Integer actualComparisonCnt;
    public Integer skippedComparisonCnt;
    public Integer differenceCnt;
    public Integer newExceptionCnt;
    public Long maxAbsDifferenceQty;
    public Long totalAbsDifferenceQty;
    public String comparisonRuleVer;
    public String executionTriggerCd;
    public Long batchRunId;
    public String failureReasonCd;
    public String failureCn;
}
