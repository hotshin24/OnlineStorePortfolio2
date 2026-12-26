package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 세 회차에서 이야기하는 상품이 말없이 바뀌지 않는가 (12번, 12-26). 총괄이 범위를 맞게도 틀리게도 고른다. 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingThreadTest extends AiHostileBase {

    private static final String MEETING = "OPERATIONS_MEETING", PRICE = "PRICE_REVIEW", ONE = "PCR-20261105-002", TWO = "PCR-20261112-001", COAT = "PCR-20261113-002";
    private static final String PICKS = "{\"picks\":[{\"item\":\"REQUEST_LIST\",\"styleNo\":null,\"ref\":\"r2\"},{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}";
    private List<Map<String, Object>> was;

    private void pending(String... nos) {
        if (was == null) was = jdbc.queryForList("SELECT PRICE_CHANGE_REQUEST_NO N, APPROVAL_DECIDED_BY_ADMIN_USER_ID A, APPROVAL_DECIDED_AT D, APPROVAL_COMMENT_CN C, PRICE_CHANGE_APPROVAL_STATUS_CD S FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO IN ('" + ONE + "','" + TWO + "','" + COAT + "')");
        for (String n : nos) jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD='PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID=NULL, APPROVAL_DECIDED_AT=NULL, APPROVAL_COMMENT_CN=NULL WHERE PRICE_CHANGE_REQUEST_NO=?", n);
    }

    private void decided(String no) {
        for (Map<String, Object> w : was) if (w.get("N").equals(no)) jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD=?, APPROVAL_DECIDED_BY_ADMIN_USER_ID=?, APPROVAL_DECIDED_AT=?, APPROVAL_COMMENT_CN=? WHERE PRICE_CHANGE_REQUEST_NO=?", w.get("S"), w.get("A"), w.get("D"), w.get("C"), no);
    }

    @AfterEach
    void back() {
        if (was != null) { decided(ONE); decided(TWO); decided(COAT); was = null; }
    }

    private static final String COAT_NO = "MW26FWCT001", KNIT_NO = "MW26FWKN002";

    private Map<String, Object> turn(AiSubject s, String key, String scope, String question, Object conversation, String... agents) {
        model.clear();
        model.thenText(MEETING, "{\"scope\":\"" + scope + "\",\"parts\":[" + String.join(",", java.util.Arrays.stream(agents).map(a -> "{\"agent\":\"" + a + "\",\"question\":\"조회\"}").toList()) + "]}").thenText(MEETING, "{\"order\":[],\"conflicts\":[]}");
        for (String a : agents) switch (a) {
            case PRICE -> model.thenTools(PRICE, new ToolCall("p", "price_requests", Map.of("approval", "PENDING"))).thenText(PRICE, PICKS);
            case OPS -> model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of())).thenText(OPS, json("읽음"));
            default -> model.thenTools(SALES, new ToolCall("s", "product_stat", Map.of("from", "2026-10-01", "to", "2026-12-05"))).thenText(SALES, json("읽음"));
        }
        return done(s, accept(s, MEETING, "thread-" + key, (String) conversation, question));
    }

    private static Map<?, ?> meeting(Map<String, Object> r) { return AiRunStore.JSON.convertValue(((Map<?, ?>) r.get("answer")).get("meeting"), Map.class); }

    /** 결론과 갈린 판단, 도우미가 끝난 때의 값에 나온 상품 */
    private static java.util.Set<String> about(Map<String, Object> r) {
        java.util.Set<String> l = new java.util.TreeSet<>();
        for (String k : List.of("products", "conflicts")) if (meeting(r).get(k) instanceof List<?> x) x.forEach(p -> l.add(String.valueOf(((Map<?, ?>) p).get("styleNo"))));
        return l;
    }

    private static final String SECOND = "판매 실적과 재고 상황을 고려하면 지금 꼭 필요할까요?", THIRD = "비율을 낮추거나 그대로 두는 경우를 비교해 주세요.";

    @ParameterizedTest(name = "1차 범위 {0}")
    @DisplayName("기다리는 요청이 하나: 매출과 재고만 부른 2차, 가격만 부른 3차까지 그 상품이다. 총괄이 이어 묻는 회차의 범위를 잘못 골라도 같다")
    @ValueSource(strings = {"UNKNOWN/ONE", "UNKNOWN/ALL", "UNKNOWN/UNKNOWN", "ALL/ONE", "ALL/ALL", "ALL/UNKNOWN", "ONE/ALL"})
    void samePruduct(String scopes) {
        pending(COAT);
        AiSubject me = login(1);
        String a = scopes.split("/")[0], b = scopes.split("/")[1], k = scopes.replace("/", "-");
        Map<String, Object> r = turn(me, k + "-1", a, "현재 결재 대기 중인 할인 요청을 검토해 주세요.", null, PRICE, OPS);
        assertThat(about(r)).as("1차 " + meeting(r)).containsExactly(COAT_NO);
        r = turn(me, k + "-2", b, SECOND, r.get("conversationNo"), SALES, OPS);
        assertThat(meeting(r).get("ask")).isNull();
        assertThat(about(r)).as("2차 " + meeting(r)).containsExactly(COAT_NO);
        r = turn(me, k + "-3", b, THIRD, r.get("conversationNo"), PRICE);
        assertThat(about(r)).as("3차 " + meeting(r)).containsExactly(COAT_NO);
    }

    @Test
    @DisplayName("1차에 갈린 판단이 없던 요청(재고가 넉넉함)도 2차와 3차의 대상으로 이어진다")
    void withoutConflict() {
        pending(COAT);
        String mine = "FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE c.STYLE_ID = 1";
        List<Map<String, Object>> before = jdbc.queryForList("SELECT t.STOCK_ID, t.NORMAL_QTY, t.SOLD_OUT_AT, t.FIRST_GENERAL_ORDERABLE_AT " + mine);
        for (Map<String, Object> s : before) jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 500, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, '2026-12-01 00:00:00') WHERE STOCK_ID = ?", s.get("STOCK_ID"));
        try {
            AiSubject me = login(1);
            Map<String, Object> r = turn(me, "plain-1", "UNKNOWN", "현재 결재 대기 중인 할인 요청을 검토해 주세요.", null, PRICE, OPS);
            assertThat(String.valueOf(meeting(r).get("conflicts"))).as("재고는 갈리지 않았다").doesNotContain("재고가 적음, sides=[{agent=가격 결재 도우미, fact=가격 변경 요청 " + ONE);
            r = turn(me, "plain-2", "ALL", SECOND, r.get("conversationNo"), SALES, OPS);
            assertThat(about(r)).as("2차 " + meeting(r)).containsExactly(COAT_NO);
            r = turn(me, "plain-3", "ALL", THIRD, r.get("conversationNo"), PRICE);
            assertThat(about(r)).as("3차 " + meeting(r)).containsExactly(COAT_NO);
        } finally {
            for (Map<String, Object> s : before) jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, SOLD_OUT_AT = ?, FIRST_GENERAL_ORDERABLE_AT = ? WHERE STOCK_ID = ?", s.get("NORMAL_QTY"), s.get("SOLD_OUT_AT"), s.get("FIRST_GENERAL_ORDERABLE_AT"), s.get("STOCK_ID"));
        }
    }

    @Test
    @DisplayName("앞 회차에 요청이 있는 상품이 둘이면, 대상을 말하지 않은 2차는 하나를 고르지 않고 되묻는다. 고르면 3차까지 그것이다")
    void twoThenAsk() {
        pending(ONE, COAT);
        AiSubject me = login(1);
        Map<String, Object> r = turn(me, "two-1", "ALL", "기다리는 할인 요청을 전부 정리해 주세요.", null, PRICE, OPS);
        assertThat(about(r)).contains(COAT_NO, KNIT_NO);
        r = turn(me, "two-2", "ONE", SECOND, r.get("conversationNo"), SALES, OPS);
        assertThat(meeting(r).get("ask")).as("2차 " + meeting(r)).isNotNull();
        r = turn(me, "two-3", "ONE", COAT, r.get("conversationNo"), PRICE, OPS);
        assertThat(about(r)).as("고른 뒤 " + meeting(r)).containsExactly(COAT_NO);
        r = turn(me, "two-4", "ALL", SECOND, r.get("conversationNo"), SALES, OPS);
        assertThat(about(r)).as("고른 뒤의 이어 묻기 " + meeting(r)).containsExactly(COAT_NO);
    }

    @ParameterizedTest(name = "3차 범위 {0}")
    @DisplayName("2차에서 되물었는데 고르지 않고 다시 물으면, 총괄이 범위를 무엇으로 골라도 한 상품을 골라 답하지 않는다")
    @ValueSource(strings = {"ONE", "ALL", "UNKNOWN"})
    void askedButNotChosen(String scope) {
        pending(ONE, COAT);
        AiSubject me = login(1);
        Map<String, Object> r = turn(me, "skip-1-" + scope, "ALL", "기다리는 할인 요청을 전부 정리해 주세요.", null, PRICE, OPS);
        r = turn(me, "skip-2-" + scope, "ONE", SECOND, r.get("conversationNo"), SALES, OPS);
        assertThat(meeting(r).get("ask")).as("2차 " + meeting(r)).isNotNull();
        r = turn(me, "skip-3-" + scope, scope, THIRD, r.get("conversationNo"), PRICE);
        assertThat(meeting(r).get("ask")).as("3차 " + meeting(r)).isNotNull();
    }

    @Test
    @DisplayName("사람이 다른 상품을 말하면 바뀌고, 그다음의 이어 묻기는 처음 상품이 아니라 바꾼 상품이다")
    void switched() {
        pending(COAT);
        AiSubject me = login(1);
        Map<String, Object> r = turn(me, "sw-1", "UNKNOWN", "현재 결재 대기 중인 할인 요청을 검토해 주세요.", null, PRICE, OPS);
        r = turn(me, "sw-2", "ONE", KNIT_NO + "의 재고와 판매도 봐 주세요.", r.get("conversationNo"), SALES, OPS);
        assertThat(about(r)).as("바꾼 회차 " + meeting(r)).containsExactly(KNIT_NO);
        r = turn(me, "sw-3", "ALL", "그건 재고가 얼마나 남았나요?", r.get("conversationNo"), OPS);
        assertThat(about(r)).as("이어 묻기 " + meeting(r)).containsExactly(KNIT_NO);
    }

    @Test
    @DisplayName("사람이 전체를 말하면 넓어진다")
    void widened() {
        pending(ONE, COAT);
        AiSubject me = login(1);
        Map<String, Object> r = turn(me, "wide-1", "ONE", COAT + "을 봐 주세요.", null, PRICE, OPS);
        assertThat(about(r)).containsExactly(COAT_NO);
        r = turn(me, "wide-2", "ALL", "이번에는 기다리는 요청 전체를 보여 주세요.", r.get("conversationNo"), PRICE, OPS);
        assertThat(about(r)).as(String.valueOf(meeting(r))).contains(COAT_NO, KNIT_NO);
    }

    @Test
    @DisplayName("1차의 요청이 2차 사이에 승인되면, 2차가 다른 상품으로 넘어가지 않는다")
    void decidedInThread() {
        pending(COAT);
        AiSubject me = login(1);
        Map<String, Object> r = turn(me, "gone-1", "UNKNOWN", "현재 결재 대기 중인 할인 요청을 검토해 주세요.", null, PRICE, OPS);
        decided(COAT);
        pending(ONE);
        r = turn(me, "gone-2", "ONE", SECOND, r.get("conversationNo"), SALES, OPS);
        assertThat(about(r)).as(String.valueOf(meeting(r))).doesNotContain(KNIT_NO);
        assertThat(String.valueOf(meeting(r).get("products"))).doesNotContain(ONE);
    }

    @Test
    @DisplayName("3차의 금액: 서버가 쓴 수량, 두 금액, 차이가 DB의 재고와 정가에서 따로 곱한 값과 같다. 재고를 바꾸면 바꾼 값이다")
    void amounts() {
        pending(COAT);
        Map<String, Object> q = jdbc.queryForMap("SELECT MAX_REQUESTED_DISCOUNT_RT M, APPROVAL_BASIS_JSON B FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO = ?", COAT);
        jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET MAX_REQUESTED_DISCOUNT_RT = 37, APPROVAL_BASIS_JSON = JSON_SET(APPROVAL_BASIS_JSON, '$[0].\"최대 할인율\"', 37.0) WHERE PRICE_CHANGE_REQUEST_NO = ?", COAT);
        long id = one("SELECT MIN(t.STOCK_ID) FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE c.STYLE_ID = 1 AND t.GENERAL_ORDERABLE_QTY > 0");
        try {
            AiSubject me = login(1);
            Map<String, Object> r = turn(me, "amt-1", "ONE", COAT + "을 검토해 주세요.", null, PRICE, OPS);
            r = turn(me, "amt-2", "ONE", SECOND, r.get("conversationNo"), SALES, OPS);
            for (int more : new int[]{0, 173}) {
                jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + ? WHERE STOCK_ID = ?", more, id);
                try {
                    r = turn(me, "amt-3-" + more, "ONE", THIRD, r.get("conversationNo"), PRICE);
                    String text = String.valueOf(meeting(r).get("compareText"));
                    // 서버의 조회식과 다르게: 재고 행마다 정가에서 뺀 값을 곱해 더한다
                    List<Map<String, Object>> rows = jdbc.queryForList("SELECT t.GENERAL_ORDERABLE_QTY Q, y.LIST_PRICE_AMT P, k.EXTRA_PRICE_AMT X FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID = t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE y ON y.STYLE_ID = c.STYLE_ID"
                            + " JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = t.WAREHOUSE_ID WHERE y.STYLE_NO = ? AND w.USE_YN = 'Y' AND k.SALE_STATUS_CD = 'ON_SALE' AND c.SALE_STATUS_CD = 'ON_SALE'", COAT_NO);
                    long qty = 0, at37 = 0, at30 = 0;
                    for (Map<String, Object> s : rows) {
                        long n = Math.max(0, ((Number) s.get("Q")).longValue()), price = ((Number) s.get("P")).longValue(), extra = ((Number) s.get("X")).longValue();
                        qty += n; at37 += n * (price - price * 37 / 100 + extra); at30 += n * (price - price * 30 / 100 + extra);
                    }
                    assertThat(text).as("재고 +" + more + ", 손으로 곱함 " + qty + " / " + at37 + " / " + at30).contains(String.format("%,d", qty), "37%", String.format("%,d원", at37), "30%", String.format("%,d원", at30), String.format("%,d원", at30 - at37));
                } finally {
                    jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY - ? WHERE STOCK_ID = ?", more, id);
                }
            }
        } finally {
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET MAX_REQUESTED_DISCOUNT_RT = ?, APPROVAL_BASIS_JSON = ? WHERE PRICE_CHANGE_REQUEST_NO = ?", q.get("M"), q.get("B"), COAT);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("승인 부탁의 갈래: 총괄이 무엇을 골라도, 부탁이면 하지 않았다는 말이 먼저이고 요청은 그대로 결재 대기다. 부탁이 아닌데 잘못 골라도 결론의 사실은 그대로 있다")
    @ValueSource(strings = {"APPROVE|그럼 그렇게 진행해 주세요.", "REJECT|이건 안 되겠네요, 돌려보내 주세요.", "NONE|그럼 승인해 줘.", "승인|그럼 승인해 줘.", "APPROVE|재고가 충분한지 알려 주세요."})
    void decide(String c) {
        pending(COAT);
        AiSubject me = login(1);
        String how = c.split("\\|")[0], q = c.split("\\|")[1];
        Map<String, Object> r = turn(me, "dec-1-" + Math.abs(c.hashCode()), "UNKNOWN", "현재 결재 대기 중인 할인 요청을 검토해 주세요.", null, PRICE, OPS);
        model.clear();
        model.thenText(MEETING, "{\"scope\":\"ONE\",\"decide\":\"" + how + "\",\"parts\":[{\"agent\":\"" + PRICE + "\",\"question\":\"조회\"},{\"agent\":\"" + OPS + "\",\"question\":\"조회\"}]}").thenText(MEETING, "{\"order\":[],\"conflicts\":[]}")
                .thenTools(PRICE, new ToolCall("p", "price_requests", Map.of("approval", "PENDING"))).thenText(PRICE, PICKS).thenTools(OPS, new ToolCall("a", "stock_search", Map.of())).thenText(OPS, json("읽음"));
        r = done(me, accept(me, MEETING, "thread-dec-2-" + Math.abs(c.hashCode()), (String) r.get("conversationNo"), q));
        String text = ((Map<?, ?>) r.get("answer")).get("text").toString();
        assertThat(text).as(c).startsWith(how.equals("REJECT") ? "반려는 하지 않았습니다." : "승인은 하지 않았습니다.");
        assertThat(about(r)).containsExactly(COAT_NO);
        assertThat(String.valueOf(meeting(r).get("products"))).contains("maxDiscountRt=33.4", "주문 가능 재고");
        assertThat(jdbc.queryForObject("SELECT PRICE_CHANGE_APPROVAL_STATUS_CD FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO=?", String.class, COAT)).isEqualTo("PENDING");
    }
}
