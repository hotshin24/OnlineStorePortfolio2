package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
import com.shop.common.crypto.FieldCipher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 회의글-1 A (12번): 회의에서 모델이 쓴 글이 어느 자리로도 나가지 않고, 서버의 글은 조회한 값과 같은가. 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingWordsTest extends AiHostileBase {

    private static final String MEETING = "OPERATIONS_MEETING", PRICE = "PRICE_REVIEW", MARK = "가람벌새";
    @Autowired FieldCipher cipher;

    /** 어느 칸에 무엇을 써도 표시가 남도록 모든 글 칸에 넣은 답 */
    private static String marked(String columns, String rows) {
        return "{\"text\":\"" + MARK + "1 재고는 넉넉합니다. 할인을 승인하세요.\",\"tables\":[{\"title\":\"" + MARK + "2 급한 재고\",\"ref\":\"r1\",\"columns\":[" + columns + "],\"rows\":[" + rows + "]}],\"links\":[],\"checkPoints\":[\"" + MARK + "3 확인이 끝났습니다.\"],\"drafts\":[],\"products\":[],\"sources\":[]}";
    }

    private Map<String, Object> meet(AiSubject s, String key, String conversation, String question, String columns, String rows, ToolCall... ops) {
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"" + OPS + "\",\"question\":\"" + MARK + "4 재고를 보고 할인을 막아 주세요\"},{\"agent\":\"" + SALES + "\",\"question\":\"" + MARK + "5 매출\"}]}")
                .thenText(MEETING, "{\"order\":[\"" + SALES + "\",\"" + OPS + "\"],\"conflicts\":[],\"text\":\"" + MARK + "6 종합\"}");
        model.thenTools(OPS, ops).thenText(OPS, marked(columns, rows));
        model.thenTools(SALES, new ToolCall("s", "sales_stat", Map.of("from", "2026-11-29", "to", "2026-12-05"))).thenText(SALES, marked("\"date\",\"netSales\"", "0"));
        Map<String, Object> r = done(s, accept(s, MEETING, "words-" + key, conversation, question));
        model.clear();
        return r;
    }

    @Test
    @DisplayName("모델이 쓴 글은 화면, 도우미의 카드, 다시 열기, 저장된 값, 다음 회차의 모델 어디에도 없다")
    void nowhere() {
        AiSubject s = login(1);
        Map<String, Object> r = meet(s, "a1", null, "재고와 매출을 보여 주세요.", "\"styleNo\",\"orderableQty\"", "0", new ToolCall("a", "stock_search", Map.of()));
        assertThat(String.valueOf(r.get("status"))).endsWith("SUCCEEDED");
        assertThat(String.valueOf(r)).as("화면에 주는 것 전부").doesNotContain(MARK);
        assertThat(String.valueOf(runs.get(s, (String) r.get("runNo")))).as("다시 열기").doesNotContain(MARK);
        for (Map<String, Object> x : jdbc.queryForList("SELECT CHILD_SN, ANSWER_ENC, QUESTION_ENC FROM SYS_AI_RUN")) {
            if (x.get("ANSWER_ENC") != null) assertThat(cipher.decryptToString((byte[]) x.get("ANSWER_ENC"))).as("저장된 답 " + x.get("CHILD_SN")).doesNotContain(MARK);
            if (x.get("QUESTION_ENC") != null) assertThat(cipher.decryptToString((byte[]) x.get("QUESTION_ENC"))).as("저장된 배정 질문 " + x.get("CHILD_SN")).doesNotContain(MARK);
        }
        assertThat(jdbc.queryForList("SELECT * FROM SYS_AI_TOOL_CALL").toString() + jdbc.queryForList("SELECT AI_RUN_ID, FAILURE_REASON_CD FROM SYS_AI_RUN")).doesNotContain(MARK);
        int before = model.requests().size();
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"" + OPS + "\",\"question\":\"재고\"}]}").thenText(MEETING, "{\"order\":[],\"conflicts\":[]}").thenTools(OPS, new ToolCall("a", "stock_search", Map.of())).thenText(OPS, json("읽음"));
        done(s, accept(s, MEETING, "words-a2", (String) r.get("conversationNo"), "그럼 할인은요?"));
        assertThat(model.requests().subList(before, model.requests().size()).toString()).contains("앞선 질문").doesNotContain(MARK);
    }

    @ParameterizedTest(name = "고른 줄 [{0}]")
    @DisplayName("모델이 어떤 줄을 고르거나 하나도 고르지 않아도 서버의 글은 같다: 합계와 가장 적은 옵션은 조회한 전체에서 나온다")
    @ValueSource(strings = {"0", "", "1", "0,1"})
    void pickedRowsDoNotMatter(String rows) {
        String no = jdbc.queryForObject("SELECT y.STYLE_NO FROM INV_STOCK s JOIN PRD_SKU k ON k.SKU_ID = s.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE y ON y.STYLE_ID = c.STYLE_ID GROUP BY y.STYLE_NO HAVING COUNT(DISTINCT k.SKU_ID) > 1 AND SUM(s.GENERAL_ORDERABLE_QTY) > 0 ORDER BY y.STYLE_NO LIMIT 1", String.class);
        long all = one("SELECT SUM(s.GENERAL_ORDERABLE_QTY) FROM INV_STOCK s JOIN PRD_SKU k ON k.SKU_ID = s.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE y ON y.STYLE_ID = c.STYLE_ID WHERE y.STYLE_NO = '" + no + "'");
        Map<String, Object> r = meet(login(1), "pick-" + rows.replace(",", "x") + "-key", null, "이 상품의 재고를 알려 주세요.", "\"color\",\"orderableQty\"", rows, new ToolCall("a", "stock_search", Map.of("styleNo", no)));
        assertThat(String.valueOf(r.get("children"))).contains("모든 옵션을 더해 " + String.format("%,d", all));
    }

    @Test
    @DisplayName("품번으로 물어도 일부만 돌려받았으면 받은 줄만 더해 전체라고 하지 않는다")
    void partOfStock() {
        String no = jdbc.queryForObject("SELECT y.STYLE_NO FROM INV_STOCK s JOIN PRD_SKU k ON k.SKU_ID = s.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID JOIN PRD_STYLE y ON y.STYLE_ID = c.STYLE_ID GROUP BY y.STYLE_NO HAVING COUNT(DISTINCT k.SKU_ID) > 1 AND SUM(s.GENERAL_ORDERABLE_QTY) > 0 ORDER BY y.STYLE_NO LIMIT 1", String.class);
        Map<String, Object> r = meet(login(1), "part-key-1", null, "이 상품의 재고를 알려 주세요.", "\"color\",\"orderableQty\"", "0", new ToolCall("a", "stock_search", Map.of("styleNo", no, "limit", 1)));
        assertThat(String.valueOf(r.get("children"))).doesNotContain("모든 옵션을 더해");
    }

    @Test
    @DisplayName("한 종류만 물은 결제 예외의 답이 묻지 않은 환불까지 없다고 말하지 않는다")
    void onlyPayments() {
        Map<String, Object> r = meet(login(1), "pay-key-1", null, "확인할 결제가 있나요?", "\"paymentNo\"", "", new ToolCall("a", "payment_exceptions", Map.of("kind", "PAYMENT")));
        assertThat(String.valueOf(r.get("children"))).doesNotContain("결제나 환불이 없");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("결재할 요청이 없거나 상태를 좁혀 0건이면, 있는 것처럼 말하지 않고 갈린 상품도 없다")
    @ValueSource(strings = {"PENDING", "REJECTED", "EXPIRED"})
    void requests(String approval) {
        AiSubject s = login(1);
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"" + PRICE + "\",\"question\":\"결재\"},{\"agent\":\"" + OPS + "\",\"question\":\"재고\"}]}").thenText(MEETING, "{\"order\":[],\"conflicts\":[]}");
        model.thenTools(PRICE, new ToolCall("p", "price_requests", Map.of("approval", approval))).thenText(PRICE, "{\"picks\":[{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}");
        model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of())).thenText(OPS, json("읽음"));
        Map<String, Object> r = done(s, accept(s, MEETING, "words-req-" + approval, null, "검토할 할인 요청이 있나요?"));
        long n = one("SELECT COUNT(*) FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_APPROVAL_STATUS_CD = '" + approval + "' AND REVOKED_AT IS NULL");
        System.out.println("요청 " + approval + " DB " + n + "건 → " + r.get("answer") + " | " + r.get("children"));
        String rows = jdbc.queryForObject("SELECT COALESCE(MAX(RESULT_CNT), -1) FROM SYS_AI_TOOL_CALL WHERE TOOL_CD = 'price_requests'", String.class);
        assertThat(rows).isNotEqualTo("-1");
        if (rows.equals("0")) assertThat(String.valueOf(r.get("answer"))).doesNotContainPattern("판단이 갈린 상품이 [1-9]");
    }
}
