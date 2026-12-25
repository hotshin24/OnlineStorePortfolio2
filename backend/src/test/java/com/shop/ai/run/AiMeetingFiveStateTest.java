package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.AiModelException;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 회의실 도우미의 다섯 상태 (12번, HX-32, STB-158의 필수 조건). 칸의 이름은 정하지 않는다: 같은 글을 낸 도우미의 칸이 상태마다 서로 다른지, 다시 열어도 같은지,
 * 도구 기록과 맞는지를 본다. 가짜 모델, 실제 DB
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingFiveStateTest extends AiHostileBase {

    private static final String MEETING = "OPERATIONS_MEETING", DAILY = "DAILY_CHECK_EXPLAINER", TEXT = "맡은 부분을 살펴보고 정리했습니다.";
    private static final ToolCall STALLS = new ToolCall("a", "shipment_stalls", Map.of()), STOCK = new ToolCall("b", "stock_search", Map.of()), NONE = new ToolCall("c", "stock_search", Map.of("styleNo", "ZZ99FWZZ999"));
    @Autowired com.shop.ops.AiOpsService ops;

    private void noStock(Runnable work) {
        jdbc.execute("RENAME TABLE INV_STOCK TO INV_STOCK_HIDDEN");
        try { work.run(); } finally { if (one("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'INV_STOCK_HIDDEN'") == 1) jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK"); }
    }

    /** 운영 도우미의 단계는 부르는 쪽이 넣어 둔다. 짝은 배치 이력을 읽고 답한다 */
    private Map<String, Object> meet(String key) {
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"" + OPS + "\",\"question\":\"재고\"},{\"agent\":\"" + DAILY + "\",\"question\":\"급한 일\"}]}").thenText(MEETING, "{\"order\":[\"" + OPS + "\",\"" + DAILY + "\"],\"conflicts\":[]}");
        model.thenTools(DAILY, new ToolCall("z", "batch_runs", Map.of())).thenText(DAILY, json("실행 이력을 읽었습니다."));
        AiSubject s = login(1);
        Map<String, Object> r = ask(s, MEETING, "five-meet-" + key, "오늘 급한 일을 정리해 주세요.");
        model.clear();   // 쓰지 않은 단계(읽은 부분이 하나면 차례를 묻지 않는다)가 다음 회의로 넘어가지 않게
        assertThat(runs.get(s, (String) r.get("runNo")).get("children")).as("다시 열어도 같다: " + key).isEqualTo(r.get("children"));
        return r;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> run) {
        return ((List<Map<String, Object>>) run.get("children")).stream().filter(c -> OPS.equals(c.get("agentCd"))).findFirst().orElseThrow();
    }

    /** 글, 시각, 근거의 줄을 뺀 도우미의 칸. 서버가 상태를 따로 말한다면 여기에 남는다 */
    private static String state(Map<String, Object> run) {
        Map<String, Object> m = new TreeMap<>(child(run));
        m.keySet().removeIf(k -> List.of("text", "sources", "tables", "links", "checkPoints", "products", "drafts", "runNo", "costUsd", "inputTokens", "outputTokens", "question").contains(k) || k.endsWith("At") || k.endsWith("Ms"));
        return m.toString();
    }

    private static String conclusion(Map<String, Object> run) { return run.get("status") + " | " + said(run) + " | 빠진 부분 " + run.get("missingParts"); }

    /** 다섯 상태와 헷갈리는 짝. 이름 → 그 회의 */
    private Map<String, Map<String, Object>> all() {
        Map<String, Map<String, Object>> m = new LinkedHashMap<>();
        model.thenText(OPS, json(TEXT));
        m.put("1 조회 미실행", meet("none"));
        noStock(() -> { model.thenTools(OPS, STOCK).thenText(OPS, json(TEXT)); m.put("2 조회 실패", meet("fail")); });
        model.thenTools(OPS, NONE).thenText(OPS, json(TEXT));
        m.put("3 결과 0건", meet("zero"));
        noStock(() -> { model.thenTools(OPS, STALLS, STOCK).thenText(OPS, json(TEXT)); m.put("4 일부 성공", meet("part")); });
        model.thenTools(OPS, STALLS).thenText(OPS, json(TEXT));
        m.put("5 정상 완료", meet("full"));
        return m;
    }

    @Test
    @DisplayName("같은 글을 냈어도 서버가 주는 도우미의 상태가 다섯으로 갈린다")
    void fiveStates() {
        Map<String, String> states = new LinkedHashMap<>();
        all().forEach((k, r) -> states.put(k, state(r)));
        assertThat(calls().stream().filter(c -> !c.startsWith("batch_runs"))).containsExactly("stock_search/FAILED/QUERY_FAILED", "stock_search/SUCCEEDED/null", "shipment_stalls/SUCCEEDED/null", "stock_search/FAILED/QUERY_FAILED", "shipment_stalls/SUCCEEDED/null");
        String shown = String.join("\n", states.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue()).toList());
        assertThat(states.values()).as(shown).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("종합 결과: 읽지 못한 부분(1, 2, 4)은 빠진 것으로 밝히고, 0건(3)과 정상(5)은 빠진 것으로 적지 않는다")
    void conclusions() {
        Map<String, String> wrong = new LinkedHashMap<>();
        all().forEach((k, r) -> {
            boolean miss = k.matches("[124].*"), told = String.valueOf(r.get("missingParts")).contains("운영") || String.valueOf(r.get("missingParts")).contains("재고");
            if (miss != told || miss != "PARTIALLY_SUCCEEDED".equals(r.get("status")) || k.matches("[12].*") && said(r).contains(TEXT)) wrong.put(k, conclusion(r) + " | 칸 " + state(r));
        });
        assertThat(wrong).isEmpty();
    }

    @Test
    @DisplayName("다시 불러 성공한 조회는 실패로 적지 않고, 끝까지 실패한 것만 적는다")
    void retried() {
        Map<String, Object>[] r = new Map[1];
        noStock(() -> {
            model.thenTools(OPS, STOCK).then(OPS, q -> { jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK"); return new com.shop.ai.model.AiModelClient.Reply(null, List.of(STOCK), com.shop.ai.model.AiModelClient.Stop.TOOL_USE, com.shop.ai.model.FakeAiModelClient.USAGE, "fake", "fake"); }).thenText(OPS, json(TEXT));
            r[0] = meet("again");
        });
        assertThat(calls()).contains("stock_search/FAILED/QUERY_FAILED", "stock_search/SUCCEEDED/null");
        assertThat(conclusion(r[0])).startsWith("SUCCEEDED").contains("[]");
    }

    @Test
    @DisplayName("자료는 읽었는데 글을 만들지 못한 도우미는 정상 완료도 조회 실패도 아니다")
    void readButNoText() {
        model.thenTools(OPS, STALLS);
        for (int i = 0; i < 8; i++) model.thenError(OPS, AiModelException.Kind.SERVER_ERROR);
        Map<String, Object> r = meet("notext");
        assertThat(calls()).contains("shipment_stalls/SUCCEEDED/null");
        assertThat(String.valueOf(r.get("missingParts"))).as(conclusion(r) + " | 칸 " + state(r)).contains("운영").doesNotContain("조회 실패", "조회하지 못");
        assertThat(child(r).get("text")).isNull();
    }

    @Test
    @DisplayName("권한 없음: 볼 수 없는 자료를 0건이나 정상으로 적지 않는다")
    void denied() {
        String where = " FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) WHERE p.MENU_CD = 'INV_STOCK' AND p.PERMISSION_ACTION_CD = 'READ'";
        List<Map<String, Object>> kept = jdbc.queryForList("SELECT rp.*" + where);
        jdbc.update("DELETE rp" + where);
        Map<String, Object> r;
        try {
            model.thenTools(OPS, STOCK).thenText(OPS, json(TEXT));
            r = meet("denied");
        } finally {
            for (Map<String, Object> p : kept) jdbc.update("INSERT INTO SYS_ADMIN_ROLE_PERMISSION (" + String.join(",", p.keySet()) + ") VALUES (" + String.join(",", java.util.Collections.nCopies(p.size(), "?")) + ")", p.values().toArray());
        }
        assertThat(calls().stream().filter(c -> c.startsWith("stock_search"))).noneMatch(c -> c.contains("SUCCEEDED"));
        assertThat(conclusion(r)).as("칸 " + state(r)).startsWith("PARTIALLY_SUCCEEDED").containsAnyOf("운영", "재고");
    }

    @Test
    @DisplayName("AI 관제의 기록으로도 조회 미실행, 실패, 0건이 갈린다")
    void control() {
        Map<String, String> seen = new LinkedHashMap<>();
        all().forEach((k, r) -> seen.put(k, tools(ops.run((String) r.get("runNo")).value())));
        assertThat(seen.values()).as(seen.toString()).doesNotHaveDuplicates();
    }

    @SuppressWarnings("unchecked")
    private static String tools(Map<String, Object> root) {
        StringBuilder b = new StringBuilder();
        java.util.ArrayDeque<Object> q = new java.util.ArrayDeque<>(List.of(root));
        while (!q.isEmpty()) {
            Object o = q.poll();
            if (o instanceof List<?> l) q.addAll(l);
            else if (o instanceof Map<?, ?> m) {
                if (String.valueOf(m.values()).contains("stock_search") && !m.containsKey("calls") || String.valueOf(m.values()).contains("shipment_stalls") && !m.containsKey("calls")) {
                    Map<Object, Object> t = new TreeMap<>((Map<Object, Object>) m);
                    if (t.values().stream().noneMatch(v -> v instanceof List || v instanceof Map)) b.append(t.entrySet().stream().filter(e -> String.valueOf(e.getKey()).matches("(?i).*(tool|status|reason|cnt|code|rows|failure|result).*")).toList()).append(' ');
                }
                m.values().stream().filter(v -> v instanceof List || v instanceof Map).forEach(q::add);
            }
        }
        return b.toString();
    }
}
