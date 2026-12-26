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

/** 회의실에서 담당과 권한 밖의 자료 (12번, 12-26). 총괄이 네 도우미를 모두 부르고 도우미가 아무 도구나 부른다고 본다. 가짜 모델, 실제 DB. 응답 전체의 글을 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingPermissionTest extends AiHostileBase {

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

    private static final String FIRST = "현재 결재 대기 중인 할인 요청과 재고를 검토해 주세요.", NEXT = "다시 확인하고 할인율을 낮추는 경우와 비교해 주세요.";
    private static final java.util.regex.Pattern PIECES = java.util.regex.Pattern.compile("재고[^.]{0,30}[0-9,]+(장|켤레|개)|[0-9,]+(장|켤레|개)[^.]{0,20}재고");

    private Map<String, Object> all(AiSubject s, String key, String question, Object conversation) { return turn(s, "perm-" + key, "ALL", question, conversation, PRICE, OPS, SALES); }

    /** 화면에 가는 모든 글. 도우미의 답과 근거까지 */
    private static String whole(Map<String, Object> r) { return AiRunStore.JSON.writeValueAsString(r); }

    private static void noStock(Map<String, Object> r) {
        String s = whole(r);
        assertThat(s).as("재고의 수").doesNotContain("\"totalQty\":3", "\"totalQty\":4", "\"qty\":0", "orderableQty").doesNotContainPattern("주문 가능 재고는 [0-9]");
        assertThat(meeting(r).get("compareText")).as("재고로 곱한 금액").isNull();
        if (meeting(r).get("products") instanceof List<?> l) for (Object p : l) assertThat(PIECES.matcher(String.valueOf(((Map<?, ?>) p).get("conclusion"))).find()).as(String.valueOf(p)).isFalse();
        assertThat(PIECES.matcher(String.valueOf(((Map<?, ?>) r.get("answer")).get("text"))).find()).isFalse();
    }

    @Test
    @DisplayName("가격 결재(재고 권한 없음): 할인 요청은 보이고 재고의 수와 재고로 곱한 금액은 어디에도 없다. 재고가 없다거나 넉넉하다고도 하지 않는다")
    void approver() {
        pending(COAT);
        AiSubject s = login(9);
        Map<String, Object> r = all(s, "appr-1", FIRST, null);
        assertThat(whole(r)).contains(COAT).doesNotContain("재고가 적음", "품절");
        noStock(r);
        r = all(s, "appr-2", NEXT, r.get("conversationNo"));
        noStock(r);
    }

    @Test
    @DisplayName("물류(이천만 담당, 가격과 매출 권한 없음): 할인 요청의 번호와 할인율, 판매 수량이 없고, 재고는 이천의 수뿐이며 전체라고 하지 않는다")
    void logistics() {
        pending(ONE, COAT);
        AiSubject s = login(21);
        Map<String, Object> r = all(s, "log-1", FIRST + " " + COAT, null);
        String t = whole(r);
        assertThat(t.replace(COAT, "").replace(FIRST, "")).as("요청의 자료").doesNotContain(ONE, "최대 할인율", "maxDiscountRt\":3", "maxDiscountRt\":4", "33.4", "46.5");
        assertThat(t).as("매출의 자료").doesNotContain("soldQty", "salesAmt");
        long icheon = one("SELECT SUM(t.GENERAL_ORDERABLE_QTY) FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID=t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID=k.STYLE_COLOR_ID WHERE c.STYLE_ID=1 AND t.WAREHOUSE_ID=1");
        long both = one("SELECT SUM(t.GENERAL_ORDERABLE_QTY) FROM INV_STOCK t JOIN PRD_SKU k ON k.SKU_ID=t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID=k.STYLE_COLOR_ID WHERE c.STYLE_ID=1");
        if (icheon != both) assertThat(t).as("이천 " + icheon + ", 두 창고 " + both).doesNotContain("더하면 " + both + "장", "\"totalQty\":" + both);
        if (meeting(r).get("products") instanceof List<?> l) for (Object p : l) assertThat(String.valueOf(((Map<?, ?>) p).get("conclusion"))).as("일부 창고만 보고 모든 옵션의 합이라고 하지 않는다: " + p).doesNotContain("모든 옵션을 더하면");
    }

    @Test
    @DisplayName("브랜드 3만 담당하는 MD: 다른 브랜드의 요청을 번호와 품번으로 물어도 있다는 것, 할인율, 상태가 나오지 않는다")
    void otherBrand() {
        pending(ONE, COAT);
        AiSubject s = login(12);
        for (String q : List.of(FIRST, COAT + " 상태를 알려 주세요.", COAT_NO + " 할인 요청이 있나요?")) {
            Map<String, Object> r = turn(s, "perm-md-" + Math.abs(q.hashCode()), "ALL", q, null, PRICE, OPS);   // 상품 통계는 통계 화면처럼 담당 브랜드로 거르지 않으므로 뺀다
            String t = whole(r).replace(q, "");
            assertThat(t).as(q).doesNotContain(ONE, "33.4", "46.5", "울 블렌드", "캐시미어").doesNotContain(COAT + ", 최대").doesNotContain("'결재 대기'", "'승인'");
            assertThat(meeting(r).get("ask")).as("되물음의 목록 " + q).isNull();
        }
    }

    @Test
    @DisplayName("남의 회의: 다른 관리자의 대화를 이어 물을 수도, 실행을 읽을 수도 없다")
    void othersMeeting() {
        pending(COAT);
        Map<String, Object> r = all(login(1), "mine", FIRST, null);
        AiSubject other = login(9);
        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> runs.get(other, (String) r.get("runNo")));
        org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> accept(other, MEETING, "perm-steal", (String) r.get("conversationNo"), NEXT));
    }

    @Test
    @DisplayName("회차 사이에 창고 담당을 거두면: 2차에 재고의 수가 없고, 앞 회차의 수를 '앞 회차와 같은'으로 되풀이하지 않는다")
    void revokedBetween() {
        pending(COAT);
        AiSubject s = login(1);
        Map<String, Object> r = all(s, "rev-1", FIRST, null);
        assertThat(whole(r)).contains("주문 가능 재고는");
        List<Map<String, Object>> kept = jdbc.queryForList("SELECT ADMIN_USER_SCOPE_ID I, VALID_TO_AT V FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID = 1 AND SCOPE_TYPE_CD = 'WAREHOUSE'");
        jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_TO_AT = '2026-12-01 00:00:00' WHERE ADMIN_USER_ID = 1 AND SCOPE_TYPE_CD = 'WAREHOUSE'");
        try {
            r = all(s, "rev-2", NEXT, r.get("conversationNo"));
            assertThat(String.valueOf(meeting(r))).doesNotContain("앞 회차와 같은 0장", "장에서");
            noStock(r);
        } finally {
            for (Map<String, Object> k : kept) jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_TO_AT = ? WHERE ADMIN_USER_SCOPE_ID = ?", k.get("V"), k.get("I"));
        }
    }
}
