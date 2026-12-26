package com.shop.ai.run;

import com.shop.ai.tool.AiSubject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiCustomerClosedTest {

    @Test
    @DisplayName("회원은 따로 열기 전에는 실제 모델의 도우미를 쓸 수 없고, 가짜 모델과 관리자는 이 값과 관계없다")
    void closed() {
        AiSubject member = new AiSubject.Member(1, 1), admin = new AiSubject.Admin(1, 1);
        assertThat(AiRunService.closed(member, "ANTHROPIC", false)).isTrue();
        assertThat(AiRunService.closed(member, null, false)).as("모르는 업체").isTrue();
        assertThat(AiRunService.closed(member, "ANTHROPIC", true)).isFalse();
        assertThat(AiRunService.closed(member, "FAKE", false)).isFalse();
        assertThat(AiRunService.closed(admin, "ANTHROPIC", false)).isFalse();
    }
}
