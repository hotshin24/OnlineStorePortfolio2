package com.shop.member.merge;

/** 지금은 합칠 수 없다. 병합 이력에 이 까닭으로 실패를 남긴다 (MBR_ACCOUNT_MERGE_HIST.FAILURE_REASON_CD) */
public class MergeBlockedException extends RuntimeException {

    public enum Reason {
        PAYMENT_IN_PROGRESS("끝나지 않은 결제나 환불이 있습니다."),
        SANCTION_REVIEW_PENDING("승인이나 해제를 기다리는 제재가 있습니다."),
        DEPOSIT_PAYOUT_PENDING("끝나지 않은 예치금 출금이 있습니다."),
        ACCOUNT_SUSPENDED("전체 정지된 계정입니다."),
        OTHER("지금은 합칠 수 없습니다.");
        public final String message;
        Reason(String message) { this.message = message; }
    }

    public final Reason reason;

    public MergeBlockedException(Reason reason) {
        super(reason.message);
        this.reason = reason;
    }
}
