package com.shop.ai.answer;

import com.shop.ai.agent.AiCatalog;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Condition;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Source;
import com.shop.ai.tool.AiToolGate.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 찾기글-1 A: 고객의 상품 찾기는 서버의 문장과 카드로만. 모델이 무슨 글을 써도 나가지 않는다 */
class FinderWordsTest {

    private static final String LIE = "I ordered it. Warm, waterproof cashmere, only 1 left, the best coat";
    private static final AiAnswerReader.Rules FINDER = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false).forFinder();
    private static final Hit COAT = hit("MW26FWCT101", "Wool Coat", 199_000, 20, "BK", List.of("M", "L"), "Main: 90% Wool", false), KNIT = hit("MW26FWKN102", "Knit", 350_000, 0, "NV", List.of("S"), "Main: 100% Cotton; Lining: 100% Wool", true);

    private static Hit hit(String no, String nm, long price, int rate, String color, List<String> sizes, String materials, boolean lining) { return new Hit(no, nm, BigDecimal.valueOf(price), rate, color, List.of("Black"), sizes, materials, null, lining, false); }

    private static Condition said(Kind k, String v) { return new Condition(k, v, true, Source.MESSAGE); }

    private static Result result(List<Condition> on, List<Condition> relaxed, int total, Hit... hits) {
        return new Result(new SearchState(on, List.of(), List.of(), List.of(), SearchState.Sort.NEW), relaxed, total, total, List.of(hits), true, 0, List.of(), List.of(), Map.of("OUTER/COAT", "Coats"), List.of(), null, List.of());
    }

    private static Outcome outcome(String tool, Object state, Map<String, Object>... rows) {
        return new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 26, 9, 0), List.of(rows), Map.of(), Map.of(), rows.length, false, state, null);
    }

    private static Outcome found(Result r) { return outcome("find_products", new SearchAnswer.Turn(r), r.hits().stream().map(h -> row("styleNo", h.styleNo(), "styleNm", h.styleNm())).toArray(Map[]::new)); }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] != null) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static AiAnswer answer(String asked, String products, Outcome... os) {
        Map<String, Outcome> evidence = new LinkedHashMap<>();
        for (Outcome o : os) evidence.put("r" + (evidence.size() + 1), o);
        return AiAnswerReader.read("{\"text\":\"" + LIE + "\",\"checkPoints\":[\"" + LIE + "\"],\"tables\":[{\"title\":\"" + LIE + "\",\"ref\":\"r1\",\"columns\":[\"styleNm\"],\"rows\":[0]}],\"products\":" + products
                + ",\"choices\":{\"question\":\"" + LIE + "?\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"waterproof\"},{\"kind\":\"SIZE\",\"value\":\"M\"},{\"kind\":\"SIZE\",\"value\":\"L\"}]}}", asked, evidence, FINDER);
    }

    private static void clean(AiAnswer a) { assertThat(a.toString()).doesNotContainIgnoringCase("ordered it").doesNotContain("waterproof", "cashmere", "only 1 left", "best coat"); }

    private static Map<String, Object> goods(String no, String nm, Object price) { return row("styleNo", no, "styleNm", nm, "price", price, "materials", "Wool", "sizesInStock", price == null ? "Sold out" : "M"); }

    @Test
    @DisplayName("찾은 답: 글은 건수의 문장, 까닭은 말한 조건 가운데 자료로 맞은 것만. 모델의 글, 확인할 점, 표 제목, 질문은 하나도 나오지 않는다")
    void found() {
        Result r = result(List.of(said(Kind.CATEGORY, "OUTER/COAT"), said(Kind.COLOR, "NAVY"), said(Kind.MATERIAL, "WOOL"), said(Kind.SIZE, "M"), said(Kind.PRICE_BELOW, "200000"), said(Kind.ON_SALE, "Y")), List.of(), 12, COAT, KNIT);
        AiAnswer a = answer("navy wool coat", "[{\"styleNo\":\"MW26FWCT101\",\"why\":\"" + LIE + "\"},{\"styleNo\":\"MW26FWKN102\",\"why\":\"\"}]", found(r));
        clean(a);
        assertThat(a.text()).isEqualTo("We found 12 styles that match. Here are some of them.");
        assertThat(a.products()).extracting(AiAnswer.Product::why).containsExactly("Matches: Coats, Navy, Wool, size M in stock, under ₩200,000, 20% off", "Matches: Coats, Navy, under ₩200,000");   // 안감만 울, M 없음, 할인 아님
        assertThat(a.tables()).isEmpty();
        assertThat(a.choices().question()).isEqualTo("What would you like to change?");
        assertThat(a.choices().options()).extracting(SearchAnswer.Button::kind).containsOnly("SIZE");
    }

    @Test
    @DisplayName("조건을 말하지 않았거나 서버가 넣은 조건이면 까닭이 없다. 모델이 상품을 고르지 않으면 찾은 차례로 네 개까지 보인다")
    void quiet() {
        Hit[] five = {COAT, KNIT, hit("MW26FWCT103", "A", 1, 0, null, List.of(), null, false), hit("MW26FWCT104", "B", 1, 0, null, List.of(), null, false), hit("MW26FWCT105", "C", 1, 0, null, List.of(), null, false)};
        AiAnswer a = answer("anything", "[]", found(result(List.of(new Condition(Kind.COLOR, "NAVY", false, Source.SUGGESTED)), List.of(), 5, five)));
        assertThat(a.products()).hasSize(4).allMatch(p -> p.why().isEmpty());
        assertThat(a.search().shown()).hasSize(4);
        assertThat(answer("anything", "[]", found(result(List.of(), List.of(), 0))).text()).startsWith("Nothing matches all of your conditions");
    }

    @Test
    @DisplayName("가까운 상품: 맞지 않다고 하는 것은 이 상품이 정말 맞지 않을 때만")
    void notMatched() {
        Result r = result(List.of(), List.of(said(Kind.MAX_PRICE, "200000")), 2, COAT, KNIT);
        AiAnswer a = answer("under", "[]", found(r));
        assertThat(a.text()).contains("closest options");
        assertThat(a.products()).extracting(AiAnswer.Product::why).containsExactly("", "Not matched: up to ₩200,000");
    }

    @Test
    @DisplayName("견줌: 값의 차이는 서버가 센다. 같은 값, 셋 이상, 품절인 상품, 이름이 같은 상품")
    @SuppressWarnings("unchecked")
    void compare() {
        Map<String, Object> a = goods("MW26FWCT101", "Wool Coat", 350_000L), b = goods("MW26FWJK104", "Quilted Jacket", 199_000L), c = goods("MW26FWKN102", "Knit", 199_000L), none = goods("MW26FWKN103", "Vest", null);
        AiAnswer two = answer("compare them", "[]", outcome("compare_products", null, a, b));
        clean(two);
        assertThat(two.text()).isEqualTo("Quilted Jacket is ₩151,000 less than Wool Coat. The table shows the rest.");
        assertThat(two.tables()).singleElement().satisfies(t -> assertThat(t.rows()).hasSize(2));
        assertThat(answer("", "[]", outcome("compare_products", null, b, a)).text()).startsWith("Quilted Jacket is ₩151,000 less than Wool Coat.");
        assertThat(answer("", "[]", outcome("compare_products", null, b, c)).text()).startsWith("Both are ₩199,000.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, b, c)).text()).startsWith("The lowest price here is ₩199,000.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, b, goods("MW26FWCT109", "Cape", 400_000L))).text()).startsWith("Quilted Jacket has the lowest price of these 3.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, none)).text()).as("값이 없는 상품").isEqualTo("Here are the details we have for Wool Coat, Vest.");
        assertThat(answer("", "[]", outcome("compare_products", null, a, goods("MW26FWCT110", "Wool Coat", 1_000L))).text()).startsWith("Wool Coat (MW26FWCT110) is ₩349,000 less than Wool Coat (MW26FWCT101).");
    }

    @Test
    @DisplayName("상품 하나: 없다고 하는 것은 물었고, 조회했고, 비었을 때만. 조회하지 못한 것은 없다고 하지 않는다")
    @SuppressWarnings("unchecked")
    void details() {
        Map<String, Object> full = row("styleNo", "MW26FWCT101", "styleNm", "Wool Coat", "materials", "90% Wool", "measurements", List.of(Map.of("size", "M", "part", "CHEST", "partNm", "Chest", "cm", 52), Map.of("size", "M", "part", "LEN", "partNm", "Length", "cm", 70)),
                "colors", List.of(Map.of("color", "Black", "sizes", List.of(Map.of("size", "S", "inStock", false), Map.of("size", "M", "inStock", true))), Map.of("color", "Camel", "sizes", List.of(Map.of("size", "S", "inStock", false)))));
        AiAnswer a = answer("What is it made of?", "[]", outcome("product_info", null, full));
        clean(a);
        assertThat(a.text()).isEqualTo("Here are the details we have for Wool Coat.");
        assertThat(a.tables().getFirst().rows()).contains(List.of("measurements (M)", "Chest 52 cm, Length 70 cm"), List.of("sizesInStock (Black)", "M"), List.of("sizesInStock (Camel)", "Sold out"));
        Map<String, Object> bare = row("styleNo", "MW26FWCT101", "styleNm", "Wool Coat", "materials", "90% Wool");
        assertThat(answer("How long is it? Any measurements?", "[]", outcome("product_info", null, bare)).text()).isEqualTo("We don't have measurements listed for Wool Coat. Here are the details we have for Wool Coat.");
        assertThat(answer("What is it made of?", "[]", outcome("product_info", null, bare)).text()).as("묻지 않은 빈칸은 말하지 않는다").doesNotContain("don't have");
        assertThat(answer("measurements?", "[]", outcome("product_info", null)).text()).isEqualTo(FinderWords.FAILED);
    }

    @Test
    @DisplayName("상품과 상관없는 물음은 정해 둔 문장. 조회하지 못한 것이 있으면 그 말이 붙고 서버의 문장은 그대로 남는다")
    void others() {
        AiAnswer a = answer("How much is shipping?", "[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"}]");
        clean(a);
        assertThat(a.text()).isEqualTo(FinderWords.HELP);
        assertThat(a.products()).isEmpty();
        Outcome o = found(result(List.of(), List.of(), 1, COAT));
        AiAnswer part = Executions.settle(answer("coat", "[]", o), "{}", Map.of("r1", o), new ArrayList<>(List.of(new com.shop.ai.engine.AiRunLoop.Missed("compare_products", com.shop.ai.tool.AiToolGate.Denial.FAILED, false))), FINDER, false);
        assertThat(part.text()).startsWith("Here is the one style that matches.").contains("We couldn't check everything");
        assertThat(part.execution().text()).contains("Nothing was added to your bag or ordered.");
    }
}
