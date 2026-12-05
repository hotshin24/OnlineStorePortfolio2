package com.shop.common.persistence;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 행위자 컬럼 자동 채우기 (공통 결정 8번). 매퍼 인자가 Audited(또는 Map·목록 안의 Audited)이면
 * INSERT는 생성 3개(이미 채운 값은 두고), UPDATE는 수정 3개(늘 덮어씀)를 ActorContext와 Clock으로 채운다.
 * 시각은 DATETIME(6)에 맞춰 마이크로초로 자른다. 비회원 조회 실패 횟수 갱신처럼 수정 컬럼을 바꾸지 않는 UPDATE(주문 OC-85 A)는
 * 인자를 Audited로 넘기지 않는다.
 */
@Component
@Intercepts(@Signature(type = Executor.class, method = "update", args = {MappedStatement.class, Object.class}))
public class AuditInterceptor implements Interceptor {

    private final Clock clock;

    public AuditInterceptor(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        MappedStatement ms = (MappedStatement) invocation.getArgs()[0];
        Object param = invocation.getArgs()[1];
        SqlCommandType type = ms.getSqlCommandType();
        if (type == SqlCommandType.INSERT || type == SqlCommandType.UPDATE) {
            Actor actor = ActorContext.current();
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
            for (Audited row : rows(param)) {
                if (type == SqlCommandType.INSERT) {
                    if (row.getCreatedByTypeCd() == null) { row.setCreatedByTypeCd(actor.type()); row.setCreatedBy(actor.id()); }
                    if (row.getCreatedAt() == null) row.setCreatedAt(now);
                } else {
                    row.setUpdatedByTypeCd(actor.type()); row.setUpdatedBy(actor.id()); row.setUpdatedAt(now);
                }
            }
        }
        return invocation.proceed();
    }

    private static Collection<Audited> rows(Object param) {
        Set<Audited> out = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        collect(param, out);
        return out;
    }

    private static void collect(Object o, Set<Audited> out) {
        if (o instanceof Audited a) out.add(a);
        else if (o instanceof Map<?, ?> m) m.values().forEach(v -> { if (!(v instanceof Map)) collect(v, out); });
        else if (o instanceof Collection<?> c) c.forEach(v -> collect(v, out));
    }
}
