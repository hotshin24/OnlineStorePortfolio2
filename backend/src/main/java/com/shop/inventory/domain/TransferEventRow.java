package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

/** 창고 이동이 남기는 확보 해제·전환 이력 (창고 이동 전환 해제, 실물 전환, 검수 양품 부족 해제) */
public class TransferEventRow extends Audited {
    public Long stockCommitmentEventId;
    public long stockCommitmentId;
    public String eventTypeCd;
    public String eventKeyVal;
    public String beforeStatusCd;
    public String afterStatusCd;
    public int eventQty;
    public int beforeRemainingCommittedQty;
    public int afterRemainingCommittedQty;
    public String releaseReasonCd;
    public Long fromInboundPlanId;
    public Long replacementStockCommitmentId;
    public Integer inspectionNormalQtyLeftAtDecision;
}
