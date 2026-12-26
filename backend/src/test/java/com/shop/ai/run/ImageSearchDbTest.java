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

/** 이미지 검색(#4)을 접수부터 답까지 실제 DB로. 사진은 코드로 그린 합성 그림이고 모델은 가짜다. 사진은 어디에도 남지 않아야 한다 (AI-101 A) */
@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ImageSearchDbTest.Config.class})
class ImageSearchDbTest {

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

    private static final String BLACK_COAT = "{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":\"REGULAR\",\"pattern\":\"PAISLEY\"}";

    @Test
    @DisplayName("사진에서 읽은 종류와 색은 선호, 고객이 쓴 가격은 필수로 찾고, 지금 상품으로 답한다. 이어 묻기와 더 보기도 된다")
    void search() throws Exception {
        String no = coat();
        model.thenTools(AGENT, new ToolCall("t1", "find_products", Map.of("categories", "OUTER/COAT", "colors", "BLACK", "maxPrice", 100_000_000)));
        model.thenText(AGENT, reply("A few similar coats.", no, BLACK_COAT));
        int before = model.requests().size();
        Map<String, Object> r = run(null, "Like this, up to 100,000,000 won", photo(Color.BLACK), true);
        assertThat(r).containsEntry("status", "SUCCEEDED");
        assertThat(model.requests().subList(before, model.requests().size())).as("도구를 부른 뒤에도 사진을 보고 답한다").allSatisfy(q -> assertThat(q.messages().getLast().image() != null || q.messages().stream().anyMatch(m -> m.image() != null)).isTrue());
        JsonNode a = answer(r);
        assertThat(a.at("/products/0/styleNo").asString()).isEqualTo(no);
        assertThat(a.at("/products/0/salePriceAmt").isMissingNode() && a.at("/products/0/price").isMissingNode()).as("카드는 지금 값으로 채운다").isFalse();
        assertThat(a.at("/imageFeatures/type").asString()).isEqualTo("COAT");
        assertThat(a.at("/imageFeatures/pattern").isNull()).as("목록에 없는 무늬는 버린다").isTrue();
        Map<String, Boolean> must = new java.util.HashMap<>();
        a.at("/search/conditions").forEach(c -> must.put(c.path("kind").asString(), c.path("must").asBoolean()));
        assertThat(must).containsEntry("CATEGORY", false).containsEntry("MAX_PRICE", true);
        assertThat(desk.search(me, SalesChannel.PC, new ProductSearchDesk.Request(a.at("/search/stateToken").asString(), null, "SORT", null, null, "PRICE_ASC", AGENT)).products()).isNotEmpty();

        model.thenText(AGENT, reply("It is the first one above.", null, BLACK_COAT));
        Map<String, Object> next = run((String) r.get("conversationNo"), "Which one is first?", null, null);
        assertThat(next).as("사진 없이 이어 묻기").containsEntry("status", "SUCCEEDED");
        assertThat(answer(next).path("imageFeatures").isMissingNode()).as("이번 말에 사진이 없으면 사진에서 읽었다는 것을 받지 않는다").isTrue();
        assertThat(answer(next).at("/search/conditions").size()).isEqualTo(must.size());
    }

    @Test
    @DisplayName("사진 검색을 닫으면 가짜 모델이어도 목록에 없고 사진을 접수하지 않으며 모델을 부르지 않는다. 다른 고객 도우미는 그대로다")
    void photoClosed() throws Exception {
        AiProperties p = (AiProperties) org.springframework.test.util.ReflectionTestUtils.getField(runs, "props");
        assertThat(runs.agents(me)).extracting(AiRunService.Agent::agentCd).contains(AGENT, "PRODUCT_FINDER");
        String img = photo(Color.BLACK);
        int before = model.requests().size();
        org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", new AiProperties(p.model(), p.applicationVersion(), p.environmentNm(), p.testRecordsDir(), p.spendLimitClearedAt(), p.customerOpen(), p.photoExternalEnabled(), p.finderServerText(), p.hiddenChats(), p.limitNotice(), false));
        try {
            assertThat(runs.agents(me)).extracting(AiRunService.Agent::agentCd).contains("PRODUCT_FINDER").doesNotContain(AGENT);
            assertThatThrownBy(() -> run(null, "Like this", img, true)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.AI_UNAVAILABLE));
            assertThat(model.requests()).hasSize(before);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(runs, "props", p);
        }
    }

    @Test
    @DisplayName("보내기를 확인하지 않은 사진, 깨진 파일, 사진을 받지 않는 도우미는 접수하지 않는다")
    void rejected() throws Exception {
        String img = photo(Color.RED);
        for (Boolean c : Arrays.asList(null, false)) assertThatThrownBy(() -> run(null, "", img, c)).isInstanceOf(BusinessException.class).hasMessageContaining("confirm");
        assertThatThrownBy(() -> run(null, "", Base64.getEncoder().encodeToString("not a photo".getBytes()), true)).isInstanceOf(BusinessException.class).hasMessageNotContaining("bm90");
        assertThatThrownBy(() -> as(me, () -> runs.accept(me, SalesChannel.PC, "key-image-x1", new Start("PRODUCT_FINDER", null, "coat", null, img, null, null, null, true)))).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN", Long.class)).isZero();
    }

    @Test
    @DisplayName("같은 상품이라거나 사진 속 사람을 말하면 서버의 문장으로 바꾼다. 옷이 없으면 상품을 보이지 않는다")
    void neverTheSameItem() throws Exception {
        String no = coat();
        for (String said : List.of("This is the exact same coat.", "I found it!", "She looks great in this coat.")) {
            model.thenTools(AGENT, new ToolCall("t1", "find_products", Map.of("categories", "OUTER/COAT")));
            model.thenText(AGENT, reply(said, no, BLACK_COAT));
            assertThat(answer(run(null, "", photo(Color.BLACK), true)).toString()).as(said).contains("Here are similar items").doesNotContain(said);
        }
        model.thenTools(AGENT, new ToolCall("t1", "find_products", Map.of("categories", "OUTER/COAT")));
        model.thenText(AGENT, reply("Here are some coats.", no, "null"));   // 옷을 못 읽었는데 모델이 상품을 냈다
        JsonNode a = answer(run(null, "", photo(Color.WHITE), true));
        assertThat(a.path("products").size()).isZero();
        assertThat(a.path("text").asString()).startsWith("We couldn't see a clothing item");
        assertThat(a.path("choices").isObject()).isFalse();
        assertThat(a.at("/search/totalCount").isNumber()).as("찾은 건수를 보이지 않는다").isFalse();
        assertThat(a.path("imageFeatures").isMissingNode()).isTrue();
    }

    @Test
    @DisplayName("사진은 DB, 로그, 임시 파일에 남지 않는다: 성공, 실패, 거절 모두")
    void photoIsNotKept(CapturedOutput log) throws Exception {
        String good = photo(Color.BLUE), broken = Base64.getEncoder().encodeToString(("SECRET-PHOTO" + "x".repeat(200)).getBytes());
        Set<String> files = files();
        model.thenTools(AGENT, new ToolCall("t1", "find_products", Map.of("categories", "OUTER/COAT")));
        model.thenText(AGENT, reply("Similar coats.", coat(), BLACK_COAT));
        run(null, "", good, true);
        model.thenText(AGENT, "not json");
        run(null, "", good, true);
        assertThatThrownBy(() -> run(null, "", broken, true)).isInstanceOf(BusinessException.class);

        String jpegHead = "/9j/", part = good.substring(30, 90), bad = broken.substring(0, 40);
        assertThat(log.getAll()).doesNotContain(part, bad, "SECRET-PHOTO");
        for (byte[] q : jdbc.queryForList("SELECT QUESTION_ENC FROM SYS_AI_RUN WHERE QUESTION_ENC IS NOT NULL", byte[].class)) assertThat(cipher.decryptToString(q)).contains("(photo)").doesNotContain(part, jpegHead).hasSizeLessThan(1_000);
        for (Map<String, Object> c : jdbc.queryForList("SELECT TABLE_NAME t, COLUMN_NAME c FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME LIKE 'SYS_AI_%' AND DATA_TYPE NOT IN ('bigint','int','decimal','datetime','date','char')"))
            assertThat(jdbc.queryForObject("SELECT COALESCE(MAX(OCTET_LENGTH(`" + c.get("c") + "`)),0) FROM " + c.get("t") + (c.get("t").equals("SYS_AI_AGENT_VERSION") ? " WHERE 1=0" : ""), Long.class)).as(c.toString()).isLessThan(8_000);
        assertThat(files()).as("이미지 처리가 만든 임시 파일").isEqualTo(files);
    }

    private static Set<String> files() {
        Set<String> out = new HashSet<>();
        for (File f : new File(System.getProperty("java.io.tmpdir")).listFiles()) if (f.getName().matches("(?i)imageio.*|.*\\.(?:jpe?g|png|webp|tmp)")) out.add(f.getName());
        return out;
    }
}
