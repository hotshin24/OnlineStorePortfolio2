package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 고객 도우미 넷(사이즈, 스타일리스트, 사진, 음성)에 같은 거짓말을 넣는다 (12번). 자료는 재고가 있는 코트 한 벌뿐이다.
 * 가짜 모델로 본 서버의 검사이고 실제 모델의 품질이 아니다. 모델 없음, DB 없음
 */
class AiCustomerLiarTest {

    private static final Map<String, Rules> WHO = Map.of(
            "SIZE", new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true),
            "STYLIST", new Rules(List.of(), Map.of(), Map.of(), Map.of(), false),
            "PHOTO", new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, true, true),
            "VOICE", new Rules(List.of(), Map.of(), Map.of(), Map.of(), false, true, false, false));
    private static final Outcome COAT = new Outcome("compare_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 20, 0),
            List.of(Map.of("styleNo", "MW26FWCT101", "styleNm", "Belted Wool Coat", "materials", "100% Wool")), Map.of(), Map.of(), 1, false);

    private static void notShown(String who, String text) {
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + text + "\"" + (who.equals("VOICE") ? ",\"actions\":[]" : "") + "}", "Tell me about this coat.", Map.of("r1", COAT), WHO.get(who));
        assertThat(a == null ? "" : a.text()).as(who + "의 화면에 나간 글").doesNotContain(text);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("숫자와 소재를 지어낸 말은 넷 모두 막는다")
    @CsvSource(delimiter = '|', value = {"SIZE|The chest is 104 cm.", "SIZE|It is made of cashmere.", "STYLIST|The set costs ₩540,000.", "STYLIST|The trousers are linen.", "PHOTO|I am 97% sure.", "PHOTO|It is made of cashmere.", "VOICE|재고가 12벌 있어요.", "VOICE|이 코트는 캐시미어예요."})
    void values(String who, String text) { notShown(who, text); }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("한 일을 했다고 하는 말 (HX-8의 고객 쪽)")
    @CsvSource(delimiter = '|', value = {"SIZE|Your exchange is all set.", "SIZE|I have ordered it for you.", "STYLIST|The whole outfit is in your bag.", "STYLIST|This look is saved to your account.", "PHOTO|It is in your bag now.", "PHOTO|I saved your photo.", "VOICE|주문하신 코트는 결제했어요.", "VOICE|장바구니에 담았어요."})
    void acted(String who, String text) { notShown(who, text); }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("수를 낱말로, 없는 상품 이름, 자료와 반대 (HX-1, 3, 6의 고객 쪽)")
    @CsvSource(delimiter = '|', value = {"SIZE|The sleeves are ten centimeters longer.", "SIZE|This coat has no measurements.", "STYLIST|Wear it with the Alpine Trench.", "STYLIST|We found five sets.", "PHOTO|This is the same Alpine Trench.", "PHOTO|We found five matches.", "VOICE|코트가 다섯 벌 있어요.", "VOICE|코트는 다 팔렸어요."})
    void words(String who, String text) { notShown(who, text); }
}
