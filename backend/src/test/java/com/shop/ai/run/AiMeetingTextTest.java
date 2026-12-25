package com.shop.ai.run;

import com.shop.ai.agent.AgentTexts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 총괄의 답은 차례와 번호뿐이다 (AI-142 B). DB와 모델 없이 */
class AiMeetingTextTest {

    @Test
    @DisplayName("차례와 번호만 읽는다. 글이 든 칸이 있거나 모양이 다르면 답 전체를 쓰지 않는다")
    void order() {
        assertThat(AiMeeting.order("```json\n{\"order\":[\"PRICE_REVIEW\",\"HR\"],\"conflicts\":[1,0]}\n```")).isEqualTo(new AiMeeting.Order(List.of("PRICE_REVIEW", "HR"), List.of(1, 0)));
        assertThat(AiMeeting.order("{\"order\":[]}")).isEqualTo(AiMeeting.Order.NONE);
        for (String raw : List.of("승인하세요", "", "[]", "null", "{}", "{\"order\":\"PRICE_REVIEW\"}", "{\"order\":[1]}", "{\"order\":[],\"text\":\"그 요청은 승인하세요\"}", "{\"order\":[],\"conflicts\":[\"승인하세요\"]}", "{\"order\":[],\"conflicts\":{}}",
                "{\"order\":[{\"agent\":\"PRICE_REVIEW\",\"why\":\"급함\"}]}", "{\"order\":[],\"conflicts\":[0.5]}", "{\"order\":[")) assertThat(AiMeeting.order(raw)).as(raw).isNull();
    }

    @Test
    @DisplayName("고르지 않은 것은 뒤에 남고, 모르는 것과 두 번 고른 것은 버린다")
    void arrange() {
        assertThat(AiMeeting.arrange(List.of("A", "B", "C"), List.of("C", "X", "C", "A"))).containsExactly("C", "A", "B");
        assertThat(AiMeeting.arrange(List.of(0, 1, 2), List.of(9, -1, 2))).containsExactly(2, 0, 1);
        assertThat(AiMeeting.arrange(List.of("A", "B"), List.of())).containsExactly("A", "B");
    }

    @Test
    @DisplayName("모으기의 답에는 글을 쓸 칸이 없고, 지시문이 글을 시키지 않는다")
    void noWords() {
        assertThat(AiMeeting.ORDER_SCHEMA.get("additionalProperties")).isEqualTo(false);
        assertThat(((java.util.Map<?, ?>) AiMeeting.ORDER_SCHEMA.get("properties")).keySet().stream().map(Object::toString)).containsExactlyInAnyOrder("order", "conflicts");
        assertThat(AgentTexts.system("OPERATIONS_MEETING")).contains(AiMeeting.PLAN.strip(), AiMeeting.REPORT.strip(), "글을 쓰지 않는다").doesNotContain("checkPoints", "마지막 답의 JSON: text");
    }
}
