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
}
