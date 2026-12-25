package com.shop.member.productalert;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * 상품 알림을 보내는 시간대: 한국 시간 08시부터 21시 전까지 (사용자 답 2026-12-25 11:33, 알림시간 A).
 * 서버나 시계의 시간대와 상관없이 한국 시간으로 본다.
 */
public final class AlertHours {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final LocalTime OPEN = LocalTime.of(8, 0), CLOSE = LocalTime.of(21, 0);

    private AlertHours() {}

    /** 다음에 보낼 수 있을 때까지 남은 시간. 지금 보내도 되면 0 */
    public static Duration untilOpen(Clock clock) {
        ZonedDateTime now = clock.instant().atZone(KST);
        LocalTime t = now.toLocalTime();
        if (!t.isBefore(OPEN) && t.isBefore(CLOSE)) return Duration.ZERO;
        ZonedDateTime open = now.toLocalDate().atTime(OPEN).atZone(KST);
        return Duration.between(now, t.isBefore(OPEN) ? open : open.plusDays(1));
    }

    static boolean open(Clock clock) { return untilOpen(clock).isZero(); }
}
