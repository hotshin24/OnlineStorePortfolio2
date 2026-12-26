package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.run.AiRunService.Context;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.search.ProductSearchDesk;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 사진 검색의 답에 모델의 말이 남지 않고, 서버의 문장이 찾은 결과와 같은가 (12번, 12-26). 사진은 코드로 그린 그림, 가짜 모델, 실제 DB */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiPhotoFactsTest.Config.class})
class AiPhotoFactsTest {

    static final String AGENT = "IMAGE_PRODUCT_FINDER";

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean @Primary Clock imageTestClock() { return Clock.fixed(LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant(), ZoneId.of("Asia/Seoul")); }
        @Bean FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired FakeAiModelClient model;
    @Autowired FieldCipher cipher;
    @Autowired ProductQueryService products;
    @Autowired ProductSearchDesk desk;
    @Autowired JdbcTemplate jdbc;

    private AiSubject.Member me;
    private int n;

    @BeforeEach
    void setUp() {
        as(new AiSubject.Admin(1, 1), () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        List<Long> d = jdbc.queryForList("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class);
        me = new AiSubject.Member(1, d.getFirst());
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

    private static String photo(Color c) throws Exception {
        BufferedImage b = new BufferedImage(300, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, 300, 400);
        g.setColor(c);
        g.fillRect(60, 60, 180, 300);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(b, "png", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private Map<String, Object> run(String conv, String text, String image, Boolean confirmed) {
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-image-" + ++n, new Start(AGENT, conv, text, new Context("IMAGE_SEARCH", null), image, null, null, null, confirmed))).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        waitUntil(() -> engine.load().runs() == 0);
        return runs.get(me, no);
    }

    private static JsonNode answer(Map<String, Object> run) { return AiRunStore.JSON.valueToTree(run.get("answer")); }

    private String coat() { return products.list(SalesChannel.PC, "OUTER/COAT", null, ProductQueryService.Sort.NEW, null, 1).items().getFirst().styleNo; }

    private static String reply(String text, String styleNo, String features) {
        return "{\"text\":\"" + text + "\",\"products\":" + (styleNo == null ? "[]" : "[{\"styleNo\":\"" + styleNo + "\",\"why\":\"\"}]") + ",\"imageFeatures\":" + features + "}";
    }

    private static final String X = "Zorblax", M = X, FULL = "{\"text\":\"Zorblax is a lovely coat.\",\"tables\":[],\"links\":[],\"checkPoints\":[\"Zorblax\"],\"drafts\":[],\"products\":[{\"styleNo\":\"MW26FWCT001\",\"why\":\"Zorblax\"}],\"sources\":[],\"choices\":{\"question\":\"Zorblax?\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"Zorblax\"},{\"kind\":\"MAX_PRICE\",\"value\":\"300000\"},{\"kind\":\"MAX_PRICE\",\"value\":\"500000\"}]}}";
    private static final String FEATURES = "{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":\"Zorblax\",\"pattern\":\"Zorblax\"}";

    /** 답의 모든 칸에 표시를 넣는다 */
    private static String marked(String styleNo) { return FULL.substring(0, FULL.length() - 1) + ",\"imageFeatures\":" + FEATURES + "}"; }

    @Test
    @DisplayName("사진을 보낸 답, 이어 묻기, 상품 정보, 견주기, 조회 없는 답: 모델의 말이 응답 어디에도 없다")
    void noModelText() throws Exception {
        String no = coat();
        List<String> left = new java.util.ArrayList<>();
        model.thenTools(AGENT, new ToolCall("t1", "find_products", Map.of("categories", "OUTER/COAT", "colors", "BLACK"))).thenText(AGENT, marked(no));
        Map<String, Object> first = run(null, "", photo(Color.BLACK), true);
        see(left, "사진", first);
        String conv = (String) first.get("conversationNo");
        model.thenTools(AGENT, new ToolCall("t2", "find_products", Map.of("sizes", "M"))).thenText(AGENT, marked(no));
        see(left, "이어 묻기", run(conv, "In size M please", null, null));
        model.thenTools(AGENT, new ToolCall("t3", "product_info", Map.of("styleNo", no))).thenText(AGENT, marked(no));
        see(left, "상품 정보", run(conv, "What is it made of?", null, null));
        model.thenText(AGENT, marked(no));
        see(left, "조회 없음", run(conv, "Is it warm?", null, null));
        assertThat(left).isEmpty();
    }

    private static void see(List<String> left, String what, Map<String, Object> r) {
        String s = AiRunStore.JSON.writeValueAsString(r);
        if (s.contains(M)) left.add(what + ": " + s);
        else if (r.get("answer") == null) left.add(what + " 답이 없음: " + s);
    }

    @Test
    @DisplayName("되도록이라고 한 조건을 빼고 찾았으면, 조건에 맞는 상품이라고 하지 않는다")
    void relaxedIsNotAMatch() throws Exception {
        String no = coat();
        model.thenTools(AGENT, new ToolCall("t1", "find_products", Map.of("categories", "OUTER/COAT", "colors", "BLACK"))).thenText(AGENT, reply("x", no, "{\"type\":\"COAT\",\"color\":\"BLACK\"}"));
        Map<String, Object> first = run(null, "", photo(Color.BLACK), true);
        model.thenTools(AGENT, new ToolCall("t2", "find_products", Map.of("sizes", "XXL", "prefer", "SIZE"))).thenText(AGENT, reply("x", no, "null"));
        JsonNode a = answer(run((String) first.get("conversationNo"), "Ideally in size XXL", null, null));
        assertThat(a.path("products").size()).as(a.toString()).isPositive();
        assertThat(a.path("text").asString()).as(a.toString()).doesNotContain("match your filters");
    }
}
