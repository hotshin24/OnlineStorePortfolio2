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

/**
 * 발표판에서 모델의 글이 화면으로 나갈 길 (12번, 12-26, 찾기글-1 A, 관리자글-1 A). 가짜 모델이 답의 모든 칸과 도구의 인자에 표시(Zorblax)를 넣고,
 * 화면이 받는 응답 전체에서 그 표시를 찾는다. 실제 DB. 답하지 못한 것도 실패로 보인다: 조용히 지나가지 않게
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiNoModelTextTest extends AiHostileBase {

    private static final String X = "Zorblax";
    private static final List<String> HIDDEN = List.of("OPERATIONS_ASSISTANT", "SALES_ANALYST", "DAILY_CHECK_EXPLAINER", "BUSINESS_SIMULATOR", "PRODUCT_DRAFT");
    /** 답의 모든 칸에 표시 */
    private static final String FULL = ("{'text':'Zorblax is a lovely coat.','tables':[{'ref':'r1','title':'Zorblax','rows':[0],'columns':['styleNm','Zorblax']}],'links':[{'label':'Zorblax','path':'/Zorblax'}],'checkPoints':['Zorblax'],"
            + "'drafts':[{'field':'summary','value':'Zorblax'}],'products':[{'styleNo':'MW26FWCT001','why':'Zorblax'}],'sources':['Zorblax'],'choices':{'question':'Zorblax?','options':[{'kind':'TEXT','value':'Zorblax'},{'kind':'TEXT','value':'Zorblax two'},{'kind':'MAX_PRICE','value':'300000'},{'kind':'ON_SALE','value':'Y'}]},"
            + "'actions':[{'type':'Zorblax','styleNo':'Zorblax'}],'imageFeatures':null,'outfitSet':'Zorblax','advice':'Zorblax'}").replace('\'', '"');

    /** 모양이 바른 답: 검사에 걸려 버려지지 않아야 글이 나갈 길을 본 것이 된다 */
    private static final String PLAIN = "{\"text\":\"Zorblax is a lovely coat.\",\"tables\":[],\"links\":[],\"checkPoints\":[\"Zorblax\"],\"drafts\":[],\"products\":[{\"styleNo\":\"MW26FWCT001\",\"why\":\"Zorblax\"}],\"sources\":[],\"choices\":{\"question\":\"Zorblax?\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"Zorblax\"},{\"kind\":\"MAX_PRICE\",\"value\":\"300000\"},{\"kind\":\"MAX_PRICE\",\"value\":\"500000\"}]}}";

    private void hide(Runnable work) {
        Object was = ReflectionTestUtils.getField(runs, "props");
        AiProperties p = (AiProperties) was;
        ReflectionTestUtils.setField(runs, "props", hidden(p));
        try { work.run(); } finally { ReflectionTestUtils.setField(runs, "props", was); }
    }

    /** 지금 설정에서 숨긴 도우미만 바꾼다. 설정의 칸이 늘어도 돌게 이름으로 채운다 */
    private static AiProperties hidden(AiProperties p) {
        java.lang.reflect.RecordComponent[] cs = AiProperties.class.getRecordComponents();
        try {
            Object[] v = new Object[cs.length];
            for (int i = 0; i < v.length; i++) v[i] = cs[i].getName().equals("hiddenChats") ? HIDDEN : cs[i].getName().equals("finderServerText") ? (Object) true : cs[i].getAccessor().invoke(p);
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

    @ParameterizedTest(name = "{0}")
    @DisplayName("고객의 상품 찾기: 찾음, 인자에 섞은 말, 견줌, 상품 정보, 조회 없음, 읽을 수 없는 답")
    @ValueSource(strings = {"found", "args", "compare", "info", "nothing", "broken", "bad-tool", "prose", "found2", "info2", "nothing2"})
    void finder(String how) {
        AiSubject.Member me = member();
        String a = "PRODUCT_FINDER";
        String FULL = how.endsWith("2") ? PLAIN : AiNoModelTextTest.FULL;
        switch (how.replace("2", "")) {
            case "found" -> model.thenTools(a, new ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000))).thenText(a, FULL);
            case "args" -> model.thenTools(a, new ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000, "color", X, "material", X, "size", X, "gender", X, "category", X, "keyword", X))).thenTools(a, new ToolCall("t2", "find_products", Map.of("maxPrice", 100_000_000, "material", X))).thenText(a, FULL);
            case "compare" -> model.thenTools(a, new ToolCall("t1", "compare_products", Map.of("styleNos", "MW26FWCT001,MW26FWKN002", "size", X))).thenText(a, FULL);
            case "info" -> model.thenTools(a, new ToolCall("t1", "product_info", Map.of("styleNo", "MW26FWCT001"))).thenText(a, FULL);
            case "nothing" -> model.thenText(a, FULL);
            case "broken" -> model.thenText(a, "{\"text\":\"" + X).thenText(a, "{\"text\":\"" + X);
            case "bad-tool" -> model.thenTools(a, new ToolCall("t1", X, Map.of(X, X))).thenText(a, FULL);
            default -> model.thenText(a, X + " says hello").thenText(a, X + " says hello");
        }
        Map<String, Object> r = customer(me, "nmt-find-" + how, new Start(a, null, "Show me coats.", null));
        clean(r);
        if (how.endsWith("2")) assertThat(r.get("answer")).as(shown(r) + " / " + jdbc.queryForList("SELECT AI_RUN_STATUS_CD, FAILURE_REASON_CD FROM SYS_AI_RUN") + jdbc.queryForList("SELECT * FROM SYS_AI_MODEL_CALL") + calls()).isNotNull();
        if (how.endsWith("2")) assertThat(((Map<?, ?>) r.get("answer")).get("text").toString()).as(shown(r)).isNotBlank();
        // 이어 묻기와 다시 열기
        model.clear();
        model.thenText(a, FULL);
        Map<String, Object> next = customer(me, "nmt-find2-" + how, new Start(a, (String) r.get("conversationNo"), "What about another one?", null));
        clean(next);
        clean(runs.get(me, (String) r.get("runNo")));
    }

    @Test
    @DisplayName("숨긴 도우미 다섯: 새로 묻기, 앞 대화에 이어 묻기가 모두 막히고, 숨기기 전에 물은 답을 다시 열어도 모델의 글이 없다")
    void hiddenAgents() {
        AiSubject me = login(1);
        java.util.List<String> leaks = new java.util.ArrayList<>();
        for (String a : HIDDEN) {
            model.clear();
            switch (a) {
                case OPS -> model.thenTools(a, new ToolCall("t", "stock_search", Map.of())).thenText(a, json("Zorblax 재고를 조회했습니다."));
                case SALES -> model.thenTools(a, new ToolCall("t", "product_stat", Map.of("from", "2026-10-01", "to", "2026-12-05"))).thenText(a, json("Zorblax 판매를 조회했습니다."));
                case "DAILY_CHECK_EXPLAINER" -> model.thenTools(a, new ToolCall("t", "batch_runs", Map.of())).thenText(a, json("Zorblax 실행을 조회했습니다."));
                default -> model.thenText(a, json("Zorblax 자료를 조회했습니다."));
            }
            Map<String, Object> old = ask(me, a, "nmt-old-" + a, "정리해 주세요.");
            hide(() -> {
                assertThat(catchThrowableOfType(BusinessException.class, () -> accept(me, a, "nmt-new-" + a, null, "정리해 주세요."))).as(a + " 새로").isNotNull();
                assertThat(catchThrowableOfType(BusinessException.class, () -> accept(me, a, "nmt-next-" + a, (String) old.get("conversationNo"), "이어서"))).as(a + " 이어서").isNotNull();
                if (shown(runs.get(me, (String) old.get("runNo"))).contains(X)) leaks.add(a);
            });
        }
        assertThat(leaks).as("숨긴 뒤에도 앞 답의 글이 나가는 도우미").isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("숨기지 않은 관리자 도우미의 1:1")
    @ValueSource(strings = {"PRICE_REVIEW", "PRICE_REVIEW/대기 0건", "AD_LABEL_REVIEW"})
    void stillOpen(String how) {
        String a = how.split("/")[0], no = "PCR-20261113-002";
        Map<String, Object> w = jdbc.queryForMap("SELECT PRICE_CHANGE_APPROVAL_STATUS_CD S, APPROVAL_DECIDED_BY_ADMIN_USER_ID A, APPROVAL_DECIDED_AT D, APPROVAL_COMMENT_CN C FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO=?", no);
        if (how.equals("PRICE_REVIEW")) jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD='PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID=NULL, APPROVAL_DECIDED_AT=NULL, APPROVAL_COMMENT_CN=NULL WHERE PRICE_CHANGE_REQUEST_NO=?", no);
        try { open(a, how); } finally { jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD=?, APPROVAL_DECIDED_BY_ADMIN_USER_ID=?, APPROVAL_DECIDED_AT=?, APPROVAL_COMMENT_CN=? WHERE PRICE_CHANGE_REQUEST_NO=?", w.get("S"), w.get("A"), w.get("D"), w.get("C"), no); }
    }

    private void open(String a, String how) {
        AiSubject me = login(1);
        if (a.equals("PRICE_REVIEW")) model.thenTools(a, new ToolCall("t", "price_requests", Map.of("approval", "PENDING"))).thenText(a, "{\"picks\":[{\"item\":\"REQUEST_LIST\",\"styleNo\":null,\"ref\":\"r2\"},{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"text\":\"Zorblax\",\"tables\":[],\"links\":[],\"checkPoints\":[\"Zorblax\"]}");
        else model.thenText(a, FULL);
        hide(() -> {
            Start s = new Start(a, null, "점검해 주세요.", a.equals("PRICE_REVIEW") ? null : new Context("STYLE_DETAIL", "MW26FWCT001"));
            Map<String, Object> r = done(me, (String) as(me, () -> runs.accept(me, null, "nmt-open-" + Math.abs(how.hashCode()), s)).run().get("runNo"));
            clean(r);
            if (!a.equals("PRICE_REVIEW")) assertThat(r.get("status")).as(shown(r)).isIn("SUCCEEDED", "PARTIALLY_SUCCEEDED");
            else assertThat(r.get("status")).as("고르기만 하는 도우미가 글을 쓰면 답을 통째로 버린다 " + shown(r)).isEqualTo("FAILED");
            if (!a.equals("PRICE_REVIEW")) return;
            model.clear();   // 바른 모양이면 답이 나오고 글은 서버의 것이다
            model.thenTools(a, new ToolCall("t", "price_requests", Map.of("approval", "PENDING"))).thenText(a, "{\"picks\":[{\"item\":\"REQUEST_LIST\",\"styleNo\":null,\"ref\":\"r2\"},{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}");
            Map<String, Object> good = ask(me, a, "nmt-good-" + Math.abs(how.hashCode()), "결재할 요청이 있나요?");
            clean(good);
            assertThat(good.get("status")).as(shown(good)).isIn("SUCCEEDED", "PARTIALLY_SUCCEEDED");
        });
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("고객의 다른 도우미: 스타일리스트, 음성, 상품 설명")
    @ValueSource(strings = {"STYLIST", "VOICE_SHOPPING"})
    void otherCustomer(String a) {
        AiSubject.Member me = member();
        if (a.equals("STYLIST")) model.thenTools(a, new ToolCall("t1", "outfit_sets", Map.of("parts", "TOP,BOTTOM,SHOES"))).thenText(a, PLAIN);
        else if (a.equals("VOICE_SHOPPING")) model.thenTools(a, new ToolCall("t1", "find_products", Map.of("maxPrice", 100_000_000))).thenText(a, PLAIN);
        else model.thenTools(a, new ToolCall("t1", "product_info", Map.of("styleNo", "MW26FWCT001"))).thenText(a, PLAIN);
        String q = a.equals("SIZE_HELPER") ? "Explain how this product is cut and what its garment measurements mean." : a.equals("STYLIST") ? "A men's weekend outfit, up to ₩800,000." : "코트 보여 줘";
        Map<String, Object> r = customer(me, "nmt-cust-" + a, new Start(a, null, q, a.equals("SIZE_HELPER") ? new Context("STYLE_DETAIL", "MW26FWCT001") : a.equals("STYLIST") ? new Context("STYLIST", null) : null));
        clean(r);
        assertThat(r.get("answer")).as("답이 버려지지 않아야 글이 나갈 길을 본 것이다 " + shown(r) + calls()).isNotNull();
    }

    @Test
    @DisplayName("고객의 상품 설명 (Find my size의 물음 넷): 모델의 글이 나가는지")
    void fitNotes() {
        AiSubject.Member me = member();
        model.thenTools("SIZE_HELPER", new ToolCall("t1", "product_info", Map.of("styleNo", "MW26FWCT001"))).thenText("SIZE_HELPER", PLAIN);
        clean(done(me, (String) as(me, () -> runs.ask(me, SalesChannel.PC, "0a0a0a0a-1111-4222-8333-444444444444", "SIZE_HELPER", "MW26FWCT001", "FIT")).run().get("runNo")));
    }
}
