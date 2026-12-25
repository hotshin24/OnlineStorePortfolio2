package com.shop.ai.search;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 모델을 부르지 않는 고객 창구의 회원마다 1분 한도. ponytail: 서버 메모리에서 센다. 서버가 둘이면 합쳐 두 배까지 된다 */
public final class PerMinute {

    private record Minute(long minute, int count) {}

    private final int max;
    private final Clock clock;
    private final Map<Long, Minute> counts = new ConcurrentHashMap<>();

    public PerMinute(int max, Clock clock) {
        this.max = max;
        this.clock = clock;
    }

    public void check(long memberId) {
        long now = clock.instant().getEpochSecond() / 60;
        if (counts.size() > 10_000) counts.values().removeIf(x -> x.minute < now);
        if (counts.merge(memberId, new Minute(now, 1), (a, b) -> a.minute == now ? new Minute(now, a.count + 1) : b).count > max)
            throw new BusinessException(ErrorCode.AI_LIMITED, "Too many requests. Please try again in a minute.");
    }
}
