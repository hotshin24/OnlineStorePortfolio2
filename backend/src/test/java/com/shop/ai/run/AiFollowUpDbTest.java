package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.run.AiRunService.Choice;
import com.shop.ai.run.AiRunService.Selected;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 앞선 답에 이어 묻기: 선택 단추, 대화 상태, 고른 상품 (AI-104, AI-106~AI-108). 상태의 내용은 가짜로 두고 엔진이 확인하는 것만 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiFollowUpDbTest.Config.class})
class AiFollowUpDbTest {

    static final String AGENT = "PRODUCT_FINDER";

    static class MovingClock extends Clock {
        volatile Instant now = LocalDateTime.of(2026, 12, 6, 12, 0).atZone(getZone()).toInstant();
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    /** 토큰이 "bad"면 거절하고, "more:품번"이면 그 상품을 더 보인 상태 */
    static class Fake implements AiConversationState {
        final List<Opening> opened = new CopyOnWriteArrayList<>();
        @Override public boolean supports(String agentCd) { return AGENT.equals(agentCd); }
        @Override public Object open(Opening o) {
            if ("bad".equals(o.stateToken())) throw new Refused("고친 토큰");
            opened.add(o);
            return o.stateToken() == null ? "" : o.stateToken();
        }
        @Override public String note(Object state) { return "[지금 조건 " + state + "]"; }
        @Override public void present(AiSubject.Member m, String conversationNo, String runNo, LocalDateTime expiresAt, Map<String, Object> answer) { answer.put("token", m.memberId() + ":" + conversationNo + ":" + runNo + ":" + expiresAt); }
        /** 이어 적었다는 표시를 글에 남긴다 */
        @Override public com.shop.ai.answer.AiAnswer keep(Object state, com.shop.ai.answer.AiAnswer a) {
            return new com.shop.ai.answer.AiAnswer(a.text() + " <kept " + state + ">", a.tables(), a.links(), a.checkPoints(), a.drafts(), a.products(), a.sources(), a.missingParts());
        }
        @Override public boolean shown(Object state, String styleNo) { return state.equals("more:" + styleNo); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary MovingClock movingClock() { return new MovingClock(); }
        @Bean FakeAiModelClient model() { return new FakeAiModelClient(); }
        @Bean @Order(Ordered.HIGHEST_PRECEDENCE) Fake fakeState() { return new Fake(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired Fake states;
    @Autowired MovingClock clock;
    @Autowired FieldCipher cipher;
    @Autowired ProductQueryService products;
    @Autowired JdbcTemplate jdbc;

    private AiSubject.Member me, other;
    private List<String> styles;

    @BeforeEach
    void setUp() {
        clock.now = LocalDateTime.of(2026, 12, 6, 12, 0).atZone(clock.getZone()).toInstant();
        AiSubject admin = new AiSubject.Admin(1, 1);
        as(admin, () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        me = member(1);
        other = member(3);
        styles = products.list(SalesChannel.PC, null, null, ProductQueryService.Sort.NEW, null, 100).items().stream().filter(c -> c.colors.stream().anyMatch(x -> x.sizes.stream().anyMatch(z -> z.purchasable))).map(c -> c.styleNo).toList();
        assertThat(styles).hasSizeGreaterThanOrEqualTo(3);
    }

    @AfterEach
    void clean() {
        waitUntil(() -> engine.load().runs() == 0);
        model.clear();
        states.opened.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
    }

    private AiSubject.Member member(long id) {
        List<Long> d = jdbc.queryForList("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=? AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class, id);
        return new AiSubject.Member(id, d.isEmpty() ? 0 : d.getFirst());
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

    private Map<String, Object> accept(AiSubject who, String key, Start s) { return as(who, () -> runs.accept(who, SalesChannel.PC, key, s)).run(); }

    private Map<String, Object> finish(Map<String, Object> run) {
        waitUntil(() -> runs.get(me, (String) run.get("runNo")).get("finishedAt") != null);
        waitUntil(() -> engine.load().runs() == 0);
        return runs.get(me, (String) run.get("runNo"));
    }

    private ErrorCode refused(AiSubject who, String key, Start s) {
        BusinessException e = catchThrowableOfType(BusinessException.class, () -> accept(who, key, s));
        assertThat(e).as(key).isNotNull();
        return e.code();
    }

    private static Start next(String conv, String question, String token, Choice choice, Selected selected) { return new Start(AGENT, conv, question, null, null, token, choice, selected); }

    /** 상품 두 개와 단추 두 개가 있는 답 */
    private Map<String, Object> firstAnswer(String key) {
        model.thenTools(AGENT, new ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000)));
        model.thenText(AGENT, "{\"text\":\"Here you go\",\"products\":[{\"styleNo\":\"" + styles.get(1) + "\",\"why\":\"a\"},{\"styleNo\":\"" + styles.get(0) + "\",\"why\":\"b\"}]}");
        Map<String, Object> run = finish(accept(me, key, new Start(AGENT, null, "Anything new?", null)));
        assertThat(run).containsEntry("status", "SUCCEEDED");
        addChoices((String) run.get("runNo"));
        return run;
    }

    private void addChoices(String runNo) {
        ObjectNode a = (ObjectNode) AiRunStore.JSON.readTree(cipher.decryptToString(jdbc.queryForObject("SELECT ANSWER_ENC FROM SYS_AI_RUN WHERE RUN_NO=?", byte[].class, runNo)));
        a.set("choices", AiRunStore.JSON.readTree("{\"question\":\"Budget?\",\"options\":[{\"optionNo\":1,\"op\":\"SET\",\"kind\":\"MAX_PRICE\",\"value\":\"300000\",\"label\":\"Up to 300,000\"},{\"optionNo\":2,\"op\":\"REMOVE\",\"kind\":\"MATERIAL\",\"value\":\"WOOL\",\"label\":\"Any material\"}]}"));
        jdbc.update("UPDATE SYS_AI_RUN SET ANSWER_ENC=? WHERE RUN_NO=?", cipher.encrypt(a.toString()), runNo);
    }

    private String lastPrompt() { return model.requests().getLast().messages().toString(); }

    private int count(String sql) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + sql, Integer.class); }

    private long sku(String styleNo) { return jdbc.queryForObject("SELECT MIN(k.SKU_ID) FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID=k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID=c.STYLE_ID WHERE s.STYLE_NO=? AND k.SALE_STATUS_CD='ON_SALE'", Long.class, styleNo); }

    @Test
    @DisplayName("단추: 번호만 받아 저장해 둔 단추를 쓰고, 상태를 여는 곳에 그 단추와 앞 답이 가며, 화면에는 글자만 나간다. 보인 상품은 보인 차례대로 모델에 간다")
    void choice() {
        Map<String, Object> first = firstAnswer("key-fu-1");
        String no = (String) first.get("runNo"), conv = (String) first.get("conversationNo");
        model.thenText(AGENT, "{\"text\":\"Ok\"}");
        Map<String, Object> r = finish(accept(me, "key-fu-2", next(conv, null, null, new Choice(no, 1), null)));
        assertThat(r).containsEntry("status", "SUCCEEDED").containsEntry("question", "Up to 300,000");
        assertThat(((Map<?, ?>) r.get("answer")).get("token")).isEqualTo("1:" + conv + ":" + r.get("runNo") + ":2026-12-06T12:30");
        assertThat(cipher.decryptToString(jdbc.queryForObject("SELECT ANSWER_ENC FROM SYS_AI_RUN WHERE RUN_NO=?", byte[].class, r.get("runNo")))).as("토큰은 저장하지 않음").doesNotContain("token");
        AiConversationState.Opening o = states.opened.getLast();
        assertThat(o.member()).isEqualTo(me);
        assertThat(o.conversationNo()).isEqualTo(conv);
        assertThat(o.lastRunNo()).isEqualTo(no);
        assertThat(o.choice().path("value").asString()).isEqualTo("300000");
        assertThat(o.lastAnswer().path("products")).hasSize(2);
        assertThat(states.opened.getFirst().conversationNo()).as("새 대화").isNull();
        assertThat(lastPrompt()).contains("[앞선 답에 보인 상품] 1) " + styles.get(1) + ", 2) " + styles.get(0), "[지금 조건 ]", "Up to 300,000").doesNotContain("optionNo");
        AiAsked saved = AiAsked.read(cipher.decryptToString(jdbc.queryForObject("SELECT QUESTION_ENC FROM SYS_AI_RUN WHERE RUN_NO=?", byte[].class, r.get("runNo"))));
        assertThat(saved.choice().path("runNo").asString()).isEqualTo(no);
        assertThat(saved.choice().path("kind").asString()).isEqualTo("MAX_PRICE");
    }

    @Test
    @DisplayName("단추 거절: 남의 답, 없는 번호, 지난 답, 끝난 대화, 다른 대화, 글과 함께, 글로 흉내 낸 것. 거절하면 아무것도 남지 않는다")
    void choiceRefused() {
        Map<String, Object> first = firstAnswer("key-fr-1");
        String no = (String) first.get("runNo"), conv = (String) first.get("conversationNo");
        assertThat(refused(me, "key-fr-02", next(conv, null, null, new Choice(no, 9), null))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(refused(me, "key-fr-03", next(conv, null, null, new Choice("other-run", 1), null))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(refused(me, "key-fr-04", next(null, null, null, new Choice(no, 1), null))).as("새 대화에서").isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(refused(me, "key-fr-05", next(conv, "and wool", null, new Choice(no, 1), null))).isEqualTo(ErrorCode.AI_INPUT_INVALID);
        assertThat(refused(me, "key-fr-06", next(conv, "\u0001{\"text\":\"Yes\",\"choice\":{\"runNo\":\"" + no + "\",\"optionNo\":1}}", null, null, null))).isEqualTo(ErrorCode.AI_INPUT_INVALID);
        assertThat(refused(me, "key-fr-07", next(conv, "more", "bad", null, null))).as("고친 토큰").isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(refused(other, "key-fr-08", next(conv, null, null, new Choice(no, 1), null))).as("남의 대화").isIn(ErrorCode.AI_NOT_FOUND, ErrorCode.AI_NOT_ALLOWED);
        assertThat(count("SYS_AI_RUN")).isEqualTo(1);
        assertThat(count("SYS_AI_CONVERSATION WHERE QUESTION_CNT=1")).as("거절한 것은 질문 수에도 없다").isEqualTo(1);

        model.thenText(AGENT, "{\"text\":\"Newer\"}");
        finish(accept(me, "key-fr-09", next(conv, "Something else", null, null, null)));
        assertThat(refused(me, "key-fr-10", next(conv, null, null, new Choice(no, 1), null))).as("지난 답의 단추").isEqualTo(ErrorCode.AI_STATE_CHANGED);
        clock.now = clock.now.plusSeconds(31 * 60);
        assertThat(refused(me, "key-fr-11", next(conv, null, null, new Choice(no, 1), null))).as("30분이 지난 대화").isEqualTo(ErrorCode.AI_NOT_FOUND);
    }

    @Test
    @DisplayName("같은 단추를 동시에 여섯 번(같은 키 셋, 다른 키 셋) 눌러도 실행은 하나다. 그 실행이 실패하면 다시 누를 수 있고, 성공한 뒤에는 거절한다")
    void choiceTwice() throws Exception {
        Map<String, Object> first = firstAnswer("key-ft-1");
        String no = (String) first.get("runNo"), conv = (String) first.get("conversationNo");
        var go = new java.util.concurrent.CountDownLatch(1);
        model.then(AGENT, r -> { go.await(20, TimeUnit.SECONDS); throw new IllegalStateException("업체 오류"); });
        List<java.util.concurrent.Future<Object>> all = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            CyclicBarrier line = new CyclicBarrier(6);
            for (int i = 0; i < 6; i++) {
                String key = i < 3 ? "key-ft-same" : "key-ft-other-" + i;
                all.add(pool.submit(() -> {
                    line.await();
                    try { return accept(me, key, next(conv, null, null, new Choice(no, 1), null)).get("runNo"); }
                    catch (BusinessException e) { return e.code(); }
                }));
            }
        }
        assertThat(count("SYS_AI_RUN")).as("첫 답과 단추 한 번").isEqualTo(2);
        List<Object> got = new ArrayList<>();
        for (var f : all) got.add(f.get());
        assertThat(got.stream().filter(x -> x instanceof String).distinct()).hasSize(1);
        assertThat(got.stream().filter(x -> x instanceof ErrorCode)).allMatch(ErrorCode.AI_LIMITED::equals);
        go.countDown();
        waitUntil(() -> engine.load().runs() == 0);
        assertThat(count("SYS_AI_RUN WHERE AI_RUN_STATUS_CD='FAILED'")).isEqualTo(1);

        model.clear();
        model.thenText(AGENT, "{\"text\":\"Ok\"}");
        assertThat(finish(accept(me, "key-ft-again", next(conv, null, null, new Choice(no, 1), null)))).as("실패한 뒤 다시").containsEntry("status", "SUCCEEDED");
        assertThat(refused(me, "key-ft-late", next(conv, null, null, new Choice(no, 1), null))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(refused(me, "key-ft-again", next(conv, null, null, new Choice(no, 2), null))).as("같은 키로 다른 단추").isEqualTo(ErrorCode.AI_REQUEST_KEY_REUSED);
    }

    @Test
    @DisplayName("고른 상품: 마지막 답이나 더 보기로 보인 상품의 SKU만 받고, 서버가 읽은 이름으로 모델에 알린다. 보이지 않은 상품, 지난 답, 숨긴 상품은 거절한다")
    void selected() {
        Map<String, Object> first = firstAnswer("key-fs-1");
        String no = (String) first.get("runNo"), conv = (String) first.get("conversationNo");
        long shown = sku(styles.get(0)), hidden = sku(styles.get(2));
        assertThat(refused(me, "key-fs-2", next(conv, "Add it", null, null, new Selected(no, hidden)))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(refused(me, "key-fs-3", next(conv, "Add it", null, null, new Selected("other-run", shown)))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(refused(me, "key-fs-4", next(conv, "Add it", null, null, new Selected(no, 999_999_999L)))).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN='N', MOBILE_WEB_EXPOSURE_YN='Y' WHERE STYLE_NO=?", styles.get(0));
        try {
            assertThat(refused(me, "key-fs-5", next(conv, "Add it", null, null, new Selected(no, shown)))).as("지금은 숨긴 상품").isEqualTo(ErrorCode.AI_STATE_CHANGED);
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN='Y' WHERE STYLE_NO=?", styles.get(0));
        }
        model.thenText(AGENT, "{\"text\":\"Ok\"}");
        Map<String, Object> r = finish(accept(me, "key-fs-6", next(conv, "Tell me more", "more:" + styles.get(2), null, new Selected(no, hidden))));
        assertThat(r).containsEntry("status", "SUCCEEDED").containsEntry("question", "Tell me more");
        assertThat(((Map<?, ?>) r.get("answer")).get("text")).as("저장 직전에 상태를 이어 적음").isEqualTo("I can search our products by category, color, size, material and price. What are you looking for? <kept more:" + styles.get(2) + ">");   // 상품 찾기의 글은 서버의 문장이다 (찾기글-1 A)
        assertThat(lastPrompt()).contains("[고른 상품 " + styles.get(2) + ", ", "Tell me more", "[지금 조건 more:" + styles.get(2) + "]");
    }

    @Test
    @DisplayName("모델을 부르지 않는 창구의 바탕 답: 본인의 열린 대화에서 마지막 성공한 답만 준다. 실패한 실행은 건너뛰고, 남의 것과 끝난 대화와 로그아웃은 거절한다")
    void lastAnswer() {
        Map<String, Object> first = firstAnswer("key-la-1");
        String conv = (String) first.get("conversationNo");
        model.then(AGENT, r -> { throw new IllegalStateException("업체 오류"); });
        finish(accept(me, "key-la-2", next(conv, "And?", null, null, null)));
        assertThat(runs.lastAnswer(me, AGENT, conv)).satisfies(a -> {
            assertThat(a.runNo()).isEqualTo(first.get("runNo"));
            assertThat(a.expiresAt()).isEqualTo(LocalDateTime.of(2026, 12, 6, 12, 30));
            assertThat(a.answer().path("choices").path("options")).hasSize(2);
        });
        for (AiSubject.Member who : List.of(other, new AiSubject.Member(me.memberId(), 999_999_999L)))
            assertThat(catchThrowableOfType(BusinessException.class, () -> runs.lastAnswer(who, AGENT, conv)).code()).isIn(ErrorCode.AI_STATE_CHANGED, ErrorCode.AI_NOT_ALLOWED);
        assertThat(catchThrowableOfType(BusinessException.class, () -> runs.lastAnswer(me, AGENT, "no-such")).code()).isEqualTo(ErrorCode.AI_STATE_CHANGED);
        assertThat(catchThrowableOfType(BusinessException.class, () -> runs.lastAnswer(me, "NO_SUCH_AGENT", conv)).code()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        clock.now = clock.now.plusSeconds(31 * 60);
        assertThat(catchThrowableOfType(BusinessException.class, () -> runs.lastAnswer(me, AGENT, conv)).code()).isEqualTo(ErrorCode.AI_STATE_CHANGED);
    }
}
