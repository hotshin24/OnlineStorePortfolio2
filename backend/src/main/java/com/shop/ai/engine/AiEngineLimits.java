package com.shop.ai.engine;

import java.time.Duration;

/** 서버 하나의 한도 (AI-83). 실행 한 건의 상한은 {@link AiRunAllowance.Caps}, 하루 금액·횟수는 접수가 따로 본다 */
public record AiEngineLimits(Lane realtime, Lane background, int maxModelCalls, int maxDbAccess,
                             Duration toolPermitWait, Duration savePermitWait, Duration toolQueryTimeout, boolean platformThreads) {

    /** running = 동시에 도는 수, waiting = 그 뒤에 기다릴 수 있는 수 */
    public record Lane(int running, int waiting) {}

    /** 바로 답을 기다리는 실행이 차례를 기다릴 최대 시간 (AI-95 B) */
    public static final Duration QUEUE_WAIT = Duration.ofSeconds(30);

    /** 확정한 초기값. 도구 조회 5초는 초안 */
    public static AiEngineLimits initial() {
        return new AiEngineLimits(new Lane(6, 12), new Lane(2, 50), 8, 2, Duration.ofSeconds(2), Duration.ofSeconds(30), Duration.ofSeconds(5), false);
    }
}
