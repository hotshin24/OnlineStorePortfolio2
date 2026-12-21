package com.shop.payment.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 결제 PAY_PAYMENT (결제 시도 1건 = 1행, 2-1 A). 금액은 원 단위 정수 (DECIMAL(15,0)).
 * 상태를 바꿀 때는 행 전체의 상태 컬럼을 한 UPDATE로 쓴다(MySQL CHECK는 문마다 검사). 조건은 expectStatus·expectApprovalRequested.
 */
public class PaymentRow extends Audited {
    public Long paymentId;
    public long orderId;
    public int paymentSn;
    public String paymentNo;
    public String paymentPurposeCd = "ORDER";
    public String paymentRequestKeyVal;
    public Long memberId;
    public String paymentStatusCd = "READY";
    public String paymentDisplayStatusCd;          // 생성 컬럼 (읽기 전용)
    public String paymentFailureReasonCd;
    public String resultConfirmRouteCd;
    public String abnormalApprovalYn = "N";
    public String beforeAbnormalApprovalResultConfirmRouteCd;
    public String paymentMethodCd;
    public long requestAmt;
    public Long authenticatedAmt;
    public long approvedAmt;
    public long cardIssuerInstantDiscountAmt;
    public long easyPayProviderInstantDiscountAmt;
    public long pgInstantDiscountAmt;
    public Long pgBalanceAmt;
    public String pgPartialCancelableYn;
    public long taxableSupplyAmt;
    public long vatAmt;
    public long taxExemptAmt;
    public String pgCd;
    public String pgTransactionNo;
    public LocalDateTime approvalRequestedAt;
    public LocalDateTime approvedAt;
    public LocalDateTime failedAt;
    public LocalDateTime expiredAt;
    public LocalDateTime unknownOccurredAt;
    public LocalDateTime resultConfirmedAt;
    public LocalDateTime nextInquiryAt;
    public int inquiryCnt;
    public String salesChannelCd;
    public String paymentRequestIp;
    public String piiRetentionReasonCd = "ECOMMERCE_PAYMENT_RECORD_5Y";

    // UPDATE 조건 (컬럼 아님)
    public String expectStatus;
    public boolean expectApprovalRequested;
}
