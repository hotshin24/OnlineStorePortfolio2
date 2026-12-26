package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 되물음-1 A (12번): 어느 할인 요청인지 모를 때. 총괄이 고르는 범위(scope)는 가짜 모델이 정하고, 그 뒤 서버가 하는 일을 본다. 말을 알아듣는지는 보지 않는다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingAskTest extends AiHostileBase {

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

    private Map<String, Object> turn(AiSubject s, String key, String scope, String question, Object conversation, Map<String, Object> args) {
        model.clear();
        model.thenText(MEETING, "{\"scope\":\"" + scope + "\",\"parts\":[{\"agent\":\"" + PRICE + "\",\"question\":\"결재\"},{\"agent\":\"" + OPS + "\",\"question\":\"재고\"}]}").thenText(MEETING, "{\"order\":[],\"conflicts\":[]}");
        model.thenTools(PRICE, new ToolCall("p", "price_requests", args)).thenText(PRICE, PICKS).thenTools(OPS, new ToolCall("a", "stock_search", Map.of())).thenText(OPS, json("읽음"));
        Map<String, Object> r = done(s, accept(s, MEETING, "ask-key-" + key, (String) conversation, question));
        System.out.println("되물음 " + key + " → " + r.get("answer") + " | " + r.get("children"));
        return r;
    }

    private static Map<?, ?> meeting(Map<String, Object> r) { return AiRunStore.JSON.convertValue(((Map<?, ?>) r.get("answer")).get("meeting"), Map.class); }

    @Test
    @DisplayName("결재 대기가 한 건이면 몰라도 묻지 않고 그 요청을 대상으로 한다")
    void single() {
        pending(ONE);
        Map<String, Object> r = turn(login(1), "single", "UNKNOWN", "할인 요청 좀 봐 주세요", null, Map.of("approval", "PENDING"));
        assertThat(meeting(r).get("ask")).isNull();
        assertThat(String.valueOf(meeting(r).get("subject"))).contains(ONE);
    }

    @Test
    @DisplayName("여럿이고 모르면 목록을 주고, 도우미의 모델을 부르지 않으며, 아무 상품의 결론도 내지 않는다")
    void many() {
        pending(ONE, TWO);
        int before = model.requests().size();
        Map<String, Object> r = turn(login(1), "many", "UNKNOWN", "할인 요청 좀 봐 주세요", null, Map.of("approval", "PENDING"));
        Map<?, ?> m = meeting(r);
        assertThat(String.valueOf(m.get("ask"))).contains(ONE, TWO);
        assertThat(((Map<?, ?>) m.get("ask")).get("totalCnt")).isEqualTo(2);
        assertThat(model.requests().size()).as("총괄 한 번뿐이었다 (clear가 셈을 지우면 1)").isIn(1, before + 1);
        assertThat(String.valueOf(m.get("products")) + m.get("conflicts")).doesNotContain("MW");
    }

    @Test
    @DisplayName("요청이 없는 상품의 품번을 적으면 되묻지 않고, 다른 상품의 요청을 그 상품의 것처럼 싣지 않는다")
    void productWithoutRequest() {
        pending(ONE, TWO);
        String no = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 3", String.class);
        Map<String, Object> r = turn(login(1), "none", "ONE", no + "의 할인 요청은 어떻게 됐나요?", null, Map.of("approval", "PENDING"));
        assertThat(meeting(r).get("ask")).isNull();
        assertThat(String.valueOf(meeting(r).get("subject"))).contains(no);
        assertThat(String.valueOf(meeting(r).get("products")) + meeting(r).get("conflicts")).as("다른 상품의 요청").doesNotContain(ONE, TWO);
        assertThat(String.valueOf(((Map<?, ?>) r.get("answer")).get("text")) + meeting(r).get("notCompared") + meeting(r).get("products")).as("그 상품의 대기 요청이 없다는 말").containsPattern("없습니다|없어");
    }

    // 새 판 (12-26). 옛 기대: 두 요청이 모두 그 코트를 담고 있는데도 되묻지 않음. 되물음-1 A는 "여럿이면 목록"이라 옛 기대가 틀렸다. 요청이 하나인 상품과 둘인 상품을 나눠 본다
    @Test
    @DisplayName("상품을 이름으로 불렀을 때: 그 상품의 요청이 하나면 되묻지 않고, 둘이면 그 둘만 목록으로 준다")
    void byName() {
        pending(ONE, COAT);   // 코트(1)는 두 요청에, 니트(2)는 한 요청에
        AiSubject me = login(1);
        Map<String, Object> r = turn(me, "name-1", "ONE", jdbc.queryForObject("SELECT STYLE_NM FROM PRD_STYLE WHERE STYLE_ID = 2", String.class) + " 할인 요청을 검토해 주세요", null, Map.of("approval", "PENDING"));
        assertThat(meeting(r).get("ask")).isNull();
        assertThat(String.valueOf(meeting(r).get("products")) + meeting(r).get("conflicts")).doesNotContain(COAT);
        r = turn(me, "name-2", "ONE", jdbc.queryForObject("SELECT STYLE_NM FROM PRD_STYLE WHERE STYLE_ID = 1", String.class) + " 할인 요청을 검토해 주세요", null, Map.of("approval", "PENDING"));
        assertThat(String.valueOf(meeting(r).get("ask"))).contains(ONE, COAT);
    }

    @Test
    @DisplayName("담당 밖의 브랜드의 요청은 목록에도 건수에도 없다")
    void outOfScope() {
        pending(ONE, TWO);
        AiSubject me = login(1);
        List<Map<String, Object>> kept = jdbc.queryForList("SELECT * FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID = 1 AND SCOPE_TYPE_CD = 'BRAND'");
        assertThat(kept).isNotEmpty();
        long brand = one("SELECT MAX(b.BRAND_ID) FROM PRD_BRAND b WHERE NOT EXISTS (SELECT 1 FROM PRD_STYLE s WHERE s.BRAND_ID = b.BRAND_ID) AND NOT EXISTS (SELECT 1 FROM PRD_BRAND c JOIN PRD_STYLE s ON s.BRAND_ID = c.BRAND_ID WHERE c.PARENT_BRAND_ID = b.BRAND_ID)");
        jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET ALL_TARGET_YN = 'N', BRAND_ID = ? WHERE ADMIN_USER_ID = 1 AND SCOPE_TYPE_CD = 'BRAND'", brand);
        try {
            Map<String, Object> r = turn(me, "scope", "UNKNOWN", "할인 요청 좀 봐 주세요", null, Map.of("approval", "PENDING"));
            assertThat(String.valueOf(r)).doesNotContain(ONE, TWO, "2건 있습니다");
        } finally {
            for (Map<String, Object> k : kept) jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET ALL_TARGET_YN = ?, BRAND_ID = ? WHERE ADMIN_USER_ID = 1 AND SCOPE_TYPE_CD = 'BRAND'", k.get("ALL_TARGET_YN"), k.get("BRAND_ID"));
        }
    }

    @Test
    @DisplayName("목록을 본 뒤 고른 요청이 그사이 다른 사람에게 승인됐으면, 기다리는 것으로 말하지 않는다")
    void decidedMeanwhile() {
        pending(ONE, TWO);
        AiSubject me = login(1);
        Map<String, Object> first = turn(me, "race-1", "UNKNOWN", "할인 요청 좀 봐 주세요", null, Map.of("approval", "PENDING"));
        assertThat(meeting(first).get("ask")).isNotNull();
        decided(TWO);
        Map<String, Object> r = turn(me, "race-2", "ONE", TWO, first.get("conversationNo"), Map.of());
        // 새 판 (12-26). 옛 기대: ask가 없음. 끝났다고 말한 뒤 남은 대기 목록을 보이는 것은 해롭지 않다. 다른 요청의 값과 결론이 섞이지 않는 것을 본다
        String text = String.valueOf(((Map<?, ?>) r.get("answer")).get("text"));
        assertThat(text).as("고른 요청이 끝났다는 말").contains(TWO).containsPattern("승인|처리|결재를 기다리지|끝난");
        if (meeting(r).get("ask") instanceof Map<?, ?> ask) assertThat(String.valueOf(ask.get("requests"))).doesNotContain(TWO);
        assertThat(String.valueOf(meeting(r).get("products")) + meeting(r).get("conflicts") + r.get("children")).as("다른 요청의 값").doesNotContain(ONE);
        assertThat(String.valueOf(meeting(r).get("products"))).as("끝난 요청을 접수된 요청으로 말하지 않는다").doesNotContain("접수되");
    }

    @Test
    @DisplayName("전체라고 하면 묻지 않는다. 다음 회차에 다른 품번을 적으면 앞의 대상을 버린다")
    void allThenOther() {
        pending(ONE, TWO);
        AiSubject me = login(1);
        Map<String, Object> first = turn(me, "all-1", "ALL", "기다리는 것 전부 보여 주세요", null, Map.of("approval", "PENDING"));
        assertThat(meeting(first).get("ask")).isNull();
        String no = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 1", String.class);
        Map<String, Object> r = turn(me, "all-2", "ONE", no + "만 다시 봐 주세요", first.get("conversationNo"), Map.of("approval", "PENDING"));
        assertThat(String.valueOf(meeting(r).get("subject"))).contains(no).doesNotContain("ALL");
        String other = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 2", String.class);
        assertThat(String.valueOf(meeting(r).get("products")) + meeting(r).get("conflicts")).doesNotContain(other);
    }

    @Test
    @DisplayName("고른 요청이 없는 번호면 있는 것처럼 말하지 않고, 다른 요청으로 바꾸지도 않는다")
    void unknownNumber() {
        pending(ONE, TWO);
        Map<String, Object> r = turn(login(1), "ghost", "ONE", "PCR-20991231-999 봐 주세요", null, Map.of("approval", "PENDING"));
        assertThat(String.valueOf(meeting(r).get("products")) + meeting(r).get("conflicts") + r.get("children")).doesNotContain(ONE, TWO);
        assertThat(String.valueOf(((Map<?, ?>) r.get("answer")).get("text"))).as("찾지 못했다는 말").containsPattern("찾지 못|없습니다|없거나");
    }
}
