package com.shop.payment.deposit;

import com.shop.common.persistence.Audited;

/** 예치금 원장 1행 (PAY_DEPOSIT_LEDGER). 입금 행이 곧 입금 건이고 출처와 남은 금액을 가진다 */
public class DepositLedgerRow extends Audited {
    public Long depositLedgerId;
    public Long memberId;
    public String ledgerKeyVal;
    public String depositTransactionTypeCd;
    public Long depositAmt;
    public String depositCreditReasonCd;
    public String transactionDesc;
    public String adjustmentReasonCn;
    public Long requestedByAdminUserId;
    public Long approvedByAdminUserId;
    public String depositSourceTypeCd;
    public Long remainingAmt;
    public Long originalDepositLedgerId;
    public String depositDeductionJson;
    public Long paymentId;
    public Long paymentRefundId;
    public Long orderId;
    public Long orderItemId;
    public Long claimId;
    public Long refundRequestId;
    public Long depositPayoutRequestId;
}
