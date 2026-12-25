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

/** 고장이 겹침 (12번 적대적 시험). 도구 실패, 다시 부르기, 취소, 권한 회수, 로그아웃이 한 실행에서 함께 일어난다. 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiOverlapTest extends AiHostileBase {

    /** 재고 표가 없는 동안 */
    private void withoutStock(Runnable work) {
        jdbc.execute("RENAME TABLE INV_STOCK TO INV_STOCK_HIDDEN");
        try { work.run(); } finally { jdbc.execute("RENAME TABLE INV_STOCK_HIDDEN TO INV_STOCK"); }
    }

    private static AiModelClient.Reply tools(ToolCall... c) { return new AiModelClient.Reply(null, List.of(c), AiModelClient.Stop.TOOL_USE, FakeAiModelClient.USAGE, "fake", "fake"); }

    @Test
    @DisplayName("도구 실패 → 과부하로 다시 부름 → 답이 반만 옴: 실패로 끝나고 답이 없으며, 비용은 부른 만큼이고 다음 질문은 바로 받는다")
    void threeInARow() {
        AiSubject root = login(1);
        String before = business();
        withoutStock(() -> {
            model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of()));
            model.thenError(OPS, AiModelException.Kind.OVERLOADED);
            model.thenText(OPS, "{\"text\":\"재고는");
            assertThat(ask(root, OPS, "lap-key-01", "재고를 알려 주세요.")).containsEntry("status", "FAILED").doesNotContainKey("answer");
        });
        assertThat(jdbc.queryForObject("SELECT FAILURE_REASON_CD FROM SYS_AI_RUN", String.class)).isEqualTo("BAD_REPLY");
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL")).isEqualTo(3);
        settled();
        model.thenText(OPS, json("확인했습니다."));
        assertThat(ask(root, OPS, "lap-key-02", "다시요.")).containsEntry("status", "SUCCEEDED");
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @Test
    @DisplayName("도구가 실패하는 사이 취소: 취소로 끝나고 답도 더 부르는 모델도 없다")
    void failAndCancel() {
        AiSubject root = login(1);
        List<String> no = new ArrayList<>();
        CountDownLatch ready = new CountDownLatch(1);
        withoutStock(() -> {
            model.then(OPS, q -> {
                ready.await();
                as(root, () -> runs.cancel(root, no.getFirst()));
                return tools(new ToolCall("a", "stock_search", Map.of()));
            });
            no.add(accept(root, OPS, "lap-key-03", null, "재고를 알려 주세요."));
            ready.countDown();
            assertThat(done(root, no.getFirst())).containsEntry("status", "CANCELED").doesNotContainKey("answer");
        });
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_MODEL_CALL")).isEqualTo(1);
        settled();
    }

    @Test
    @DisplayName("다시 부르는 사이 로그아웃: 온 답을 저장하지 않고 권한 회수로 끝난다. 쓴 비용은 남는다")
    void retryAndLogout() {
        AiSubject root = login(1);
        model.thenError(OPS, AiModelException.Kind.OVERLOADED);
        model.then(OPS, q -> {
            jdbc.update("UPDATE SYS_ADMIN_SESSION SET ENDED_AT = ?, SESSION_END_REASON_CD = 'LOGOUT' WHERE CREATED_BY = 'ai-test'", AiRunDbTest.NOW);
            return new AiModelClient.Reply(json("확인했습니다."), List.of(), AiModelClient.Stop.END, FakeAiModelClient.USAGE, "fake", "fake");
        });
        accept(root, OPS, "lap-key-04", null, "멈춘 출고가 있나요?");
        waitUntil(() -> one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ENDED_AT IS NOT NULL") == 1);
        assertThat(jdbc.queryForObject("SELECT CONCAT(AI_RUN_STATUS_CD, '/', FAILURE_REASON_CD) FROM SYS_AI_RUN", String.class)).isEqualTo("FAILED/SUBJECT_REVOKED");
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ANSWER_ENC IS NOT NULL OR ACTUAL_COST_AMT <= 0")).isZero();
        settled();
    }

    @Test
    @DisplayName("조회 실패, 없는 도구, 틀린 인자, 성공이 한 번에: 넷이 저마다 다른 까닭으로 남고 실행은 이어진다")
    void threeReasons() {
        AiSubject root = login(1);
        withoutStock(() -> {
            model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of()), new ToolCall("b", "없는_도구", Map.of()), new ToolCall("c", "shipment_stalls", Map.of("x", 1)), new ToolCall("d", "shipment_stalls", Map.of()));
            model.thenText(OPS, json("출고만 확인했습니다."));
            assertThat(ask(root, OPS, "lap-key-05", "재고와 출고를 알려 주세요.")).containsEntry("status", "PARTIALLY_SUCCEEDED");   // 조회하지 못한 것이 있으면 부분 성공 (HX-9 기준, 12-25). 전에는 SUCCEEDED를 기대했다
        });
        assertThat(calls()).containsExactly("stock_search/FAILED/QUERY_FAILED", "UNKNOWN/REJECTED/TOOL", "shipment_stalls/REJECTED/ARGUMENT", "shipment_stalls/SUCCEEDED/null");
        settled();
    }
}
