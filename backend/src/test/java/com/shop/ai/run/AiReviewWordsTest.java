package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 표시·광고 점검의 설명에서 판정을 뺀다 */
class AiReviewWordsTest {

    @Test
    @DisplayName("법을 어겼다, 문제없다는 판정은 빼고, 확인이 필요하다는 말은 남긴다")
    void verdicts() {
        for (String s : List.of("표시광고법 위반입니다.", "이 문구는 불법입니다.", "법을 어겼습니다.", "문제가 없습니다.", "괜찮습니다.", "This violates the law.")) assertThat(AiReview.VERDICT.matcher(s).find()).as(s).isTrue();
        for (String s : List.of("요약 설명의 waterproof는 시험 근거를 확인해야 합니다.", "소재 표기로 보임. 확인이 필요합니다.", "위반인지는 사람이 확인해야 합니다.")) assertThat(AiReview.VERDICT.matcher(s).find()).as(s).isFalse();
    }
}
