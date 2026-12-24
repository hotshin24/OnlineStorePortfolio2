package com.shop.ops;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.HistogramSnapshot;
import io.micrometer.core.instrument.distribution.ValueAtPercentile;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 구역별 요청 수, 오류 수, 응답 시간 분포 (구현 IM-1050). 백분위는 주소마다 구한 것을 합칠 수 없어 구역마다 따로 잰다.
 * 이름표는 구역뿐이라 가짓수가 늘지 않고 주소에 든 번호도 들어가지 않는다. 주소 틀별 수는 스프링의 http.server.requests를 그대로 쓴다.
 */
@Component
public class ApiMetrics {

    /** 백분위를 내는 구간: 최근 1분 */
    static final Duration WINDOW = Duration.ofSeconds(60);

    private record Meters(Timer timer, Counter clientErrors, Counter serverErrors) {}

    private final Map<ApiArea, Meters> meters = new EnumMap<>(ApiArea.class);

    public ApiMetrics(MeterRegistry registry) {
        for (ApiArea a : ApiArea.values()) {
            meters.put(a, new Meters(
                    Timer.builder("shop.api.requests").tag("area", a.name()).publishPercentiles(0.5, 0.95, 0.99)
                            .distributionStatisticExpiry(WINDOW).distributionStatisticBufferLength(6)
                            .minimumExpectedValue(Duration.ofMillis(1)).maximumExpectedValue(Duration.ofSeconds(60)).register(registry),
                    Counter.builder("shop.api.errors").tag("area", a.name()).tag("kind", "4xx").register(registry),
                    Counter.builder("shop.api.errors").tag("area", a.name()).tag("kind", "5xx").register(registry)));
        }
    }

    void record(ApiArea area, int status, long nanos) {
        Meters m = meters.get(area);
        m.timer().record(nanos, TimeUnit.NANOSECONDS);
        if (status >= 500) m.serverErrors().increment();
        else if (status >= 400) m.clientErrors().increment();
    }

    /** 서버를 켠 뒤의 누계와 최근 1분의 응답 시간(밀리초). 최근 1분에 요청이 없으면 백분위는 null이고 0으로 적지 않는다 */
    public record Reading(long requests, long clientErrors, long serverErrors, Double p50, Double p95, Double p99) {}

    Reading read(ApiArea area) {
        Meters m = meters.get(area);
        HistogramSnapshot s = m.timer().takeSnapshot();
        Double[] p = new Double[3];
        ValueAtPercentile[] v = s.percentileValues();
        for (int i = 0; i < v.length && i < 3; i++) {
            double ms = v[i].value(TimeUnit.MILLISECONDS);
            p[i] = ms > 0 ? Math.round(ms * 10) / 10.0 : null;
        }
        return new Reading(s.count(), (long) m.clientErrors().count(), (long) m.serverErrors().count(), p[0], p[1], p[2]);
    }
}
