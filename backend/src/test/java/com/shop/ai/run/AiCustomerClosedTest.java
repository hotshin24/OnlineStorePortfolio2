package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiCustomerClosedTest {

    @Test
    @DisplayName("회원은 따로 열기 전에는 실제 모델의 도우미를 쓸 수 없고, 가짜 모델과 관리자는 이 값과 관계없다")
    void closed() {
        assertThat(AiRunService.closed(false, "ANTHROPIC", false)).isTrue();
        assertThat(AiRunService.closed(false, null, false)).as("모르는 업체").isTrue();
        assertThat(AiRunService.closed(false, "ANTHROPIC", true)).isFalse();
        assertThat(AiRunService.closed(false, "FAKE", false)).isFalse();
        assertThat(AiRunService.closed(true, "ANTHROPIC", false)).isFalse();
    }
}
