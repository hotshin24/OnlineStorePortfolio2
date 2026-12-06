package com.shop.payment.pg;

/** PG가 승인 실패를 응답함 (토스 오류 응답 code·message). code는 PG 설정 코드 대응으로 실패 사유에 맞춘다. */
public class PgDeclinedException extends RuntimeException {
    private final String code;

    public PgDeclinedException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
