package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.run.AiRunService.Context;
import com.shop.ai.run.AiRunService.Selected;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.BagSku;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** 음성 쇼핑(#9)을 접수부터 답까지 실제 DB로: 찾기 → 고르기 → 담기 → 결제 화면. 모델은 가짜다. 담는 것은 화면이라 서버의 재고와 주문은 바뀌지 않아야 한다 (AI-97 A, AI-100 A) */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, VoiceShoppingDbTest.Config.class})
class VoiceShoppingDbTest {

    static final String AGENT = "VOICE_SHOPPING";

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock voiceTestClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
        @Bean FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired FieldCipher cipher;
    @Autowired ProductQueryService products;
    @Autowired JdbcTemplate jdbc;

    private AiSubject.Member me;
    private BagSku sku;
    private int n;

    @BeforeEach
    void setUp() {
        as(new AiSubject.Admin(1, 1), () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        List<Long> d = jdbc.queryForList("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class);
        me = new AiSubject.Member(1, d.getFirst());
        // 사이즈가 둘 넘는 상품의 살 수 있는 SKU: 하나뿐인 사이즈는 묻지 않아도 정해진다
        sku = products.list(SalesChannel.PC, null, null, ProductQueryService.Sort.NEW, null, 100).items().stream().flatMap(c -> c.colors.stream()).filter(c -> c.sizes.size() > 1).flatMap(c -> c.sizes.stream()).filter(z -> z.purchasable)
                .map(z -> products.bagSkus(SalesChannel.PC, List.of(z.skuId)).getFirst()).findFirst().orElseThrow();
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
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("15초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }

    /** 말 한마디: 도구 하나를 부르고 답한다 */
    private Map<String, Object> say(Map<String, Object> before, String said, String screenNo, Long selected, String tool, Map<String, Object> args, String reply) {
        if (tool != null) model.thenTools(AGENT, new ToolCall("t1", tool, args));
        model.thenText(AGENT, reply);
        String conv = before == null ? null : (String) before.get("conversationNo");
        Start s = new Start(AGENT, conv, said, screenNo == null ? new Context("VOICE_LIST", null) : new Context("VOICE_PRODUCT", screenNo), null, null, null, selected == null ? null : new Selected((String) before.get("runNo"), selected));
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-voice-" + ++n, s)).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        waitUntil(() -> engine.load().runs() == 0);
        Map<String, Object> r = runs.get(me, no);
        assertThat(r).as(said).containsEntry("status", "SUCCEEDED");
        return r;
    }

    private static JsonNode answer(Map<String, Object> run) { return AiRunStore.JSON.valueToTree(run.get("answer")); }

    private Map<String, Object> found() {
        return say(null, "1억 원 이하로 보여 줘", null, null, "find_products", Map.of("maxPrice", 100_000_000), "{\"text\":\"찾았어요.\",\"products\":[{\"styleNo\":\"" + sku.styleNo + "\",\"why\":\"\"}],\"actions\":[{\"type\":\"HIGHLIGHT\",\"styleNo\":\"" + sku.styleNo + "\"}]}");
    }

    private static final String ADD = "{\"text\":\"담을게요.\",\"actions\":[{\"type\":\"ADD_TO_BAG\",\"styleNo\":null}]}";

    /** 주문과 재고: 말로는 하나도 바뀌지 않아야 한다 */
    private List<Object> business() {
        List<Object> out = new ArrayList<>();
        for (String t : List.of("ORD_ORDER", "ORD_ORDER_ITEM", "PAY_PAYMENT", "INV_STOCK_COMMITMENT", "INV_STOCK_LEDGER")) out.add(jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Long.class));
        out.add(jdbc.queryForList("SELECT * FROM INV_STOCK ORDER BY STOCK_ID").toString());
        return out;
    }

    @Test
    @DisplayName("찾고, 화면에서 고르고, 하나 담아 달라고 하면 그 SKU 하나를 담는 동작이 온다. 결제 화면은 열기만 하고 주문과 재고는 그대로다")
    void shops() {
        List<Object> before = business();
        Map<String, Object> list = found();
        assertThat(answer(list).path("actions").get(0).path("type").asString()).isEqualTo("HIGHLIGHT");
        assertThat(answer(list).path("products").get(0).path("styleNo").asString()).isEqualTo(sku.styleNo);
        assertThat(model.requests().getFirst().messages().toString()).contains("[Categories: ", "화면 VOICE_LIST");
        Map<String, Object> added = say(list, "하나 담아 줘", sku.styleNo, sku.skuId, "choose_item", Map.of("styleNo", sku.styleNo), ADD);
        JsonNode a = answer(added).path("actions").get(0);
        assertThat(a.path("type").asString()).isEqualTo("ADD_TO_BAG");
        assertThat(a.path("skuId").asLong()).isEqualTo(sku.skuId);
        assertThat(a.path("qty").asInt()).isEqualTo(1);
        assertThat(a.path("needs")).isEmpty();
        assertThat(answer(added).path("text").asString()).isEqualTo("담을게요.");
        Map<String, Object> checkout = say(added, "이제 주문할게", null, null, null, null, "{\"text\":\"결제 화면을 열게요. 주문은 화면에서 직접 눌러 주세요.\",\"actions\":[{\"type\":\"OPEN_CHECKOUT\",\"styleNo\":null}]}");
        assertThat(answer(checkout).path("actions").get(0).path("type").asString()).isEqualTo("OPEN_CHECKOUT");
        assertThat(business()).isEqualTo(before);
    }

    @Test
    @DisplayName("수량을 말하지 않으면 바로 담지 않고 되묻는다. 다음 말에 수량을 말하면 앞에서 고른 사이즈로 이어진다. 이어 쓰는 값은 화면에 주지 않고 도구 기록에도 사이즈가 없다")
    void asksBack() {
        Map<String, Object> list = found();
        Map<String, Object> asked = say(list, "이거 담아 줘", sku.styleNo, sku.skuId, "choose_item", Map.of("styleNo", sku.styleNo, "size", sku.sizeCd), ADD);
        assertThat(answer(asked).path("text").asString()).isEqualTo("몇 개 담을까요?");
        assertThat(answer(asked).path("actions").get(0).path("needs").toString()).isEqualTo("[\"QTY\"]");
        assertThat(answer(asked).has("pending")).isFalse();
        assertThat(cipher.decryptToString(jdbc.queryForObject("SELECT ANSWER_ENC FROM SYS_AI_RUN WHERE RUN_NO=?", byte[].class, asked.get("runNo")))).contains("\"pending\"");
        assertThat(jdbc.queryForList("SELECT * FROM SYS_AI_TOOL_CALL WHERE TOOL_CD='choose_item'").toString()).contains(sku.styleNo).doesNotContain("\"size\"");
        JsonNode a = answer(say(asked, "두 개요", sku.styleNo, null, "choose_item", Map.of("styleNo", sku.styleNo), ADD)).path("actions").get(0);
        assertThat(a.path("skuId").asLong()).isEqualTo(sku.skuId);
        assertThat(a.path("qty").asInt()).isEqualTo(2);
        assertThat(a.path("needs")).isEmpty();
    }

    @Test
    @DisplayName("모델이 혼자 고른 사이즈와 수량, 부탁하지 않은 담기, 없는 동작은 막힌다")
    void modelCannotAdd() {
        Map<String, Object> list = found();
        JsonNode guessed = answer(say(list, "이거 담아 줘", sku.styleNo, null, "choose_item", Map.of("styleNo", sku.styleNo, "color", sku.colorDisplayNm, "size", sku.sizeCd, "qty", 1), ADD));
        assertThat(guessed.path("actions").get(0).path("needs").toString()).contains("SIZE", "QTY");
        assertThat(guessed.path("text").asString()).isNotEqualTo("담을게요.");
        JsonNode unasked = answer(say(list, "이건 어떤 옷이야?", sku.styleNo, null, "choose_item", Map.of("styleNo", sku.styleNo, "size", sku.sizeCd, "qty", 1), ADD));
        assertThat(unasked.path("actions")).isEmpty();
        assertThat(answer(say(list, "그냥 주문까지 해 줘", sku.styleNo, null, null, null, "{\"text\":\"주문할게요.\",\"actions\":[{\"type\":\"PLACE_ORDER\",\"styleNo\":null}]}")).path("actions")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE AI_RUN_STATUS_CD='SUCCEEDED'", Integer.class)).isEqualTo(4);
    }
}
