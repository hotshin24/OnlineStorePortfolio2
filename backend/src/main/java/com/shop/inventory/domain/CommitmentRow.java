package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고용 재고 확보 INV_STOCK_COMMITMENT 행. 이번 범위는 일반 주문 확보(주문 상품 ID, 안전 재고 사용 0)만 만든다 (IM-38 B). */
public class CommitmentRow extends Audited {
    public Long stockCommitmentId;
    public Long stockId;
    public Long skuId;
    public Long orderItemId;
    /** 재발송 확보 대상 출고 요청 상품 (4-10 A) */
    public Long shipmentRequestItemId;
    public int safetyStockUsedQty;
    public String stockCommitmentStatusCd;
    public int committedQty;
    public int releasedQty;
    public int remainingCommittedQty;
    public LocalDateTime committedAt;
    /** 입고 대기·입고 예정 예약이면 그 입고 예정 (CK_INV_STOCK_COMMITMENT_INBOUND_PLAN_ID) */
    public Long inboundPlanId;
}
