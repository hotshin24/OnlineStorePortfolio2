package com.shop.ops;

import com.shop.ai.run.AiEngine;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 시스템 지금 값과 최근 15분의 흐름 (구현 IM-1052). 5초마다 메모리의 지표를 읽어 180칸에 돌려 쓰고 DB는 읽지 않는다.
 * 화면이 몇 개 열려도 재는 횟수는 같다. 서버를 다시 켜면 사라진다. 재지 못한 값은 0이 아니라 null이다.
 */
@Component
public class SystemMonitor implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(SystemMonitor.class);
    static final Duration EVERY = Duration.ofSeconds(5);
    static final int KEEP = 180;
    private static final int TOP = 10;

    /** 직전 칸부터 이 칸까지의 요청 수와 오류 수, 최근 1분의 응답 시간(밀리초) */
    public record Api(long requests, long clientErrors, long serverErrors, Double p50, Double p95, Double p99) {}

    /** @param seconds 직전 칸부터 걸린 시간. 처리량 = 요청 수 / seconds */
    public record Point(LocalDateTime at, double seconds, Double processCpuPct, Double systemCpuPct, Long heapUsedMb, Long gcCount, Double gcMs, Integer threads,
                        Integer dbActive, Integer dbIdle, Integer dbWaiting, AiEngine.Load ai, Map<ApiArea, Api> api) {}

    private final MeterRegistry registry;
    private final ApiMetrics metrics;
    private final AiEngine ai;
    private final Clock clock;
    private final Deque<Point> points = new ArrayDeque<>();
    private final Map<ApiArea, ApiMetrics.Reading> before = new EnumMap<>(ApiArea.class);
    private double gcMsBefore;
    private long gcCountBefore, sampledAt;
    private Thread sampler;

    public SystemMonitor(MeterRegistry registry, ApiMetrics metrics, AiEngine ai, Clock clock) {
        this.registry = registry;
        this.metrics = metrics;
        this.ai = ai;
        this.clock = clock;
        baseline();
    }

    /** 첫 칸이 견줄 앞의 값. CPU는 읽은 때부터 다시 재므로 한 번 읽어 버리고, GC와 요청은 지금까지의 합을 적어 둔다. 앱이 다 켜진 뒤 한 번 더 불러 첫 칸에 켜는 동안의 것이 들지 않게 한다 */
    private synchronized void baseline() {
        percent("process.cpu.usage");
        percent("system.cpu.usage");
        for (ApiArea a : ApiArea.values()) before.put(a, metrics.read(a));
        gcMsBefore = gcMs();
        gcCountBefore = gcCount();
        sampledAt = System.nanoTime();
    }

    private double gcMs() { return registry.find("jvm.gc.pause").timers().stream().mapToDouble(t -> t.totalTime(TimeUnit.MILLISECONDS)).sum(); }

    private long gcCount() { return registry.find("jvm.gc.pause").timers().stream().mapToLong(Timer::count).sum(); }

    @EventListener(ApplicationReadyEvent.class)
    void ready() {
        sampler = Thread.ofPlatform().daemon().name("ops-sampler").start(() -> {
            baseline();
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    Thread.sleep(EVERY);
                    sample();
                } catch (InterruptedException e) {
                    return;
                } catch (RuntimeException e) {
                    log.warn("시스템 지표를 재지 못함: {}", e.getClass().getSimpleName());
                }
            }
        });
    }

    @Override
    public void destroy() {
        if (sampler != null) sampler.interrupt();
    }

    synchronized Point sample() {
        long now = System.nanoTime();
        Map<ApiArea, Api> api = new EnumMap<>(ApiArea.class);
        for (ApiArea a : ApiArea.values()) {
            ApiMetrics.Reading n = metrics.read(a), b = before.put(a, n);
            api.put(a, new Api(n.requests() - b.requests(), n.clientErrors() - b.clientErrors(), n.serverErrors() - b.serverErrors(), n.p50(), n.p95(), n.p99()));
        }
        double gcMs = gcMs();
        long gcCount = gcCount();
        boolean gcKnown = !registry.find("jvm.gc.max.data.size").gauges().isEmpty();   // 아직 GC가 없던 것(0)과 잴 수 없는 것(null)을 가른다
        Point p = new Point(LocalDateTime.now(clock), (now - sampledAt) / 1e9, percent("process.cpu.usage"), percent("system.cpu.usage"),
                megabytes("jvm.memory.used"), gcKnown ? gcCount - gcCountBefore : null, gcKnown ? round(gcMs - gcMsBefore) : null, integer("jvm.threads.live"),
                integer("hikaricp.connections.active"), integer("hikaricp.connections.idle"), integer("hikaricp.connections.pending"), ai.load(), api);
        gcMsBefore = gcMs;
        gcCountBefore = gcCount;
        sampledAt = now;
        points.addLast(p);
        if (points.size() > KEEP) points.removeFirst();
        return p;
    }

    synchronized List<Point> points() { return List.copyOf(points); }

    /** @param points 새로 볼 때는 전부, 이어 볼 때는 마지막 몇 칸 */
    Map<String, Object> view(int points) {
        List<Point> all = points();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("startedAt", LocalDateTime.now(clock).minus(Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime())).withNano(0));
        LocalDateTime now = LocalDateTime.now(clock);
        m.put("respondedAt", now);   // 화면이 물어본 때. 값을 잰 때는 now.at이고 둘은 다르다
        m.put("collecting", !all.isEmpty() && Duration.between(all.getLast().at(), now).compareTo(EVERY.multipliedBy(3)) <= 0);   // 거짓이면 재는 일이 멈췄고 now는 옛 값이다
        m.put("everySeconds", EVERY.toSeconds());
        m.put("windowSeconds", ApiMetrics.WINDOW.toSeconds());
        m.put("now", all.isEmpty() ? null : all.getLast());
        m.put("points", all.subList(Math.max(0, all.size() - points), all.size()));
        m.put("heapMaxMb", megabytes("jvm.memory.max"));
        m.put("cpuCount", Runtime.getRuntime().availableProcessors());
        Map<String, Object> db = new LinkedHashMap<>();
        db.put("max", integer("hikaricp.connections.max"));
        db.put("timeouts", counter("hikaricp.connections.timeout"));
        db.put("acquireAvgMs", mean("hikaricp.connections.acquire"));
        db.put("acquireMaxMs", max("hikaricp.connections.acquire"));
        db.put("usageAvgMs", mean("hikaricp.connections.usage"));
        m.put("db", db);
        Map<ApiArea, ApiMetrics.Reading> total = new EnumMap<>(ApiArea.class);
        for (ApiArea a : ApiArea.values()) total.put(a, metrics.read(a));
        m.put("sinceStart", total);
        m.put("slowest", slowest());
        return m;
    }

    private record Uri(String method, String uri) {}

    /** 서버를 켠 뒤 평균이 긴 주소 틀. 실제 주소가 아니라 /api/orders/{orderNo} 같은 틀이다 */
    private List<Map<String, Object>> slowest() {
        Map<Uri, List<Timer>> byUri = new LinkedHashMap<>();
        for (Timer t : registry.find("http.server.requests").timers()) {
            String uri = t.getId().getTag("uri");
            if (ApiArea.of(uri) == null || ApiArea.of(uri) == ApiArea.OPS) continue;
            byUri.computeIfAbsent(new Uri(t.getId().getTag("method"), uri), k -> new ArrayList<>()).add(t);
        }
        return byUri.entrySet().stream().map(e -> {
            long n = e.getValue().stream().mapToLong(Timer::count).sum();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("area", ApiArea.of(e.getKey().uri()));
            m.put("method", e.getKey().method());
            m.put("uri", e.getKey().uri());
            m.put("requests", n);
            m.put("serverErrors", e.getValue().stream().filter(t -> "SERVER_ERROR".equals(t.getId().getTag("outcome"))).mapToLong(Timer::count).sum());
            m.put("avgMs", n == 0 ? 0 : round(e.getValue().stream().mapToDouble(t -> t.totalTime(TimeUnit.MILLISECONDS)).sum() / n));
            double max = e.getValue().stream().mapToDouble(t -> t.max(TimeUnit.MILLISECONDS)).max().orElse(0);
            m.put("recentMaxMs", max == 0 ? null : round(max));   // 시간이 지나면 0으로 돌아간다. 0ms가 아니라 최근 요청이 없는 것이다
            return m;
        }).filter(m -> (long) m.get("requests") > 0).sorted(Comparator.comparingDouble((Map<String, Object> m) -> ((Number) m.get("avgMs")).doubleValue()).reversed()).limit(TOP).toList();
    }

    /** 한 번만 읽는다. CPU 값은 직전에 읽은 뒤부터의 비율이라 이어서 또 읽으면 0이나 엉뚱한 값이 나온다. 읽는 곳도 여기 하나여야 한다: 지표를 밖으로 내보내면(Prometheus) 둘이 서로의 값을 망친다 */
    private Double gauge(String name) {
        Gauge g = registry.find(name).gauge();
        double v = g == null ? Double.NaN : g.value();
        return Double.isNaN(v) || v < 0 ? null : v;
    }

    private Integer integer(String name) {
        Double v = gauge(name);
        return v == null ? null : v.intValue();
    }

    private Double percent(String name) {
        Double v = gauge(name);
        return v == null ? null : round(v * 100);
    }

    /** Heap만. 상한을 알 수 없는 영역은 뺀다 */
    private Long megabytes(String name) {
        double sum = registry.find(name).tag("area", "heap").gauges().stream().mapToDouble(Gauge::value).filter(v -> v > 0).sum();
        return sum == 0 ? null : (long) (sum / 1024 / 1024);   // 남은 것이 없으면 0MB가 아니라 모르는 것이다
    }

    private Double mean(String name) {
        Timer t = registry.find(name).timer();
        return t == null || t.count() == 0 ? null : round(t.mean(TimeUnit.MILLISECONDS));
    }

    private Double max(String name) {
        Timer t = registry.find(name).timer();
        double max = t == null ? 0 : t.max(TimeUnit.MILLISECONDS);
        return max == 0 ? null : round(max);   // 최근 것이 없으면 0으로 돌아간다
    }

    private Long counter(String name) {
        for (Meter m : registry.find(name).meters()) return (long) m.measure().iterator().next().getValue();
        return null;
    }

    private static double round(double v) { return Math.round(v * 10) / 10.0; }
}
