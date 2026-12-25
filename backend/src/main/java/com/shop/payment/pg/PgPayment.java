package com.shop.payment.pg;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * PG 결제 응답 (토스 Payment 객체 중 승인 반영에 쓰는 필드, PYC-176 A의 "컬럼 저장" 필드). 나머지 필드는 외부 로그 원문에만 둔다.
 *
 * @param status             토스 status (DONE, WAITING_FOR_DEPOSIT, ABORTED …) → PG_PAYMENT_STATUS_RAW_VAL 그대로
 * @param paymentKey         결제 키 → PG_TRANSACTION_NO
 * @param lastTransactionKey 승인 거래 키 → PG_APPROVAL_TRANSACTION_NO
 * @param method             토스 method 원문 ("카드", "간편결제" …)
 * @param totalAmount        요청한 총 결제 금액
 * @param balanceAmount      취소 가능 잔액 → PG_BALANCE_AMT (PYC-72 A)
 * @param discountAmount     토스 discount.amount: 즉시 할인 적용 뒤 결제 금액(할인 없으면 null). 할인액 = totalAmount − 이 값 (PYC-174 A)
 * @param orderId            PG가 이 거래에 적어 둔 우리 결제번호. 조회한 거래가 그 결제의 것인지 확인한다 (PaymentService.inquirePg)
 * @param cancels            이 결제에 걸린 취소들 (토스 cancels). 우리가 보내지 않은 취소를 PG의 답으로 확인할 때만 쓴다 (PYC-242)
 * @param isPartialCancelable 부분 취소 가능 여부 → PG_PARTIAL_CANCELABLE_YN
 */
public record PgPayment(String status, String paymentKey, String lastTransactionKey, String method, OffsetDateTime approvedAt,
                        long totalAmount, long balanceAmount, Long discountAmount, Boolean isPartialCancelable,
                        Card card, EasyPay easyPay, String receiptUrl, String orderId, List<PgCancel> cancels) {

    public PgPayment(String status, String paymentKey, String lastTransactionKey, String method, OffsetDateTime approvedAt,
                     long totalAmount, long balanceAmount, Long discountAmount, Boolean isPartialCancelable,
                     Card card, EasyPay easyPay, String receiptUrl, String orderId) {
        this(status, paymentKey, lastTransactionKey, method, approvedAt, totalAmount, balanceAmount, discountAmount, isPartialCancelable, card, easyPay, receiptUrl, orderId, List.of());
    }

    /** 이 답을 취소된 거래로 바꾼 것. 남은 금액 = 결제 금액 − 취소 합계 */
    public PgPayment canceledBy(String status, List<PgCancel> cancels) {
        long sum = cancels.stream().mapToLong(PgCancel::cancelAmount).sum();
        return new PgPayment(status, paymentKey, cancels.isEmpty() ? lastTransactionKey : cancels.get(cancels.size() - 1).transactionKey(), method, approvedAt,
                totalAmount, balanceAmount - sum, discountAmount, isPartialCancelable, card, easyPay, receiptUrl, orderId, cancels);
    }

    /**
     * 토스 card 객체.
     *
     * @param cardType  "신용", "체크", "기프트"
     * @param ownerType "개인", "법인"
     * @param authMethod 본인 확인 방식 (PAYMENT_AUTHENTICATION_METHOD_CD 값). 토스 응답에서 얻는 방법은 [확인 필요: 계약 PG]라 어댑터가 채운다
     */
    public record Card(long amount, String issuerCode, String acquirerCode, String number, int installmentPlanMonths,
                       boolean isInterestFree, String interestPayer, String approveNo, boolean useCardPoint,
                       String cardType, String ownerType, String authMethod) {}

    /** 토스 easyPay 객체. amount = 간편결제 머니 등 현금성으로 낸 금액, discountAmount = 간편결제사 즉시 할인 */
    public record EasyPay(String provider, long amount, long discountAmount) {}
}
