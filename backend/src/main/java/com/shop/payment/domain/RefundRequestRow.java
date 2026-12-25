package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 환불 요청 PAY_REFUND_REQUEST (1-3 A). 1차는 결제 자체 사유 두 가지만 만든다: 결품 환불(OUT_OF_STOCK_REFUND, IM-81 A)과
 * 이상 승인·승인 금액 불일치 자동 취소(IM-92 A). 원결제 환불만 있고 적립금·예치금 복원은 0이다.
 * 상태 칸은 한 UPDATE로 쓰고 조건은 expectStatusCd (CHECK는 문마다 검사).
 */
public class RefundRequestRow extends Audited {
    public Long refundRequestId;
    public long orderId;
    public String refundRequestKeyVal;
    public Long targetPaymentId;
    public String paymentRefundReasonCd;
    public Long sourceShipmentRequestItemId;
    public String outOfStockProcessKeyVal;
    public long refundTotalAmt;
    public long paymentRefundAmt;
    /** 되돌리는 적립금. 환불 요청을 만들 때 바로 되돌려 완료 금액과 언제나 같다 */
    public long pointRestoreAmt;
    public long pointRestoreCompletedAmt;
    public String refundRequestStatusCd = "REQUESTED";
    public long paymentRefundCompletedAmt;
    public LocalDateTime refundRequestStatusChangedAt;
    public LocalDateTime requestedAt;
    public LocalDateTime completedAt;
    public LocalDateTime nextProcessAt;
    public LocalDateTime firstProcessStartedAt;
    public String refundHoldReasonCd;
    public LocalDateTime refundHoldStartedAt;
    public LocalDate refundBaseDt;
    public LocalDate refundDueDt;

    public String expectStatusCd;

    /** 상태를 바꾸고 바뀐 시각을 남긴다 */
    public void status(String s, LocalDateTime now) {
        if (!s.equals(refundRequestStatusCd)) refundRequestStatusChangedAt = now;
        refundRequestStatusCd = s;
    }
}
