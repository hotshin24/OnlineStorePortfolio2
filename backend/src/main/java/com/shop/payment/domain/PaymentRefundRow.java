package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 결제 취소 PAY_PAYMENT_REFUND과 1:1 결제 취소 상세 PAY_PAYMENT_REFUND_DETAIL (PYC-122 A)을 한 객체로 읽고 쓴다 (같은 트랜잭션, 두 문).
 * 취소번호 = 결제번호 + -C + 순번 3자리 (5-9 A). 상태 조건은 expectStatusCd.
 */
public class PaymentRefundRow extends Audited {
    public Long paymentRefundId;
    public long paymentId;
    public int refundSn;
    public long refundRequestId;
    public String paymentRefundRequestKeyVal;
    public String cancelNo;
    public String refundExecutionReasonCd;
    public String paymentRefundProcessStatusCd = "REQUESTED";
    public LocalDateTime requestedAt;
    public LocalDateTime completedAt;
    public LocalDateTime failedAt;
    public int retryCnt;
    public LocalDateTime nextRetryAt;
    public int inquiryCnt;
    public LocalDateTime nextInquiryAt;
    public LocalDateTime lastInquiryAt;
    public String pgCancelTransactionNo;
    public long refundAmt;
    public String refundMethodCd = "PG_CANCEL";
    public long taxableSupplyAmt;
    public long vatAmt;
    public long taxExemptAmt;
    public String piiRetentionReasonCd = "ECOMMERCE_PAYMENT_RECORD_5Y";

    // 결제 취소 상세
    public String pgResultCodeRawVal;
    public String pgResultMessageCn;
    public String manualCheckRequiredYn = "N";
    public String refundManualCheckReasonCd;
    public LocalDateTime manualCheckResolvedAt;
    public long cardIssuerInstantDiscountCancelAmt;
    public long easyPayProviderInstantDiscountCancelAmt;
    public long pgInstantDiscountCancelAmt;
    public LocalDate refundBaseDt;
    public LocalDate refundDueDt;
    public LocalDateTime refundFulfilledAt;
    public Integer refundDelayDayCnt;
    public String pgCancelReceiptUrl;

    /** 읽을 때 결제 행에서 같이 읽는 값 */
    public long orderId;
    public String pgCd;
    public String pgTransactionNo;

    public String expectStatusCd;

    /** 재시도 예정인 명확한 실패 (처리 중 금액을 잡아 둔 실패, PYC-161 B) */
    public boolean retryPending() {
        return "FAILED".equals(paymentRefundProcessStatusCd) && nextRetryAt != null;
    }
}
