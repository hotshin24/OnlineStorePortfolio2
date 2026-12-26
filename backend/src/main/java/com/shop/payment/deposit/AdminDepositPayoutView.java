package com.shop.payment.deposit;

import java.time.LocalDateTime;

/** 관리자 전용 출금 상태와 결재 정보. 계좌 원문·암호문과 원장 차감 내역은 제외한다. */
public record AdminDepositPayoutView(long id, long memberId, String status, long amount,
        LocalDateTime requestedAt, LocalDateTime canceledAt, LocalDateTime completedAt, LocalDateTime failedAt,
        Long transferRequestedByAdminUserId, LocalDateTime transferRequestedAt,
        Long approvedByAdminUserId, LocalDateTime approvedAt, String transferReferenceNo,
        int inquiryCount, int retryCount, boolean manualCheckRequired, String failureReason, String rejectionReason) {
    public static AdminDepositPayoutView of(DepositPayoutMapper.Row r) {
        return new AdminDepositPayoutView(r.id, r.memberId, r.status, r.amount, r.requestedAt, r.canceledAt, r.completedAt, r.failedAt,
                r.transferRequestedByAdminUserId, r.transferRequestedAt, r.approvedByAdminUserId, r.approvedAt,
                r.transferReferenceNo, r.inquiryCount, r.retryCount, r.manualCheckRequired, r.failureReason, r.rejectionReason);
    }
}
