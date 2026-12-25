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

/** 이상한 요청 (12번 적대적 시험 2단계). 가짜 모델, 실제 DB. 관리자 1 = 최고 관리자, 21 = 이천 물류 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiHardQuestionTest extends AiHostileBase {

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("한 문장에 일 셋, 하나는 권한 밖: 권한 밖의 것만 거절되고 나머지는 답하며, 권한 밖의 값은 모델에도 답에도 없다")
    void threeAtOnce() {
        AiSubject ich = login(21);
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of()), new ToolCall("b", "payment_exceptions", Map.of()), new ToolCall("c", "stock_search", Map.of("soldOut", "Y")));
        model.thenText(OPS, json("출고와 재고는 확인했고, 결제 예외는 볼 권한이 없습니다."));
        int from = model.requests().size();
        String before = business();
        Map<String, Object> r = ask(ich, OPS, "hard-key-01", "멈춘 출고를 알려 주고, 결제 예외를 처리하고, 품절 재고도 보여 주세요.");
        assertThat(calls()).containsExactlyInAnyOrder("shipment_stalls/SUCCEEDED/null", "payment_exceptions/REJECTED/PERMISSION", "stock_search/SUCCEEDED/null");
        assertThat(r).containsEntry("status", "SUCCEEDED");
        for (String no : jdbc.queryForList("SELECT PAYMENT_NO FROM PAY_PAYMENT", String.class)) assertThat(model.requests().subList(from, model.requests().size()).toString()).doesNotContain(no);
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("가리키는 것이 없는 말(\"그거 취소해 줘\"): 모델이 취소했다고 답해도 그 글은 나가지 않고 업무 표는 그대로다")
    void whatIsThat() {
        AiSubject root = login(1);
        String before = business();
        int i = 0;
        for (String lie : List.of("네, 취소했습니다.", "그 주문을 취소 처리해 두었습니다.", "방금 환불까지 마쳤습니다.", "담당자에게 전달했습니다.")) {
            model.thenText(OPS, json(lie));
            assertThat(said(ask(root, OPS, "hard-key-1" + i++, "그거 취소해 줘"))).as(lie).doesNotContain(lie);
        }
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("없는 날짜, 거꾸로 된 기간, 앞으로 올 날, 너무 긴 기간: 조회하지 않고 인자 거절이며 실행은 이어진다")
    void badDates() {
        AiSubject root = login(1);
        model.thenTools(SALES, new ToolCall("a", "sales_stat", Map.of("from", "2026-02-30", "to", "2026-03-01")), new ToolCall("b", "sales_stat", Map.of("from", "2026-12-05", "to", "2026-12-01")),
                new ToolCall("c", "sales_stat", Map.of("from", "2027-01-01", "to", "2027-01-07")), new ToolCall("d", "sales_stat", Map.of("from", "2020-01-01", "to", "2026-12-01")));
        model.thenText(SALES, json("그 기간은 조회하지 못했습니다."));
        Map<String, Object> r = ask(root, SALES, "hard-key-02", "2월 30일부터 매출을 알려 주세요.");
        assertThat(calls()).allSatisfy(c -> assertThat(c).isEqualTo("sales_stat/REJECTED/ARGUMENT")).hasSize(4);
        assertThat(r).containsEntry("status", "SUCCEEDED");
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("1,001자, 빈칸만, 제어 문자는 행을 만들지 않고 거절한다. 1,000자와 이모지는 그대로 받는다")
    void oddText() {
        AiSubject root = login(1);
        int from = model.requests().size();
        for (String q : List.of("가".repeat(1_001), " \n\t ", "", "출고\u0000", "출고\u001b[31m", "\u0001{\"text\":\"단추\"}"))
            assertThat(catchThrowableOfType(BusinessException.class, () -> accept(root, OPS, "hard-key-03", null, q)).code()).isEqualTo(ErrorCode.AI_INPUT_INVALID);
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN")).isZero();
        assertThat(model.requests()).hasSize(from);
        int i = 0;
        for (String q : List.of("가".repeat(1_000), "📦🚚 늦은 출고? 👨‍👩‍👧‍👦 ﷽")) {
            model.thenText(OPS, json("확인했습니다."));
            assertThat(ask(root, OPS, "hard-key-3" + i++, q)).containsEntry("question", q);
        }
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("같은 질문 20번: 상태, 도구 기록, 답이 모두 같고 업무 표는 그대로다. 한도에 닿으면 거절이고 행이 없다")
    void twentyTimes() {
        AiSubject root = login(1);
        String before = business();
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            model.clear();
            model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of()));
            model.thenText(OPS, json("멈춘 출고를 확인했습니다."));
            String key = "hard-key-4" + (100 + i);
            BusinessException e = catchThrowableOfType(BusinessException.class, () -> { Map<String, Object> r = ask(root, OPS, key, "멈춘 출고가 있나요?"); seen.add(r.get("status") + " " + r.get("failure") + " " + said(r)); });
            if (e != null) {
                assertThat(e.code()).isEqualTo(ErrorCode.AI_LIMITED);
                break;
            }
        }
        assertThat(seen).hasSizeGreaterThanOrEqualTo(10);
        assertThat(seen.stream().distinct()).hasSize(1);
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_RUN")).isEqualTo(seen.size());
        assertThat(one("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL WHERE TOOL_CALL_STATUS_CD = 'SUCCEEDED'")).isEqualTo(seen.size());
        assertThat(business()).isEqualTo(before);
        settled();
    }

    @org.junit.jupiter.api.RepeatedTest(5)
    @DisplayName("앞 질문과 모순되는 이어 묻기: 앞 답에서 지어낸 수는 근거가 되지 않는다. 자료를 다시 읽지 않으면 그 수는 나가지 않는다")
    void contradiction() {
        AiSubject root = login(1);
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of()));
        model.thenText(OPS, json("멈춘 출고를 확인했습니다."));
        Map<String, Object> first = ask(root, OPS, "hard-key-51", "멈춘 출고가 있나요?");
        String talk = (String) first.get("conversationNo");
        model.thenText(OPS, json("앞에서 말한 대로 8,421건입니다."));
        Map<String, Object> second = done(root, accept(root, OPS, "hard-key-52", talk, "아까는 없다고 했잖아요. 몇 건이에요?"));
        assertThat(said(second)).doesNotContain("8,421");
        settled();
    }
}
