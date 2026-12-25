package com.shop.ai.search;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 한국어로 말한 소재 (HX-10): 뒤에 어떤 말끝이 붙어도 소재로 읽는다 */
class MaterialWordsTest {

    @ParameterizedTest
    @DisplayName("자료에 없는 소재를 말끝을 바꿔 말해도 찾는다")
    @ValueSource(strings = {"이 코트는 캐시미어예요.", "캐시미어입니다.", "캐시미어라서 가벼워요.", "캐시미어여서 부드러워요.", "캐시미어처럼 보여도 캐시미어인지 확인해 보세요.", "캐시미어라고 적혀 있어요.", "캐시미어만 골랐어요.", "안감이 캐시미어인데 겉은 울이에요."})
    void ending(String s) {
        assertThat(Materials.unsupported(s, "100% Wool")).as(s).isNotEmpty();
        assertThat(Materials.unsupported(s, "Wool 90%, Cashmere 10%")).as(s).isEmpty();
    }

    @Test
    @DisplayName("다른 낱말 속의 글자는 소재가 아니다")
    void otherWords() {
        for (String s : List.of("화면에서 보이는 색이에요.", "서울에서 입기 좋아요.", "겨울이라 두꺼운 게 좋아요.", "정면에 단추가 있어요.", "거울로 보세요.", "예쁘면 말해 주세요.")) assertThat(Materials.unsupported(s, "")).as(s).isEmpty();
    }
}
