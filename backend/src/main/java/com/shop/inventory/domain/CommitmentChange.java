package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 확보 행 상태 조건부 UPDATE 인자 (IC-158 A: 행 버전 없이 WHERE 상태 = 읽은 상태, 0행이면 다시 읽음). */
public class CommitmentChange extends Audited {
    public long stockCommitmentId;
    public String beforeStatusCd;
    public int releaseQty;
    public String releaseReasonCd;
    public LocalDateTime now;

    public CommitmentChange(long stockCommitmentId, String beforeStatusCd, int releaseQty, String releaseReasonCd, LocalDateTime now) {
        this.stockCommitmentId = stockCommitmentId;
        this.beforeStatusCd = beforeStatusCd;
        this.releaseQty = releaseQty;
        this.releaseReasonCd = releaseReasonCd;
        this.now = now;
    }
}
