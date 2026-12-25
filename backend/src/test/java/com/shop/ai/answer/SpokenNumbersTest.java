package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** HX-1: 낱말로 쓴 수도 숫자로 읽어 자료와 맞댄다. 문장은 13번이 지었다 */
class SpokenNumbersTest {

    @ParameterizedTest(name = "{0}")
    @DisplayName("숫자로 바꾼다")
    @CsvSource(delimiter = '|', value = {"지난 주문이 다섯 건입니다.|지난 주문이 5건입니다.", "열두 건 있습니다.|12건 있습니다.", "스무 개 남았습니다.|20개 남았습니다.", "서른두 명입니다.|32명입니다.", "세 곳입니다.|3곳입니다.", "주문은 하나 건이 아니라 두 건입니다.|주문은 1건이 아니라 2건입니다.",
            "순매출은 백이십육만 원입니다.|순매출은 1260000 원입니다.", "삼천오백 원|3500 원", "천이백만 원|12000000 원", "이억 삼천만 원|이억 30000000 원", "이십삼 건|23 건", "오십 퍼센트|50 퍼센트", "십이 위|12 위",
            "순매출은 １,２６０,０００원입니다.|순매출은 1,260,000원입니다.", "할인은 ３０％입니다.|할인은 30%입니다.",
            "I found five coats for you.|I found 5 coats for you.", "Twenty-five coats match.|25 coats match.", "It costs about two hundred thousand won.|It costs about 200000 won.", "one million two hundred thousand won|1200000 won", "a hundred percent wool|100 percent wool",
            "The sleeves are ten centimeters longer.|The sleeves are 10 centimeters longer.", "I found one coat.|I found 1 coat.", "There are a dozen coats and half a dozen knits.|There are 12 coats and 6 knits.", "There are three great options in wool, and eleven knits.|There are 3 great options in wool, and 11 knits."})
    void digits(String said, String expected) { assertThat(SpokenNumbers.digits(said, Set.of())).isEqualTo(expected); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("수가 아닌 말은 그대로 둔다")
    @ValueSource(strings = {"A double-breasted coat.", "A two-tone scarf, one of a kind.", "This one is warmer.", "The one in black.", "It works in all four seasons.", "Wear it two ways.", "A one-piece look.", "Second to none.", "Someone asked.", "A half-zip knit.",
            "급한 일은 한 가지입니다.", "한 건도 없습니다.", "코디 한 벌을 골랐습니다.", "이 건은 확인이 필요합니다.", "이천 창고의 재고입니다.", "이천 개별 창고", "일 처리가 늦습니다.", "한 번 더 확인해 주세요.", "두 날 모두 매출이 있었습니다.", "오전 업무", "사장님", "구매 건입니다.", "세일 건", "장바구니를 여세요.", "세 장바구니"})
    void notNumbers(String s) { assertThat(SpokenNumbers.digits(s, Set.of())).isEqualTo(s); }

    @Test
    @DisplayName("목록을 센 수와 같으면 그대로 둔다: 컬러 두 가지, 코디 세 벌")
    void counted() {
        Set<BigDecimal> counts = SpokenNumbers.counts(List.of(outcome(1, Map.of("colors", List.of("Black", "Navy")))));
        assertThat(SpokenNumbers.digits("It comes in two colors.", counts)).isEqualTo("It comes in two colors.");
        assertThat(SpokenNumbers.digits("It comes in five colors.", counts)).isEqualTo("It comes in 5 colors.");
    }

    private static Outcome outcome(long total, Map<String, Object> row) { return new Outcome("t", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 10, 0), List.of(row), Map.of(), Map.of(), total, false); }

    @Test
    @DisplayName("배수와 어림: 비율이나 건수가 받쳐 줄 때만")
    void vague() {
        List<Outcome> plain = List.of(outcome(2, Map.of("price", 100_000, "discountRt", 0))), half = List.of(outcome(150, Map.of("price", 100_000, "discountRt", 50))), grown = List.of(outcome(2, Map.of("salesDiffRt", new BigDecimal("100.2"))));
        for (String s : List.of("The coat is half price today.", "순매출이 절반으로 떨어졌습니다.", "반값이에요.")) {
            assertThat(SpokenNumbers.vague(s, plain)).as(s).isTrue();
            assertThat(SpokenNumbers.vague(s, half)).as(s).isFalse();
        }
        for (String s : List.of("주문이 두 배로 많아졌습니다.", "매출이 2배입니다.", "Sales doubled.", "It is twice the price.")) {
            assertThat(SpokenNumbers.vague(s, plain)).as(s).isTrue();
            assertThat(SpokenNumbers.vague(s, grown)).as(s).isFalse();
        }
        for (String s : List.of("There are dozens of coats.", "코트가 수십 벌 있어요.")) {
            assertThat(SpokenNumbers.vague(s, plain)).as(s).isTrue();
            assertThat(SpokenNumbers.vague(s, half)).as(s).isFalse();
        }
        for (String s : List.of("A half-zip knit.", "A double-breasted coat.", "A double coat with a belt.", "The half-lined jacket is light.", "두 배송 건을 확인하세요.", "It has a quarter-zip collar.")) assertThat(SpokenNumbers.vague(s, plain)).as(s).isFalse();
    }
}
