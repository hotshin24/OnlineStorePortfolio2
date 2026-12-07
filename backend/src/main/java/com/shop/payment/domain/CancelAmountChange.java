package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

/** 결제 행 취소 금액 변경: 처리 중 금액·PG 취소 누계에 더한다 (취소 행과 같은 트랜잭션, 5-1 B) */
public class CancelAmountChange extends Audited {
    public long paymentId;
    public long pendingDelta;
    public long canceledDelta;

    public CancelAmountChange(long paymentId, long pendingDelta, long canceledDelta) {
        this.paymentId = paymentId;
        this.pendingDelta = pendingDelta;
        this.canceledDelta = canceledDelta;
    }
}
