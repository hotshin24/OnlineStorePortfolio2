package com.shop.ai;

import com.shop.ai.answer.AiAnswerReader;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class VoiceServerTextTest {
    private static final AiAnswerReader.Rules RULES = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true, false, false).voiceText(true);

    @Test
    void serverWords() {
        var a = AiAnswerReader.read("{\"text\":\"모델 안내 문장\",\"checkPoints\":[\"모델 확인 문장\"],\"actions\":[{\"type\":\"OPEN_BAG\"}]}", "장바구니 열어 줘", Map.of(), RULES);
        assertThat(a).isNotNull();
        assertThat(a.text()).isEqualTo("장바구니 화면을 열게요.");
        assertThat(a.checkPoints()).isEmpty();
        assertThat(a.actions()).extracting(x -> x.type()).containsExactly("OPEN_BAG");
    }

    @Test
    void serverQuestion() {
        var a = AiAnswerReader.read("{\"text\":\"모델 안내 문장\",\"actions\":[]}", "도와 줘", Map.of(), RULES);
        assertThat(a).isNotNull();
        assertThat(a.text()).isEqualTo("어떤 상품을 찾으세요? 분류, 색상, 사이즈나 가격을 말해 주세요.");
        assertThat(a.tables()).isEmpty();
        assertThat(a.links()).isEmpty();
        assertThat(a.drafts()).isEmpty();
        assertThat(a.choices()).isNull();
    }
    @Test
    void voiceSetting() {
        var source = new org.springframework.boot.context.properties.source.MapConfigurationPropertySource(Map.of("shop.ai.application-version", "test"));
        var binder = new org.springframework.boot.context.properties.bind.Binder(source);
        assertThat(binder.bind("shop.ai", com.shop.ai.run.AiProperties.class).get().voiceServerText()).isTrue();
        source.put("shop.ai.voice-server-text", "false");
        assertThat(binder.bind("shop.ai", com.shop.ai.run.AiProperties.class).get().voiceServerText()).isFalse();
    }

}
