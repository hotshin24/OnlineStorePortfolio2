package com.shop.payment.pg;

/** PG 응답을 받지 못함 (시간 초과, 연결 끊김, 5xx). 결제를 결과 불명으로 두고 조회로 확정한다 (3-7 A). */
public class PgUnknownResultException extends RuntimeException {
    public PgUnknownResultException(String message) {
        super(message);
    }
}
