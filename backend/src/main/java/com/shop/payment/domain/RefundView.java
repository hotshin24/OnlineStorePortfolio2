package com.shop.payment.domain;

import java.time.LocalDateTime;

/**
 * 고객 주문 상세의 환불 한 줄 (IM-95 A). 고객 상태: IN_PROGRESS(요청·처리 중·보류·일부 실패), COMPLETED, DELAYED(완료 전인데 환급 기한이 지남).
 * 보류·예외 같은 안쪽 상태는 진행 중으로 보인다.
 */
public class RefundView {
    public long refundAmt;
    /** 함께 되돌린 적립금 */
    public long pointRestoreAmt;
    public String customerStatusCd;
    public String paymentRefundReasonCd;
    public LocalDateTime requestedAt;
    public LocalDateTime completedAt;
}
