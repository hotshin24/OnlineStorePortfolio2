package com.shop.ai.tool;

/** 주체가 지금도 유효한가 (관문 2번): 계정 상태, 로그인 세션·기기. 읽기만 하고 마지막 활동 시각을 늘리지 않는다 */
public interface AiSubjectCheck {
    boolean alive(AiSubject subject);
}
