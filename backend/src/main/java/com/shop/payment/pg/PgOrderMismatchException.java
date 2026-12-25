package com.shop.payment.pg;

/** 조회한 거래가 그 결제의 것이 아니다 (PG가 적어 둔 주문 번호가 우리 결제번호와 다르거나 없음). 증거로 쓰지 않는다 */
public class PgOrderMismatchException extends RuntimeException {
    public PgOrderMismatchException(String message) {
        super(message);
    }
}
