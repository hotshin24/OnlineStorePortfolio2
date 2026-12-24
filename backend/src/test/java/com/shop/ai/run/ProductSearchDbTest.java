package com.shop.ai.run;

import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.run.AiRunService.Choice;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.search.ProductSearchDesk;
import com.shop.ai.search.ProductSearchDesk.Request;
import com.shop.ai.search.ProductSearchDesk.Response;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 상품 찾기의 대화와 더 보기·정렬·단추 (AI-104~AI-110). 실제 DB와 가짜 모델 */
@org.springframework.boot.test.context.SpringBootTest
@org.springframework.test.context.ActiveProfiles("testdata")
@org.springframework.context.annotation.Import({com.shop.TestcontainersConfiguration.class, ProductSearchDbTest.Config.class})
class ProductSearchDbTest {

    private static final String AGENT = "PRODUCT_FINDER";

    static class MovingClock extends Clock {
        volatile Instant now = LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary MovingClock movingClock() { return new MovingClock(); }
        @org.springframework.context.annotation.Bean FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired ProductSearchDesk desk;
    @Autowired FakeAiModelClient model;
    @Autowired MovingClock clock;
    @Autowired JdbcTemplate jdbc;

    private AiSubject.Member me;

    @BeforeEach
    void setUp() {
        clock.now = LocalDateTime.of(2026, 12, 6, 12, 0).atZone(clock.getZone()).toInstant();
        as(new AiSubject.Admin(1, 1), () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        me = new AiSubject.Member(1, jdbc.queryForObject("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class));
    }

    @AfterEach
    void clean() {
        waitUntil(() -> engine.load().runs() == 0);
        model.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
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

    private static void waitUntil(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }

    private int keys;

    private Map<String, Object> ask(String conv, String question, String token, Choice choice) {
        String key = "key-ps-" + System.identityHashCode(this) + "-" + keys++;
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, key, new Start(AGENT, conv, question, null, null, token, choice, null))).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        waitUntil(() -> engine.load().runs() == 0);
        Map<String, Object> r = runs.get(me, no);
        assertThat(r).containsEntry("status", "SUCCEEDED");
        return r;
    }

    private void willFind(Map<String, Object> args, String reply) {
        model.thenTools(AGENT, new ToolCall("t", "find_products", args));
        model.thenText(AGENT, reply);
    }

    private static String pick(String... nos) { return "{\"text\":\"Here you go\",\"products\":[" + String.join(",", java.util.Arrays.stream(nos).map(n -> "{\"styleNo\":\"" + n + "\",\"why\":\"\"}").toList()) + "]}"; }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> search(Map<String, Object> run) { return (Map<String, Object>) ((Map<String, Object>) run.get("answer")).get("search"); }

    private Response desk(Request q) { return desk.search(me, SalesChannel.PC, q); }

    private static Request act(Object token, String action, String kind, String value, String sort) { return new Request((String) token, null, action, kind, value, sort); }

    private static List<Object> nos(Response r) { return r.products().stream().map(p -> p.get("styleNo")).toList(); }

    private ErrorCode refused(AiSubject.Member who, Request q) { return catchThrowableOfType(BusinessException.class, () -> desk.search(who, SalesChannel.PC, q)).code(); }

    private int rows() { return List.of("SYS_AI_CONVERSATION", "SYS_AI_RUN", "SYS_AI_MODEL_CALL", "SYS_AI_TOOL_CALL").stream().mapToInt(t -> jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Integer.class)).sum(); }

    @Test
    @DisplayName("답 → 정렬 → 더 보기: 모델을 부르지 않고 저장하지 않으며, 본 상품은 더 보기에서만 빠지고 바뀐 판매 상태가 바로 보인다")
    void moreAndSort() {
        willFind(Map.of(), "{\"text\":\"Hi\"}");
        Map<String, Object> r = ask(null, "Show me everything", null, null);
        int total = (Integer) search(r).get("totalCount");
        assertThat(total).isGreaterThanOrEqualTo(2);
        int before = rows(), calls = model.requests().size();
        Response cheap = desk(act(search(r).get("stateToken"), "SORT", null, null, "PRICE_ASC"));
        assertThat(cheap.products()).hasSize(Math.min(4, total));
        List<BigDecimal> prices = cheap.products().stream().map(p -> new BigDecimal(p.get("salePriceAmt").toString())).toList();
        assertThat(prices).isSorted();
        assertThat(cheap.search()).containsEntry("totalCount", total).containsEntry("remainingCount", total - cheap.products().size());
        Response more = desk(act(cheap.search().get("stateToken"), "MORE", null, null, null));
        assertThat(nos(more)).doesNotContainAnyElementsOf(nos(cheap));
        assertThat(more.search()).containsEntry("totalCount", total);
        assertThat(nos(desk(act(more.search().get("stateToken"), "SORT", null, null, "PRICE_ASC")))).as("정렬은 본 상품도").isEqualTo(nos(cheap));

        String gone = (String) nos(cheap).getFirst();
        jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD='SUSPENDED' WHERE STYLE_NO=?", gone);
        try {
            Response again = desk(act(search(r).get("stateToken"), "SORT", null, null, "PRICE_ASC"));
            assertThat(nos(again)).doesNotContain(gone);
            assertThat(again.search()).containsEntry("totalCount", total - 1);
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET SALE_STATUS_CD='ON_SALE' WHERE STYLE_NO=?", gone);
        }
        assertThat(rows()).as("아무것도 저장하지 않음").isEqualTo(before);
        assertThat(model.requests()).hasSize(calls);
    }

    @Test
    @DisplayName("대화: 여섯 번째 질문까지 조건, 본 상품, 뺀 상품이 이어지고 모델에는 앞 대화 3개만 간다. 30분이 지나면 새로 시작한다")
    void keepsState() {
        willFind(Map.of("maxPrice", 90_000_000), "{\"text\":\"Hi\"}");
        Map<String, Object> r = ask(null, "Up to ₩90,000,000", null, null);
        String conv = (String) r.get("conversationNo"), first = (String) nos(desk(act(search(r).get("stateToken"), "MORE", null, null, null))).getFirst();
        willFind(Map.of("exclude", first), "{\"text\":\"Ok\"}");
        r = ask(conv, "Not that one", null, null);
        for (int i = 0; i < 4; i++) {
            willFind(Map.of(), "{\"text\":\"Ok\"}");
            r = ask(conv, "And now?", null, null);
        }
        assertThat(search(r).get("conditions").toString()).contains("MAX_PRICE").contains("90000000");
        assertThat(search(r).get("excluded")).isEqualTo(List.of(first));
        String asked = model.requests().getLast().messages().toString();
        assertThat(asked).contains("MAX_PRICE=90000000", "Not wanted: " + first).doesNotContain("Up to ₩90,000,000");
        clock.now = clock.now.plusSeconds(31 * 60);
        assertThat(refused(me, act(search(r).get("stateToken"), "MORE", null, null, null))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
    }

    @Test
    @DisplayName("0건의 단추: 창구로 누르면 그 건수대로 나오고, 조건이 바뀐 뒤나 새로 물은 뒤의 옛 단추와 옛 토큰은 거절한다")
    void buttons() {
        willFind(Map.of("maxPrice", 1), "{\"text\":\"Nothing\"}");
        Map<String, Object> r = ask(null, "Up to 1 won", null, null);
        String conv = (String) r.get("conversationNo"), no = (String) r.get("runNo");
        Object token = search(r).get("stateToken");
        Map<?, ?> choices = (Map<?, ?>) ((Map<?, ?>) r.get("answer")).get("choices");
        Map<?, ?> button = (Map<?, ?>) ((List<?>) choices.get("options")).getFirst();
        Response up = desk(new Request((String) token, new Choice(no, 1), null, null, null, null));
        assertThat(up.search()).containsEntry("totalCount", button.get("count"));
        assertThat(up.products()).isNotEmpty();
        assertThat(refused(me, new Request((String) up.search().get("stateToken"), new Choice(no, 1), null, null, null, null))).as("조건이 바뀐 뒤 같은 단추").isEqualTo(ErrorCode.AI_STATE_CHANGED);
        willFind(Map.of(), "{\"text\":\"Ok\"}");
        Map<String, Object> next = ask(conv, "Thanks. Anything else?", (String) up.search().get("stateToken"), null);
        assertThat(search(next).get("conditions").toString()).as("창구에서 바꾼 조건이 이어진다").contains(button.get("value").toString());
        assertThat(refused(me, act(token, "MORE", null, null, null))).as("옛 답의 토큰").isEqualTo(ErrorCode.AI_STATE_CHANGED);
    }

    @Test
    @DisplayName("남의 토큰, 다른 기기, 고친 토큰, 틀린 값, 1분에 60번을 넘는 요청은 거절한다")
    void refusals() {
        willFind(Map.of(), "{\"text\":\"Hi\"}");
        Object token = search(ask(null, "Hi", null, null)).get("stateToken");
        assertThat(refused(new AiSubject.Member(3, me.deviceId()), act(token, "MORE", null, null, null))).isIn(ErrorCode.AI_STATE_CHANGED, ErrorCode.AI_NOT_ALLOWED);
        assertThat(refused(new AiSubject.Member(1, me.deviceId() + 100_000), act(token, "MORE", null, null, null))).isIn(ErrorCode.AI_STATE_CHANGED, ErrorCode.AI_NOT_ALLOWED);
        assertThat(refused(me, act(token + "x", "MORE", null, null, null))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        for (Request bad : List.of(act(token, null, null, null, null), act(token, "SORT", null, null, "RANDOM"), act(token, "SET", "COLOR", "검정", null), act(token, "SET", "TEXT", "x", null), act(token, "SET", "MAX_PRICE", null, null)))
            assertThat(refused(me, bad)).isEqualTo(ErrorCode.AI_INPUT_INVALID);
        for (int i = 0; i < 60; i++) try { desk(act(token, "MORE", null, null, null)); } catch (BusinessException e) { assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED); }
        assertThat(refused(me, act(token, "MORE", null, null, null))).isEqualTo(ErrorCode.AI_LIMITED);
        clock.now = clock.now.plusSeconds(60);
        assertThat(desk(act(token, "MORE", null, null, null)).products()).isNotEmpty();
    }
}
