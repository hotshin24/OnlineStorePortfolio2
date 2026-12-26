package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 앞 회차를 다시 줄지 정하는 개인정보 검사 (치수-글 A). 모델과 DB 없음 */
class AiAskedPersonalTest {

    private static String button(String runNo, String text) {
        return new AiAsked(text, AiRunStore.JSON.createObjectNode().put("runNo", runNo).put("optionNo", 1).put("label", text), null).write();
    }

    @Test
    @DisplayName("단추에 딸린 무작위 실행 번호의 숫자는 치수로 보지 않는다. 글에 적은 치수는 그대로 거른다")
    void runNumberIsNotAMeasurement() {
        assertThat(AiRunService.askedPersonal(button("7c5bfbb9-178f-49e8-a60c-0d769eb9e02d", "Any color"))).as("실제로 앞 답을 버리게 하던 번호").isFalse();
        for (int i = 0; i < 2_000; i++) {
            String no = new java.util.UUID(i * 0x9E3779B97F4A7C15L, i * 0xC2B2AE3D27D4EB4FL).toString();
            assertThat(AiRunService.askedPersonal(button(no, "Any color"))).as(no).isFalse();
        }
        assertThat(AiRunService.askedPersonal("My chest is 97.3 cm")).isTrue();
        assertThat(AiRunService.askedPersonal(button("7c5bfbb9-178f-49e8-a60c-0d769eb9e02d", "My chest is 97.3 cm"))).isTrue();
    }
}
