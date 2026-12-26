package com.shop.payment.deposit;

import java.time.LocalDateTime;

/** 원장 차감 내역·감사 칸·계좌 정보를 공개 응답에서 제외한다. */
public record DepositPayoutView(long id, long memberId, String status, long amount,
        LocalDateTime requestedAt, LocalDateTime canceledAt, LocalDateTime completedAt, LocalDateTime failedAt) {
    public static DepositPayoutView of(DepositPayoutMapper.Row r) {
        return new DepositPayoutView(r.id, r.memberId, r.status, r.amount, r.requestedAt, r.canceledAt, r.completedAt, r.failedAt);
    }
}
