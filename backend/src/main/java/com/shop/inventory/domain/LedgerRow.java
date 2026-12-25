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
    public Long requestedByAdminUserId;
    public Integer approvalThresholdQty;
    /** 정정 행이 취소하는 원장 / 재기록 행이 다시 넣는 원장 (T-6 B, IC-88 A), 사유 메모 (정정 행 필수) */
    public Long reversedStockLedgerId;
    public Long repostedFromStockLedgerId;
    public String reasonNoteCn;
    /** 불량 증감 (창고 이동 입고의 도착 검수 불량, IC-362 B), 속한 이동 입고 예정 (TRANSFER_IN·분실 정리 행) / 이동 출고가 속한 입고 예정 (TRANSFER_OUT) */
    public int defectiveDeltaQty;
    /** 검수 대기 증감 (창고 이동 도착분 가운데 담당자가 정할 때까지 두는 양품, 대기-61 A) */
    public int inspectionPendingDeltaQty;
    public Long inboundPlanId;
    public Long transferInboundPlanId;
    /** 실사 조정 승인 관리자 (승인 기준 수량을 넘는 이동 중 분실 정리, 구현 IM-287 A 반영 해석) */
    public Long approvedByAdminUserId;
    /** 불량 사유 (불량 전환과 그 정정·재기록만, IC-114 A) */
    public String defectReasonCd;
}
