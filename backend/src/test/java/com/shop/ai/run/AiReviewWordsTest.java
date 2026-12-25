package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 표시·광고 점검의 설명은 확인을 부탁하는 문장만 보인다 */
class AiReviewWordsTest {

    @Test
    @DisplayName("판정하는 말은 어떻게 돌려 말해도, 확인을 부탁하는 꼴을 갖춰도 보이지 않는다")
    void verdicts() {
        for (String s : List.of("이 표현은 표시광고법 위반입니다.", "이 문구는 불법입니다.", "법적으로 문제가 되지 않습니다.", "문제 될 것 없습니다.", "법에 저촉됩니다.", "규정에 어긋납니다.", "허위 광고입니다.", "과장 광고에 해당합니다.",
                "사용해도 됩니다.", "사용하면 안 됩니다.", "무방합니다.", "법적 기준을 충족합니다.", "처벌받을 수 있습니다.", "과태료 대상입니다.", "안전한 표현입니다.", "This is compliant.", "법을 위배합니다.", "금지된 표현입니다.",
                "소비자를 속이는 표시입니다.", "좋은 문구입니다.", "그대로 두세요.",
                "허위 광고이므로 확인이 필요합니다.", "쓸 수 없는 말입니다. 확인이 필요합니다.", "과태료 대상인지 확인이 필요합니다.", "This is illegal, 확인이 필요합니다."))
            assertThat(AiReview.onlyAsksToCheck(s)).as(s).isFalse();
    }

    @Test
    @DisplayName("어디의 무엇을 확인할지 말하는 문장은 남는다")
    void asks() {
        for (String s : List.of("요약 설명의 waterproof는 시험 근거가 있는지 확인이 필요합니다.", "소재 표기로 보여 고시와 같은지 확인이 필요합니다.", "세탁 방법이 고시와 같은지 확인이 필요합니다.", "Navy의 비교 기준가가 앞 20일 최저가와 달라 확인이 필요합니다.", "상세 이야기의 \"The best\"는 근거 자료를 확인해야 합니다."))
            assertThat(AiReview.onlyAsksToCheck(s)).as(s).isTrue();
    }
}
