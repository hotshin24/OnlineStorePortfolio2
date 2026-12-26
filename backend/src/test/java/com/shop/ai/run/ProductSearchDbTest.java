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
        return ask(SalesChannel.PC, conv, question, token, choice);
    }

    private Map<String, Object> ask(SalesChannel channel, String conv, String question, String token, Choice choice) {
        String key = "key-ps-" + System.identityHashCode(this) + "-" + keys++;
        String no = (String) as(me, () -> runs.accept(me, channel, key, new Start(AGENT, conv, question, null, null, token, choice, null))).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        waitUntil(() -> engine.load().runs() == 0);
        Map<String, Object> r = runs.get(me, no);
        assertThat(r).containsEntry("status", "SUCCEEDED");
        return r;
    }

    @Test
    void fakeModelCannotHideUnappliedRelativePrice() {
        willFind(Map.of(), "{\"text\":\"Here are cheaper styles\"}");
        var run = ask(null, "더 싼 것", null, null);
        assertThat((List<String>) search(run).get("notApplied"))
                .contains("Lower price (comparison price unknown)");
        assertThat(((Map<?, ?>) run.get("answer")).get("text").toString())
                .contains("We couldn't apply", "comparison price unknown");
    }

    private void willFind(Map<String, Object> args, String reply) {
        model.thenTools(AGENT, new ToolCall("t", "find_products", args));
        model.thenText(AGENT, reply);
    }

    private static String pick(String... nos) { return "{\"text\":\"Here you go\",\"products\":[" + String.join(",", java.util.Arrays.stream(nos).map(n -> "{\"styleNo\":\"" + n + "\",\"why\":\"\"}").toList()) + "]}"; }

    @SuppressWarnings("unchecked")
    /** 하나만 고른 답. 고르지 않으면 서버가 앞의 네 개를 보여(찾기글-1 A) 시험 자료에는 더 볼 것이 남지 않는다 */
    private static final String ONE = "{\"text\":\"Hi\",\"products\":[{\"styleNo\":\"MW26FWCT001\",\"why\":\"\"}]}";

    private static Map<String, Object> search(Map<String, Object> run) { return (Map<String, Object>) ((Map<String, Object>) run.get("answer")).get("search"); }

    private Response desk(Request q) { return desk.search(me, SalesChannel.PC, q); }

    private static Request act(Object token, String action, String kind, String value, String sort) { return new Request((String) token, null, action, kind, value, sort); }

    private static List<Object> nos(Response r) { return r.products().stream().map(p -> p.get("styleNo")).toList(); }

    private ErrorCode refused(AiSubject.Member who, Request q) { return catchThrowableOfType(BusinessException.class, () -> desk.search(who, SalesChannel.PC, q)).code(); }

    private int rows() { return List.of("SYS_AI_CONVERSATION", "SYS_AI_RUN", "SYS_AI_MODEL_CALL", "SYS_AI_TOOL_CALL").stream().mapToInt(t -> jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Integer.class)).sum(); }

    @Test
    @DisplayName("모바일만 숨긴 상품: 첫 답과 정렬 모두 요청 채널로 카드와 건수를 센다")
    @SuppressWarnings("unchecked")
    void channelExposureOnFirstAnswerAndSort() {
        String styleNo = "MW26FWCT001";
        Map<String, Object> original = jdbc.queryForMap("SELECT PC_EXPOSURE_YN, MOBILE_WEB_EXPOSURE_YN FROM PRD_STYLE WHERE STYLE_NO=?", styleNo);
        jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN='Y', MOBILE_WEB_EXPOSURE_YN='N' WHERE STYLE_NO=?", styleNo);
        try {
            willFind(Map.of(), pick(styleNo));
            Map<String, Object> pc = ask(SalesChannel.PC, null, "Show me everything", null, null);
            assertThat((List<Map<String, Object>>) ((Map<String, Object>) pc.get("answer")).get("products"))
                    .extracting(p -> p.get("styleNo")).contains(styleNo);
            willFind(Map.of(), "{\"text\":\"Hi\"}");
            Map<String, Object> mobile = ask(SalesChannel.MOBILE_WEB, null, "Show me everything", null, null);
            List<Map<String, Object>> cards = (List<Map<String, Object>>) ((Map<String, Object>) mobile.get("answer")).get("products");
            assertThat(cards).extracting(p -> p.get("styleNo")).doesNotContain(styleNo);
            int total = (Integer) search(mobile).get("totalCount");
            assertThat(total).isEqualTo((Integer) search(pc).get("totalCount") - 1);
            assertThat(cards).hasSize(Math.min(4, total));
            Response sorted = desk.search(me, SalesChannel.MOBILE_WEB, act(search(mobile).get("stateToken"), "SORT", null, null, "PRICE_ASC"));
            assertThat(nos(sorted)).doesNotContain(styleNo);
            assertThat(sorted.search()).containsEntry("totalCount", total);
            assertThat(sorted.products()).hasSize(Math.min(4, total));
        } finally {
            jdbc.update("UPDATE PRD_STYLE SET PC_EXPOSURE_YN=?, MOBILE_WEB_EXPOSURE_YN=? WHERE STYLE_NO=?", original.get("PC_EXPOSURE_YN"), original.get("MOBILE_WEB_EXPOSURE_YN"), styleNo);
        }
    }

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
        willFind(Map.of("maxPrice", 90_000_000), ONE);
        Map<String, Object> r = ask(null, "Up to ₩90,000,000", null, null);
        Response more = desk(act(search(r).get("stateToken"), "MORE", null, null, null));
        String conv = (String) r.get("conversationNo"), first = (String) nos(more).getFirst();
        willFind(Map.of("exclude", first), "{\"text\":\"Ok\"}");
        r = ask(conv, "Not that one", (String) more.search().get("stateToken"), null);
        for (int i = 0; i < 4; i++) {
            willFind(Map.of(), "{\"text\":\"Ok\"}");
            r = ask(conv, "And now?", null, null);
        }
        assertThat(search(r).get("conditions").toString()).contains("MAX_PRICE").contains("90000000");
        assertThat(search(r).get("excluded")).isEqualTo(List.of(first));
        String asked = model.requests().getLast().messages().toString();
        assertThat(asked).contains("MAX_PRICE=90000000", "Not wanted: " + first).doesNotContain("Up to ₩90,000,000");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS(' ', PARAMETER_JSON, EVIDENCE_JSON) FROM SYS_AI_TOOL_CALL", String.class).toString()).as("도구 기록에는 예산이 없다 (AI-126)").contains(first).doesNotContain("90000000", "maxPrice");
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
        willFind(Map.of(), ONE);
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

    private static final Map<String, List<String>> CLONED = new java.util.LinkedHashMap<>();
    static {
        CLONED.put("PRD_STYLE", List.of("STYLE_ID"));
        CLONED.put("PRD_STYLE_CONTENT", List.of("STYLE_ID"));
        CLONED.put("PRD_STYLE_SALE_DETAIL", List.of("STYLE_ID"));
        CLONED.put("PRD_STYLE_COLOR", List.of("STYLE_ID", "STYLE_COLOR_ID"));
        CLONED.put("PRD_SKU", List.of("STYLE_COLOR_ID", "SKU_ID"));
        CLONED.put("INV_STOCK", List.of("SKU_ID", "STOCK_ID"));
    }

    /** 상품 하나를 n벌 복제한다. 번호는 원래 번호 + 100만 × 벌, 공개 시각은 벌마다 1초씩 앞이라 마지막 벌이 신상품 순의 맨 끝이다 */
    private void cloneStyle(long styleId, int n) {
        Map<String, String> from = Map.of("PRD_SKU", "STYLE_COLOR_ID IN (SELECT STYLE_COLOR_ID FROM PRD_STYLE_COLOR WHERE STYLE_ID=" + styleId + ")",
                "INV_STOCK", "SKU_ID IN (SELECT SKU_ID FROM PRD_SKU WHERE STYLE_COLOR_ID IN (SELECT STYLE_COLOR_ID FROM PRD_STYLE_COLOR WHERE STYLE_ID=" + styleId + "))");
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) con -> {
            try (var st = con.createStatement()) {
                st.execute("SET FOREIGN_KEY_CHECKS=0");
                try {
                    for (var t : CLONED.entrySet()) {
                        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND GENERATION_EXPRESSION='' ORDER BY ORDINAL_POSITION", String.class, t.getKey());
                        String values = String.join(",", cols.stream().map(c -> t.getValue().contains(c) ? "s." + c + "+1000000*k.n" : c.equals("STYLE_NO") ? "CONCAT('ZZ',LPAD(k.n,8,'0'))" : c.equals("SKU_NO") ? "CONCAT('ZZ',s.SKU_ID,'-',k.n)" : c.equals("BARCODE_NO") ? "NULL"
                                : c.equals("FIRST_DISPLAYED_AT") && t.getKey().equals("PRD_STYLE") ? "s." + c + " - INTERVAL k.n SECOND" : "s." + c).toList());
                        st.execute("INSERT INTO " + t.getKey() + " (" + String.join(",", cols) + ") WITH RECURSIVE k(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM k WHERE n<" + n + ") SELECT " + values + " FROM " + t.getKey() + " s CROSS JOIN k WHERE s." + from.getOrDefault(t.getKey(), "STYLE_ID=" + styleId));
                    }
                } finally {
                    st.execute("SET FOREIGN_KEY_CHECKS=1");
                }
            }
            return null;
        });
    }

    private void removeClones() {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) con -> {
            try (var st = con.createStatement()) {
                st.execute("SET FOREIGN_KEY_CHECKS=0");
                for (var t : CLONED.entrySet()) st.execute("DELETE FROM " + t.getKey() + " WHERE " + t.getValue().getLast() + " > 1000000");
                st.execute("SET FOREIGN_KEY_CHECKS=1");
            }
            return null;
        });
    }

    @Test
    @DisplayName("보이는 상품이 500개를 넘어도 실제 SQL로 끝까지 읽는다: 전체 건수가 맞고, 더 보기로 빠짐과 겹침 없이 맨 끝 상품까지 닿는다 (AI-124 A)")
    void past500(@Autowired com.shop.ai.search.ProductSearch search, @Autowired com.shop.product.service.ProductQueryService products) {
        var all = products.list(SalesChannel.PC, null, null, com.shop.product.service.ProductQueryService.Sort.NEW, null, 100).items();
        var one = all.stream().filter(p -> p.colors.stream().anyMatch(c -> c.sizes.stream().anyMatch(z -> z.purchasable))).findFirst().orElseThrow();
        int before = search.search(com.shop.ai.search.SearchState.EMPTY, false, false, 20).total(), n = 520;
        try {
            cloneStyle(one.styleId, n);
            var r = search.search(com.shop.ai.search.SearchState.EMPTY, false, false, 20);
            assertThat(r.total()).isEqualTo(before + n);
            assertThat(r.exact()).isTrue();
            java.util.Set<String> seen = new java.util.HashSet<>();
            var s = com.shop.ai.search.SearchState.EMPTY;
            for (int i = 0; i < 20; i++) {
                List<String> page = search.search(s, true, false, 100).hits().stream().map(com.shop.ai.search.ProductSearch.Hit::styleNo).toList();
                if (page.isEmpty()) break;
                for (String no : page) assertThat(seen.add(no)).as("다시 나옴 " + no).isTrue();
                s = s.show(page);
            }
            assertThat(seen).hasSize(before + n).contains("ZZ%08d".formatted(n));
        } finally {
            removeClones();
        }
        assertThat(search.search(com.shop.ai.search.SearchState.EMPTY, false, false, 20).total()).isEqualTo(before);
    }
}
