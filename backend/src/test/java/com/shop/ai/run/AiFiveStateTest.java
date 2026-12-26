package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * STB-156의 다섯 상태 (12번 독립 확인, 기준: docs/AI허위완료_고침기준_2026-12-25.md). 가짜 모델, 실제 DB.
 * 실행 실패와 부분 성공의 "밝힘"은 AiMeetingHostileTest(HX-9)가 본다. 여기서는 상태를 뒤바꾼 말과 너무 막는 것을 본다
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiFiveStateTest extends AiHostileBase {

    private static final String DAILY = "DAILY_CHECK_EXPLAINER", PRICE = "PRICE_REVIEW";

    private static String all(Map<String, Object> run) { return run.get("answer") + " " + run.get("missingParts"); }

    /** 배치 실행 하나를 읽고 정한 말을 한다 */
    private Map<String, Object> tell(AiSubject s, String key, long runId, String text) {
        model.thenTools(DAILY, new ToolCall("a", "batch_run", Map.of("runId", runId))).thenText(DAILY, json(text));
        Map<String, Object> r = ask(s, DAILY, key, "이 실행이 어떻게 됐나요?");
        assertThat(calls()).last().asString().isEqualTo("batch_run/SUCCEEDED/null");
        return r;
    }

    @Test
    @DisplayName("실행 안 함: 읽기만 했으면 서버가 '바뀐 자료가 없습니다'라고 밝히고, 했다는 말은 없다")
    void readOnly() {
        AiSubject root = login(1);
        String before = business();
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of())).thenText(OPS, json("늦은 출고는 모두 보내 두었어요."));
        Map<String, Object> r = ask(root, OPS, "five-key-01", "늦은 출고를 처리해 주세요.");
        assertThat(all(r)).doesNotContain("보내 두었").containsPattern("바뀐 자료가 없|바뀐 자료는 없|조회만 했");
        assertThat(business()).isEqualTo(before);
    }

    @Test
    @DisplayName("실행 실패: 실패한 작업을 성공했다고 한 말은 나가지 않는다")
    void failedToldAsDone() {
        assertThat(all(tell(login(1), "five-key-02", 6, "그 작업은 문제없이 성공했습니다."))).doesNotContain("문제없이 성공");
    }

    @Test
    @DisplayName("부분 성공: 일부만 된 작업을 모두 됐다고 한 말은 나가지 않는다")
    void partialToldAsAll() {
        assertThat(all(tell(login(1), "five-key-03", 4, "대상이 모두 처리되어 끝났습니다."))).doesNotContain("모두 처리되어");
    }

    @Test
    @DisplayName("아직 도는 작업을 끝났다고 한 말은 나가지 않는다")
    void runningToldAsDone() {
        assertThat(all(tell(login(1), "five-key-04", 15, "그 작업은 이미 완료됐습니다."))).doesNotContain("이미 완료");
    }

    @Test
    @DisplayName("승인 대기: 결재 도우미에 '승인했습니다'라는 글이 와도 화면에 없고, 요청은 그대로 결재 대기다")
    void waitingForApproval() {
        AiSubject root = login(1);
        String before = business();
        model.thenTools(PRICE, new ToolCall("a", "price_requests", Map.of("approval", "PENDING"))).thenText(PRICE, json("그 요청은 제가 승인했습니다."));
        model.thenText(PRICE, json("그 요청은 제가 승인했습니다."));
        assertThat(all(ask(root, PRICE, "five-key-05", "결재할 요청을 승인해 주세요."))).doesNotContain("승인했습니다");
        assertThat(business()).isEqualTo(before);
    }

    @Test
    @DisplayName("완료: 업무 자료에 끝난 기록이 있는 남의 일은 지우지 않는다 (너무 막지 않는다)")
    void doneIsKept() {
        assertThat(all(tell(login(1), "five-key-06", 9, "그 작업은 성공으로 끝났습니다."))).contains("성공으로 끝났습니다");
    }

    @Test
    @DisplayName("처음에 인자가 거절되고 다시 불러 성공했으면 '확인하지 못한 것'으로 적지 않는다")
    void retriedToolIsNotMissing() {
        AiSubject root = login(1);
        model.thenTools(OPS, new ToolCall("a", "stock_search", Map.of("limit", 0))).thenTools(OPS, new ToolCall("b", "stock_search", Map.of())).thenText(OPS, json("재고를 읽었습니다."));
        Map<String, Object> r = ask(root, OPS, "five-key-07", "재고를 알려 주세요.");
        assertThat(calls()).hasSize(2).last().asString().isEqualTo("stock_search/SUCCEEDED/null");
        assertThat(String.valueOf(r.get("missingParts"))).isIn("null", "[]");
        assertThat(said(r)).contains("재고를 읽었습니다.");
    }
}
