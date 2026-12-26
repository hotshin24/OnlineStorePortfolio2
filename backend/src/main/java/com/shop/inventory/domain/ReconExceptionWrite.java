package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 재고 예외 쓰기 인자 (대사 등록·다시 찾기, 감시 신호 등록, 관리자 처리) */
public class ReconExceptionWrite extends Audited {
    public Long stockExceptionId;
    public String typeCd;
    public Long stockId;
    public Long freebieStockId;
    public Long inboundPlanId;
    public String bucketCd;
    public LocalDate reconciliationDt;
    public Long runId;
    public Integer firstBookQty;
    public Integer firstComparedQty;
    public LocalDateTime now;
    /** 다시 찾을 때 새 실행의 (기준일, 비교 기준 시각) */
    public LocalDate runDt;
    public LocalDateTime runCutoffAt;
    /** 관리자 처리 */
    public String statusCd;
    public Long processedByAdminUserId;
    public String handlingCn;
    public long rowVer;
}
