package com.shop.common.web;

/** 업무 규칙 위반. GlobalExceptionHandler가 code의 HTTP 상태와 메시지로 응답한다. */
public class BusinessException extends RuntimeException {

    private final ErrorCode code;

    public BusinessException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }
}
