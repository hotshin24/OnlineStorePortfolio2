package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;

/** 수불 원장 1행 (판매 출고만 이번 범위) */
public class LedgerRow extends Audited {
    public Long stockLedgerId;
    public long stockId;
    public String stockLedgerReasonCd;
    public String ledgerKeyVal;
    public LocalDate businessDt;
    public int normalDeltaQty;
    public Long shipmentId;
    public Long shipmentRequestId;
}
