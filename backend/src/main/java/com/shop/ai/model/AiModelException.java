package com.shop.ai.model;

/** 모델 호출 실패. 업체의 오류 글은 요청 내용을 되풀이할 수 있어 담지 않는다 (AI-80 A) */
public class AiModelException extends RuntimeException {

    public enum Kind {
        RATE_LIMIT(true), OVERLOADED(true), SERVER_ERROR(true), TIMEOUT(true),
        /** 업체 지출 한도: 다시 불러도 계속 실패한다 */
        SPEND_LIMIT(false),
        REFUSED(false), BAD_REPLY(false), BAD_REQUEST(false);

        public final boolean retryable;

        Kind(boolean retryable) { this.retryable = retryable; }
    }

    private final Kind kind;

    public AiModelException(Kind kind) {
        super(kind.name());
        this.kind = kind;
    }

    public Kind kind() { return kind; }
}
