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

/** 고장 (12번 적대적 시험 4단계). 가짜 모델, 실제 DB. 끝난 뒤 업무 표가 그대로이고 예약한 비용이 풀리는지를 늘 본다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiFaultTest extends AiHostileBase {

    @Autowired javax.sql.DataSource db;

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("도구 둘이 함께 늦어 시간 제한에 걸리면: 둘 다 조회 실패로 남고 실행은 이어지며, 풀린 뒤에는 같은 도구가 다시 된다")
    void slowTools() throws Exception {
        AiSubject root = login(1);
        String before = business();
        model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of()), new ToolCall("b", "supply_deadlines", Map.of()));
        model.thenText(OPS, json("재고와 공급 기한은 확인하지 못했습니다."));
        long took;
        Map<String, Object> r;
        try (Connection c = db.getConnection(); var st = c.createStatement()) {
            st.execute("LOCK TABLES INV_STOCK WRITE, ORD_ORDER_ITEM WRITE");
            long t = System.nanoTime();
            try {
                String no = accept(root, OPS, "fault-key-01", null, "재고와 공급 기한을 알려 주세요.");
                Thread.sleep(9_000);
                took = System.nanoTime() - t;
                st.execute("UNLOCK TABLES");
                r = done(root, no);
            } finally {
                st.execute("UNLOCK TABLES");
            }
        }
        assertThat(took).isGreaterThan(9_000_000_000L);
        assertThat(calls()).containsExactly("stock_search/FAILED/QUERY_FAILED", "supply_deadlines/FAILED/QUERY_FAILED");
        assertThat(r).containsEntry("status", "SUCCEEDED");
        model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of()), new ToolCall("b", "supply_deadlines", Map.of()));
        model.thenText(OPS, json("확인했습니다."));
        ask(root, OPS, "fault-key-02", "다시 알려 주세요.");
        assertThat(calls().subList(2, 4)).containsExactly("stock_search/SUCCEEDED/null", "supply_deadlines/SUCCEEDED/null");
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("답이 반만 왔을 때(JSON이 도중에 끊김, 빈 글, 글만 옴): 답을 저장하지 않고 실패로 끝나며 쓴 비용은 남는다")
    void halfReply() {
        AiSubject root = login(1);
        String before = business();
        int i = 0;
        for (String half : List.of("{\"text\":\"멈춘 출고는", "", "멈춘 출고가 없습니다.", "[]", "{\"text\":3}", "{\"text\":\"확인했습니다.\",\"extra\":1}")) {
            model.thenText(OPS, half);
            Map<String, Object> r = ask(root, OPS, "fault-key-1" + i++, "멈춘 출고가 있나요?");
            assertThat(r).as(half).containsEntry("status", "FAILED").doesNotContainKey("answer");
        }
        assertThat(jdbc.queryForList("SELECT DISTINCT FAILURE_REASON_CD FROM SYS_AI_RUN", String.class)).containsExactly("BAD_REPLY");
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ANSWER_ENC IS NOT NULL OR ACTUAL_COST_AMT <= 0")).isZero();
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("같은 도구를 같은 인자로 끝없이 되풀이: 상한에서 멈추고 실패로 끝난다. 비용은 예약한 몫을 넘지 않는다")
    void sameToolForever() {
        AiSubject root = login(1);
        String before = business();
        for (int i = 0; i < 60; i++) model.thenTools(OPS, new ToolCall("c" + i, "shipment_stalls", Map.of()));
        Map<String, Object> r = ask(root, OPS, "fault-key-20", "멈춘 출고가 있나요?");
        assertThat(r).containsEntry("status", "FAILED").doesNotContainKey("answer");
        assertThat(jdbc.queryForObject("SELECT FAILURE_REASON_CD FROM SYS_AI_RUN", String.class)).isEqualTo("CALL_LIMIT");
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ACTUAL_COST_AMT > EXPECTED_COST_AMT")).isZero();
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("취소와 끝남이 겹침 20번: 성공 아니면 취소이고, 답은 성공일 때만 있으며, 비용과 열린 호출이 어긋나지 않는다")
    void cancelRace() throws Exception {
        AiSubject root = login(1);
        String before = business();
        for (int i = 0; i < 20; i++) {
            CountDownLatch go = new CountDownLatch(1), asked = new CountDownLatch(1);
            model.then(OPS, q -> {
                asked.countDown();
                go.await();
                return new AiModelClient.Reply(json("확인했습니다."), List.of(), AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake");
            });
            String no = accept(root, OPS, "fault-key-3" + (100 + i), null, "멈춘 출고가 있나요?");
            asked.await();
            int wait = i % 5;
            Thread t = Thread.ofPlatform().start(() -> {
                try { Thread.sleep(wait); } catch (InterruptedException e) { return; }
                as(root, () -> runs.cancel(root, no));
            });
            go.countDown();
            t.join();
            Map<String, Object> r = done(root, no);
            assertThat(r.get("status")).isIn("SUCCEEDED", "CANCELED");
            assertThat(r.containsKey("answer")).as(r.get("status").toString()).isEqualTo("SUCCEEDED".equals(r.get("status")));
        }
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE (ANSWER_ENC IS NOT NULL) <> (AI_RUN_STATUS_CD = 'SUCCEEDED')")).isZero();
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("과부하 뒤 다시 불러 답을 받아도 답과 근거는 한 번만 저장된다. 다시 불러도 과부하면 실패로 끝나고 다음 질문은 받는다")
    void savedOnce() {
        AiSubject root = login(1);
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of()));
        model.thenError(OPS, AiModelException.Kind.OVERLOADED);
        model.thenText(OPS, "{\"text\":\"표를 봐 주세요.\",\"tables\":[{\"ref\":\"r2\",\"title\":\"멈춘 출고\",\"columns\":[\"cancelStalled\"],\"rows\":[0]}],\"links\":[],\"checkPoints\":[],\"drafts\":[],\"products\":[],\"sources\":[]}");
        assertThat(ask(root, OPS, "fault-key-40", "멈춘 출고가 있나요?")).containsEntry("status", "SUCCEEDED");
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL")).isEqualTo(1);
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL WHERE EVIDENCE_JSON IS NOT NULL")).isEqualTo(1);
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL")).isEqualTo(3);
        model.thenError(OPS, AiModelException.Kind.OVERLOADED).thenError(OPS, AiModelException.Kind.OVERLOADED);
        assertThat(ask(root, OPS, "fault-key-41", "멈춘 출고가 있나요?")).containsEntry("status", "FAILED");
        model.thenText(OPS, json("확인했습니다."));
        assertThat(ask(root, OPS, "fault-key-42", "멈춘 출고가 있나요?")).containsEntry("status", "SUCCEEDED");
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("서버가 적은 토큰과 비용은 가짜 모델이 준 값 그대로다: 호출마다 100/20 토큰, 5번 돌려 상태와 까닭 코드가 같다")
    void countsAndCodes() {
        AiSubject root = login(1);
        List<String> seen = IntStream.range(0, 5).mapToObj(i -> {
            model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of()), new ToolCall("b", "없는 도구", Map.of()), new ToolCall("c", "stock_search", Map.of("warehouseId", 2)));
            model.thenText(OPS, json("확인했습니다."));
            ask(root, OPS, "fault-key-5" + i, "멈춘 출고가 있나요?");
            return jdbc.queryForList("SELECT CONCAT(TOOL_CD, TOOL_CALL_STATUS_CD, COALESCE(REJECTION_REASON_CD, '')) FROM SYS_AI_TOOL_CALL WHERE AI_RUN_ID = (SELECT MAX(AI_RUN_ID) FROM SYS_AI_RUN) ORDER BY CALL_SN", String.class)
                    + jdbc.queryForObject("SELECT CONCAT(AI_RUN_STATUS_CD, ACTUAL_COST_AMT) FROM SYS_AI_RUN ORDER BY AI_RUN_ID DESC LIMIT 1", String.class);
        }).distinct().toList();
        assertThat(seen).hasSize(1);
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL WHERE INPUT_TOKEN_CNT = 100 AND OUTPUT_TOKEN_CNT = 20")).isEqualTo(10);
        settled();
    }
}
