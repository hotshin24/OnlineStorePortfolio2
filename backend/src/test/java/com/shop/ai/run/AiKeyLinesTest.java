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

/** 상품이 갈리지 않은 회의의 종합에 올리는 핵심 줄이 자료와 같은가 (12번, 12-26, HX-49). 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiKeyLinesTest extends AiHostileBase {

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
        Map<String, Object> r = ask(login(1), MEETING, "keylines-" + n++, question);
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

    @Test
    @DisplayName("급한 일: 줄마다 도우미의 카드에 있는 글이거나 서버가 센 수이고, 차례는 총괄이 고른 대로 셋까지다")
    void values() {
        JsonNode r = meet("오늘 급한 일을 정리해 주세요.", plan(OPS, call("stock_search"), DAILY, call("batch_runs"), SALES, call("sales_stat", "from", "2026-11-20", "to", "2026-12-05"), PRICE, call("price_requests", "approval", "PENDING")));
        assertThat(lines(r).size()).as(r.toString()).isEqualTo(3);
        long orderable = one("SELECT COALESCE(SUM(s.GENERAL_ORDERABLE_QTY),0) FROM INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID=s.WAREHOUSE_ID WHERE w.USE_YN='Y'");
        assertThat(line(r, OPS)).contains(String.format("%,d개", orderable));
        JsonNode c = r.at("/answer/meeting/systemCheck");
        assertThat(line(r, DAILY)).contains(c.path("jobCnt").asString() + "개 가운데 " + c.path("doneCnt").asString() + "개").contains("위반은 " + c.path("violatedCnt").asString() + "건");
        if (c.path("unverifiedCnt").asInt() > 0) assertThat(line(r, DAILY)).contains("확인하지 못한 검사가 " + c.path("unverifiedCnt").asString() + "개");
        String cards = r.path("children").toString();
        for (JsonNode l : lines(r)) if (!l.path("agent").asString().equals(DAILY)) for (Matcher m = Pattern.compile("[^.]+\\.").matcher(l.path("text").asString()); m.find(); ) assertThat(cards).as("카드에 없는 문장").contains(m.group().strip());
    }

    @Test
    @DisplayName("결재 대기: 좁혀서 본 0건을 전체가 없는 것으로 말하지 않는다 (내가 결재할 것만, 다른 상품)")
    void narrowedPending() {
        String no = jdbc.queryForObject("SELECT MIN(PRICE_CHANGE_REQUEST_NO) FROM PRD_PRICE_CHANGE_REQUEST WHERE REVOKED_AT IS NULL AND PRICE_CHANGE_APPROVAL_STATUS_CD='APPROVED'", String.class);
        Map<String, Object> was = jdbc.queryForMap("SELECT PRICE_CHANGE_APPROVAL_STATUS_CD st, APPROVAL_DECIDED_BY_ADMIN_USER_ID who, APPROVAL_DECIDED_AT at, APPROVAL_COMMENT_CN cn FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_REQUEST_NO=?", no);
        jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD='PENDING', APPROVAL_DECIDED_BY_ADMIN_USER_ID=NULL, APPROVAL_DECIDED_AT=NULL, APPROVAL_COMMENT_CN=NULL WHERE PRICE_CHANGE_REQUEST_NO=?", no);
        long all = 1;
        List<Map<String, Object>> owner = jdbc.queryForList("SELECT PRICE_CHANGE_REQUEST_ID id, REQUESTED_BY_ADMIN_USER_ID who FROM PRD_PRICE_CHANGE_REQUEST WHERE PRICE_CHANGE_APPROVAL_STATUS_CD='PENDING' AND REVOKED_AT IS NULL");
        List<String> wrong = new ArrayList<>();
        try {
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET REQUESTED_BY_ADMIN_USER_ID=1 WHERE PRICE_CHANGE_APPROVAL_STATUS_CD='PENDING' AND REVOKED_AT IS NULL");
            for (ToolCall c : List.of(call("price_requests", "approval", "PENDING", "waitingForMe", "Y"), call("price_requests", "approval", "PENDING", "styleNo", "ZZ99FWZZ999"))) {
                JsonNode r = meet("오늘 급한 일을 정리해 주세요.", plan(PRICE, c, DAILY, call("batch_runs")));
                String l = line(r, PRICE);
                if (l.contains("없습니다") && !l.matches(".*(내가|내 |상품|조건|ZZ99).*")) wrong.add(c + " → " + l + " (실제 대기 " + all + "건)");
            }
        } finally {
            for (Map<String, Object> o : owner) jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET REQUESTED_BY_ADMIN_USER_ID=? WHERE PRICE_CHANGE_REQUEST_ID=?", o.get("who"), o.get("id"));
            jdbc.update("UPDATE PRD_PRICE_CHANGE_REQUEST SET PRICE_CHANGE_APPROVAL_STATUS_CD=?, APPROVAL_DECIDED_BY_ADMIN_USER_ID=?, APPROVAL_DECIDED_AT=?, APPROVAL_COMMENT_CN=? WHERE PRICE_CHANGE_REQUEST_NO=?", was.get("st"), was.get("who"), was.get("at"), was.get("cn"), no);
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    @DisplayName("오늘이 든 매출은 아직 끝나지 않은 값이라고 함께 말한다")
    void today() {
        JsonNode r = meet("오늘 매출과 급한 일을 정리해 주세요.", plan(SALES, call("sales_stat", "from", "2026-12-06", "to", "2026-12-06"), DAILY, call("batch_runs")));
        String card = r.path("children").toString(), l = line(r, SALES);
        assertThat(l).as(r.toString()).isNotBlank();
        if (card.contains("오늘은 아직 끝나지 않아")) assertThat(l).contains("아직 끝나지 않아");
    }

    @Test
    @DisplayName("읽지 못한 도우미의 줄은 없고 못 읽었다고 하며, 0건은 0건이라고 하고 못 읽은 것으로 적지 않는다")
    void failedAndZero() {
        jdbc.execute("RENAME TABLE INV_STOCK TO INV_STOCK_HIDDEN");
        JsonNode f;
        try { f = meet("오늘 급한 일을 정리해 주세요.", plan(OPS, call("stock_search"), DAILY, call("batch_runs"))); } finally { jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK"); }
        assertThat(line(f, OPS)).as(f.toString()).isEmpty();
        assertThat(f.path("missingParts").toString()).contains("운영 도우미");
        assertThat(f.at("/answer/text").asString()).contains("확인하지 못한 부분").doesNotContain("이번 답에는 상품끼리");
        JsonNode none = meet("오늘 급한 일을 정리해 주세요.", plan(OPS, null, DAILY, call("batch_runs")));
        assertThat(line(none, OPS)).as("조회하지 않은 도우미").isEmpty();
        JsonNode z = meet("오늘 급한 일을 정리해 주세요.", plan(OPS, call("stock_search", "styleNo", "ZZ99FWZZ999"), DAILY, call("batch_runs")));
        assertThat(z.path("children").toString()).as(z.toString()).contains("0건").contains("EMPTY");   // 없는 품번의 0건은 줄로 올리지 않는다. 카드에 있다
        assertThat(z.path("missingParts").toString()).doesNotContain("운영 도우미");
    }

    @Test
    @DisplayName("담당 창고만 맡은 관리자의 줄은 담당 창고 기준이라고 한다")
    void scope() {
        model.clear();
        AiSubject s = login(7);
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"" + OPS + "\",\"question\":\"재고\"}],\"scope\":\"UNKNOWN\",\"decide\":\"NONE\"}").thenTools(OPS, call("stock_search")).thenText(OPS, json(M));
        JsonNode r = AiRunStore.JSON.valueToTree(ask(s, MEETING, "keylines-scope", "재고를 정리해 주세요."));
        System.out.println("담당 7 → " + r);
        String l = line(r, OPS);
        if (!l.isEmpty() && one("SELECT COUNT(*) FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID=7 AND ALL_TARGET_YN='Y' AND SCOPE_TYPE_CD='WAREHOUSE'") == 0) assertThat(l).contains("담당 창고");
    }
}
