package com.shop.common.web;

/** 업무 규칙 위반. GlobalExceptionHandler가 code의 HTTP 상태와 메시지로 응답한다. */
public class BusinessException extends RuntimeException {

    private final ErrorCode code;
    private final java.util.Map<String, Object> properties;

    public BusinessException(ErrorCode code, String message) {
        this(code, message, java.util.Map.of());
    }

    /** properties는 오류 응답에 그대로 더하는 값 (예: 주문 금액이 바뀌면 서버가 계산한 금액). 개인정보를 넣지 않는다. */
    public BusinessException(ErrorCode code, String message, java.util.Map<String, Object> properties) {
        super(message);
        this.code = code;
        this.properties = java.util.Map.copyOf(properties);
    }

    public java.util.Map<String, Object> properties() {
        return properties;
    }

    public ErrorCode code() {
        return code;
    }
}
