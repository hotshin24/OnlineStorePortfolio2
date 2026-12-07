package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;

/** 수불 원장 1행 (판매 출고, 피킹 결품 실사 조정 IC-518 B) */
public class LedgerRow extends Audited {
    public Long stockLedgerId;
    public long stockId;
    public String stockLedgerReasonCd;
    public String ledgerKeyVal;
    public LocalDate businessDt;
    public int normalDeltaQty;
    public Long shipmentId;
    public Long shipmentRequestId;
    public Long stockExceptionId;
    public String adjustmentDetailReasonCd;
    public Long requestedAdminId;
    public Integer approvalThresholdQty;
}
