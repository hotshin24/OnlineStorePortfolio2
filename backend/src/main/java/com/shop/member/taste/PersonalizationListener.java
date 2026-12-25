package com.shop.member.taste;

import java.time.LocalDateTime;

/** 구매 기록으로 만든 것을 가진 모듈 (자동 회원 태그 등) */
public interface PersonalizationListener {

    /**
     * 회원이 개인화를 끄거나 초기화했다. 구매 기록에서 만든 것을 모두 지운다 (C-408 A).
     * 끄는 트랜잭션 안에서 부르므로, 지우지 못하면 예외를 던진다. 그러면 끄기도 되지 않는다. 회원과 개인 설정 행은 이미 잠겨 있다.
     */
    void onDerivedDataCleared(long memberId, LocalDateTime now);
}
