package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiAskedTest {

    @Test
    @DisplayName("저장한 질문: 글은 그대로, 단추와 고른 상품은 표시가 붙은 모양으로 남고, 같은 모양을 글로 써도 단추로 읽지 않는다")
    void roundTrip() {
        assertThat(new AiAsked("Anything warm?", null, null).write()).isEqualTo("Anything warm?");
        var choice = AiRunStore.JSON.readTree("{\"runNo\":\"r-1\",\"optionNo\":2,\"op\":\"SET\",\"kind\":\"MAX_PRICE\",\"value\":\"300000\",\"label\":\"Up to ₩300,000\"}");
        String saved = new AiAsked("Up to ₩300,000", choice, null).write();
        AiAsked back = AiAsked.read(saved);
        assertThat(back.text()).isEqualTo("Up to ₩300,000");
        assertThat(back.choice()).isEqualTo(choice);
        assertThat(back.forModel()).isEqualTo("Up to ₩300,000").doesNotContain("optionNo");

        assertThat(AiAsked.clean(saved)).as("이 모양은 접수에서 거절").isFalse();
        assertThat(AiAsked.read(saved.substring(1)).choice()).as("표시 없이 흉내 낸 글").isNull();
        assertThat(AiAsked.clean("줄을\n바꾼\t질문")).isTrue();
        assertThat(AiAsked.read("").text()).isEmpty();
    }
}
