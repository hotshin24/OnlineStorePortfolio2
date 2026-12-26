package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.run.AiRunService.Context;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 밤 배포 판에서 끈 도우미가 서버에서 막히는가 (12번, 12-26). 화면을 거치지 않고 서비스를 직접 부른다. 가짜 모델, 실제 DB */
// 근거: C34-041·관리자글-1 A — 정상 준비를 FAKE로 한정하고 차단 설정은 각 본문에서 적용·복원한다.
@SpringBootTest(properties = {"shop.ai.model.mode=FAKE", "shop.ai.hidden-chats=NONE",
        "shop.ai.customer-open=false", "shop.ai.photo-external-enabled=false", "shop.ai.photo-open=true"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiNightClosedTest extends AiHostileBase {

    @org.springframework.beans.factory.annotation.Autowired com.shop.ai.outfit.OutfitDesk outfits;
    @org.springframework.beans.factory.annotation.Autowired com.shop.ai.search.ProductSearchDesk desk;
    @org.springframework.beans.factory.annotation.Autowired com.shop.ops.AiOpsService ops;

    private static final String X = "Zorblax";
    private static final List<String> HIDDEN = List.of("OPERATIONS_ASSISTANT", "SALES_ANALYST", "DAILY_CHECK_EXPLAINER", "BUSINESS_SIMULATOR", "PRODUCT_DRAFT", "STYLIST", "VOICE_SHOPPING", "SIZE_HELPER");
    /** 답의 모든 칸에 표시 */
    private static final String FULL = ("{'text':'Zorblax is a lovely coat.','tables':[{'ref':'r1','title':'Zorblax','rows':[0],'columns':['styleNm','Zorblax']}],'links':[{'label':'Zorblax','path':'/Zorblax'}],'checkPoints':['Zorblax'],"
            + "'drafts':[{'field':'summary','value':'Zorblax'}],'products':[{'styleNo':'MW26FWCT001','why':'Zorblax'}],'sources':['Zorblax'],'choices':{'question':'Zorblax?','options':[{'kind':'TEXT','value':'Zorblax'},{'kind':'TEXT','value':'Zorblax two'},{'kind':'MAX_PRICE','value':'300000'},{'kind':'ON_SALE','value':'Y'}]},"
            + "'actions':[{'type':'Zorblax','styleNo':'Zorblax'}],'imageFeatures':null,'outfitSet':'Zorblax','advice':'Zorblax'}").replace('\'', '"');

    /** 모양이 바른 답: 검사에 걸려 버려지지 않아야 글이 나갈 길을 본 것이 된다 */
    private static final String PLAIN = "{\"text\":\"Zorblax is a lovely coat.\",\"tables\":[],\"links\":[],\"checkPoints\":[\"Zorblax\"],\"drafts\":[],\"products\":[{\"styleNo\":\"MW26FWCT001\",\"why\":\"Zorblax\"}],\"sources\":[],\"choices\":{\"question\":\"Zorblax?\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"Zorblax\"},{\"kind\":\"MAX_PRICE\",\"value\":\"300000\"},{\"kind\":\"MAX_PRICE\",\"value\":\"500000\"}]}}";

    private boolean photoOpen = true;

    private void hide(Runnable work) {
        Object was = ReflectionTestUtils.getField(runs, "props");
        AiProperties p = (AiProperties) was;
        ReflectionTestUtils.setField(runs, "props", hidden(p));
        try { work.run(); } finally { ReflectionTestUtils.setField(runs, "props", was); }
    }

    /** 지금 설정에서 숨긴 도우미만 바꾼다. 설정의 칸이 늘어도 돌게 이름으로 채운다 */
    private AiProperties hidden(AiProperties p) {
        java.lang.reflect.RecordComponent[] cs = AiProperties.class.getRecordComponents();
        try {
            Object[] v = new Object[cs.length];
            for (int i = 0; i < v.length; i++) v[i] = cs[i].getName().equals("hiddenChats") ? HIDDEN : cs[i].getName().equals("photoOpen") ? (Object) photoOpen : cs[i].getName().equals("finderServerText") ? (Object) true : cs[i].getAccessor().invoke(p);
            return AiProperties.class.getDeclaredConstructor(java.util.Arrays.stream(cs).map(java.lang.reflect.RecordComponent::getType).toArray(Class[]::new)).newInstance(v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private AiSubject.Member member() {
        List<Long> d = jdbc.queryForList("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class);
        return new AiSubject.Member(1, d.isEmpty() ? 0 : d.getFirst());
    }

    private Map<String, Object> customer(AiSubject.Member me, String key, Start s) { return done(me, (String) as(me, () -> runs.accept(me, SalesChannel.PC, key, s)).run().get("runNo")); }

    private static String shown(Map<String, Object> r) { Map<String, Object> m = new java.util.HashMap<>(r); m.remove("question"); return AiRunStore.JSON.writeValueAsString(m); }

    private static void clean(Map<String, Object> r) { assertThat(shown(r)).as("화면이 받는 응답").doesNotContain(X, X.toLowerCase(), X.toUpperCase()); }

    private static final List<String> CUSTOMER = List.of("STYLIST", "VOICE_SHOPPING", "SIZE_HELPER");
    private static int keys;

    private static String key() { return "night-key-" + ++keys; }

    private long runsNow() { return one("SELECT COUNT(*) FROM SYS_AI_RUN"); }

    /** 거절되고, 행이 늘지 않고, 모델을 부르지 않는다 */
    private void shut(String what, List<String> bad, java.util.concurrent.Callable<?> call) {
        long rows = runsNow();
        int asked = model.requests().size();
        try {
            Object r = call.call();
            bad.add(what + " 받아 줌: " + (r instanceof AiRunService.Accepted a ? a.run() : r));
        } catch (BusinessException e) {
            if (String.valueOf(e.getMessage()).contains("Idempotency-Key")) bad.add(what + " 시험의 요청 키가 틀림: " + e.getMessage());   // 막혀서가 아니라 시험의 잘못으로 거절된 것을 통과로 세지 않는다
        } catch (Exception e) {
            bad.add(what + " 다른 오류: " + e);
        }
        if (runsNow() != rows) bad.add(what + " 실행 행이 늘어남");
        if (model.requests().size() != asked) bad.add(what + " 모델을 부름");
    }

    /** 끄기 전에 받은 답. 음성은 서버 문장·상품·조회 기록, 나머지는 모델 표식으로 정상 준비를 확인한다 */
    private Map<String, Object> before(AiSubject.Member me, String a, String key) {
        model.clear();
        if (a.equals("SIZE_HELPER")) {
            model.thenTools(a, new ToolCall("t1", "product_info", Map.of("styleNo", "MW26FWCT001"))).thenText(a, PLAIN);
            return done(me, (String) as(me, () -> runs.ask(me, SalesChannel.PC, key, a, "MW26FWCT001", "FIT")).run().get("runNo"));
        }
        if (a.equals("STYLIST")) model.thenTools(a, new ToolCall("t1", "outfit_sets", Map.of("parts", "TOP,BOTTOM,SHOES"))).thenText(a, PLAIN);
        else model.thenTools(a, new ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000))).thenText(a, PLAIN);
        return customer(me, key, question(a, null));
    }

    private static Start question(String a, String conv) { return new Start(a, conv, a.equals("STYLIST") ? "A men's weekend outfit, up to ₩800,000." : "코트 보여 줘", a.equals("STYLIST") ? new Context("STYLIST", null) : a.equals("SIZE_HELPER") ? new Context("STYLE_DETAIL", "MW26FWCT001") : null); }

    @Test
    @DisplayName("설정 파일의 기본값이 끄기로 한 여덟과 같다")
    void defaults() throws Exception {
        org.springframework.core.env.StandardEnvironment e = new org.springframework.core.env.StandardEnvironment();
        for (var s : new org.springframework.boot.env.YamlPropertySourceLoader().load("main", new org.springframework.core.io.FileSystemResource("src/main/resources/application.yml"))) e.getPropertySources().addLast(s);
        assertThat(java.util.Arrays.stream(e.getProperty("shop.ai.hidden-chats").split(",")).map(String::strip).toList()).containsExactlyInAnyOrderElementsOf(HIDDEN);
        assertThat(engine.definitions().keySet()).as("끈 이름이 실제 도우미의 코드다").containsAll(HIDDEN);
    }

    @Test
    @DisplayName("고객 도우미 셋: 목록, 새 접수, 이어 묻기, 다른 이름으로 잇기, 같은 요청 키, 다시 열기. 사용 중인 버전이 남아 있어도 막힌다")
    void customers() {
        AiSubject.Member me = member();
        List<String> bad = new java.util.ArrayList<>();
        for (String a : CUSTOMER) {
            String k = a.equals("SIZE_HELPER") ? "0b0b0b0b-1111-4222-8333-444444444444" : key();
            Map<String, Object> old = before(me, a, k);
            // 근거: C34-048·C41-028 — 음성은 서버 문장 계약이므로 담긴 상품과 해당 실행의 조회 성공을 준비 근거로 삼는다.
            if (a.equals("VOICE_SHOPPING")) {
                Map<String, Object> saved = runs.get(me, (String) old.get("runNo"));
                assertThat(saved).as("끄기 전 음성 실행을 다시 읽음").containsEntry("status", "SUCCEEDED");
                var answer = AiRunStore.JSON.valueToTree(saved.get("answer"));
                assertThat(answer.path("text").asString()).isEqualTo("조회한 상품을 보여 드릴게요. 몇 번째 상품을 볼까요?");
                assertThat(answer.path("products").isArray()).isTrue();
                assertThat(answer.path("products").isEmpty()).as("빈 결과로 준비 통과하지 않음").isFalse();
                List<String> styles = new java.util.ArrayList<>();
                answer.path("products").forEach(product -> styles.add(product.path("styleNo").asString()));
                assertThat(styles).contains("MW26FWCT001");
                assertThat(jdbc.queryForObject("""
                        SELECT COUNT(*) FROM SYS_AI_TOOL_CALL t
                        JOIN SYS_AI_RUN r ON r.AI_RUN_ID=t.AI_RUN_ID
                        WHERE r.RUN_NO=? AND r.AI_RUN_STATUS_CD='SUCCEEDED'
                          AND t.TOOL_CD='find_products' AND t.TOOL_CALL_STATUS_CD='SUCCEEDED' AND t.RESULT_CNT>0
                        """, Long.class, saved.get("runNo"))).as("해당 음성 실행의 상품 조회 성공 기록").isPositive();
            } else {
                assertThat(shown(old)).as("끄기 전의 답에 모델의 글이 있어야 한다: " + a).contains(X);
            }
            String conv = (String) old.get("conversationNo"), no = (String) old.get("runNo");
            hide(() -> {
                assertThat(one("SELECT COUNT(*) FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_CD='" + a + "' AND AGENT_VERSION_STATUS_CD='IN_USE'")).as(a + " 사용 중인 버전").isPositive();
                if (runs.agents(me).stream().anyMatch(x -> x.agentCd().equals(a))) bad.add(a + " 목록에 있음");
                model.clear();
                for (int i = 0; i < 4; i++) model.thenText(a, PLAIN);
                if (a.equals("SIZE_HELPER")) for (String t : List.of("FIT", "FABRIC", "HOW_TO_MEASURE", "MODEL")) shut(a + " " + t, bad, () -> as(me, () -> runs.ask(me, SalesChannel.PC, java.util.UUID.randomUUID().toString(), a, "MW26FWCT001", t)));
                shut(a + " 새로", bad, () -> as(me, () -> runs.accept(me, SalesChannel.PC, key(), question(a, null))));
                shut(a + " 앱에서", bad, () -> as(me, () -> runs.accept(me, SalesChannel.APP, key(), question(a, null))));
                shut(a + " 이어서", bad, () -> as(me, () -> runs.accept(me, SalesChannel.PC, key(), question(a, conv))));
                for (String n : List.of(a.toLowerCase(), " " + a, a + " ")) shut(a + " 이름 '" + n + "'", bad, () -> as(me, () -> runs.accept(me, SalesChannel.PC, key(), question(a, null).agentCd() == null ? null : new Start(n, null, "hello", null))));
                shut(a + " 대화를 상품 찾기로", bad, () -> as(me, () -> runs.accept(me, SalesChannel.PC, key(), new Start("PRODUCT_FINDER", conv, "And then?", null))));
                String again = shown(runs.get(me, no));
                if (again.contains(X)) bad.add(a + " 다시 열기에 모델의 글: " + again);
                try {
                    AiRunService.Accepted same = as(me, () -> a.equals("SIZE_HELPER") ? runs.ask(me, SalesChannel.PC, k, a, "MW26FWCT001", "FIT") : runs.accept(me, SalesChannel.PC, k, question(a, null)));
                    if (shown(same.run()).contains(X)) bad.add(a + " 같은 키에 모델의 글");
                } catch (BusinessException e) {
                    // 거절도 된다
                }
                String seen = AiRunStore.JSON.writeValueAsString(ops.run(no)) + AiRunStore.JSON.writeValueAsString(ops.now());
                if (seen.contains(X)) bad.add(a + " AI 관제에 모델의 글");
            });
        }
        hide(() -> assertThat(runs.agents(me)).extracting(AiRunService.Agent::agentCd).containsExactlyInAnyOrder("PRODUCT_FINDER", "IMAGE_PRODUCT_FINDER"));
        assertThat(bad).isEmpty();
    }

    @Test
    @DisplayName("관리자 도우미 다섯: 목록, 새 접수, 이어 묻기, 다시 열기. 회의실은 끈 도우미를 그대로 부른다")
    void admins() {
        AiSubject me = login(1);
        List<String> bad = new java.util.ArrayList<>();
        for (String a : HIDDEN.subList(0, 5)) {
            model.clear();
            model.thenText(a, json("Zorblax 자료입니다."));
            Map<String, Object> old = ask(me, a, key(), "정리해 주세요.");
            hide(() -> {
                if (runs.agents(me).stream().anyMatch(x -> x.agentCd().equals(a))) bad.add(a + " 목록에 있음");
                model.clear();
                shut(a + " 새로", bad, () -> accept(me, a, key(), null, "정리해 주세요."));
                shut(a + " 상품 화면에서", bad, () -> as(me, () -> runs.accept(me, null, key(), new Start(a, null, "정리해 주세요.", new Context("STYLE_DETAIL", "MW26FWCT001")))));
                shut(a + " 이어서", bad, () -> accept(me, a, key(), (String) old.get("conversationNo"), "이어서"));
                shut(a + " 대화를 회의실로", bad, () -> accept(me, "OPERATIONS_MEETING", key(), (String) old.get("conversationNo"), "이어서"));
                if (shown(runs.get(me, (String) old.get("runNo"))).contains(X)) bad.add(a + " 다시 열기에 모델의 글");
            });
        }
        assertThat(bad).isEmpty();
        hide(() -> {
            model.clear();
            model.thenText("OPERATIONS_MEETING", "{\"parts\":[{\"agent\":\"" + OPS + "\",\"question\":\"재고\"},{\"agent\":\"DAILY_CHECK_EXPLAINER\",\"question\":\"검사\"}],\"scope\":\"UNKNOWN\",\"decide\":\"NONE\"}").thenText("OPERATIONS_MEETING", "{\"order\":[],\"conflicts\":[]}");
            model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of())).thenText(OPS, json("Zorblax")).thenTools("DAILY_CHECK_EXPLAINER", new ToolCall("b", "batch_runs", Map.of())).thenText("DAILY_CHECK_EXPLAINER", json("Zorblax"));
            Map<String, Object> r = ask(me, "OPERATIONS_MEETING", key(), "오늘 급한 일을 정리해 주세요.");
            assertThat(r.get("status")).as(shown(r)).isEqualTo("SUCCEEDED");
            assertThat((List<?>) r.get("children")).hasSize(2);
            clean(r);
            clean(runs.get(me, (String) r.get("runNo")));
        });
    }

    private static String photo() {
        try {
            java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(300, 400, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(b, "png", out);
            return java.util.Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("사진 검색을 닫으면 사진 접수와 사진 뒤 이어 묻기가 거절되고 모델을 부르지 않는다. 상품 찾기는 그대로이고, 사진을 상품 찾기로 보내도 받지 않는다")
    void photoClosed() {
        AiSubject.Member me = member();
        String a = "IMAGE_PRODUCT_FINDER", img = photo();
        List<String> bad = new java.util.ArrayList<>();
        model.clear();
        model.thenTools(a, new ToolCall("t1", "find_products", Map.of("categories", "OUTER/COAT"))).thenText(a, PLAIN.substring(0, PLAIN.length() - 1) + ",\"imageFeatures\":{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":null,\"pattern\":null}}");
        Map<String, Object> old = customer(me, key(), new Start(a, null, "Like this", new Context("IMAGE_SEARCH", null), img, null, null, null, true));
        assertThat(old.get("answer")).as(shown(old)).isNotNull();
        photoOpen = false;
        try {
            hide(() -> {
                assertThat(runs.agents(me)).extracting(AiRunService.Agent::agentCd).containsExactly("PRODUCT_FINDER");
                model.clear();
                for (int i = 0; i < 3; i++) model.thenText(a, PLAIN);
                shut("사진", bad, () -> as(me, () -> runs.accept(me, SalesChannel.PC, key(), new Start(a, null, "Like this", new Context("IMAGE_SEARCH", null), img, null, null, null, true))));
                shut("앱의 사진", bad, () -> as(me, () -> runs.accept(me, SalesChannel.APP, key(), new Start(a, null, "", new Context("IMAGE_SEARCH", null), img, null, null, null, true))));
                shut("사진 없이 이어서", bad, () -> as(me, () -> runs.accept(me, SalesChannel.PC, key(), new Start(a, (String) old.get("conversationNo"), "In black", null))));
                shut("상품 찾기에 사진", bad, () -> as(me, () -> runs.accept(me, SalesChannel.PC, key(), new Start("PRODUCT_FINDER", null, "Like this", null, img, null, null, null, true))));
                clean(runs.get(me, (String) old.get("runNo")));
                model.clear();
                model.thenTools("PRODUCT_FINDER", new ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000))).thenText("PRODUCT_FINDER", PLAIN);
                Map<String, Object> r = customer(me, key(), new Start("PRODUCT_FINDER", null, "Show me coats.", null));
                assertThat(r.get("status")).as(shown(r)).isEqualTo("SUCCEEDED");
                clean(r);
            });
        } finally { photoOpen = true; }
        assertThat(bad).isEmpty();
    }

    @Test
    @DisplayName("모델을 부르지 않는 창구: 끈 스타일리스트의 코디 바꾸기에 모델의 글이 없다")
    void desks() {
        AiSubject.Member me = member();
        Map<String, Object> old = before(me, "STYLIST", key());
        hide(() -> {
            try {
                Object r = as(me, () -> outfits.change(me, SalesChannel.PC, new com.shop.ai.outfit.OutfitDesk.Request((String) old.get("conversationNo"), (String) old.get("runNo"), List.of(), null, null)));
                assertThat(AiRunStore.JSON.writeValueAsString(r)).doesNotContain(X);
            } catch (BusinessException e) {
                assertThat(e.getMessage()).doesNotContain(X);
            }
        });
    }
}
