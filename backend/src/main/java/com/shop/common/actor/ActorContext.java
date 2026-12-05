package com.shop.common.actor;

import java.util.function.Supplier;

/**
 * 지금 작업하는 행위자. 요청·배치 시작 지점이 정하고, 저장 때 감사 인터셉터(AuditInterceptor)가 읽어 *_BY_TYPE_CD·*_BY에 넣는다.
 * 정하지 않으면 SYSTEM("app"). 회원 API는 보안 필터(ActorFilter)가 토큰의 회원으로 정한다.
 */
public final class ActorContext {

    private static final ThreadLocal<Actor> CURRENT = new ThreadLocal<>();

    private ActorContext() {}

    public static Actor current() {
        Actor a = CURRENT.get();
        return a != null ? a : Actor.SYSTEM;
    }

    /** 행위자를 정하고, 닫으면 이전 행위자로 되돌린다. try-with-resources로 쓴다. */
    public static Scope open(Actor actor) {
        Actor prev = CURRENT.get();
        CURRENT.set(actor);
        return () -> { if (prev == null) CURRENT.remove(); else CURRENT.set(prev); };
    }

    /** 주어진 행위자로 작업을 실행하고, 끝나면 이전 행위자로 되돌린다. */
    public static <T> T callAs(Actor actor, Supplier<T> work) {
        try (Scope ignored = open(actor)) {
            return work.get();
        }
    }

    public static void runAs(Actor actor, Runnable work) {
        callAs(actor, () -> { work.run(); return null; });
    }

    public interface Scope extends AutoCloseable {
        @Override void close();
    }
}
