package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 창고 이동 입고 예정 INV_INBOUND_PLAN (유형 TRANSFER) 1행 (구현 IM-283 A, 재고 IC-358 C·IC-436 A·IC-466 B) */
public class TransferPlanRow extends Audited {
    public Long inboundPlanId;
    public long stockId;            // 도착 창고 행
    public long fromStockId;        // 출발 창고 행
    public long skuId;
    public long toWarehouseId;
    public long fromWarehouseId;
    public int inboundRoundSn;
    public String inboundPlanStatusCd;
    public String inboundPlanCloseReasonCd;
    public LocalDate plannedDt;
    public LocalDate initialPlannedDt;
    public String delayReasonCd;
    public LocalDateTime lastPlannedDtChangedAt;
    public LocalDateTime transferArrivalDueAt;
    public int plannedQty;
    public int initialPlannedQty;
    public int receivedQty;
    public int transferShippedQty;
    public int committedQty;
    public int inspectedNormalQty;
    public int inspectedDefectiveQty;
    public LocalDateTime closedAt;
    public Integer unreceivedCanceledQty;
    public Integer rolledOverQty;
    public Integer transferLostQty;
    public LocalDateTime qtySettledAt;
    public LocalDateTime firstReceivedAt;
    public LocalDateTime lastReceivedAt;
    public LocalDateTime inspectionCompletedAt;
    public Long ownerAdminUserId;
    public LocalDateTime ownerAssignedAt;
    public long rowVer;
    /** 출발 일시 (출발 원장 시각, 행에 두지 않음 IC-438 B) */
    public LocalDateTime shippedAt;
    /** UPDATE 조건: 읽은 행 버전 (관리자 수정만 올림 IC-445 A) */
    public long expectRowVer;
    /** UPDATE 증감 (수량 누계는 상대값 IC-158 A) */
    public int committedDelta;
    public int inspectedNormalDelta;
}
