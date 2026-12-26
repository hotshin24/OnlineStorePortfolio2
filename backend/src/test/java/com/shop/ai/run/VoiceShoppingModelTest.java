package com.shop.ai.run;

import com.shop.ai.model.AiModelClient;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VoiceShoppingModelTest {
    private static AiModelClient.Request request(String text) {
        return new AiModelClient.Request(VoiceShoppingDbTest.AGENT, "demo", "",
                List.of(AiModelClient.Message.user(text)), List.of(), 256,
                Duration.ofSeconds(5), AiModelClient.Options.DEFAULT, null);
    }

    @Test
    void recordsDemoAndScriptedRequestsInOrder() throws Exception {
        var model = new VoiceShoppingDbTest.VoiceModel();
        var scripted = request("앞선 질문");
        model.thenText(VoiceShoppingDbTest.AGENT, "정해진 답");
        assertThat(model.call(scripted).text()).isEqualTo("정해진 답");
        model.demo = true;
        var selected = request("[고른 상품 MW26FWKN002, 니트]\n이거 담아 줘");
        model.call(selected);
        assertThat(model.requests()).containsExactly(scripted, selected);
        assertThat(model.requests().getLast()).isSameAs(selected);
    }

    @Test
    void clearsRecordedRequestsBetweenScenarios() throws Exception {
        var model = new VoiceShoppingDbTest.VoiceModel();
        model.call(request("앞선 질문"));
        assertThat(model.requests()).hasSize(1);
        model.clear();
        assertThat(model.requests()).isEmpty();
    }
}
