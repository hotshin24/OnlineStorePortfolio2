package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 재고 예외 행 (대사·감시 신호 등록·다시 찾기·관리자 처리, 구현 IM-297 A·IM-298 A·IM-300 A) */
public class StockExceptionView extends Audited {
    public Long stockExceptionId;
    public String stockExceptionTypeCd;
    public Long stockId;
    public Long inboundPlanId;
    public Long warehouseId;
    public String stockExceptionStatusCd;
    public LocalDateTime detectedAt;
    public Long firstReconciliationRunId;
    public Long lastReconciliationRunId;
    public String reconciliationBucketCd;
    public LocalDate reconciliationDt;
    public Integer bookQty;
    public Integer comparedQty;
    public Integer differenceQty;
    public Integer lastBookQty;
    public Integer lastComparedQty;
    public Integer lastDifferenceQty;
    public Long handledAdminId;
    public LocalDateTime handledAt;
    public String handlingCn;
    public long rowVer;
    /** 마지막으로 찾은 실행이 같은 대사의 최근 완료 실행보다 오래됐는지 (최근 대사에서 사라짐, IM-297 A) */
    public Boolean outdated;
}
