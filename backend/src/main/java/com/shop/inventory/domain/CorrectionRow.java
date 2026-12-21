package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 관리자 정정 해제 대상 확보와 해제·전환 이력 인자 (구현 IM-309 A, IC-202 A·IC-214 A·IC-215 A) */
public class CorrectionRow extends Audited {
    public Long stockCommitmentId;
    public Long stockId;
    public Long inboundPlanId;
    public String stockCommitmentStatusCd;
    public int remainingCommittedQty;
    // 이력
    public String eventKeyVal;
    public String bucketQtyReducedYn;
    public String eventNoteCn;
    public int checkedBucketQty;
    public int otherActiveCommittedQty;
    public Long approvedByAdminUserId;
    public LocalDateTime now;
}
