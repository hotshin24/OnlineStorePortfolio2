package com.shop.inventory.domain;

/** 불량 전환·해제 원장 1행 (구현 IM-855 A) */
public class DefectLedger {
    public long stockLedgerId;
    public long stockId;
    public long warehouseId;
    public String stockLedgerReasonCd;
    /** 전환이면 +, 해제면 − */
    public int defectiveDeltaQty;
    public String defectReasonCd;
    public String reasonNoteCn;
    /** 정정으로 생긴 행(정정 행·재기록 행) */
    public boolean correctionRow;
    /** 이미 정정됨 */
    public boolean reversed;
}
