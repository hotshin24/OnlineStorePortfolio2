package com.shop.payment.domain;

import java.time.LocalDateTime;

/** 취소할 결제 행을 잠그고 읽은 금액 (2-7 A, 5-1 B). 취소 가능 잔액 = 승인 − PG 취소 누계 − 처리 중 − PG 밖 환불 (생성 컬럼) */
public class CancelBalance {
    public long paymentId;
    public long orderId;
    public String paymentNo;
    public String paymentStatusCd;
    public String pgCd;
    public String pgTransactionNo;
    public long approvedAmt;
    public long pgCanceledAmt;
    public long refundPendingAmt;
    public long refundableAmt;
    public long taxableSupplyAmt;
    public long vatAmt;
    public long taxExemptAmt;
    public LocalDateTime approvedAt;
}
