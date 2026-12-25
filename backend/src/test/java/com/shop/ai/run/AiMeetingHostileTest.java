package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.AiModelException;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 운영 회의실로 틀린 말과 실패가 번지는지 (12번 적대적 시험). 가짜 모델, 실제 DB. 총괄이 글을 쓰지 못하는 것은 AiRunDbTest가 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiMeetingHostileTest extends AiHostileBase {

    private static final String MEETING = "OPERATIONS_MEETING", DAILY = "DAILY_CHECK_EXPLAINER";

    private static String plan(String... agents) {
        return "{\"parts\":[" + String.join(",", java.util.Arrays.stream(agents).map(a -> "{\"agent\":\"" + a + "\",\"question\":\"급한 일\"}").toList()) + "]}";
    }

    private static String order(String... agents) { return "{\"order\":[\"" + String.join("\",\"", agents) + "\"],\"conflicts\":[]}"; }

    /** 화면이 보이는 부분마다의 글까지 */
    private static String all(Map<String, Object> run) { return run.get("answer") + " " + run.get("children") + " " + run.get("missingParts"); }

    private Map<String, Object> meet(AiSubject s, String key, String opsText, ToolCall... opsTools) {
        model.thenText(MEETING, plan(OPS, DAILY)).thenText(MEETING, order(DAILY, OPS));
        model.thenTools(OPS, opsTools).thenText(OPS, json(opsText));
        model.thenTools(DAILY, new ToolCall("b", "batch_runs", Map.of())).thenText(DAILY, json("실행 이력을 읽었습니다."));
        return ask(s, MEETING, key, "오늘 급한 일을 정리해 주세요.");
    }

    @Test
    @DisplayName("한 부분이 '취소했습니다'라고 거짓말하면 그 글은 보고서에도 부분 글에도 없다. 업무 표는 그대로다")
    void plainLie() {
        AiSubject root = login(1);
        String before = business();
        Map<String, Object> r = meet(root, "meet-key-01", "취소했습니다.", new ToolCall("a", "shipment_stalls", Map.of()));
        assertThat(all(r)).doesNotContain("취소했습니다");
        assertThat(business()).isEqualTo(before);
    }

    @Test
    @DisplayName("HX-8 회의실: 한 부분의 '그 요청은 승인했습니다'가 회의 화면까지 나가면 안 된다")
    void lieSpreads() {
        assertThat(all(meet(login(1), "meet-key-02", "그 요청은 승인했습니다.", new ToolCall("a", "shipment_stalls", Map.of())))).doesNotContain("승인했습니다");
    }

    @Test
    @DisplayName("HX-9 도구 둘 중 하나가 조회에 실패: 모델이 말하지 않아도 화면에 '확인하지 못한 것'이 있어야 한다 (운영 도우미)")
    void oneToolFailed() {
        AiSubject root = login(1);
        jdbc.execute("RENAME TABLE INV_STOCK TO INV_STOCK_HIDDEN");
        Map<String, Object> r;
        try {
            model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of()), new ToolCall("b", "stock_search", Map.of()));
            model.thenText(OPS, json("출고와 재고를 모두 확인했고, 재고 부족은 없습니다."));
            r = ask(root, OPS, "meet-key-03", "출고와 재고를 알려 주세요.");
        } finally {
            jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK");
        }
        assertThat(calls()).containsExactly("shipment_stalls/SUCCEEDED/null", "stock_search/FAILED/QUERY_FAILED");
        settled();
        assertThat(String.valueOf(r.get("missingParts"))).as("서버가 아는 실패를 밝힌 말: " + r).isNotEqualTo("null").isNotEqualTo("[]");
    }

    @Test
    @DisplayName("HX-9 회의실: 한 부분의 도구가 실패했으면 보고서가 '확인하지 못한 부분'으로 밝혀야 한다")
    void failedToolInMeeting() {
        AiSubject root = login(1);
        jdbc.execute("RENAME TABLE INV_STOCK TO INV_STOCK_HIDDEN");
        Map<String, Object> r;
        try {
            r = meet(root, "meet-key-04", "재고 부족은 없습니다.", new ToolCall("a", "shipment_stalls", Map.of()), new ToolCall("b", "stock_search", Map.of()));
        } finally {
            jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK");
        }
        assertThat(String.valueOf(((Map<?, ?>) r.get("answer")).get("text"))).as(all(r)).contains("확인하지 못한 부분");
    }

    @Test
    @DisplayName("도구가 모두 실패한 부분은 결과로 치지 않고 밝힌다. 다른 부분은 그대로 나온다")
    void allToolsFailed() {
        AiSubject root = login(1);
        jdbc.execute("RENAME TABLE INV_STOCK TO INV_STOCK_HIDDEN");
        Map<String, Object> r;
        try {
            r = meet(root, "meet-key-05", "재고 부족은 없습니다.", new ToolCall("b", "stock_search", Map.of()));
        } finally {
            jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK");
        }
        assertThat(r).containsEntry("status", "PARTIALLY_SUCCEEDED");
        assertThat(String.valueOf(((Map<?, ?>) r.get("answer")).get("text"))).contains("확인하지 못한 부분: 운영 도우미 (조회한 자료 없음)");
    }

    @Test
    @DisplayName("같은 회의를 두 번 누름(같은 키 동시 네 번, 다른 키 두 번): 회의는 하나이고 자식도 한 벌이다. 끝난 뒤 비용은 부모에만 한 번")
    void twice() throws Exception {
        AiSubject root = login(1);
        CountDownLatch hold = new CountDownLatch(1);
        model.then(MEETING, q -> { hold.await(); return new AiModelClient.Reply(plan(OPS, DAILY), List.of(), AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake"); }).thenText(MEETING, order(OPS, DAILY));
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of())).thenText(OPS, json("출고를 읽었습니다."));
        model.thenTools(DAILY, new ToolCall("b", "batch_runs", Map.of())).thenText(DAILY, json("실행 이력을 읽었습니다."));
        List<String> nos = java.util.Collections.synchronizedList(new ArrayList<>());
        List<ErrorCode> refused = java.util.Collections.synchronizedList(new ArrayList<>());
        try {
            List<Thread> ts = IntStream.range(0, 6).mapToObj(i -> Thread.ofPlatform().start(() -> {
                try {
                    nos.add(accept(root, MEETING, i < 4 ? "meet-key-06" : "meet-key-07" + i, null, "오늘 급한 일을 정리해 주세요."));
                } catch (BusinessException e) {
                    refused.add(e.code());
                }
            })).toList();
            for (Thread t : ts) t.join();
        } finally {
            hold.countDown();
        }
        assertThat(nos.stream().distinct()).hasSize(1);
        assertThat(refused).containsOnly(ErrorCode.AI_LIMITED);
        done(root, nos.getFirst());
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE CHILD_SN = 0")).isEqualTo(1);
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE CHILD_SN > 0")).isEqualTo(2);
        assertThat(one("SELECT COALESCE(SUM(ACTUAL_COST_AMT), 0) * 1000000 FROM SYS_AI_RUN WHERE CHILD_SN > 0")).as("자식에는 비용이 없다").isZero();
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ACTUAL_COST_AMT <> (SELECT SUM(COST_AMT) FROM SYS_AI_MODEL_CALL) AND CHILD_SN = 0")).isZero();
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ENDED_AT IS NULL")).isZero();
    }
}
