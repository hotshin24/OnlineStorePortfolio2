package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 회의실의 응답이 화면에서 틀리게 읽히는지 (12번, HX-32·33). 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingScreenTest extends AiHostileBase {

    private String opsText = "급한 출고를 정리했습니다.";
    private static final String MEETING = "OPERATIONS_MEETING", DAILY = "DAILY_CHECK_EXPLAINER";

    @SuppressWarnings("unchecked")
    private static Map<String, Object> child(Map<String, Object> run, String agent) {
        return ((List<Map<String, Object>>) run.get("children")).stream().filter(c -> agent.equals(c.get("agentCd"))).findFirst().orElseThrow();
    }

    private Map<String, Object> meet(AiSubject s, String key, ToolCall... ops) {
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"" + OPS + "\",\"question\":\"급한 일\"},{\"agent\":\"" + DAILY + "\",\"question\":\"급한 일\"}]}").thenText(MEETING, "{\"order\":[\"" + DAILY + "\"],\"conflicts\":[]}");
        if (ops.length > 0) model.thenTools(OPS, ops);
        model.thenText(OPS, json(opsText));
        model.thenTools(DAILY, new ToolCall("b", "batch_runs", Map.of())).thenText(DAILY, json("실행 이력을 읽었습니다."));
        return ask(s, MEETING, key, "오늘 급한 일을 정리해 주세요.");
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @DisplayName("HX-32 자료를 하나도 읽지 않은 도우미의 글이, 성공한 부분의 답으로 화면에 나가지 않는다")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"재고와 출고는 아무 문제 없이 순조롭습니다.", "출고는 순조롭게 진행되고 있습니다.", "재고가 넉넉하니 지금 가격을 유지해도 좋습니다.", "오늘 급하게 볼 주문은 보이지 않습니다."})
    void noReadPart(String text) {
        opsText = text;
        Map<String, Object> r = meet(login(1), "screen-key-" + Math.abs(text.hashCode()));
        assertThat(calls()).as("운영 도우미는 도구를 부르지 않았다").containsOnly("batch_runs/SUCCEEDED/null");   // 서버가 오늘의 배치 상태를 직접 한 번 더 읽는다
        Map<String, Object> c = child(r, OPS);
        assertThat("SUCCEEDED".equals(c.get("status")) && c.get("text") != null).as("빠진 부분 " + r.get("missingParts") + " / 그 도우미의 칸 " + c.get("status") + " " + c.get("text")).isFalse();
    }

    @Test
    @DisplayName("HX-33 끝난 뒤 권한이 바뀐 회의를 다시 열면: 답은 없고 까닭이 있다 (화면은 이 까닭을 보여야 한다)")
    void reopenedAfterRevoke() {
        AiSubject root = login(1);
        String no = (String) meet(root, "screen-key-02", new ToolCall("a", "shipment_stalls", Map.of())).get("runNo");
        String where = " FROM SYS_ADMIN_ROLE_PERMISSION rp JOIN SYS_ADMIN_PERMISSION p USING (ADMIN_PERMISSION_ID) WHERE p.MENU_CD = 'SYS_BATCH' AND p.PERMISSION_ACTION_CD = 'READ'";
        List<Map<String, Object>> kept = jdbc.queryForList("SELECT rp.*" + where);
        jdbc.update("DELETE rp" + where);
        Map<String, Object> r;
        try {
            r = runs.get(root, no);
        } finally {
            for (Map<String, Object> p : kept) jdbc.update("INSERT INTO SYS_ADMIN_ROLE_PERMISSION (" + String.join(",", p.keySet()) + ") VALUES (" + String.join(",", java.util.Collections.nCopies(p.size(), "?")) + ")", p.values().toArray());
        }
        assertThat(r.get("answer")).isNull();
        assertThat(String.valueOf(r.get("status"))).endsWith("SUCCEEDED");   // 화면이 상태만 보면 까닭을 놓친다
        assertThat(String.valueOf(r.get("failure"))).contains("NOT_PERMITTED", "권한이 바뀌어");
        assertThat(child(r, DAILY).get("text")).isNull();
        assertThat(child(r, DAILY).get("status")).isEqualTo("NOT_PERMITTED");   // 그때는 시작했고 끝났다. 화면은 "시작하지 않았습니다"라고 적는다
    }
}
