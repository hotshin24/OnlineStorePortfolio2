package com.shop.batch;

import com.shop.batch.BatchRunner.BatchContext;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 다른 패키지의 시험이 합계 규칙을 돌리고, 첫 구간을 읽은 뒤에 실제 업무를 끼워 넣는다 (STB-52) */
public final class SumCheckProbe {

    public static final List<SumChecks.Rule> ALL = Stream.of(SumChecks.INVENTORY, SumChecks.PAYMENT, SumChecks.ORDER).flatMap(List::stream).toList();

    private SumCheckProbe() {}

    /** @param between 첫 구간 뒤에 다른 스레드(다른 접속)에서 끝까지 하고 커밋할 일. null이면 없음 */
    public static Map<String, Object> run(SumChecks checks, SumChecks.Rule rule, LocalDateTime now, Runnable between) {
        BatchContext ctx = mock(BatchContext.class);
        when(ctx.now()).thenReturn(now);
        boolean[] done = {between == null};
        checks.betweenSlices = () -> {
            if (done[0]) return;
            done[0] = true;
            CompletableFuture.runAsync(between).join();
        };
        Map<String, Object> item = new LinkedHashMap<>();
        try {
            // 번호 하나씩. 나누지 않는 규칙은 그대로
            checks.check(ctx, rule.width() == Long.MAX_VALUE ? rule : new SumChecks.Rule(rule.code(), rule.table(), rule.idCol(), 1), item);
        } finally {
            checks.betweenSlices = () -> {};
        }
        if (!done[0]) throw new IllegalStateException(rule.code() + ": 끼워 넣지 못함");
        return item;
    }
}
