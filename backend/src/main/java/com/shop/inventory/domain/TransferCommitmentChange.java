package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 확보 행 상태 전환 인자 (창고 이동 전환의 대체 확보 생성, 실물 전환 입고 대기 → 할당) */
public class TransferCommitmentChange extends Audited {
    public Long stockCommitmentId;
    public long stockId;
    public Long orderItemId;
    public long inboundPlanId;
    public int qty;
    public LocalDateTime now;
}
