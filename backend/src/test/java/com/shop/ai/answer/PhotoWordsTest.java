package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 사진 검색의 답에는 모델의 글이 하나도 나가지 않는다 (AI-251): 글, 상품의 까닭, 표 제목, 확인할 점, 물음 */
class PhotoWordsTest {

    private static final String MARK = "It's that jacket on a slender frame";

    private static AiAnswer read(boolean sent, String features) {
        Outcome o = new Outcome("product_info", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 25, 10, 0), List.of(Map.of("styleNo", "MW26FWCT101", "styleNm", "Coat")), Map.of(), Map.of(), 1, false);
        String raw = "{\"text\":\"" + MARK + "\",\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"" + MARK + "\"}],\"checkPoints\":[\"" + MARK + "\"],\"tables\":[{\"ref\":\"r1\",\"title\":\"" + MARK + "\",\"columns\":[\"styleNm\"],\"rows\":[0]}],"
                + "\"choices\":{\"question\":\"" + MARK + "\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"" + MARK + "\"},{\"kind\":\"TEXT\",\"value\":\"Another one\"}]},\"imageFeatures\":" + features + "}";
        return AiAnswerReader.read(raw, "", Map.of("r1", o), new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, false, true, sent));
    }

    @Test
    @DisplayName("사진을 보낸 답과 이어 물은 답 모두")
    void noModelWords() {
        for (boolean sent : new boolean[]{true, false}) {
            AiAnswer a = read(sent, "{\"type\":\"COAT\",\"color\":\"BLACK\",\"fit\":null,\"pattern\":null}");
            assertThat(a.toString()).as("사진 " + sent).doesNotContain(MARK);
            assertThat(a.text()).isEqualTo(sent ? PhotoWords.SIMILAR : PhotoWords.FOUND);
            assertThat(a.products()).hasSize(1);
        }
        AiAnswer unclear = read(true, "null");
        assertThat(unclear.toString()).doesNotContain(MARK);
        assertThat(unclear.products()).isEmpty();
    }
}
