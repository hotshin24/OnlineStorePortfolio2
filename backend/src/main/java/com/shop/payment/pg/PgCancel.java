package com.shop.payment.pg;

import java.time.OffsetDateTime;

/**
 * PG 취소 응답 (토스 cancels[] 한 줄 중 취소 반영에 쓰는 필드, IM-90 A, PYC-176 A의 "컬럼 저장" 필드). 나머지 필드는 외부 로그 원문에만 둔다.
 *
 * @param cancelStatus          토스 cancels[].cancelStatus. DONE일 때만 완료이고 다른 값이거나 없으면 결과 불명 (PYC-175 A)
 * @param transactionKey        PG 취소 거래 키 → PAY_PAYMENT_CANCEL.PG_CANCEL_TRANSACTION_NO
 * @param cancelAmount          취소 금액
 * @param canceledAt            PG 취소 시각
 * @param cardDiscountAmount    카드사 부담 즉시 할인 취소 (cancels[].cardDiscountAmount, PYC-11 A)
 * @param easyPayDiscountAmount 간편결제사 부담 즉시 할인 취소 (cancels[].easyPayDiscountAmount)
 * @param transferDiscountAmount PG 부담 즉시 할인 취소 (cancels[].transferDiscountAmount, PYC-15 A)
 * @param balanceAmount         취소 뒤 PG 취소 가능 잔액 (토스 balanceAmount, PYC-72 A)
 * @param receiptUrl            취소 전표 URL (6-7 A)
 */
public record PgCancel(String cancelStatus, String transactionKey, long cancelAmount, OffsetDateTime canceledAt,
                       long cardDiscountAmount, long easyPayDiscountAmount, long transferDiscountAmount,
                       Long balanceAmount, String receiptUrl) {

    public boolean done() {
        return "DONE".equals(cancelStatus);
    }
}
