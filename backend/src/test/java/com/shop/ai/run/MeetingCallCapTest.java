package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MeetingCallCapTest.Config.class})
class MeetingCallCapTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String OPS = "OPERATIONS_ASSISTANT";

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }

        @Bean
        FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired JdbcTemplate jdbc;

    private final List<CountDownLatch> latches = new ArrayList<>();
    private AiSubject root;

    @BeforeEach
    void setUp() {
        clean();
        root = login(1);
        for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) as(root, () -> { versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
    }

    @AfterEach
    void clean() {
        latches.forEach(CountDownLatch::countDown);
        waitUntil(() -> jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD IN ('ACCEPTED','RUNNING')", Integer.class) == 0);
        model.clear();
        latches.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_ROLE_PERMISSION WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_ROLE WHERE CREATED_BY = 'ai-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER WHERE CREATED_BY = 'ai-test'");
    }

    private AiSubject login(long adminId) {
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", NOW.minusDays(1), adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', 'ai-test')",
                adminId, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1));
        return new AiSubject.Admin(adminId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminId));
    }

    private static <T> T as(AiSubject s, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String no(AiRunService.Accepted a) { return (String) a.run().get("runNo"); }

    private Map<String, Object> done(AiSubject s, String runNo) {
        waitUntil(() -> runs.get(s, runNo).get("finishedAt") != null);
        return runs.get(s, runNo);
    }

    private static void waitUntil(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }


    // 확정 기대값: 부모와 자식 및 재시도를 모두 합쳐 도착 <=12,
    // 도착=DB 모델 행 수, 부모 비용=모델 행 비용 합<=회의 비용 상한.
    private final java.util.concurrent.atomic.AtomicInteger arrivals = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicBoolean twelfthLost = new java.util.concurrent.atomic.AtomicBoolean();
    private static final String[] KIDS = {"SALES_ANALYST","OPERATIONS_ASSISTANT","PRICE_REVIEW","DAILY_CHECK_EXPLAINER"};
    private static final String[] TOOLS = {"sales_stat","stock_search","price_requests","batch_runs"};

    private void enqueue(String agent, String tool, int mode, int local) {
        model.then(agent, q -> {
            int n = arrivals.incrementAndGet();
            if (mode == 3 && n == 12) {
                twelfthLost.set(true);
                throw new com.shop.ai.model.AiModelException(com.shop.ai.model.AiModelException.Kind.CONNECTION);
            }
            if (local == 1 && (agent.equals(KIDS[0]) || agent.equals(KIDS[1])) && mode != 3) {
                var kind = mode == 1 ? com.shop.ai.model.AiModelException.Kind.CONNECTION :
                    agent.equals(KIDS[0]) ? com.shop.ai.model.AiModelException.Kind.RATE_LIMIT : com.shop.ai.model.AiModelException.Kind.SERVER_ERROR;
                throw new com.shop.ai.model.AiModelException(kind, java.time.Duration.ZERO, mode == 2 ? agent.equals(KIDS[0]) ? "429" : "500" : null);
            }
            String text = agent.equals("OPERATIONS_MEETING") ?
                local == 0 ? "{\"scope\":\"ALL\",\"decide\":\"NONE\",\"parts\":[" +
                String.join(",", java.util.Arrays.stream(KIDS).map(k -> "{\"agent\":\""+k+"\",\"question\":\"담당 현황 조회\"}").toList()) + "]}" :
                "{\"order\":[\"SALES_ANALYST\",\"OPERATIONS_ASSISTANT\",\"PRICE_REVIEW\",\"DAILY_CHECK_EXPLAINER\"],\"conflicts\":[]}" : "{\"text\":\"조회 결과 확인\"}";
            var calls = tool == null ? List.<ToolCall>of() : List.of(new ToolCall("c"+local, tool, Map.of()));
            return new com.shop.ai.model.AiModelClient.Reply(text, calls,
                calls.isEmpty() ? com.shop.ai.model.AiModelClient.Stop.END : com.shop.ai.model.AiModelClient.Stop.TOOL_USE,
                new com.shop.ai.model.AiModelClient.Usage(100,100,0,0), "fake-"+n, "fake");
        });
    }

    private void check(int mode) {
        arrivals.set(0); twelfthLost.set(false);
        enqueue("OPERATIONS_MEETING", null, mode, 0);
        enqueue("OPERATIONS_MEETING", null, mode, 2);
        enqueue("OPERATIONS_MEETING", null, mode, 3);
        for (int k=0;k<4;k++) for(int t=0;t<4;t++) enqueue(KIDS[k], t<3 ? TOOLS[k] : null, mode, t);
        String id = no(as(root, () -> runs.accept(root, null, "meeting-cap-"+mode,
            new AiRunService.Start("OPERATIONS_MEETING", null, "모든 담당자의 운영 현황을 조회해 주세요", null))));
        Map<String,Object> result = done(root,id);
        int rows = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL", Integer.class);
        BigDecimal sum = jdbc.queryForObject("SELECT COALESCE(SUM(COST_AMT),0) FROM SYS_AI_MODEL_CALL", BigDecimal.class);
        BigDecimal cost = jdbc.queryForObject("SELECT ACTUAL_COST_AMT FROM SYS_AI_RUN WHERE CHILD_SN=0", BigDecimal.class);
        BigDecimal cap = jdbc.queryForObject("SELECT EXPECTED_COST_AMT FROM SYS_AI_RUN WHERE CHILD_SN=0", BigDecimal.class);
        System.out.println("CALL_CAP case="+mode+" arrivals="+arrivals+" rows="+rows+" parent="+cost+" sum="+sum+" cap="+cap+" twelfthLost="+twelfthLost+" status="+result.get("status")+" failure="+result.get("failureReason"));
        assertThat(arrivals.get()).isLessThanOrEqualTo(12).isEqualTo(rows);
        assertThat(cost).isEqualByComparingTo(sum).isLessThanOrEqualTo(cap);
        if(mode==3) assertThat(twelfthLost.get()).as("12번째 끊김에 실제 도달해야 경계 검증 완료").isTrue();
    }
    @Test void twoDisconnects() { check(1); }
    @Test void rateLimitAndServerError() { check(2); }
    @Test void disconnectAtTwelve() { check(3); }
}
