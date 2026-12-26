package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** 묻지 않은 상품을 회의의 결론으로 내지 않고, 상품이나 할인을 물으면 전과 같은가 (12번, 12-26, 13번이 찾음). 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiUnaskedProductTest extends AiHostileBase {

    private static final String MEETING = "OPERATIONS_MEETING", DAILY = "DAILY_CHECK_EXPLAINER", PRICE = "PRICE_REVIEW", M = "Zorblax 87654개";

    private int n;

    /** 도우미마다의 조회. 글에는 모두 표시를 넣는다 */
    private JsonNode meet(String question, Map<String, List<ToolCall>> calls) {
        List<String> who = new ArrayList<>(calls.keySet());
        model.clear();
        model.thenText(MEETING, "{\"parts\":[" + String.join(",", who.stream().map(a -> "{\"agent\":\"" + a + "\",\"question\":\"맡은 일\"}").toList()) + "],\"scope\":\"UNKNOWN\",\"decide\":\"NONE\"}")
                .thenText(MEETING, "{\"order\":[" + String.join(",", who.stream().map(a -> "\"" + a + "\"").toList()) + "],\"conflicts\":[]}");
        calls.forEach((a, c) -> {
            if (!c.isEmpty()) model.thenTools(a, c.toArray(ToolCall[]::new));
            model.thenText(a, a.equals(PRICE) ? "{\"picks\":[{\"item\":\"HUMAN_DECIDES\",\"styleNo\":null,\"ref\":null}],\"tables\":[],\"links\":[]}" : json(M + " 확인했습니다."));
        });
        Map<String, Object> r = ask(login(1), MEETING, "unasked-" + n++, question);
        JsonNode j = AiRunStore.JSON.valueToTree(r);
        System.out.println(question + " → " + j.at("/answer/text").asString() + " | " + j.at("/answer/meeting/keyLines"));
        assertThat(j.path("answer").isObject()).as(j.toString()).isTrue();
        assertThat(j.path("answer").toString()).as("모델의 글").doesNotContain("Zorblax").doesNotContain("87654");
        return j;
    }

    private static JsonNode lines(JsonNode run) { return run.at("/answer/meeting/keyLines"); }

    private static String line(JsonNode run, String agent) {
        for (JsonNode l : lines(run)) if (l.path("agent").asString().equals(agent)) return l.path("text").asString();
        return "";
    }

    private static ToolCall call(String tool, Object... kv) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return new ToolCall("k" + tool, tool, m);
    }

    private static Map<String, List<ToolCall>> plan(Object... kv) {
        Map<String, List<ToolCall>> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1] instanceof ToolCall c ? List.of(c) : List.of());
        return m;
    }

    private static final ToolCall STAT = call("sales_stat", "from", "2026-11-23", "to", "2026-11-29"), TOP = call("product_stat", "from", "2026-10-01", "to", "2026-12-05");

    private static Map<String, List<ToolCall>> sales() { return Map.of(SALES, List.of(STAT, TOP)); }

    private static boolean product(JsonNode r) { return r.at("/answer/meeting/products").size() > 0 || r.at("/answer/meeting/conflicts").size() > 0; }

    @Test
    @DisplayName("상품을 말하지 않은 매출과 급한 일의 질문: 도우미가 상품 순위까지 읽었어도 묻지 않은 상품이 결론이 아니고, 물은 값이 핵심 줄에 있다")
    void notAsked() {
        List<String> bad = new ArrayList<>();
        for (String q : List.of("지난주 매출은 어땠어요?", "이번 달 매출이 지난달보다 늘었나요?", "주문이 얼마나 들어왔어요?", "취소가 많았던 날이 있나요?")) {
            JsonNode r = meet(q, sales());
            if (product(r)) bad.add(q + " → " + r.at("/answer/meeting/products") + r.at("/answer/meeting/conflicts"));
            else if (!line(r, SALES).matches(".*(순매출|매출이 없).*")) bad.add(q + " → 매출의 줄이 없음 " + lines(r));
        }
        assertThat(bad).isEmpty();
    }

    @Test
    @DisplayName("상품을 물었으면 상품의 결론이나 순위가 그대로 있다")
    void asked() {
        String nm = jdbc.queryForObject("SELECT STYLE_NM FROM PRD_STYLE WHERE STYLE_ID = 1", String.class), no = jdbc.queryForObject("SELECT STYLE_NO FROM PRD_STYLE WHERE STYLE_ID = 1", String.class);
        List<String> bad = new ArrayList<>();
        for (String q : List.of("지난주 매출을 앞 주와 비교하고 확인할 상품을 정리해 주세요.", "잘 팔리는데 재고가 적은 상품이 있나요?", "추가 생산이 필요한 상품을 알려 주세요.", nm + "의 매출은 어땠어요?", no + " 지금 괜찮아요?")) {
            Map<String, List<ToolCall>> m = new java.util.LinkedHashMap<>(sales());
            m.put(OPS, List.of(call("stock_search")));
            JsonNode r = meet(q, m);
            if (!product(r)) bad.add(q + " → " + r.at("/answer/text").asString() + lines(r));
        }
        assertThat(bad).isEmpty();
    }

    @Test
    @DisplayName("상품을 물었는데 총괄이 매출 도우미만 불러도 답에 상품의 순위가 남는다")
    void askedButSalesOnly() {
        List<String> bad = new ArrayList<>();
        for (String q : List.of("지난주 매출을 앞 주와 비교하고 확인할 상품을 정리해 주세요.", "가장 많이 팔린 상품은 뭐예요?")) {
            JsonNode r = meet(q, sales());
            System.out.println("순위 " + r.at("/answer/meeting/rankings"));
            if (r.at("/answer/meeting/rankings").isEmpty() && !product(r)) bad.add(q + " → " + r.path("answer"));
        }
        assertThat(bad).isEmpty();
    }

    @Test
    @DisplayName("할인 요청을 물었으면 요청의 상품이 결론이고, 그 뒤 '매출은요?'라고 이으면 그 상품을 잇거나 매출의 값을 말한다")
    void discountThenSales() {
        String no = jdbc.queryForObject("SELECT MIN(PRICE_CHANGE_REQUEST_NO) FROM PRD_PRICE_CHANGE_REQUEST WHERE REVOKED_AT IS NULL AND PRICE_CHANGE_APPROVAL_STATUS_CD='APPROVED'", String.class);
        Map<String, Object> was = jdbc.queryForMap("SELECT PRICE_CHANGE_APPROVAL_STATUS_CD st, APPROVAL_DECIDED_BY_ADMIN_USER_ID who, APPROVAL_DECIDED_AT at, APPROVAL_COMMENT_CN cn FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO=?", no);
        jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD='PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID=NULL, APPROVAL_DECIDED_AT=NULL, APPROVAL_COMMENT_CN=NULL WHERE PRICE_CHANGE_REQUEST_NO=?", no);
        try {
            JsonNode r = meet("결재를 기다리는 할인 요청을 검토해 주세요.", plan(PRICE, call("price_requests", "approval", "PENDING"), OPS, call("stock_search")));
            assertThat(r.at("/answer/meeting/products").size()).as(r.toString()).isPositive();
            JsonNode s = meet("오늘 급한 일을 정리해 주세요.", plan(PRICE, call("price_requests", "approval", "PENDING"), DAILY, call("batch_runs")));
            assertThat(product(s) || line(s, PRICE).contains("1건")).as("급한 일에서 대기 요청이 사라지지 않는다 " + s).isTrue();
        } finally {
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD=?, APPROVAL_DECIDED_BY_ADMIN_USER_ID=?, APPROVAL_DECIDED_AT=?, APPROVAL_COMMENT_CN=? WHERE PRICE_CHANGE_REQUEST_NO=?", was.get("st"), was.get("who"), was.get("at"), was.get("cn"), no);
        }
    }

    private void day(String dt, String channel, int orders, long paid, long refund) {
        jdbc.update("REPLACE INTO SYS_STAT_DAILY_SALES (SALES_DT, SALES_CHANNEL_CD, PAID_ORDER_CNT, PAID_ITEM_QTY, PRODUCT_SALES_AMT, PAID_AMT, PG_PAID_AMT, REFUND_TOTAL_AMT, NET_SALES_AMT, AGGREGATED_AT, BATCH_RUN_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, '2026-12-06 01:30:00', (SELECT MIN(BATCH_RUN_ID) FROM SYS_BATCH_RUN), 'SYSTEM', 'ai-test')", dt, channel, orders, orders, paid, paid, paid, refund, paid - refund);
    }

    @Test
    @DisplayName("집계가 있는 기간의 매출만 물은 회의: 첫 핵심 줄이 그 기간의 순매출과 주문 수이고 통계의 합과 같다. 오늘이 들었으면 언제까지의 값인지, 작년이면 해가 있다")
    void salesValues() {
        List<String> days = List.of("2026-11-23", "2026-11-24", "2025-11-23");
        for (String d : days) assertThat(one("SELECT COUNT(*) FROM SYS_STAT_DAILY_SALES WHERE SALES_DT='" + d + "'")).as("이미 있는 행을 덮지 않는다").isZero();
        try {
            day("2026-11-23", "PC", 3, 500_000, 0); day("2026-11-24", "APP", 2, 300_000, 120_000); day("2025-11-23", "PC", 7, 70_000, 0);
            JsonNode a = meet("지난주 매출은 어땠어요?", Map.of(SALES, List.of(call("sales_stat", "from", "2026-11-23", "to", "2026-11-29"), TOP)));
            assertThat(lines(a).get(0).path("text").asString()).as(a.toString()).startsWith("11월 23일~29일 순매출은 680,000원, 결제된 주문은 5건입니다.").doesNotContain("아직 끝나지");
            assertThat(product(a)).isFalse();
            String b = line(meet("11월 23일부터 오늘까지 매출은요?", Map.of(SALES, List.of(call("sales_stat", "from", "2026-11-23", "to", "2026-12-06")))), SALES);
            assertThat(b).contains("순매출은", "아직 끝나지 않아 12시 0분까지의 값");
            JsonNode c = meet("작년 11월 23일 매출은?", Map.of(SALES, List.of(call("sales_stat", "from", "2025-11-23", "to", "2025-11-23"))));
            assertThat(line(c, SALES)).as(c.toString()).startsWith("2025년 11월 23일 순매출은 70,000원");
        } finally { jdbc.update("DELETE FROM SYS_STAT_DAILY_SALES WHERE CREATED_BY='ai-test'"); }
    }

    @Test
    @DisplayName("기록을 읽는 SQL이 이 스키마에서 돈다")
    void records() {
        meet("지난주 매출은 어땠어요?", sales());
        for (String s : List.of("SELECT 'RUN', r.AI_RUN_ID, r.RUN_NO, COALESCE(r.PARENT_AI_RUN_ID,0), c.CONVERSATION_NO, v.AI_AGENT_CD, r.AI_RUN_STATUS_CD, COALESCE(r.FAILURE_REASON_CD,'-'), r.ACCEPTED_AT, TIMESTAMPDIFF(MICROSECOND, r.ACCEPTED_AT, r.ENDED_AT) DIV 1000, COALESCE(r.ACTUAL_COST_AMT,0) FROM SYS_AI_RUN r JOIN SYS_AI_CONVERSATION c ON c.AI_CONVERSATION_ID=r.AI_CONVERSATION_ID JOIN SYS_AI_AGENT_VERSION v ON v.AI_AGENT_VERSION_ID=r.AI_AGENT_VERSION_ID WHERE r.ACCEPTED_AT >= '2020-01-01' ORDER BY r.AI_RUN_ID", "SELECT 'TOOL', t.AI_RUN_ID, t.CALL_SN, t.TOOL_CD, t.TOOL_CALL_STATUS_CD, COALESCE(t.REJECTION_REASON_CD,t.FAILURE_REASON_CD,'-'), COALESCE(t.RESULT_CNT,-1), t.RESULT_TRUNCATED_YN, COALESCE(t.PARAMETER_JSON,'{}'), COALESCE(t.APPLIED_SCOPE_JSON,'{}') FROM SYS_AI_TOOL_CALL t JOIN SYS_AI_RUN r ON r.AI_RUN_ID=t.AI_RUN_ID WHERE r.ACCEPTED_AT >= '2020-01-01' ORDER BY t.AI_RUN_ID, t.CALL_SN", "SELECT 'MODEL', m.AI_RUN_ID, m.CALL_SN, m.ATTEMPT_SN, m.RESPONDED_MODEL_NM, m.MODEL_CALL_STATUS_CD, COALESCE(m.STOP_REASON_CD,'-'), COALESCE(m.FAILURE_REASON_CD,'-'), m.INPUT_TOKEN_CNT, m.OUTPUT_TOKEN_CNT, m.USAGE_VERIFIED_YN, m.COST_AMT, TIMESTAMPDIFF(MICROSECOND, m.REQUESTED_AT, m.RESPONDED_AT) DIV 1000 FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r ON r.AI_RUN_ID=m.AI_RUN_ID WHERE r.ACCEPTED_AT >= '2020-01-01' ORDER BY m.AI_RUN_ID, m.CALL_SN", "SELECT 'REQ', q.PRICE_CHANGE_REQUEST_NO, q.PRICE_CHANGE_APPROVAL_STATUS_CD, q.MAX_REQUESTED_DISCOUNT_RT FROM PRD_PRICE_CHANGE_REQUEST q WHERE q.REVOKED_AT IS NULL ORDER BY 2", "SELECT 'STOCK', y.STYLE_NO, y.STYLE_NM, y.LIST_PRICE_AMT, y.DISCOUNT_LIMIT_RT, c.COLOR_DISPLAY_NM, k.SIZE_CD, SUM(t.GENERAL_ORDERABLE_QTY) FROM INV_STOCK t JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID=t.WAREHOUSE_ID AND w.USE_YN='Y' JOIN PRD_SKU k ON k.SKU_ID=t.SKU_ID JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID=k.STYLE_COLOR_ID JOIN PRD_STYLE y ON y.STYLE_ID=c.STYLE_ID GROUP BY k.SKU_ID, y.STYLE_NO, y.STYLE_NM, y.LIST_PRICE_AMT, y.DISCOUNT_LIMIT_RT, c.COLOR_DISPLAY_NM, k.SIZE_CD ORDER BY 2,6,7", "SELECT 'SALES', d.SALES_DT, SUM(d.NET_SALES_AMT), SUM(d.PAID_ORDER_CNT) FROM SYS_STAT_DAILY_SALES d WHERE d.SALES_DT >= CURDATE() - INTERVAL 100 DAY GROUP BY d.SALES_DT ORDER BY 2", "CHECKSUM TABLE PRD_PRICE_CHANGE_REQUEST, PRD_PRICE_HIST, PRD_STYLE, INV_STOCK, INV_STOCK_LEDGER, INV_STOCK_COMMITMENT, ORD_ORDER, ORD_ORDER_ITEM, PAY_PAYMENT, DLV_SHIPMENT_REQUEST, SYS_ADMIN_ACTION_LOG")) assertThat(jdbc.queryForList(s)).as(s).isNotEmpty();
    }
}
