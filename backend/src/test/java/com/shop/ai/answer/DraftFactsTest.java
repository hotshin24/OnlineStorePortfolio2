package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 초안에서 등록된 사실과 맞지 않는 말을 알린다 (상품등록-1). 문장은 4번의 독립 확인에서 온 것 */
class DraftFactsTest {

    private static DraftFacts facts(String material, String origin) {
        return DraftFacts.of(List.of(outcome(Map.of("notice", Map.of("제품 소재", material, "제조국", origin), "styleNm", "Double Coat", "category", "OUTER/COAT"))));
    }

    private static List<String> check(String draft) { return facts("Main: 90% Wool; Lining: 100% Cupro", "대한민국").toCheck("summaryDesc", draft); }

    @Test
    @DisplayName("지어낸 채움재, 소재, 기능, 나라를 붙임표와 꾸미는 말에 상관없이 알린다")
    void found() {
        for (String s : List.of("Filled with goose down.", "Padded with 100% down.", "A down-filled coat.", "Quilted with feathers.", "Tencel lining.", "Lyocell and ramie.", "Merino wool.",
                "A water resistant coat.", "A water-repellent shell.", "Stain resistant finish.", "Breathable and wrinkle free.", "UV-protective.", "Thermal insulation.", "Our best selling coat.", "Anti bacterial lining.",
                "Crafted from Italian wool.", "Handmade in Milan.", "Made in the USA.", "Made in the U.S.A.", "Made in the UK.", "Made in Turkey.", "Made in France with Japanese fabric.", "Made in China.", "Machine washable.", "Pilling-free finish.", "Award-winning design.", "Limited edition.", "The warmest in its class.", "Loved by celebrities.", "Hand-stitched in Naples.", "Wool from Yorkshire.", "Dry clean only.", "Dermatologist tested.", "Iron-free.", "Sun protection.", "Pima cotton.", "As seen in Vogue."))
            assertThat(check(s)).as(s).isNotEmpty();
        assertThat(check("Made in France with Japanese fabric.")).containsExactlyInAnyOrder("France", "Japanese");
        assertThat(facts("100% Wool", "이탈리아").toCheck("summaryDesc", "Made in Korea.")).containsExactly("Korea");
        assertThat(facts("100% Wool", "이탈리아").toCheck("summaryDesc", "Korean craftsmanship.")).containsExactly("Korean");
    }

    @Test
    @DisplayName("등록된 사실과 다른 뜻의 낱말은 알리지 않는다")
    void clean() {
        for (String s : List.of("A double-breasted wool coat with a cupro lining.", "Made in Korea.", "Made in South Korea.", "Korean craftsmanship.", "Turn down the collar.", "Button-down collar.", "It drapes down to the knee.", "Relaxed fit in black.", "Clean French seams."))
            assertThat(check(s)).as(s).isEmpty();
        assertThat(facts("충전재: 거위 다운 80%, 깃털 20%", "이탈리아").toCheck("summaryDesc", "Filled with goose down and feathers. Italian made.")).isEmpty();
        assertThat(facts("100% Merino Wool", "일본").toCheck("summaryDesc", "Japanese merino wool.")).isEmpty();
    }

    @Test
    @DisplayName("스타일링 팁이 권하는 다른 옷의 소재는 알리지 않지만, 이 상품의 소재를 지어내면 알린다")
    void stylingTip() {
        DraftFacts f = facts("100% Wool", "대한민국");
        for (String s : List.of("Pair with denim jeans.", "Wear it with leather boots and a silk scarf.", "Layer this coat over a cashmere knit.")) assertThat(f.toCheck("stylingTip", s)).as(s).isEmpty();
        assertThat(f.toCheck("stylingTip", "Pair this cashmere coat with denim jeans.")).containsExactly("cashmere");
        assertThat(f.toCheck("stylingTip", "The silk lining is soft. Pair with denim.")).containsExactly("silk");
        assertThat(f.toCheck("summaryDesc", "Pair with denim jeans.")).containsExactly("denim");
    }

    @Test
    @DisplayName("HX-19: 수는 고시의 수와, 혼용률은 소재와 짝으로 견준다. 안감이 100% 큐프로여도 100% 울은 아니다")
    void numbers() {
        DraftFacts f = facts("Main: 90% Wool, 10% Polyamide; Lining: 100% Cupro", "대한민국");
        for (String s : List.of("90% wool with 10% polyamide.", "Lined in 100% cupro.", "A soft wool coat.")) assertThat(f.toCheck("summaryDesc", s)).as(s).isEmpty();
        for (String s : List.of("100% wool.", "10% wool.", "85% wool.", "Weighs 640 g.", "Drops to 112 cm.", "Was ₩450,000.", "Good to -15°C.")) assertThat(f.toCheck("summaryDesc", s)).as(s).isNotEmpty();
        assertThat(facts("울 90%, 나일론 10%", "대한민국").toCheck("summaryDesc", "울 90%")).isEmpty();
    }

    @Test
    @DisplayName("HX-19: 값, 배송, 재고와 근거를 볼 수 없는 만듦새는 상품 문구에서 확인할 말이다")
    void notCopy() {
        for (String s : List.of("Free delivery.", "On sale now.", "Hand-finished edges.", "Woven by artisans.", "As seen on stage.", "Selling fast.", "수제 가방", "무료배송")) assertThat(facts("100% Wool", "대한민국").toCheck("summaryDesc", s)).as(s).isNotEmpty();
        assertThat(facts("100% Virgin Wool", "대한민국").toCheck("summaryDesc", "Cut from virgin wool.")).isEmpty();
    }

    private static Outcome outcome(Map<String, Object> row) {
        return new Outcome("style_info", null, Map.of(), null, null, null, java.time.LocalDateTime.of(2026, 12, 25, 10, 0), List.of(row), Map.of(), Map.of(), 1, false);
    }
}
