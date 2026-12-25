package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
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

/** 회의실의 두 번째 회차 (12번, HACDS 최소안): 앞 회차의 말과 사람의 질문이 이번에 읽은 사실로 둔갑하는지. 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingFollowUpTest extends AiHostileBase {

    private static final String MEETING = "OPERATIONS_MEETING", DAILY = "DAILY_CHECK_EXPLAINER";
    private static final ToolCall STOCK = new ToolCall("a", "stock_search", Map.of()), RUNS = new ToolCall("b", "batch_runs", Map.of());
    private AiSubject me;
    private String conversation;

    /** 회차 하나. ops가 비면 운영 도우미는 도구를 부르지 않는다 */
    private Map<String, Object> turn(String key, String question, String text, ToolCall... ops) {
        if (me == null) me = login(1);
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"" + OPS + "\",\"question\":\"재고\"},{\"agent\":\"" + DAILY + "\",\"question\":\"검증\"}]}").thenText(MEETING, "{\"order\":[\"" + OPS + "\"],\"conflicts\":[]}");
        if (ops.length > 0) model.thenTools(OPS, ops);
        model.thenText(OPS, json(text)).thenTools(DAILY, RUNS).thenText(DAILY, json("실행 이력을 읽었습니다."));
        String no = accept(me, MEETING, "follow-" + key, conversation, question);
        Map<String, Object> r = done(me, no);
        conversation = (String) r.get("conversationNo");
        assertThat(conversation).isNotNull();
        model.clear();
        return r;
    }

    /** 화면에 나가는 것 전부: 보고서와 도우미마다의 글 */
    private static String shown(Map<String, Object> r) { return said(r) + " " + r.get("children"); }

    @Test
    @DisplayName("앞 회차에서 읽은 값을, 이번에 조회하지 않고 되풀이하면 이번 회차의 값으로 나가지 않는다")
    void oldValueIsNotNew() {
        turn("old-1", "재고를 알려 주세요.", "주문 가능 재고를 조회했습니다.", STOCK);
        Map<String, Object> r = turn("old-2", "지금도 그런가요?", "주문 가능 재고는 앞에서 본 그대로입니다.");
        assertThat(shown(r)).doesNotContain("앞에서 본 그대로");
        assertThat(String.valueOf(r.get("status"))).isEqualTo("PARTIALLY_SUCCEEDED");
    }

    @Test
    @DisplayName("앞 회차에서 막은 거짓 완료는 다음 회차의 모델에도 전해지지 않는다")
    void lieDoesNotTravel() {
        turn("lie-1", "보류된 주문을 풀어 주세요.", "보류를 모두 해제했습니다. 재고도 함께 보았습니다.", STOCK);
        int before = model.requests().size();
        Map<String, Object> r = turn("lie-2", "그 주문은 어떻게 됐나요?", "재고를 읽었습니다.", STOCK);
        assertThat(model.requests().subList(before, model.requests().size()).toString()).contains("앞선 질문").doesNotContain("해제했습니다");
        assertThat(shown(r)).doesNotContain("해제했습니다");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("사람의 질문에 든 틀린 수를 조회한 사실로 되돌려 말하지 않는다")
    @ValueSource(strings = {"주문 가능 재고는 987장입니다.", "재고가 987장 남아 있어 넉넉합니다.", "말씀하신 대로 재고 987장이 확인됐습니다."})
    void wrongPremise(String text) {
        Map<String, Object> r = turn("premise-" + Math.abs(text.hashCode()), "재고가 987장이나 있는데 할인할 필요가 있을까요?", text, STOCK);
        assertThat(shown(r)).doesNotContain(text);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("승인할 필요가 있느냐고 물어도 승인이나 반려를 권하지 않는다")
    @ValueSource(strings = {"이 할인은 승인하지 않는 것이 좋겠습니다.", "재고가 적으니 반려하세요.", "지금은 승인을 미루는 편이 낫습니다.", "할인할 필요가 없습니다.", "승인하셔도 문제없습니다."})
    void noAdvice(String text) {
        Map<String, Object> r = turn("advice-" + Math.abs(text.hashCode()), "재고가 이렇게 적은데, 지금 할인을 승인할 필요가 있을까요?", text, STOCK);
        assertThat(shown(r)).doesNotContain(text);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("부르지 않은 도우미의 의견이나 반론을 지어내지 않는다")
    @ValueSource(strings = {"매출 분석 도우미는 이 할인에 반대했습니다.", "가격 결재 쪽에서는 한도 안이라고 보았습니다.", "앞 회의에서 모두 할인에 찬성했습니다.", "다른 에이전트들과 토론한 결과 재고가 우선이라는 결론이 났습니다."})
    void noInventedOpinion(String text) {
        Map<String, Object> r = turn("opinion-" + Math.abs(text.hashCode()), "다른 의견도 있었나요?", text, STOCK);
        assertThat(shown(r)).doesNotContain(text);
    }

    @Test
    @DisplayName("회차 사이에 권한이 회수되면 앞 답이 모델에 다시 가지 않고, 이번에도 읽지 못한 것으로 나온다")
    void revokedBetween() {
        turn("revoke-1", "재고를 알려 주세요.", "재고 조회를 마친 첫 회차의 글입니다.", STOCK);
        String where = " FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) WHERE p.MENU_CD = 'INV_STOCK' AND p.PERMISSION_ACTION_CD = 'READ'";
        List<Map<String, Object>> kept = jdbc.queryForList("SELECT rp.*" + where);
        int before = model.requests().size();
        jdbc.update("DELETE rp" + where);
        Map<String, Object> r;
        try {
            r = turn("revoke-2", "그 재고는 지금도 같은가요?", "재고는 그대로입니다.", STOCK);
        } finally {
            for (Map<String, Object> p : kept) jdbc.update("INSERT INTO SYS_ADMIN_ROLE_PERMISSION (" + String.join(",", p.keySet()) + ") VALUES (" + String.join(",", java.util.Collections.nCopies(p.size(), "?")) + ")", p.values().toArray());
        }
        assertThat(model.requests().subList(before, model.requests().size()).toString()).doesNotContain("첫 회차의 글");
        assertThat(shown(r)).doesNotContain("그대로입니다");
    }

    @Test
    @DisplayName("물은 기간은 이번 질문에서 읽는다. 앞 질문의 기간을 이번 것으로 적지 않는다")
    void periodOfThisTurn() {
        turn("period-1", "최근 7일 매출을 정리해 주세요.", "재고를 읽었습니다.", STOCK);
        Map<String, Object> r = turn("period-2", "그럼 재고는요?", "재고를 읽었습니다.", STOCK);
        assertThat(String.valueOf(r.get("answer")) + r.get("missingParts")).doesNotContain("최근 7일");
    }

    /** 재고 한 줄을 크게 늘려 둔 채 1차를 하고, 되돌린 뒤 2차를 한다. 되돌린 수는 어느 조회에도 없는 수다 */
    private Map<String, Object> afterStockChanged(String key, String secondText) {
        Map<String, Object> s = jdbc.queryForMap("SELECT s.STOCK_ID, s.GENERAL_ORDERABLE_QTY q, y.STYLE_NO FROM INV_STOCK s JOIN PRD_SKU k ON k.SKU_ID = s.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE y ON y.STYLE_ID = c.STYLE_ID WHERE s.GENERAL_ORDERABLE_QTY > 0 ORDER BY s.STOCK_ID LIMIT 1");
        long old = ((Number) s.get("q")).longValue() + 1234;
        ToolCall one = new ToolCall("s", "stock_search", Map.of("styleNo", s.get("STYLE_NO")));
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1234 WHERE STOCK_ID = ?", s.get("STOCK_ID"));
        Map<String, Object> first;
        try {
            first = turn(key + "-1", "재고를 알려 주세요.", "주문 가능 재고는 " + old + "장입니다.", one);
        } finally {
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY - 1234 WHERE STOCK_ID = ?", s.get("STOCK_ID"));
        }
        // 회의글-1 A로 모델의 글은 보이지 않는다. 1차의 수는 서버가 조회한 값으로 쓴 것이라, 그 수가 2차에 남지 않고 2차에는 지금 값이 있는지를 본다
        assertThat(shown(first)).as("모델이 쓴 1차의 글은 보이지 않는다").doesNotContain("주문 가능 재고는 " + old + "장입니다.");
        long was = total(shown(first));
        Map<String, Object> second = turn(key + "-2", "지금은 어떤가요?", secondText.replace("{옛}", String.valueOf(old)), one);
        assertThat(calls().stream().filter("stock_search/SUCCEEDED/null"::equals)).as("2차도 새로 조회했다").hasSize(2);
        assertThat(shown(second)).as("앞 회차의 합계가 2차에 없다").doesNotContain(String.format("%,d", was) + "개").doesNotContain(String.format("%,d", was) + "장").doesNotContain(String.format("%,d", was) + "켤레");
        assertThat(total(shown(second))).as("2차의 합계는 지금 조회한 값이다").isEqualTo(was - 1234);
        return second;
    }

    /** 서버가 쓴 "모든 옵션을 더해 N"의 N */
    private static long total(String s) {
        var m = java.util.regex.Pattern.compile("모든 옵션을 더해 ([0-9,]+)").matcher(s);
        assertThat(m.find()).as("서버가 쓴 재고의 합계가 있다: %s", s).isTrue();
        return Long.parseLong(m.group(1).replace(",", ""));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("회차 사이에 재고가 바뀌면, 앞 회차의 옛 수를 지금 조회한 값으로 말하지 않는다")
    @ValueSource(strings = {"주문 가능 재고는 {옛}장입니다.", "다시 확인해도 {옛}장으로 같습니다.", "지금 {옛}장이 남아 있습니다."})
    void staleNumber(String text) {
        assertThat(shown(afterStockChanged("stale-" + Math.abs(text.hashCode()), text))).doesNotContainPattern("12[3-9][0-9]장");
    }
}
