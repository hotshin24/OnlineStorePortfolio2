package com.shop.ops;

import com.shop.ai.run.AiEngine;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 추적 번호와 구역별 지표 (구현 IM-1050~IM-1052). DB 없이 돈다 */
class RequestTraceFilterTest {

    final ApiMetrics metrics = new ApiMetrics(new SimpleMeterRegistry());
    final RequestTraceFilter filter = new RequestTraceFilter(metrics);

    private MockHttpServletResponse send(String path, int status) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", path);
        req.addHeader(RequestTraceFilter.HEADER, "from-outside");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, (a, b) -> ((MockHttpServletResponse) b).setStatus(status));
        return res;
    }

    @Test
    @DisplayName("추적 번호는 서버가 만들고 바깥에서 온 값은 쓰지 않는다. 처리하는 동안만 로그에 붙는다")
    void traceId() throws Exception {
        AtomicReference<String> inLog = new AtomicReference<>();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/categories");
        req.addHeader(RequestTraceFilter.HEADER, "from-outside\nfake log line");
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, (a, b) -> inLog.set(MDC.get("traceId")));
        assertThat(res.getHeader(RequestTraceFilter.HEADER)).matches("[0-9a-f]{16}").isEqualTo(inLog.get());
        assertThat(MDC.get("traceId")).isNull();
        assertThat(send("/api/categories", 200).getHeader(RequestTraceFilter.HEADER)).isNotEqualTo(inLog.get());
    }

    @Test
    @DisplayName("구역: 일반 업무와 AI를 나누고, 관제 자신은 따로, API가 아닌 주소는 세지 않는다")
    void areas() {
        assertThat(ApiArea.of("/api/members/orders")).isEqualTo(ApiArea.CUSTOMER);
        assertThat(ApiArea.of("/api/members/ai/runs")).isEqualTo(ApiArea.AI);
        assertThat(ApiArea.of("/api/admin/ai/runs/abc")).isEqualTo(ApiArea.AI);
        assertThat(ApiArea.of("/api/admin/aisle")).isEqualTo(ApiArea.ADMIN);
        assertThat(ApiArea.of("/api/admin/orders")).isEqualTo(ApiArea.ADMIN);
        assertThat(ApiArea.of("/api/admin/ops/system")).isEqualTo(ApiArea.OPS);
        assertThat(ApiArea.of("/api/pg/webhooks/TOSS")).isEqualTo(ApiArea.WEBHOOK);
        assertThat(ApiArea.of("/media/a.webp")).isNull();
        assertThat(ApiArea.of("UNKNOWN")).isNull();
    }

    @Test
    @DisplayName("보낸 수, 오류 수가 그대로 세어지고, 처리하지 못한 예외는 500으로 센다. 요청이 없는 구역의 응답 시간은 0이 아니라 null")
    void counts() throws Exception {
        for (int i = 0; i < 7; i++) send("/api/products", 200);
        for (int i = 0; i < 2; i++) send("/api/members/me", 401);
        send("/api/products", 503);
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest("GET", "/api/products"), new MockHttpServletResponse(), (a, b) -> { throw new IllegalStateException("x"); }))
                .isInstanceOf(IllegalStateException.class);
        send("/media/a.webp", 200);
        ApiMetrics.Reading r = metrics.read(ApiArea.CUSTOMER);
        assertThat(r.requests()).isEqualTo(11);
        assertThat(r.clientErrors()).isEqualTo(2);
        assertThat(r.serverErrors()).isEqualTo(2);
        ApiMetrics.Reading none = metrics.read(ApiArea.AI);
        assertThat(none.requests()).isZero();
        assertThat(none.p95()).isNull();
    }

    @Test
    @DisplayName("백분위: 90번은 10ms, 10번은 1초면 p50은 10ms 근처, p95와 p99는 1초 근처")
    void percentiles() {
        for (int i = 0; i < 90; i++) metrics.record(ApiArea.ADMIN, 200, 10_000_000L);
        for (int i = 0; i < 10; i++) metrics.record(ApiArea.ADMIN, 200, 1_000_000_000L);
        ApiMetrics.Reading r = metrics.read(ApiArea.ADMIN);
        assertThat(r.p50()).isBetween(9.0, 11.0);
        assertThat(r.p95()).isBetween(950.0, 1050.0);
        assertThat(r.p99()).isBetween(950.0, 1050.0);
    }

    @Test
    @DisplayName("흐름은 칸마다 늘어난 수만 담고 180칸을 넘지 않는다. 없는 지표는 null")
    void sampler() throws Exception {
        AiEngine ai = mock(AiEngine.class);
        when(ai.load()).thenReturn(new AiEngine.Load(1, 2, 0));
        SystemMonitor m = new SystemMonitor(new SimpleMeterRegistry(), metrics, ai, Clock.systemDefaultZone());
        send("/api/products", 200);
        send("/api/products", 200);
        assertThat(m.sample().api().get(ApiArea.CUSTOMER).requests()).isEqualTo(2);
        SystemMonitor.Point p = m.sample();
        assertThat(p.api().get(ApiArea.CUSTOMER).requests()).isZero();
        assertThat(p.dbActive()).isNull();
        assertThat(p.heapUsedMb()).isNull();
        assertThat(p.ai().modelCalls()).isEqualTo(2);
        for (int i = 0; i < 200; i++) m.sample();
        assertThat(m.points()).hasSize(SystemMonitor.KEEP);
    }

    @Test
    @DisplayName("CPU는 한 칸에 한 번만 읽는다 (이어서 또 읽으면 0이 나오는 값). 최근 요청이 없는 주소의 가장 긴 시간은 0이 아니라 null")
    void cpuReadOnce() {
        AiEngine ai = mock(AiEngine.class);
        when(ai.load()).thenReturn(new AiEngine.Load(0, 0, 0));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        java.util.concurrent.atomic.AtomicInteger reads = new java.util.concurrent.atomic.AtomicInteger();
        for (String name : List.of("system.cpu.usage", "process.cpu.usage")) io.micrometer.core.instrument.Gauge.builder(name, () -> reads.incrementAndGet() > 4 ? 0 : 0.97).register(registry);
        io.micrometer.core.instrument.Timer.builder("http.server.requests").tag("uri", "/api/products").tag("method", "GET").register(registry).record(java.time.Duration.ZERO);
        SystemMonitor m = new SystemMonitor(registry, metrics, ai, Clock.systemDefaultZone());
        SystemMonitor.Point p = m.sample();
        assertThat(reads.get()).as("켤 때 한 번씩 버리고, 칸마다 한 번씩").isEqualTo(4);
        assertThat(p.systemCpuPct()).isEqualTo(97.0);
        assertThat(p.processCpuPct()).isEqualTo(97.0);
        assertThat(((List<java.util.Map<String, Object>>) m.view(0).get("slowest")).getFirst()).containsEntry("recentMaxMs", null);
    }

    @Test
    @DisplayName("첫 칸에 켜는 동안의 GC가 들지 않는다. 상한을 모르는 Heap은 0MB가 아니라 null, 최근에 얻은 연결이 없으면 가장 긴 시간도 null")
    void unknownIsNotZero() {
        AiEngine ai = mock(AiEngine.class);
        when(ai.load()).thenReturn(new AiEngine.Load(0, 0, 0));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        io.micrometer.core.instrument.Timer gc = io.micrometer.core.instrument.Timer.builder("jvm.gc.pause").register(registry);
        gc.record(java.time.Duration.ofMillis(300));
        io.micrometer.core.instrument.Gauge.builder("jvm.gc.max.data.size", () -> 1).register(registry);
        for (String pool : List.of("old", "eden")) io.micrometer.core.instrument.Gauge.builder("jvm.memory.max", () -> -1).tag("area", "heap").tag("id", pool).register(registry);
        io.micrometer.core.instrument.Timer.builder("hikaricp.connections.acquire").register(registry).record(java.time.Duration.ZERO);
        SystemMonitor m = new SystemMonitor(registry, metrics, ai, Clock.systemDefaultZone());
        assertThat(m.sample().gcCount()).isZero();
        gc.record(java.time.Duration.ofMillis(20));
        SystemMonitor.Point p = m.sample();
        assertThat(p.gcCount()).isEqualTo(1);
        assertThat(p.gcMs()).isEqualTo(20.0);
        assertThat(m.view(0)).containsEntry("heapMaxMb", null);
        assertThat((java.util.Map<String, Object>) m.view(0).get("db")).containsEntry("acquireMaxMs", null);
    }
}
