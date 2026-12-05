package com.shop.common.actor;

import java.util.function.Supplier;

/**
 * 지금 작업하는 행위자. 요청·배치 시작 지점이 정하고, 저장 때 감사 인터셉터(AuditInterceptor)가 읽어 *_BY_TYPE_CD·*_BY에 넣는다.
 * 정하지 않으면 SYSTEM("app"). 인증(IM-7 A)이 붙으면 요청 필터가 회원·관리자로 정한다.
 */
public final class ActorContext {

    private static final ThreadLocal<Actor> CURRENT = new ThreadLocal<>();

    private ActorContext() {}

    public static Actor current() {
        Actor a = CURRENT.get();
        return a != null ? a : Actor.SYSTEM;
    }

    /** 주어진 행위자로 작업을 실행하고, 끝나면 이전 행위자로 되돌린다. */
    public static <T> T callAs(Actor actor, Supplier<T> work) {
        Actor prev = CURRENT.get();
        CURRENT.set(actor);
        try {
            return work.get();
        } finally {
            if (prev == null) CURRENT.remove(); else CURRENT.set(prev);
        }
    }

    public static void runAs(Actor actor, Runnable work) {
        callAs(actor, () -> { work.run(); return null; });
    }
}
