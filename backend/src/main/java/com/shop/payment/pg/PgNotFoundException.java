package com.shop.payment.pg;

/** PG 조회에서 거래가 없음 (토스 NOT_FOUND_PAYMENT). 승인 요청이 PG에 닿지 않은 결과 불명은 실패로 끝낸다 (3-7 A) */
public class PgNotFoundException extends RuntimeException {
    public PgNotFoundException(String message) {
        super(message);
    }
}
