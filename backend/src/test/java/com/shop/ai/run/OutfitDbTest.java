package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.outfit.OutfitDesk;
import com.shop.ai.outfit.OutfitDesk.Picked;
import com.shop.ai.run.AiRunService.Choice;
import com.shop.ai.run.AiRunService.Context;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 스타일리스트(#3)를 접수부터 답, 바꾸기까지 실제 DB로. 모델은 가짜다. 예산과 재고와 합계는 서버가 지키는지 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, OutfitDbTest.Config.class})
class OutfitDbTest {

    static final String AGENT = "STYLIST";

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock outfitTestClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
        @Bean FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired ProductQueryService products;
    @Autowired OutfitDesk desk;
    @Autowired JdbcTemplate jdbc;

    private static final List<String> PARTS = List.of("TOP", "BOTTOM", "SHOES");
    @Autowired org.springframework.transaction.support.TransactionTemplate tx;
    private AiSubject.Member me;
    private long one;   // 늘린 상품 하나의 값. 모두 같다
    private int n;

    @BeforeEach
    void setUp() {
        as(new AiSubject.Admin(1, 1), () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        List<Long> d = jdbc.queryForList("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class);
        me = new AiSubject.Member(1, d.getFirst());
        remove();
        for (int i = 0; i < PARTS.size(); i++) grow(i, 0, 5);
        one = products.cards(SalesChannel.PC, List.of("TP0000001")).getFirst().colors.stream().flatMap(c -> c.sizes.stream()).filter(z -> z.purchasable).mapToLong(z -> z.salePriceAmt.longValueExact()).min().orElseThrow();
    }

    /** 이 시험이 늘린 행: 모두 번호가 1억을 넘는다 */
    private void remove() {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Object>) c -> {
            try (var st = c.createStatement()) {
                st.execute("SET FOREIGN_KEY_CHECKS = 0");
                for (String t : List.of("INV_STOCK:STOCK_ID", "PRD_SKU:SKU_ID", "PRD_STYLE_COLOR:STYLE_COLOR_ID", "PRD_STYLE_CONTENT:STYLE_ID", "PRD_STYLE_SALE_DETAIL:STYLE_ID", "PRD_STYLE:STYLE_ID")) st.execute("DELETE FROM " + t.replace(":", " WHERE ") + " > 100000000");
                st.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
            return null;
        });
    }

    @AfterEach
    void clean() {
        waitUntil(() -> engine.load().runs() == 0);
        model.clear();
        remove();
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
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("15초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }

    private Map<String, Object> ask(Map<String, Object> before, String said, Integer option, Map<String, Object> args, String reply) {
        if (args != null) model.thenTools(AGENT, new ToolCall("t1", "outfit_sets", args));
        model.thenText(AGENT, reply);
        Start s = new Start(AGENT, before == null ? null : (String) before.get("conversationNo"), said, new Context("STYLIST", null), null, null, option == null ? null : new Choice((String) before.get("runNo"), option), null);
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-outfit-" + ++n, s)).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        waitUntil(() -> engine.load().runs() == 0);
        Map<String, Object> r = runs.get(me, no);
        assertThat(r.get("status")).as(said + " " + r).isIn("SUCCEEDED", "PARTIALLY_SUCCEEDED");
        return r;
    }

    private static JsonNode answer(Map<String, Object> run) { return AiRunStore.JSON.valueToTree(run.get("answer")); }

    private static String pick(String set) { return "{\"text\":\"These go well together.\",\"outfitSet\":" + (set == null ? "null" : "\"" + set + "\"") + "}"; }

    private String won(long v) { return String.format("%,d", v); }

    private Map<String, Object> first() { return ask(null, "A men's weekend outfit, up to ₩" + won(3 * one), null, Map.of("gender", "MALE", "parts", "TOP,BOTTOM,SHOES", "maxTotal", 3 * one), pick("S2")); }

    @Test
    @DisplayName("예산 안의 묶음을 서버가 만들고, 고른 묶음의 가격과 합계를 볼 때마다 서버가 채운다. 재고가 없어지면 합계를 내지 않는다")
    void outfit() {
        Map<String, Object> r = first();
        JsonNode o = answer(r).path("outfit");
        assertThat(o.path("items").valueStream().map(x -> x.path("part").asString()).toList()).isEqualTo(PARTS);
        assertThat(o.path("totalAmt").asLong()).isEqualTo(o.path("items").valueStream().mapToLong(x -> x.path("priceAmt").asLong()).sum()).isLessThanOrEqualTo(3 * one);
        assertThat(o.path("budgetAmt").asLong()).isEqualTo(3 * one);
        assertThat(o.at("/items/0/product/styleNm").asString()).isNotBlank();
        // 도구 기록에 성별과 예산이 남지 않는다 (AI-126)
        assertThat(jdbc.queryForList("SELECT * FROM SYS_AI_TOOL_CALL").toString()).contains("TOP,BOTTOM,SHOES").doesNotContain("MALE", String.valueOf(3 * one));

        String shoes = o.at("/items/2/styleNo").asString();
        jdbc.update("UPDATE INV_STOCK SET SOLD_OUT_AT = CASE WHEN FIRST_GENERAL_ORDERABLE_AT IS NOT NULL THEN COALESCE(SOLD_OUT_AT, '2026-12-06 11:00:00') END, NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY WHERE SKU_ID IN (SELECT k.SKU_ID FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID WHERE s.STYLE_NO = ?)", shoes);
        JsonNode later = answer(runs.get(me, (String) r.get("runNo"))).path("outfit");
        assertThat(later.at("/items/2/inStock").asBoolean()).isFalse();
        assertThat(later.path("totalAmt").isNull()).as("살 수 없는 것이 있으면 합계를 내지 않는다").isTrue();
    }

    @Test
    @DisplayName("\"이하\"와 \"미만\"은 다르다. 예산 안에 없으면 가장 싼 합계와 단추를 주고, 누르면 그 예산으로 만든다")
    void budget() {
        Map<String, Object> r = ask(null, "A men's outfit under ₩" + won(3 * one), null, Map.of("gender", "MALE", "parts", "TOP,BOTTOM,SHOES", "totalBelow", 3 * one), pick(null));
        JsonNode a = answer(r);
        assertThat(a.path("outfit").isMissingNode()).isTrue();
        assertThat(a.at("/choices/options/0/label").asString()).isEqualTo("Up to ₩" + won(3 * one));
        assertThat(a.at("/choices/options/1/label").asString()).startsWith("Without");
        Map<String, Object> up = ask(r, "", 1, Map.of(), pick("S1"));
        assertThat(answer(up).at("/outfit/totalAmt").asLong()).isEqualTo(3 * one);
        assertThat(answer(up).at("/outfit/budgetBelow").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("고객이 말하지 않은 성별, 예산, 사이즈는 쓰지 않는다. 성별을 모르면 묻는다. 없는 묶음 번호는 다른 것으로 바꾸지 않는다")
    void onlyWhatWasSaid() {
        Map<String, Object> r = ask(null, "Something nice for the weekend", null, Map.of("gender", "FEMALE", "parts", "TOP,BOTTOM", "maxTotal", 1_000), pick(null));
        assertThat(answer(r).at("/choices/question").asString()).contains("men or women");
        Map<String, Object> men = ask(r, "", 1, Map.of("want", "TOP:SIZE=XS"), pick("S99"));
        assertThat(answer(men).path("outfit").isMissingNode()).isTrue();
        assertThat(answer(men).path("text").asString()).contains("try again");
        JsonNode ok = answer(ask(men, "Show me", null, Map.of(), pick("S1"))).path("outfit");
        assertThat(ok.path("budgetAmt").isNull()).as("말하지 않은 예산").isTrue();
        assertThat(ok.at("/items/0/sizes").size()).isZero();
        assertThat(ok.path("gender").asString()).isEqualTo("MALE");
    }

    @Test
    @DisplayName("한 부위만 바꿔 달라고 하면 나머지는 그대로 두고 싫다는 상품은 다시 나오지 않는다. 새 코디가 없는 답에는 코디를 다시 보이지 않지만 대화는 이어진다")
    void followUp() {
        Map<String, Object> r = first();
        JsonNode o = answer(r).path("outfit");
        List<String> was = o.path("items").valueStream().map(x -> x.path("styleNo").asString()).toList();
        Map<String, Object> why = ask(r, "Why this top?", null, null, pick(null));
        assertThat(answer(why).path("outfit").isMissingNode()).isTrue();
        Map<String, Object> next = ask(why, "I don't like the shoes", null, Map.of("keep", "TOP,BOTTOM", "exclude", was.get(2)), pick("S1"));
        List<String> now = answer(next).at("/outfit/items").valueStream().map(x -> x.path("styleNo").asString()).toList();
        assertThat(now.subList(0, 2)).isEqualTo(was.subList(0, 2));
        assertThat(now.get(2)).isNotEqualTo(was.get(2));
        assertThat(answer(next).at("/outfit/budgetAmt").asLong()).as("예산은 이어진다").isEqualTo(3 * one);
    }

    @Test
    @DisplayName("모델 없이 바꾸기와 사이즈 고르기: 예산 안의 후보 셋, 서버가 낸 합계, 남의 것과 끼워 넣은 값은 거절")
    void desk() {
        Map<String, Object> r = first();
        int calls = model.requests().size();
        String conv = (String) r.get("conversationNo"), run = (String) r.get("runNo");
        List<Picked> items = answer(r).at("/outfit/items").valueStream().map(x -> new Picked(x.path("part").asString(), x.path("styleNo").asString(), x.path("colorCd").asString(null), null)).toList();
        OutfitDesk.Response swap = desk.change(me, SalesChannel.PC, new OutfitDesk.Request(conv, run, items, "SHOES", null));
        assertThat(swap.swaps().products()).hasSizeBetween(1, 3).allSatisfy(p -> assertThat((Long) p.get("totalAmt")).isLessThanOrEqualTo(3 * one));
        String other = AiRunStore.JSON.valueToTree(swap.swaps().products()).at("/0/product/styleNo").asString();
        assertThat(items.stream().map(Picked::styleNo)).doesNotContain(other);

        long sku = products.cards(SalesChannel.PC, List.of(other)).getFirst().colors.stream().flatMap(c -> c.sizes.stream()).filter(z -> z.purchasable).findFirst().orElseThrow().skuId;
        List<Picked> changed = List.of(items.get(0), items.get(1), new Picked("SHOES", other, null, sku));
        Map<String, Object> o = desk.change(me, SalesChannel.PC, new OutfitDesk.Request(conv, run, changed, null, null)).outfit();
        long now = products.bagSkus(SalesChannel.PC, List.of(sku)).getFirst().salePriceAmt.longValueExact();
        assertThat(o).containsEntry("totalAmt", 2 * one + now);

        List<Picked> stolen = List.of(new Picked("TOP", items.get(0).styleNo(), null, sku), items.get(1), items.get(2));   // 다른 상품의 사이즈
        assertThatThrownBy(() -> desk.change(me, SalesChannel.PC, new OutfitDesk.Request(conv, run, stolen, null, null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> desk.change(me, SalesChannel.PC, new OutfitDesk.Request(conv, run, items.subList(0, 2), null, null))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> desk.change(me, SalesChannel.PC, new OutfitDesk.Request(conv, "00000000-0000-0000-0000-000000000000", items, null, null))).isInstanceOf(BusinessException.class);
        assertThat(model.requests()).as("AI를 부르지 않는다").hasSize(calls);
    }

    @Test
    @DisplayName("상품 상세에서 시작하면 보고 있던 상품이 그 부위에 들어가고, 합계에서 뺀 줄은 세지 않는다")
    void startWithThis() {
        model.thenTools(AGENT, new ToolCall("t1", "outfit_sets", Map.of("parts", "TOP,BOTTOM,SHOES", "startWithThis", "Y")));
        model.thenText(AGENT, pick("S1"));
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-outfit-" + ++n, new Start(AGENT, null, "Build an outfit with this", new Context("PRODUCT_DETAIL", "TP2000003")))).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        JsonNode o = answer(runs.get(me, no)).path("outfit");
        assertThat(o.at("/items/2/styleNo").asString()).isEqualTo("TP2000003");
        assertThat(o.path("gender").asString()).as("보고 있던 상품의 성별").isEqualTo("MALE");
        List<Picked> two = o.path("items").valueStream().map(x -> new Picked(x.path("part").asString(), x.path("styleNo").asString(), null, null, !x.path("part").asString().equals("SHOES"))).toList();
        Map<String, Object> v = desk.change(me, SalesChannel.PC, new OutfitDesk.Request((String) runs.get(me, no).get("conversationNo"), no, two, null, null)).outfit();
        assertThat(v).containsEntry("totalAmt", 2 * one);
    }

    @Test
    @DisplayName("한 질문 안에서 부위를 바꿔 다시 부르면, 앞의 번호는 고를 수 없다")
    void oldSetsAreGone() {
        Map<String, Object> two = Map.of("gender", "MALE", "parts", "TOP,BOTTOM");
        for (long budget : new long[]{3 * one, 3 * one - 1}) {   // 예산 안의 묶음이 있을 때와 없을 때
            model.thenTools(AGENT, new ToolCall("t1", "outfit_sets", two));
            model.thenTools(AGENT, new ToolCall("t2", "outfit_sets", Map.of("parts", "TOP,BOTTOM,SHOES", "maxTotal", budget)));
            JsonNode a = answer(ask(null, "A men's outfit up to ₩" + won(budget), null, null, pick("S1")));
            assertThat(a.path("outfit").isMissingNode()).isTrue();
            assertThat(a.path("text").asString()).contains("try again");
            assertThat(a.path("choices").isNull() || a.path("choices").isMissingNode()).as("예산을 넘으면 단추가 나간다").isEqualTo(budget == 3 * one);
        }
    }

    @Test
    @DisplayName("STB-160: 말한 총액은 모델이 빠뜨린 첫 호출부터 지킨다. 그래서 뒤늦게 예산을 넣어 다시 불러도 앞의 번호가 예산 안이라 그대로 고를 수 있다")
    void budgetFromTheFirstCall() {
        Map<String, Object> free = Map.of("gender", "MALE", "parts", "TOP,BOTTOM,SHOES");
        model.thenTools(AGENT, new ToolCall("t1", "outfit_sets", free));
        model.thenTools(AGENT, new ToolCall("t2", "outfit_sets", Map.of("maxTotal", 3 * one)));
        JsonNode in = answer(ask(null, "A men's outfit up to ₩" + won(3 * one), null, null, pick("S1"))).path("outfit");
        assertThat(in.path("totalAmt").asLong()).isEqualTo(3 * one);
        assertThat(in.path("budgetAmt").asLong()).isEqualTo(3 * one);
        JsonNode over = answer(ask(null, "A men's outfit up to ₩" + won(3 * one - 1), null, free, pick("S1")));
        assertThat(over.path("outfit").isMissingNode()).as("모델이 예산을 빠뜨려도 넘는 묶음은 없다").isTrue();
        assertThat(over.at("/choices/question").asString()).contains("lowest total");
    }

    @Test
    @DisplayName("STB-161: 적용하지 못한 말을 코디가 있는 답과 없는 답에 모두 싣는다. 볼 때마다 같고, 다음 말로는 이어지지 않는다")
    void notApplied() {
        Map<String, Object> no = ask(null, "An outfit, each under 150,000 won, only items on sale", null, Map.of("parts", "TOP,BOTTOM"), pick(null));
        assertThat(answer(no).path("outfit").isMissingNode()).isTrue();
        assertThat(answer(no).path("notApplied").valueStream().map(JsonNode::asString).toList()).containsExactly("Price per item", "On sale");
        Map<String, Object> plain = ask(no, "", 1, Map.of(), pick("S1"));
        assertThat(answer(plain).path("outfit").isObject()).isTrue();
        assertThat(answer(plain).path("notApplied").isMissingNode()).isTrue();
        Map<String, Object> slim = ask(plain, "Something slim please", null, Map.of(), pick("S1"));
        for (Map<String, Object> r : List.of(slim, runs.get(me, (String) slim.get("runNo")))) {
            assertThat(answer(r).path("outfit").isObject()).isTrue();
            assertThat(answer(r).path("notApplied").valueStream().map(JsonNode::asString).toList()).containsExactly("Fit");
        }
        assertThat(answer(ask(slim, "Why this top?", null, null, pick(null))).path("notApplied").isMissingNode()).isTrue();
    }

    @Test
    @DisplayName("고른 묶음에 없는 상품의 소재나 이름을 설명하면 서버의 문장으로 바꾼다")
    void explainsOnlyTheChosenSet() {
        jdbc.update("UPDATE PRD_STYLE SET STYLE_NM = 'Velvet Opera Mule' WHERE STYLE_NO LIKE 'TP2%' AND STYLE_NO <> 'TP2000001'");
        jdbc.update("UPDATE PRD_STYLE SET STYLE_NM = 'Plain Mule' WHERE STYLE_NO = 'TP2000001'");
        model.thenTools(AGENT, new ToolCall("t1", "outfit_sets", Map.of("gender", "MALE", "parts", "TOP,BOTTOM,SHOES")));
        model.then(AGENT, r -> {
            String sets = r.messages().toString();
            var m = java.util.regex.Pattern.compile("(S[0-9]+): [A-Z0-9]+ \\+ [A-Z0-9]+ \\+ TP2000001").matcher(sets);
            assertThat(m.find()).as(sets.substring(0, Math.min(500, sets.length()))).isTrue();
            return new com.shop.ai.model.AiModelClient.Reply("{\"text\":\"The Velvet Opera Mule finishes the look.\",\"outfitSet\":\"" + m.group(1) + "\"}", List.of(), com.shop.ai.model.AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake");
        });
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-outfit-" + ++n, new Start(AGENT, null, "A men's outfit", null))).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        JsonNode a = answer(runs.get(me, no));
        assertThat(a.at("/outfit/items/2/styleNo").asString()).isEqualTo("TP2000001");
        assertThat(a.path("text").asString()).startsWith("Here is an outfit");
    }

    @Test
    @DisplayName("상의와 하의를 함께 파는 세트 상품은 코디에 넣지 않는다")
    void noSets() {
        jdbc.update("UPDATE PRD_STYLE SET STYLE_COMPOSITION_TYPE_CD = 'SET', PIECE_QTY = 2 WHERE STYLE_NO LIKE 'TP0%' AND STYLE_NO <> 'TP0000001'");
        JsonNode o = answer(first()).path("outfit");
        assertThat(o.at("/items/0/styleNo").asString()).doesNotMatch("TP00000[2-9].*|TP000000[2-9]");
    }

    private void grow(int part, int from, int to) {
        long style = jdbc.queryForObject("""
                SELECT MIN(s.STYLE_ID) FROM PRD_STYLE s JOIN PRD_STYLE_COLOR c ON c.STYLE_ID = s.STYLE_ID JOIN PRD_SKU k ON k.STYLE_COLOR_ID = c.STYLE_COLOR_ID JOIN INV_STOCK i ON i.SKU_ID = k.SKU_ID
                 WHERE s.STYLE_NO NOT LIKE 'TP%' AND s.SALE_STATUS_CD = 'ON_SALE' AND c.SALE_STATUS_CD = 'ON_SALE' AND k.SALE_STATUS_CD = 'ON_SALE' AND i.GENERAL_ORDERABLE_QTY > 0""", Long.class);
        long category = jdbc.queryForObject("SELECT MIN(CATEGORY_ID) FROM PRD_CATEGORY WHERE CATEGORY_PATH_KEY_VAL LIKE ? AND USE_YN = 'Y'", Long.class, PARTS.get(part) + "/%/%");
        String id = " + (" + (part + 1) * 1000 + " + n.N) * 100000", no = "CONCAT('TP" + part + "', LPAD(n.N, 6, '0')";
        // 가격 이력은 본뜬 상품의 것을 그대로 가리킨다. 한 연결에서 외래 키 확인을 끄고 넣는다
        tx.executeWithoutResult(x -> {
        jdbc.execute("SET FOREIGN_KEY_CHECKS = 0");
        try {
            copy("PRD_STYLE", "t.STYLE_ID = " + style, from, to, Map.of("STYLE_ID", "t.STYLE_ID" + id, "STYLE_NO", no + ")", "CATEGORY_ID", String.valueOf(category), "TARGET_GENDER_CD", "'MALE'"));
            for (String t : List.of("PRD_STYLE_SALE_DETAIL", "PRD_STYLE_CONTENT")) copy(t, "t.STYLE_ID = " + style, from, to, Map.of("STYLE_ID", "t.STYLE_ID" + id));
            copy("PRD_STYLE_COLOR", "t.STYLE_ID = " + style, from, to, Map.of("STYLE_COLOR_ID", "t.STYLE_COLOR_ID" + id, "STYLE_ID", "t.STYLE_ID" + id));
            String skus = "SELECT k.SKU_ID FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE c.STYLE_ID = " + style;
            copy("PRD_SKU", "t.SKU_ID IN (SELECT x.SKU_ID FROM (" + skus + ") x)", from, to, Map.of("SKU_ID", "t.SKU_ID" + id, "STYLE_COLOR_ID", "t.STYLE_COLOR_ID" + id, "SKU_NO", no + ", '-', t.SKU_ID)", "BARCODE_NO", "NULL", "BARCODE_ASSIGNED_AT", "NULL"));
            copy("INV_STOCK", "t.SKU_ID IN (" + skus + ")", from, to, Map.of("STOCK_ID", "t.STOCK_ID" + id, "SKU_ID", "t.SKU_ID" + id));
        } finally {
            jdbc.execute("SET FOREIGN_KEY_CHECKS = 1");
        }
        });
    }

    private void copy(String table, String where, int from, int to, Map<String, String> change) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION = '' ORDER BY ORDINAL_POSITION", String.class, table);
        int rows = jdbc.update("INSERT INTO " + table + " (" + String.join(", ", cols) + ") WITH RECURSIVE n AS (SELECT " + (from + 1) + " AS N UNION ALL SELECT N + 1 FROM n WHERE N < " + to + ") SELECT "
                + cols.stream().map(c -> change.getOrDefault(c, "t." + c)).collect(Collectors.joining(", ")) + " FROM " + table + " t JOIN n WHERE " + where);
        assertThat(rows).as(table).isPositive();
    }

    @Test
    @DisplayName("빠르기: 고치기 전과 뒤를 같은 실행에서 번갈아 재고, 결과도 같은지 본다 (STB-162)")
    void beforeAndAfter() {
        var search = new com.shop.ai.search.ProductSearch(products);
        var before = new com.shop.ai.outfit.OutfitToolsBefore(products, new com.shop.ai.outfit.OutfitsBefore(products, search)).sets();
        var after = new com.shop.ai.outfit.OutfitTools(products, new com.shop.ai.outfit.Outfits(products, search)).sets();
        int had = 5;
        for (int size : new int[]{50, 200}) {
            for (int i = 0; i < PARTS.size(); i++) grow(i, had, size - had);
            had = size;
            for (int parts : new int[]{2, 3}) for (String said : List.of("a men's outfit", "a men's outfit, no black", "a men's outfit, no black, no linen")) {
                var call = new com.shop.ai.tool.AiTool.Call(null, Map.of("gender", "MALE", "parts", String.join(",", PARTS.subList(0, parts))), null, null, new com.shop.ai.tool.AiTool.Talk(said, null));
                java.util.List<Long> was = new java.util.ArrayList<>(), now = new java.util.ArrayList<>();
                int sets = 0;
                for (int i = 0; i < 23; i++) {
                    com.shop.ai.tool.AiTool.Rows a = null, b = null;
                    for (int k = 0; k < 2; k++) {
                        boolean old = (i + k) % 2 == 0;
                        long t = System.nanoTime();
                        var r = (old ? before : after).query().run(call);
                        long ms = (System.nanoTime() - t) / 1_000_000;
                        if (i >= 3) (old ? was : now).add(ms);
                        if (old) a = r; else b = r;
                    }
                    assertThat(b.rows()).isEqualTo(a.rows());
                    assertThat(b.summary()).isEqualTo(a.summary());
                    sets = b.summary().get("sets") instanceof List<?> l ? l.size() : 0;
                }
                java.util.Collections.sort(was);
                java.util.Collections.sort(now);
                System.out.println("TIME 부위마다 " + size + "벌, 부위 " + parts + ", '" + said + "': 전 " + was.get(10) + "ms (최대 " + was.getLast() + "), 뒤 " + now.get(10) + "ms (최대 " + now.getLast() + "), 묶음 " + sets);
            }
        }
    }
}
