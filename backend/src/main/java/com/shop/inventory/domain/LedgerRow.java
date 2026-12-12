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
    /** 정정 행이 취소하는 원장 / 재기록 행이 다시 넣는 원장 (T-6 B, IC-88 A), 사유 메모 (정정 행 필수) */
    public Long reversedStockLedgerId;
    public Long repostedFromStockLedgerId;
    public String reasonNoteCn;
}
