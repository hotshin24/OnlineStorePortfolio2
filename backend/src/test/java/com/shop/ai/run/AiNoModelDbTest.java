package com.shop.ai.run;

import com.shop.ShopApplication;
import com.shop.TestcontainersConfiguration;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 모델에 닿을 수 없는 때 (14번의 독립 확인, 2026-12-26). 실제 업체 클라이언트를 이 컴퓨터 안의 가짜 업체에 붙인다. 밖으로 나가는 호출은 없다.
 * PRODUCT_FINDER만 사용 시작한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiNoModelDbTest.Config.class})
@ExtendWith(OutputCaptureExtension.class)
class AiNoModelDbTest {

    /** 테스트 데이터의 로그인 기기가 살아 있는 때 */
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary
        Clock fixedClock() { return Clock.fixed(java.time.OffsetDateTime.parse("2026-12-06T12:00:00+09:00").toInstant(), java.time.ZoneId.of("Asia/Seoul")); }
    }

    static final String KEY = "sk-stub-ZZKEYMARKZZ", FINDER = "PRODUCT_FINDER", MARK = "zebraquestionmark";
    static final HttpServer VENDOR;
    static volatile int status = 401;
    static volatile long delayMs;
    static volatile CountDownLatch hold;
    static final Queue<String> BODIES = new ConcurrentLinkedQueue<>();

    static {
        try {
            VENDOR = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            VENDOR.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            VENDOR.createContext("/", x -> {
                BODIES.add(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                int s = status;
                try {
                    if (s == -1) hold.await(90, TimeUnit.SECONDS);
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) { return; }
                if (s <= 0) { x.close(); return; }
                String body = s == 200 ? "{\"id\":\"m1\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-haiku-5-5\",\"content\":[{\"type\":\"text\",\"text\":\"{\\\"text\\\":\\\"Tell me what you are looking for.\\\"}\"}],\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"usage\":{\"input_tokens\":900,\"output_tokens\":20,\"cache_read_input_tokens\":0,\"cache_creation_input_tokens\":0}}"
                        : "{\"type\":\"error\",\"error\":{\"type\":\"" + (s == 401 ? "authentication_error" : "api_error") + "\",\"message\":\"echo " + KEY + " " + MARK + "\"}}";
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                x.getResponseHeaders().add("content-type", "application/json");
                x.sendResponseHeaders(s, b.length);
                x.getResponseBody().write(b);
                x.close();
            });
            VENDOR.start();
        } catch (java.io.IOException e) { throw new ExceptionInInitializerError(e); }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("shop.ai.model.mode", () -> "ANTHROPIC");
        r.add("shop.ai.model.paid-enabled", () -> "true");
        r.add("shop.ai.model.api-key", () -> KEY);
        r.add("shop.ai.model.base-url", () -> "http://127.0.0.1:" + VENDOR.getAddress().getPort());
        r.add("shop.ai.customer-open", () -> "true");
    }

    @AfterAll
    static void stopVendor() { VENDOR.stop(0); }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired JwtProperties jwt;
    @Autowired ConfigurableApplicationContext context;
    private AiSubject me;

    @BeforeEach
    void setUp() {
        jdbc.update("DELETE FROM SYS_AI_TOOL_CALL"); jdbc.update("DELETE FROM SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL"); jdbc.update("DELETE FROM SYS_AI_MODEL_CALL"); jdbc.update("DELETE FROM SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL"); jdbc.update("DELETE FROM SYS_AI_RUN");
        jdbc.update("DELETE FROM SYS_AI_CONVERSATION");
        AiSubject root = new AiSubject.Admin(1, 1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED") && v.aiAgentCd.equals(FINDER)) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        me = new AiSubject.Member(1, jdbc.queryForObject("SELECT MIN(PARENT_DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL", Long.class));
        BODIES.clear();
        delayMs = 0;
        hold = new CountDownLatch(1);
    }

    @AfterEach
    void free() { hold.countDown(); }

    private static <T> T as(AiSubject s, java.util.concurrent.Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) { return work.call(); }
        catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private String ask() { return (String) as(me, () -> runs.accept(me, SalesChannel.PC, UUID.randomUUID().toString(), new AiRunService.Start(FINDER, null, "A warm wool coat " + MARK, null))).run().get("runNo"); }

    private Map<String, Object> done(String no) throws Exception {
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(80); System.nanoTime() < end; Thread.sleep(50)) if (runs.get(me, no).get("finishedAt") != null) return runs.get(me, no);
        throw new AssertionError("80초 안에 끝나지 않음");
    }

    private BigDecimal cost() { return jdbc.queryForObject("SELECT COALESCE(SUM(COST_AMT), 0) FROM SYS_AI_MODEL_CALL", BigDecimal.class); }

    private String record(String name, Map<String, Object> r, long ms) {
        String s = "NOMODEL " + name + " | " + r.get("status") + " " + r.get("failure") + " | " + ms + "ms | 업체가 받은 요청 " + BODIES.size() + " 고객의 글 든 것 " + BODIES.stream().filter(b -> b.contains(MARK)).count()
                + " | 호출 비용 " + cost() + " 실행 비용 " + jdbc.queryForObject("SELECT SUM(ACTUAL_COST_AMT) FROM SYS_AI_RUN", BigDecimal.class) + " | " + jdbc.queryForList("SELECT CONCAT(MODEL_CALL_STATUS_CD, ':', FAILURE_REASON_CD, ':', USAGE_VERIFIED_YN) FROM SYS_AI_MODEL_CALL", String.class);
        System.out.println(s);
        return s;
    }

    @Test
    @DisplayName("거절(401, 400), 서버 오류(500), 끊김, 늦음: 고객에게는 실패로 끝나고 업체의 오류 글은 나가지 않는다. 거절은 비용 0, 끊김과 서버 오류는 최악의 값으로 남는다. 로그에 키와 고객의 글이 없다")
    void refusedAndBroken(CapturedOutput out) throws Exception {
        for (int s : new int[]{401, 400, 500, 0}) {
            setUp();
            status = s;
            long t = System.nanoTime();
            Map<String, Object> r = done(ask());
            record(s == 0 ? "끊김" : "" + s, r, (System.nanoTime() - t) / 1_000_000);
            assertThat(r).as("" + s).containsEntry("status", "FAILED");
            assertThat(r.get("failure").toString()).doesNotContain("echo").doesNotContain(KEY);
            if (s == 401 || s == 400) assertThat(cost()).as("" + s).isEqualByComparingTo("0"); else assertThat(cost()).as("" + s).isPositive();
        }
        setUp();
        status = 200;
        delayMs = 6_000;
        long t = System.nanoTime();
        record("6초 늦은 답", done(ask()), (System.nanoTime() - t) / 1_000_000);
        assertThat(out.getAll()).doesNotContain(KEY).doesNotContain("ZZKEYMARKZZ").doesNotContain(MARK);
    }

    @Test
    @DisplayName("응답 없음: 정한 시간에 끊고 실패로 끝난다. 그동안 상품 목록, 장바구니의 상품, 상세, 주문 금액, 주문이 그대로 된다")
    void silentWhileShopping(CapturedOutput out) throws Exception {
        status = -1;
        long orders = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class), t = System.nanoTime();
        String no = ask();
        while (BODIES.isEmpty()) Thread.sleep(20);
        String token = "Bearer " + new JwtService(jwt, Clock.systemUTC()).issue(TokenAudience.MEMBER, 1L).value();
        StringBuilder shop = new StringBuilder();
        for (String path : List.of("/api/products?size=20", "/api/products/MW26FWCT001", "/api/products/skus?ids=1,6", "/api/categories", "/api/members/orders")) {
            long s = System.nanoTime();
            int code = mvc.perform(get(path).header(SalesChannel.HEADER, "PC").header("Authorization", token)).andReturn().getResponse().getStatus();
            shop.append(path).append(' ').append(code).append(' ').append((System.nanoTime() - s) / 1_000_000).append("ms, ");
            assertThat(code).as(path).isEqualTo(200);
        }
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var address = new com.shop.order.service.OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", "PASSWORD", "#1234", null, "1168010100");
        var line = List.of(new com.shop.order.service.OrderCreateRequest.Line(1L, 1));
        long amount = 1;
        for (String path : List.of("/api/members/orders/quote", "/api/members/orders")) {
            long s = System.nanoTime();
            var res = mvc.perform(post(path).header(SalesChannel.HEADER, "PC").header("Authorization", token).header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(new com.shop.order.service.OrderCreateRequest("CART", null, line, amount, address, "2026-12-01")))).andReturn().getResponse();
            shop.append(path).append(' ').append(res.getStatus()).append(' ').append((System.nanoTime() - s) / 1_000_000).append("ms, ");
            assertThat(res.getStatus()).as(path + " " + res.getContentAsString()).isIn(200, 201);
            amount = json.readTree(res.getContentAsString()).path("paymentAmt").asLong();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class)).isEqualTo(orders + 1);
        assertThat(runs.get(me, no).get("finishedAt")).as("모델은 아직 답하지 않음").isNull();
        Map<String, Object> r = done(no);
        System.out.println("NOMODEL 응답 없는 동안의 쇼핑 | " + shop + "주문 1건 늘어남");
        record("응답 없음", r, (System.nanoTime() - t) / 1_000_000);
        assertThat(r).containsEntry("status", "FAILED");
        assertThat(cost()).isPositive();
        assertThat(out.getAll()).doesNotContain(KEY).doesNotContain(MARK);
    }

    @Test
    @DisplayName("끄기: 관리자가 회원의 하루 횟수를 0으로 저장하면 서버를 다시 켜지 않아도 바로 거절한다. 도우미 목록에는 그대로 남는다")
    void liveSwitch(@Autowired com.shop.common.code.CodeCache codes) {
        String old = jdbc.queryForObject("SELECT ATTR1_VAL FROM SYS_CODE WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='MEMBER_DAILY_RUN_LIMIT'", String.class);
        try {
            jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL='0', UPDATED_AT=NOW(6) WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='MEMBER_DAILY_RUN_LIMIT'");
            codes.reload();
            ErrorCode c = catchThrowableOfType(BusinessException.class, this::ask).code();
            System.out.println("NOMODEL 하루 횟수 0 | " + c + " | 목록 " + as(me, () -> runs.agents(me)) + " | 업체가 받은 요청 " + BODIES.size());
            assertThat(c).isEqualTo(ErrorCode.AI_LIMITED);
            assertThat(BODIES).isEmpty();
        } finally {
            jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL=? WHERE CODE_GROUP_CD='AI_POLICY' AND CODE_CD='MEMBER_DAILY_RUN_LIMIT'", old);
            codes.reload();
        }
    }

    @Test
    @DisplayName("서버 켜기: 실제 모델로 켜고 키가 없거나 유료 스위치가 꺼져 있으면 서버 전체가 뜨지 않는다. 꺼 두면(OFF) 뜨고 도우미가 없으며 접수를 거절한다")
    void boot(CapturedOutput out) {
        for (String[] x : new String[][]{{"ANTHROPIC", "true", ""}, {"ANTHROPIC", "false", KEY}, {"OFF", "false", ""}}) {
            Throwable e = catchThrowable(() -> {
                try (ConfigurableApplicationContext c = new SpringApplicationBuilder(ShopApplication.class).web(WebApplicationType.SERVLET).run(
                        "--spring.datasource.url=" + jdbc.execute((java.sql.Connection k) -> k.getMetaData().getURL()), "--spring.datasource.username=" + user(), "--spring.datasource.password=" + password(), "--spring.flyway.enabled=false",
                        "--server.port=0", "--shop.batch.scheduling.enabled=false", "--shop.ai.model.mode=" + x[0], "--shop.ai.model.paid-enabled=" + x[1], "--shop.ai.model.api-key=" + x[2], "--shop.ai.customer-open=true")) {
                    AiRunService s = c.getBean(AiRunService.class);
                    ErrorCode code = catchThrowableOfType(BusinessException.class, () -> as(me, () -> s.accept(me, SalesChannel.PC, "k-off-1", new AiRunService.Start(FINDER, null, "coat", null)))).code();
                    System.out.println("NOMODEL 켜기 " + x[0] + " | 뜸 | 도우미 " + as(me, () -> s.agents(me)) + " | 접수 " + code);
                }
            });
            Throwable root = e;
            while (root != null && root.getCause() != null) root = root.getCause();
            System.out.println("NOMODEL 켜기 " + x[0] + " 유료 " + x[1] + " 키 " + (x[2].isEmpty() ? "없음" : "있음") + " | " + (e == null ? "뜸" : "안 뜸: " + root.getMessage()));
            assertThat(e == null).as(x[0]).isEqualTo(x[0].equals("OFF"));
        }
        assertThat(out.getAll()).doesNotContain(KEY);
    }

    private String user() { return ((com.zaxxer.hikari.HikariDataSource) unwrap()).getUsername(); }

    private String password() { return ((com.zaxxer.hikari.HikariDataSource) unwrap()).getPassword(); }

    private Object unwrap() { try { return jdbc.getDataSource().unwrap(com.zaxxer.hikari.HikariDataSource.class); } catch (java.sql.SQLException e) { throw new IllegalStateException(e); } }
}
