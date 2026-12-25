package com.shop.payment.point;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 적립금 원장 1행 (PAY_POINT_LEDGER). 적립 행이 곧 적립 건이고 남은 금액과 유효기한을 가진다 */
public class PointLedgerRow extends Audited {
    public Long pointLedgerId;
    public Long memberId;
    public String ledgerKeyVal;
    public String pointTransactionTypeCd;
    public String pointLedgerStatusCd;
    public Long pointAmt;
    public String pointKindCd;
    public String pointAccrualReasonCd;
    public String transactionDesc;
    public String adjustmentReasonCn;
    public Long requestedByAdminUserId;
    public Long approvedByAdminUserId;
    public LocalDate expiresDt;
    public Long remainingAmt;
    public Long restoredFromPointLedgerId;
    public Long originalPointLedgerId;
    public LocalDateTime confirmedAt;
    public LocalDateTime canceledAt;
    public String pointDeductionJson;
    public Long orderId;
    public Long orderItemId;
    public Long claimId;
    public Long refundRequestId;
    public Long discountPolicyId;
}
