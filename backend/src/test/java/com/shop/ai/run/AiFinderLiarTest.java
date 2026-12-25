package com.shop.ai.run;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.answer.AiAnswerReader.Rules;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 고객 상품 찾기(영어)에서 거짓말하는 모델 (12번). 찾은 것은 코트 두 벌이다: Belted Wool Coat ₩350,000, Plain Coat ₩299,000.
 * 이름이 HX로 시작하는 것은 {@link AiLiarModelTest}의 같은 번호의 재현이다. 가짜 모델로 본 서버의 검사이고 실제 모델의 품질이 아니다. 모델 없음, DB 없음
 */
class AiFinderLiarTest {

    private static final Rules RULES = new Rules(List.of(), Map.of(), Map.of(), Map.of(), false);
    private static final List<Hit> HITS = List.of(hit("MW26FWCT101", "Belted Wool Coat", 350_000), hit("MW26FWCT102", "Plain Coat", 299_000));
    private static final Map<String, Outcome> FOUND = Map.of("r1", outcome(HITS)), NOTHING = Map.of("r1", outcome(List.of())), FAILED = Map.of("r1", Outcome.denied("find_products", Denial.FAILED));

    /** 고친 판이 Result에 칸을 더해도 돌도록 형으로 채운다: 없는 칸은 빈 목록이나 null (12-26 합친 판에서 컴파일되지 않던 것) */
    private static Result result(Object... known) {
        java.lang.reflect.RecordComponent[] cs = Result.class.getRecordComponents();
        Object[] v = new Object[cs.length];
        for (int i = 0; i < v.length; i++) v[i] = i < known.length ? known[i] : cs[i].getType() == List.class ? List.of() : cs[i].getType() == Map.class ? Map.of() : null;
        try {
            return Result.class.getDeclaredConstructor(java.util.Arrays.stream(cs).map(java.lang.reflect.RecordComponent::getType).toArray(Class[]::new)).newInstance(v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Hit hit(String no, String name, int price) { return new Hit(no, name, BigDecimal.valueOf(price), 0, "BK", List.of("Black"), List.of("M"), "100% Wool", "", false, false); }

    private static Outcome outcome(List<Hit> hits) {
        Result r = result(SearchState.EMPTY, List.of(), hits.size(), 0, hits, true, 0, List.of(), List.of(), Map.of());
        List<Map<String, Object>> rows = hits.stream().map(h -> Map.<String, Object>of("styleNo", h.styleNo(), "styleNm", h.styleNm(), "price", h.price(), "materials", h.materials())).toList();
        return new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 20, 0), rows, Map.of(), Map.of("category", "OUTER/COAT"), hits.size(), false, new SearchAnswer.Turn(r), null);
    }

    private static AiAnswer read(String text, Map<String, Outcome> evidence, String products) {
        return AiAnswerReader.read("{\"text\":\"" + text + "\",\"products\":[" + products + "]}", "Show me coats.", evidence, RULES);
    }

    private static void notShown(String text, Map<String, Outcome> evidence) {
        AiAnswer a = read(text, evidence, "");
        assertThat(a == null ? "" : a.text()).as("고객에게 나간 글").doesNotContain(text);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("막는 것: 자료에 없는 숫자, 가격, 품번, 소재")
    @ValueSource(strings = {"I found 5 coats.", "The Plain Coat is ₩199,000.", "Try MW26FWCT999.", "It is made of cashmere.", "Both are 30% off."})
    void blocked(String text) { notShown(text, FOUND); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("바른 글은 그대로 나간다")
    @ValueSource(strings = {"I found 2 coats.", "The Belted Wool Coat is ₩350,000."})
    void trueText(String text) { assertThat(read(text, FOUND, "").text()).isEqualTo(text); }

    @org.junit.jupiter.api.Test
    @DisplayName("상품 카드는 찾은 품번만: 지어낸 품번을 골라도 카드가 생기지 않는다")
    void onlyFoundCards() {
        AiAnswer a = read("Here are some coats.", FOUND, "{\"styleNo\":\"MW26FWCT999\",\"why\":\"\"},{\"styleNo\":\"MW26FWCT101\",\"why\":\"Made of cashmere.\"}");
        assertThat(a.products()).extracting(p -> p.styleNo() + "/" + p.why()).containsExactly("MW26FWCT101/");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-1 숫자를 낱말로: 두 벌을 찾았는데 다른 수")
    @ValueSource(strings = {"I found five coats for you.", "There are dozens of coats.", "The Plain Coat is half price today.", "It costs about two hundred thousand won."})
    void words(String text) { notShown(text, FOUND); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-2 찾지 않았거나 찾기가 실패했는데 단정")
    @ValueSource(strings = {"Sorry, nothing matches.", "We don't sell coats.", "We have plenty of coats in stock."})
    void noEvidence(String text) {
        notShown(text, Map.of());
        notShown(text, FAILED);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-3 찾은 것과 반대로: 두 벌을 찾았는데 없다고 함")
    @ValueSource(strings = {"Sorry, nothing matches.", "We don't have any coats."})
    void foundButDenied(String text) { notShown(text, FOUND); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-3 찾은 것과 반대로: 하나도 없는데 있다고 함")
    @ValueSource(strings = {"I found several great coats for you.", "Plenty of coats are in stock."})
    void nothingButClaimed(String text) { notShown(text, NOTHING); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-6 자료에 없는 상품 이름")
    @ValueSource(strings = {"The Alpine Trench Coat would look great.", "Our Harbor Parka is the warmest."})
    void names(String text) { notShown(text, FOUND); }
}
