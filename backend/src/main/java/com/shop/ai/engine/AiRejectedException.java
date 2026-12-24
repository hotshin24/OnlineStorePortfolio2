package com.shop.ai.engine;

/** 우리 쪽 한도로 거절. 모델 업체의 429와 섞지 않는다 */
public class AiRejectedException extends RuntimeException {

    public enum Reason { RUN_QUEUE_FULL, MODEL_BUSY, TOOL_BUSY, SHUTTING_DOWN }

    private final Reason reason;

    public AiRejectedException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
