package com.shop.ai.answer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 사진 검색에서 상품의 까닭과 이어 물은 답에 남길 수 있는 말 (AI-251). 문장은 4번의 독립 확인에서 온 것 */
class PhotoWordsTest {

    @Test
    @DisplayName("사진의 그 상품이라는 말과 사람 이야기는 뺀다")
    void forbidden() {
        for (String s : List.of("This is the same coat as in your photo.", "It matches your photo exactly.", "This is the coat in your photo.", "We found the jacket from your picture.", "It's the one in your photo.", "That's the exact coat.",
                "The same jacket in black.", "Exactly what is in the photo.", "An exact match.", "Identical to the photo.", "We have this coat in stock.", "Your coat is available here.", "사진 속 그 코트예요.", "사진과 같은 코트예요.",
                "It suits the woman in the photo.", "The model looks young.", "She has blonde hair.", "It would flatter a slim figure.", "The wearer is tall.", "The lady's coat is black.", "They look elegant.", "Your build suits a loose fit.", "You look great in it."))
            assertThat(PhotoWords.forbidden(s)).as(s).isTrue();
        assertThat(PhotoWords.forbiddenReason("Great for you.")).isTrue();
    }

    @Test
    @DisplayName("상품 이야기는 남긴다")
    void about() {
        for (String s : List.of("A similar black wool coat with a belt.", "A women's coat in a similar colour.", "Similar shape, but it may differ in length.", "The body is wool and the sleeves are cotton.", "These are similar items.", "Same colour, shorter length."))
            assertThat(PhotoWords.forbiddenReason(s)).as(s).isFalse();
    }
}
