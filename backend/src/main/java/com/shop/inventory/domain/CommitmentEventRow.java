package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

/** 확보 해제·전환 이력 INV_STOCK_COMMITMENT_EVENT 행. 이번 범위는 해제(RELEASE)만 넣는다. (확보, 요청 키) UK가 재시도 이중 반영을 막는다. */
public class CommitmentEventRow extends Audited {
    public Long stockCommitmentEventId;
    public long stockCommitmentId;
    public String eventKeyVal;
    public String beforeStatusCd;
    public String afterStatusCd;
    public int eventQty;
    public int beforeRemainingCommittedQty;
    public int afterRemainingCommittedQty;
    public String releaseReasonCd;
    /** 해제 전이 입고 대기·입고 예정 예약이면 그 입고 예정 (CK_INV_STOCK_COMMITMENT_EVENT_FROM_PLAN) */
    public Long fromInboundPlanId;
    /** 출고 되돌림만: 종결된 확보의 출고를 되돌렸으면 그 원래 확보 (IC-244 A), 되돌린 운송장 상품 줄 (IC-423 A) */
    public Long relatedStockCommitmentId;
    public Long reversedShipmentWaybillId;
    public Long reversedShipmentRequestItemId;
}
