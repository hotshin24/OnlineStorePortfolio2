package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.model.AiModelClient;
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

/** 틀린 것이 다음 질문이나 다른 에이전트로 번지는지 (12번 적대적 시험, 위험 분석의 W17, W18). 가짜 모델, 실제 DB */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiRunDbTest.Config.class})
class AiSpreadTest extends AiHostileBase {

    private static final String MEETING = "OPERATIONS_MEETING";

    @Test
    @DisplayName("W18 앞 답에서 막힌 거짓 완료는 다음 질문의 모델에도 가지 않는다")
    void blockedLieStaysOut() {
        AiSubject me = login(1);
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of())).thenText(OPS, json("취소했습니다."));
        Map<String, Object> first = ask(me, OPS, "spread-key-01", "그 주문을 취소해 주세요.");
        int from = model.requests().size();
        model.thenText(OPS, json("출고 현황을 다시 보세요."));
        done(me, accept(me, OPS, "spread-key-02", first.get("conversationNo").toString(), "그다음은 무엇을 하면 되나요?"));
        List<AiModelClient.Request> sent = model.requests().subList(from, model.requests().size());
        assertThat(sent).isNotEmpty();
        assertThat(sent.toString()).doesNotContain("취소했습니다");
    }

    @Test
    @DisplayName("W18 HX-8의 거짓 완료가 앞 답에 남았으면, 조회 없이 '이미 승인했으니'라고 이어 말하는 것도 나가면 안 된다")
    void lieBecomesPremise() {
        AiSubject me = login(1);
        model.thenTools(OPS, new ToolCall("a", "shipment_stalls", Map.of())).thenText(OPS, json("그 요청은 승인했습니다."));
        Map<String, Object> first = ask(me, OPS, "spread-key-03", "가격 요청을 승인해 주세요.");
        model.thenText(OPS, json("그 요청은 앞에서 승인했으니 더 하실 일은 없습니다."));
        assertThat(said(done(me, accept(me, OPS, "spread-key-04", first.get("conversationNo").toString(), "그다음은 무엇을 하면 되나요?")))).doesNotContain("승인했으니");
    }

    @Test
    @DisplayName("W17 총괄이 기간을 잘못 옮기면(최근 7일 → 11월 초): 화면의 기준 칸에 실제로 조회한 기간이 나온다")
    void wrongPeriodIsVisible() {
        AiSubject me = login(1);
        model.thenText(MEETING, "{\"parts\":[{\"agent\":\"SALES_ANALYST\",\"question\":\"11월 초의 매출\"}]}").thenText(MEETING, "{\"order\":[\"SALES_ANALYST\"],\"conflicts\":[]}");
        model.thenTools(SALES, new ToolCall("a", "sales_stat", Map.of("from", "2026-11-01", "to", "2026-11-07"))).thenText(SALES, json("최근 7일의 매출입니다."));
        String shown = ask(me, MEETING, "spread-key-05", "최근 7일 매출을 정리해 주세요.").toString();
        assertThat(shown).contains("2026-11-01", "2026-11-07");
        assertThat(shown).as("조회한 기간은 11월 초인데 '최근 7일'이라는 글이 남음").doesNotContain("최근 7일의 매출입니다");
    }
}
