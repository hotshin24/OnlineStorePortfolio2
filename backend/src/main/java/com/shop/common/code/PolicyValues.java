package com.shop.common.code;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;

/** 정책값 읽기 (구현 IM-568 A). 도메인은 자기 정책 클래스(OrderPolicy 등)로 읽고, 그 클래스가 이것을 쓴다. 값은 호출할 때마다 캐시의 지금 값이다 */
@Component
public class PolicyValues {

    private final CodeCache cache;

    public PolicyValues(CodeCache cache) {
        this.cache = cache;
    }

    public String text(PolicyKey k) {
        return cache.find(k.group, k.code).attr1Val;
    }

    public int number(PolicyKey k) {
        return Integer.parseInt(text(k));
    }

    public long amount(PolicyKey k) {
        return Long.parseLong(text(k));
    }

    public LocalDate date(PolicyKey k) {
        return LocalDate.parse(text(k));
    }

    public LocalTime time(PolicyKey k) {
        return LocalTime.parse(text(k));
    }

    /** 초·분·시간·일 단위 정책값. 개월·년은 길이가 일정하지 않아 number로 읽는다 */
    public Duration duration(PolicyKey k) {
        int n = number(k);
        return switch (k.unit) {
            case "SECOND" -> Duration.ofSeconds(n);
            case "MINUTE" -> Duration.ofMinutes(n);
            case "HOUR" -> Duration.ofHours(n);
            case "DAY" -> Duration.ofDays(n);
            default -> throw new IllegalArgumentException(k + "는 시간 단위가 아님: " + k.unit);
        };
    }
}
