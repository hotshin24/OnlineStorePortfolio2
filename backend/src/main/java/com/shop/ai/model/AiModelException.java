package com.shop.ai.model;

import java.time.Duration;

/** 모델 호출 실패. 업체의 오류 글은 요청 내용을 되풀이할 수 있어 담지 않는다 (AI-80 A) */
public class AiModelException extends RuntimeException {

    public enum Kind {
        RATE_LIMIT(true, true), OVERLOADED(true, true),
        /** 답을 받기 전에 연결이 끊김 */
        CONNECTION(true, false),
        /** 다시 부르면 요금이 두 번 나갈 수 있다 */
        SERVER_ERROR(false, false), TIMEOUT(false, false),
        /** 업체 지출 한도: 다시 불러도 계속 실패한다 */
        SPEND_LIMIT(false, true),
        REFUSED(false, false), BAD_REPLY(false, false), BAD_REQUEST(false, true),
        /** 우리가 끊음 (앱을 끄거나 부모의 시간이 다 됨). 업체는 요금을 매겼을 수 있다 */
        INTERRUPTED(false, false);

        /** 한 번 다시 부르는 오류 (AI-85 B) */
        public final boolean retryable;
        /** 업체가 처리하지 않아 요금이 없는 것이 확실한 오류. 아니면 그 호출의 최대 비용으로 적는다 */
        public final boolean free;

        Kind(boolean retryable, boolean free) {
            this.retryable = retryable;
            this.free = free;
        }
    }

    private final Kind kind;
    private final Duration retryAfter;
    private final String vendorCode;

    public AiModelException(Kind kind) { this(kind, null, null); }

    /**
     * @param retryAfter 업체가 알려 준 기다릴 시간. 없으면 null
     * @param vendorCode 업체 응답 코드. 오류 글은 넣지 않는다
     */
    public AiModelException(Kind kind, Duration retryAfter, String vendorCode) {
        super(kind.name());
        this.kind = kind;
        this.retryAfter = retryAfter;
        this.vendorCode = vendorCode;
    }

    public Duration retryAfter() { return retryAfter; }

    public String vendorCode() { return vendorCode; }

    public Kind kind() { return kind; }
}
