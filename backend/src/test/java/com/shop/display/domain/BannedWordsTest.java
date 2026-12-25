package com.shop.display.domain;

import com.shop.display.domain.BannedWords.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 금칙어 찾기. 정당한 불만이 막히지 않는 것이 욕설을 다 찾는 것보다 먼저다 (PM-419 A 조건 6, IM-1421 A) */
class BannedWordsTest {

    static final List<Rule> RULES = List.of(
            new Rule(1, "시발", Method.EXACT_WORD, List.of()),
            new Rule(2, "새끼", Method.CONTAINS, List.of("새끼손가락", "새끼발가락")),
            new Rule(3, "카톡 문의 주세요", Method.CONTAINS, List.of()),
            new Rule(4, "병신", Method.CONTAINS, List.of()));

    static List<String> found(String text) {
        return BannedWords.find(text, RULES).stream().map(Hit::matched).toList();
    }

    @ParameterizedTest
    @ValueSource(strings = {"별로예요", "불량이 왔어요", "환불해 주세요", "시발점이 어디인지 모르겠지만 박음질이 풀렸어요", "최악의 바느질", "다시 발라 봤는데 얼룩이 안 지워져요", "두 번 다시 발 들이지 않겠습니다",
            "새끼손가락 만한 구멍이 있어요", "새끼발가락이 아파요", "돈 버렸어요. 사기당한 기분입니다", "고객센터가 전화를 안 받아요", "카톡으로 문의했는데 답이 없어요", "병이 신발에 부딪혀 깨졌어요", "환불도 안 되고 교환도 안 되고 최악", "냄새나요 쓰레기 같은 품질"})
    void 정당한_불만은_막지_않는다(String text) {
        assertThat(found(text)).isEmpty();
    }

    @Test
    @DisplayName("띄어 쓰거나 부호를 끼우거나 보이지 않는 글자를 넣어 피한 욕설도 찾는다")
    void evasion() {
        assertThat(found("시발 이게 뭐야")).containsExactly("시발");
        assertThat(found("시 발 이게 뭐야")).containsExactly("시 발");
        assertThat(found("시.발")).containsExactly("시 발");
        assertThat(found("시\u200B발 이게 뭐야")).containsExactly("시발");
        assertThat(found("이새끼가 만들었나")).containsExactly("이새끼가");
        assertThat(found("카톡문의주세요~")).hasSize(1);
        assertThat(found("더 싸게 드려요 카톡 문의 주세요요")).hasSize(1);
    }

    @Test
    @DisplayName("예외 낱말 옆에 진짜 욕설이 또 있으면 찾는다. 예외가 뒷문이 되지 않는다")
    void exceptionIsNotABackDoor() {
        assertThat(found("새끼손가락 새끼야")).containsExactly("새끼야");
        assertThat(found("새끼손가락새끼")).hasSize(1);
    }

    @Test
    @DisplayName("돌려주는 말은 고객이 쓴 글의 조각뿐이다. 사전의 다른 말은 새지 않는다")
    void onlyOwnWords() {
        String text = "이새끼가 만들었나 병신";
        for (Hit h : BannedWords.find(text, RULES)) for (String w : h.matched().split(" ")) assertThat(text).contains(w);
        assertThat(BannedWords.find(null, RULES)).isEmpty();
        assertThat(BannedWords.find("   ", RULES)).isEmpty();
    }
}
