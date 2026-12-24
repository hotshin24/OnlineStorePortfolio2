package com.shop.ai.engine;

import java.time.Duration;

/** 실행 한도. 값은 AI-83 답 전이라 정하지 않았고, 지금은 시험 코드가 넣는 임시값만 있다. 금액·호출 횟수 한도는 실행 기록이 생긴 뒤 따로 둔다 (동시 실행 한도와 다른 것) */
public record AiEngineLimits(int maxRunning, int maxWaiting, int maxModelCalls, int maxToolQueries,
                             Duration toolPermitWait, Duration toolQueryTimeout, boolean platformThreads) {}
