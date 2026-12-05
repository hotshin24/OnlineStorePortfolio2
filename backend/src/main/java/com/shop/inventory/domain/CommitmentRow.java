package com.shop.inventory.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 출고용 재고 확보 INV_STOCK_COMMITMENT 행. 이번 범위는 일반 주문 확보(주문 상품 ID, 안전 재고 사용 0)만 만든다 (IM-38 B). */
public class CommitmentRow extends Audited {
    public Long stockCommitmentId;
    public Long stockId;
    public Long skuId;
    public Long orderItemId;
    public String stockCommitmentStatusCd;
    public int committedQty;
    public int releasedQty;
    public int remainingCommittedQty;
    public LocalDateTime committedAt;
}
