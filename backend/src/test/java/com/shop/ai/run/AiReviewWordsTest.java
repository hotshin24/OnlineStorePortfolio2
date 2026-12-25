package com.shop.ai.run;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 표시·광고 점검: 모델의 글은 화면에 나가지 않고, 고른 종류로 서버가 문장을 쓴다 */
class AiReviewWordsTest {

    private static final List<Map<String, Object>> ROWS = List.of(Map.of("field", "요약 설명", "word", "waterproof", "group", "기능"), Map.of("item", "제조국"), Map.of("color", "Navy", "ok", "다름"));

    @Test
    @DisplayName("줄과 종류를 고르면 서버의 문장이 된다")
    void chosen() {
        assertThat(AiReview.toLook(List.of("A:EVIDENCE", "B:FILL", "C:PRICE"), ROWS)).containsExactly("AI가 고른 확인할 점: 요약 설명의 \"waterproof\" - 시험 성적서나 인증서 같은 근거 자료가 있는지 확인해 주세요.",
                "AI가 고른 확인할 점: \"제조국\" - 비어 있는 내용을 확인해 주세요.", "AI가 고른 확인할 점: Navy 컬러의 할인 표시 - 비교 기준가와 그 기간의 판매 기록을 확인해 주세요.");
    }

    @Test
    @DisplayName("글로 쓴 판정, 없는 줄, 없는 종류, 같은 줄을 두 번 고른 것은 버린다")
    void others() {
        assertThat(AiReview.toLook(List.of("이 표현은 위법입니다.", "사실과 다른 표현이라 확인이 필요합니다.", "D:EVIDENCE", "A:ILLEGAL", "A:EVIDENCE 위반입니다", "a:evidence"), ROWS)).isEmpty();
        assertThat(AiReview.toLook(List.of("A:EVIDENCE", "A:BASIS"), ROWS)).hasSize(1);
    }
}
