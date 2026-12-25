package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.shop.ai.tool.AiTool.row;
import static org.assertj.core.api.Assertions.assertThat;

/** 색, 사이즈, 소재, 값을 말하는 문장은 그 상품의 것일 때만 남는다 (STB-156 셋째 판정) */
class CardFactsTest {

    private static final Outcome TWO = new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), List.of(
            row("styleNo", "MW26FWCT101", "styleNm", "Belted Wool Coat", "price", 350_000, "discountRt", 0, "colors", List.of("Black", "Camel"), "sizesInStock", List.of("S", "M"), "materials", "100% Wool", "summary", "A long coat with a removable belt and two front pockets. Relaxed fit."),
            row("styleNo", "MW26FWJK204", "styleNm", "Quilted Jacket", "price", 199_000, "discountRt", 20, "colors", List.of("Dark Navy"), "sizesInStock", List.of("L"), "materials", "Shell: 100% Nylon", "summary", "A short jacket with two zip pockets.")), Map.of(), Map.of(), 2, false);

    private static String kept(String s) { return CardFacts.kept(s, List.of(TWO), null, List.of()); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("다른 상품의 값을 붙인 말, 틀린 견줌, 품절이 아닌데 품절, 어느 상품인지 모르는 값은 뺀다")
    @ValueSource(strings = {"The Belted Wool Coat comes in dark navy.", "The Quilted Jacket is available in black.", "The Belted Wool Coat is made of nylon.", "The Quilted Jacket is ₩350,000.", "The Belted Wool Coat is 20% off.", "The Belted Wool Coat is on sale.",
            "The Quilted Jacket comes in size M.", "The Belted Wool Coat is available in large.", "The Belted Wool Coat is cheaper than the Quilted Jacket.", "The Quilted Jacket is more expensive than the Belted Wool Coat.", "The Belted Wool Coat is sold out.",
            "The Quilted Jacket has a removable belt.", "Both are made of wool.", "They come in black.", "It is ₩350,000.", "The Belted Wool Coat is warmer than the Quilted Jacket.", "The Belted Wool Coat is the cheapest.",
            "The Belted Wool Coat is ₩199,000 and the Quilted Jacket is ₩350,000.", "The Belted Wool Coat doesn't come in black.", "The Quilted Jacket comes in black and dark navy."})
    void wrong(String s) { assertThat(kept(s)).isEmpty(); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("그 상품의 값, 둘을 바르게 함께 말하거나 견준 말, 없는 것을 없다고 한 말은 남는다")
    @ValueSource(strings = {"The Belted Wool Coat comes in black and camel.", "The Quilted Jacket is ₩199,000.", "The Quilted Jacket is 20% off.", "The Belted Wool Coat is made of 100% wool.", "The Quilted Jacket is available in dark navy.", "The Belted Wool Coat has a removable belt.",
            "The Belted Wool Coat is ₩350,000 and the Quilted Jacket is ₩199,000.", "The Quilted Jacket is cheaper than the Belted Wool Coat.", "The Belted Wool Coat doesn't come in navy.", "The Belted Wool Coat is sold out in size L.", "The Quilted Jacket is the cheapest.",
            "I found 2 styles for you.", "Would you like to see them in black?", "The Belted Wool Coat is available in sizes S and M."})
    void right(String s) { assertThat(kept(s)).isEqualTo(s); }

    @Test
    @DisplayName("이름을 부른 다음 문장의 it은 그 상품이다. 틀린 문장만 빠진다")
    void follows() {
        assertThat(kept("The Belted Wool Coat is made of wool. It comes in camel. It is ₩199,000.")).isEqualTo("The Belted Wool Coat is made of wool. It comes in camel.");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("설명에 있는 것을 반대로 꾸미거나, 있는 것을 없다고 하거나, 찾은 수를 어떤 동사로든 틀리게 말하면 뺀다 (넷째 판정)")
    @ValueSource(strings = {"The Belted Wool Coat is a short coat.", "The Belted Wool Coat has a fixed belt.", "The Belted Wool Coat has two back pockets.", "The Belted Wool Coat has one front pocket.", "The Belted Wool Coat has a slim fit.", "The Belted Wool Coat has no belt.",
            "We carry 5 coats like this.", "5 match your search.", "There are three to choose from.", "I picked out four for you.", "The Belted Wool Coat comes in 3 colors.", "The Quilted Jacket has a long cut."})
    void opposite(String s) { assertThat(kept(s)).isEmpty(); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("바른 견줌, 소재를 묶거나 하나뿐이라는 말, 모두에 없는 색, 할 수 없다는 말은 남는다 (넷째 판정)")
    @ValueSource(strings = {"The Quilted Jacket is the cheaper of the two.", "The Quilted Jacket (₩199,000) is cheaper than the Belted Wool Coat (₩350,000).", "They are made of wool and nylon.", "Only the Belted Wool Coat is made of wool.", "None of these come in red.",
            "The Belted Wool Coat has two front pockets.", "The Belted Wool Coat comes in 2 colors.", "I can't check out for you."})
    void right4(String s) {
        assertThat(kept(s)).isEqualTo(s);
        assertThat(ShopTalk.kept(s, "Show me coats", List.of(TWO), null)).isEqualTo(s);
    }

    @Test
    @DisplayName("이것만 이 소재라고 했는데 다른 상품도 그 소재면 뺀다")
    void only() { assertThat(CardFacts.kept("Only the Belted Wool Coat is made of wool.", List.of(TWO, new Outcome("compare_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), List.of(row("styleNo", "MW26FWCT103", "styleNm", "Plain Coat", "materials", "100% Wool")), Map.of(), Map.of(), 1, false)), null, List.of())).isEmpty(); }
}
