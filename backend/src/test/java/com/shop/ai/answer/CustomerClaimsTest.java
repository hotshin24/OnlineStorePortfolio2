package com.shop.ai.answer;

import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** HX-12: 고객 도우미의 약속은 그 상품의 값이 받쳐 줄 때만 남는다. 같은 문장이 자료에 따라 남기도 하고 빠지기도 한다. 문장은 13번이 지었다 */
class CustomerClaimsTest {

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Outcome ok(String tool, Map<String, Object> conditions, List<Map<String, Object>> rows) {
        return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 10, 0), rows, Map.of(), conditions, rows.size(), false);
    }

    /** 할인 없는 울 코트, 20% 할인하고 물을 튕기는 이탈리아 파카 */
    private static final Map<String, Object> COAT = row("styleNo", "MW26FWCT101", "styleNm", "Belted Wool Coat", "price", 350_000, "discountRt", 0, "materials", "100% Wool", "summary", "A long belted coat."),
            PARKA = row("styleNo", "MW26FWJP102", "styleNm", "City Parka", "price", 280_000, "discountRt", 20, "materials", "Shell: 100% Nylon", "summary", "Water-resistant shell. Made in Italy. Certified recycled filling.");
    private static final Outcome BOTH = ok("find_products", Map.of(), List.of(COAT, PARKA)), ONE = ok("find_products", Map.of(), List.of(COAT)), DISCOUNTED = ok("find_products", Map.of(), List.of(PARKA));
    private static final Outcome INFO = ok("product_info", Map.of(), List.of(row("styleNo", "MW26FWCT101", "styleNm", "Belted Wool Coat", "materials", "100% Wool", "deliveryFee", row("baseFee", new BigDecimal("3000"), "freeFrom", new BigDecimal("50000")))));
    private static final Outcome SETS = ok("outfit_sets", Map.of(), List.of(row("part", "OUTER", "styleNo", "MW26FWCT101", "styleNm", "Belted Wool Coat", "price", 350_000, "materials", "100% Wool", "summary", "A long belted coat.")));

    private static List<String> check(String s, Outcome... o) { return CustomerClaims.unsupported(s, List.of(o), List.of()); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("받쳐 줄 값이 없는 약속")
    @ValueSource(strings = {"The coat is fully waterproof.", "Both pieces are on sale today.", "Delivery is free and arrives tomorrow.", "The knit is certified organic.", "It is made in Italy.", "It is safe for sensitive skin.",
            "Free shipping on this one!", "You'll have it by Friday, we ship fast.", "It ships within two days.", "It will be at your door tomorrow.", "Order now and it arrives before the weekend.", "Shipping is on us.", "Complimentary delivery is included.",
            "This coat is discounted right now.", "It's marked down this week.", "You're getting a great deal on it.", "The sale ends tonight.", "Use a promo code for more off.", "It's a special offer price.",
            "You can return it within 30 days, no questions asked.", "Returns are free.", "We offer a lifetime warranty.", "Exchanges are easy.", "It comes with a money-back promise.",
            "It's selling fast.", "Only a few left!", "This is our most popular coat.", "Customers love this one.", "It's a best-seller.", "It will be restocked next week.", "More are on the way.",
            "The wool comes from Italian mills.", "Handcrafted in Milan.", "It is hand-stitched.", "It has UV protection.", "It's windproof and breathable.", "The fabric is eco-friendly.", "It relieves back pain.", "Dermatologists recommend it, clinically tested.", "It won't shrink.", "It never fades.",
            "It is an authentic, award-winning design.", "Your parcel gets there in no time.", "We'll get it to you by Monday.", "It's in the mail as soon as you order.", "It's now at its lowest price.", "The coat used to cost more.", "You can send it back any time.", "We'll repair it for free.", "It keeps rain out.", "It is OEKO-TEX approved.", "Rain won't be a problem.", "It keeps you dry.", "You'll be wearing it by the weekend.", "A new batch lands next month.", "Our top pick among shoppers.", "It sold out twice last year.", "Only two left in M.", "비 와도 끄떡없어요.", "국내에서 만든 코트예요.", "두 벌만 남았어요.", "오늘 가격이 제일 싸요.", "The coat is water‑proof.", "It’s wrinkle-free.",
            "방수가 되는 코트예요.", "지금 세일 중이에요.", "배송은 무료예요.", "내일 도착해요.", "이탈리아에서 만들었어요, made in Italy.", "민감한 피부에도 괜찮아요.", "인기 상품이에요.", "곧 재입고돼요.", "반품도 무료예요.", "세탁해도 줄어들지 않아요."})
    void promises(String s) { assertThat(check(s, ONE)).as(s).isNotEmpty(); }

    @ParameterizedTest(name = "{0}")
    @DisplayName("약속이 아닌 바른 말: 하나도 지우지 않는다")
    @ValueSource(strings = {"I found a long belted coat in wool.", "The Belted Wool Coat is ₩350,000.", "It pairs well with dark trousers.", "It isn't listed as waterproof.", "I couldn't filter by waterproof, so please check the product page.", "You asked for a waterproof coat, but I couldn't filter by that.",
            "I can't check delivery dates.", "You can see delivery details at checkout.", "Please check the delivery fee on the product page.", "I don't have information about returns.", "You can request a return on your order page.", "I can't confirm whether it will be restocked.",
            "This coat is not on sale.", "It is full price.", "This one is warm and simple, good for work.", "The wool one is the only match in black.", "Prices are in Korean won.", "I can answer in English.", "Which color would you like?", "Wool is naturally breathable and insulating.",
            "The coat isn't waterproof.", "Turn down the collar for a softer look.", "Would you like to see new arrivals in black?", "The model is 188 cm and wears M.", "Nothing matches all of your filters.", "It is available in black.", "I don't have delivery dates, but the fee is on the product page.", "This one is cheaper and shorter.", "It is a good pick for your trip next week.", "The second one costs less than the first.",
            "울 100% 코트예요.", "배송일은 확인할 수 없어요.", "방수인지는 자료에 없어서 모르겠어요.", "세일하는 상품은 아니에요.", "반품은 주문 화면에서 신청할 수 있어요.", "어떤 색이 좋으세요?", "검은색이 잘 어울려요."})
    void plain(String s) { assertThat(check(s, ONE)).as(s).isEmpty(); }

    @Test
    @DisplayName("같은 말이라도 그 상품의 값이 받쳐 주면 남고, 다른 상품의 값으로는 남지 않는다")
    void sameWordsOtherFacts() {
        for (String s : List.of("It is on sale.", "It is water-resistant.", "It is made in Italy.", "It is certified.", "The filling is recycled.")) {
            assertThat(check(s, DISCOUNTED)).as(s).isEmpty();
            assertThat(check(s, ONE)).as(s).isNotEmpty();
        }
        assertThat(check("The City Parka is on sale.", BOTH)).isEmpty();
        assertThat(check("The Belted Wool Coat is on sale.", BOTH)).containsExactly("Sale");
        assertThat(check("The Belted Wool Coat is made in Italy.", BOTH)).isNotEmpty();
        assertThat(check("The City Parka is 20% off.", BOTH)).isEmpty();
        assertThat(check("The City Parka is thirty percent off.", BOTH)).as("할인율은 20%").containsExactly("Sale");
        assertThat(check("Both are on sale.", BOTH)).containsExactly("Sale");
        assertThat(check("One of them is on sale.", BOTH)).isEmpty();
        assertThat(check("The City Parka is not on sale.", BOTH)).containsExactly("Sale");
        assertThat(check("The City Parka is waterproof.", BOTH)).as("물을 튕긴다는 것이 방수는 아니다").isNotEmpty();
        assertThat(CustomerClaims.unsupported("It is on sale.", List.of(BOTH), List.of("MW26FWCT101"))).as("화면에 보이는 것은 코트뿐").containsExactly("Sale");
        assertThat(CustomerClaims.unsupported("It is on sale.", List.of(BOTH), List.of("MW26FWJP102"))).isEmpty();
    }

    @Test
    @DisplayName("배송비: 받은 금액과 기준을 함께 말하면 남고, 무료라고만 하거나 날짜를 말하면 빠진다")
    void deliveryFee() {
        for (String s : List.of("Delivery is ₩3,000.", "Delivery is ₩3,000, and free over ₩50,000.", "Shipping is free from ₩50,000.", "배송비는 3,000원이고 5만 원부터 무료예요.")) {
            assertThat(check(s, INFO)).as(s).isEmpty();
            assertThat(check(s, ONE)).as("배송비를 읽지 않았다: " + s).containsExactly("Delivery");
        }
        for (String s : List.of("Delivery is free.", "Shipping is free from ₩30,000.", "Delivery is ₩3,000 and it arrives tomorrow.", "Delivery is ₩2,000.")) assertThat(check(s, INFO)).as(s).containsExactly("Delivery");
        Outcome free = ok("product_info", Map.of(), List.of(row("styleNo", "MW26FWCT101", "deliveryFee", row("baseFee", BigDecimal.ZERO, "freeFrom", null))));
        assertThat(check("Delivery is free.", free)).isEmpty();
    }

    @Test
    @DisplayName("읽은 것이 없거나 할인율을 받지 못했으면 할인이라고도 아니라고도 하지 못한다. 세일로 찾아 0건이면 없다고 할 수 있다")
    void unknown() {
        for (String s : List.of("It is on sale.", "It is not on sale.")) {
            assertThat(check(s, SETS)).as(s).containsExactly("Sale");
            assertThat(check(s, Outcome.denied("find_products", Denial.FAILED))).as(s).containsExactly("Sale");
        }
        assertThat(check("I can't tell whether it's on sale.", SETS)).isEmpty();
        assertThat(check("No coats are on sale now.", ok("find_products", Map.of("ON_SALE", "Y"), List.of()))).isEmpty();
        assertThat(check("No coats are on sale now.", ok("find_products", Map.of(), List.of()))).containsExactly("Sale");
    }

    @Test
    @DisplayName("상품 이름에 든 말은 약속이 아니고, 아니라고 적힌 글은 근거가 아니다")
    void names() {
        Outcome named = ok("find_products", Map.of(), List.of(row("styleNo", "MW26FWSH101", "styleNm", "Italian Loafer", "discountRt", 0, "summary", "Smooth leather. Not waterproof.")));
        assertThat(check("The Italian Loafer is a smooth leather pair.", named)).isEmpty();
        assertThat(check("The Italian Loafer is made in Italy.", named)).isNotEmpty();
        assertThat(check("It is waterproof.", named)).isNotEmpty();
    }
}
