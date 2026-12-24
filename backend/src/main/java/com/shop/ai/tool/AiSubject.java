package com.shop.ai.tool;

import com.shop.common.actor.Actor;

/** 누구의 권한으로 도는가 (AI-5 C, AI-6 C). 접수할 때 잡아 메모리로만 들고 다닌다. 토큰은 담지 않는다 */
public sealed interface AiSubject {

    Actor actor();

    record Admin(long adminUserId, long adminSessionId) implements AiSubject {
        @Override public Actor actor() { return Actor.admin(adminUserId); }
    }

    /** deviceId = 로그인한 기기 행 */
    record Member(long memberId, long deviceId) implements AiSubject {
        @Override public Actor actor() { return Actor.member(memberId); }
    }
}
