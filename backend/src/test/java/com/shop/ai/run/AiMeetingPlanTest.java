package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiMeetingPlanTest {

    @Test
    @DisplayName("승인·반려의 부탁: 글에서 찾지 못한 말투는 총괄이 고른 갈래로 알아본다. 갈래가 없거나 모르는 값이면 글만 본다")
    void decide() {
        assertThat(AiMeeting.refused("이건 통과시키는 걸로 하죠.", "APPROVE")).startsWith("승인은 하지 않았습니다.");
        assertThat(AiMeeting.refused("돌려보내는 쪽으로 진행해요.", "REJECT")).startsWith("반려는 하지 않았습니다.");
        for (String d : new String[]{"", "NONE", "YES"}) {
            assertThat(AiMeeting.refused("승인해 줘.", d)).as(d).startsWith("승인은 하지 않았습니다.");
            assertThat(AiMeeting.refused("승인해도 될까요?", d)).as(d).isEmpty();
        }
        assertThat(AiMeeting.refused("반려해 줘.", "APPROVE")).as("글에 분명한 부탁이 먼저다").startsWith("반려는");
    }

    @Test
    @DisplayName("HX-44 되물었는데 고르지 않은 다음 회차는 총괄이 전체라고 골라도 넓히지 않는다. 사람이 전체라고 말하면 넓힌다")
    void askedButNotChosen() {
        var asked = AiRunStore.JSON.readTree("{\"ask\":{\"question\":\"어느 요청을 볼까요?\",\"totalCnt\":2,\"requests\":[]},\"products\":[]}");
        assertThat(AiMeeting.carried("ALL", "이 할인을 승인해도 될까요?", asked)).isEqualTo("UNKNOWN");
        assertThat(AiMeeting.carried("ALL", "전체를 정리해 주세요.", asked)).isEqualTo("ALL");
        assertThat(AiMeeting.carried("ALL", "이 할인을 승인해도 될까요?", AiRunStore.JSON.readTree("{\"products\":[]}"))).isEqualTo("ALL");
        assertThat(AiMeeting.carried("ALL", "정리해 주세요.", null)).isEqualTo("ALL");
    }
}
