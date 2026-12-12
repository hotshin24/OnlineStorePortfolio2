package com.shop.inventory.domain;

import java.time.LocalDateTime;

/** 창고 이동이 다루는 확보 (출발 때 부산 행의 할당, 도착 때 이천 행의 입고 대기) */
public class TransferCommitment {
    public long stockCommitmentId;
    public long stockId;
    public Long orderItemId;
    public String stockCommitmentStatusCd;
    public int remainingCommittedQty;
    public int safetyStockUsedQty;
    public LocalDateTime committedAt;
    public Long inboundPlanId;
}
