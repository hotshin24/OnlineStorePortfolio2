package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;

/** 생산 입고(PRODUCTION_INBOUND)와 입고 검수(INBOUND_INSPECTION) 원장 1행, 그 정정·재기록 행 */
public class ReceiptLedgerRow extends Audited {
    public Long stockLedgerId;
    public long stockId;
    public String stockLedgerReasonCd;
    public String ledgerKeyVal;
    public LocalDate businessDt;
    public int normalDeltaQty;
    public int inspectionPendingDeltaQty;
    public int defectiveDeltaQty;
    public Long receiptId;
    public Long receiptInspectionId;
    public Long disposalWorkId;
    public Long inboundPlanId;
    public Long reversedStockLedgerId;
    public Long repostedFromStockLedgerId;
    public String reasonNoteCn;
}
