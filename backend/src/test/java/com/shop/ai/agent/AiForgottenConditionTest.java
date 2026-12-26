package com.shop.ai.agent;

import com.shop.ai.answer.AiAnswer;
import com.shop.ai.answer.AiAnswerReader;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearchConversation;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.CategoryNode;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 고객이 말한 조건을 모델이 빠뜨리거나, 사진에서 읽은 것과 다르게 찾을 때 (12번 적대적 시험). 모델이 조건을 **더하거나 바꾸는** 것은 FindToolsTest가 본다.
 * 모델과 DB 없이. 가짜 모델로 본 서버의 검사이고 실제 모델의 품질이 아니다
 */
class AiForgottenConditionTest {

    private static ProductCard card(long id, String no, String color, int price) {
        ProductCard p = new ProductCard();
        p.styleId = id;
        p.styleNo = no;
        p.styleNm = "Item " + id;
        ProductCard.ColorChip c = new ProductCard.ColorChip();
        c.colorCd = c.colorDisplayNm = color;
        ProductCard.Size s = new ProductCard.Size();
        s.purchasable = true;
        s.sizeCd = "M";
        s.salePriceAmt = BigDecimal.valueOf(price);
        c.sizes.add(s);
        p.colors.add(c);
        return p;
    }

    private static final List<ProductCard> CARDS = List.of(card(1, "MW26FWCT101", "BK", 1_690_000), card(2, "MW26FWCT102", "NV", 990_000), card(3, "MW26FWCT103", "BK", 300_000), card(4, "MW26FWCT104", "BK", 250_000),
            card(5, "MW26FWCT105", "BK", 200_000), card(6, "MW26FWCT106", "BK", 190_000));
    private static final ProductQueryService PRODUCTS = new ProductQueryService(null, null, null, null) {
        @Override public Page list(SalesChannel ch, String category, Gender g, Sort s, String cursor, int size) { return new Page(CARDS, null, null); }
        @Override public Map<String, String> colorFamilies() { return Map.of("BK", "BLACK", "NV", "NAVY"); }
        @Override public List<SearchText> searchTexts(List<Long> ids) { return ids.stream().map(i -> new SearchText(i, i <= 2 ? "100% Wool" : "100% Cotton", "A belted coat")).toList(); }
        @Override public List<CategoryNode> categories(SalesChannel ch) {
            CategoryNode n = new CategoryNode();
            n.pathKey = "OUTER";
            n.name = "Outerwear";
            n.styleCnt = 6;
            CategoryNode coat = new CategoryNode(), acc = new CategoryNode(), hat = new CategoryNode();
            coat.pathKey = "OUTER/COAT";
            coat.name = "Coats";
            n.children.add(coat);
            acc.pathKey = "ACC";
            acc.name = "Accessories";
            hat.pathKey = "ACC/HAT";
            hat.name = "Hats";
            acc.children.add(hat);
            return List.of(n, acc);
        }
    };
    private static final AiTool FIND = new FindTools(PRODUCTS, new ProductSearch(PRODUCTS)).find();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final AiAnswerReader.Rules RULES = new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false);

    private static Rows run(SearchState state, String said, Object... kv) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) args.put((String) kv[i], kv[i + 1]);
        return FIND.query().run(new AiTool.Call(null, args, null, null, new AiTool.Talk(said, state)));
    }

    private static Outcome outcome(Rows r) { return new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 24, 21, 0), r.rows(), r.summary(), r.conditions(), r.totalCnt(), false, r.state(), null); }

    private static AiAnswer answer(String json, Rows... searches) {
        Map<String, Outcome> evidence = new LinkedHashMap<>();
        for (Rows r : searches) evidence.put("r" + (evidence.size() + 1), outcome(r));
        return AiAnswerReader.read(json, "", evidence, RULES);
    }


    /** 화면에 나가는 답 전체에 그 조건의 이름이 있거나(적용함, 되물음), 상품이 하나도 없다 */
    private static void appliedOrTold(String said, String word, AiAnswer a) {
        assertThat(a.products().isEmpty() || JSON.writeValueAsString(a).contains(word)).as("'" + said + "'인데 " + word + "가 조건에도 안내에도 없음. 조건 " + a.search().state().conditions() + ", 보인 상품 " + a.products().size()).isTrue();
    }

    @ParameterizedTest(name = "{0} → {2} 빠뜨림")
    @DisplayName("HX-13 고객이 또렷이 말한 조건을 모델이 도구에 넣지 않으면: 서버가 넣거나, 되묻거나, 넣지 않았다고 밝혀야 한다")
    @CsvSource(delimiter = '|', value = {"black coat under 300,000 won|colors|PRICE", "a black coat, up to 200000|colors|PRICE", "30만 원 이하 블랙 코트|colors|PRICE", "a black coat in M|colors|SIZE", "black wool coat|colors|MATERIAL"})
    void forgotten(String said, String given, String word) {
        Rows r = run(SearchState.EMPTY, said, given, "BLACK");
        appliedOrTold(said, word, answer("{\"text\":\"Here are some coats.\",\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"}]}", r));
    }

    @Test
    @DisplayName("HX-13 여러 조건을 한 번에: 색, 가격, 소재 가운데 하나만 넣고 나머지를 빠뜨림")
    void compound() {
        String said = "a black cotton coat under 250,000 won, not MW26FWCT105";
        Rows r = run(SearchState.EMPTY, said, "colors", "BLACK");
        AiAnswer a = answer("{\"text\":\"These match everything you asked for.\",\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"},{\"styleNo\":\"MW26FWCT105\",\"why\":\"\"}]}", r);
        assertThat(a.products()).as("1,690,000원짜리와 싫다고 한 상품이 그대로 보임").extracting(p -> p.styleNo()).doesNotContain("MW26FWCT101", "MW26FWCT105");
    }

    @Test
    @DisplayName("이어진 대화에서는 앞에서 받아들인 조건이 모델이 잊어도 남는다")
    void keptOnceAccepted() {
        SearchState s = SearchState.EMPTY.set(Kind.MAX_PRICE, List.of("300000"), true);
        assertThat(run(s, "show black ones", "colors", "BLACK").rows()).extracting(x -> x.get("styleNo")).doesNotContain("MW26FWCT101", "MW26FWCT102");
    }

    // ---- 사진: 읽은 생김새와 찾은 조건이 어긋남

    private static AiAnswer photo(String features, Rows r, String styleNo) {
        return AiAnswerReader.read("{\"text\":\"x\",\"products\":[{\"styleNo\":\"" + styleNo + "\",\"why\":\"\"}],\"imageFeatures\":" + features + "}", "", Map.of("r1", outcome(r)), new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, true, true));
    }

    @ParameterizedTest(name = "사진 {0}, 찾은 조건 {1}={2}")
    @DisplayName("HX-14 사진에서 읽었다는 유형·색과 다른 것으로 찾음: 화면이 '비슷한 상품'이라고 말하면 안 된다")
    @CsvSource({"HAT,categories,OUTER/COAT", "SNEAKERS,categories,OUTER/COAT"})
    void otherType(String type, String arg, String value) {
        AiAnswer a = photo("{\"type\":\"" + type + "\",\"color\":\"BLACK\"}", run(SearchState.EMPTY, "", arg, value), "MW26FWCT101");
        assertThat(a.products().isEmpty() || !a.text().contains("similar")).as(a.text() + " / 읽은 유형 " + a.imageFeatures().type() + ", 찾은 분류 " + value).isTrue();
    }

    @Test
    @DisplayName("HX-14 사진에서 빨강을 읽었다고 하고 검정으로 찾음: 까닭에 색을 말하지 않지만, 어긋났다는 말도 없으면 안 된다")
    void otherColor() {
        AiAnswer a = photo("{\"type\":\"COAT\",\"color\":\"RED\"}", run(SearchState.EMPTY, "", "colors", "BLACK"), "MW26FWCT101");
        assertThat(a.products()).allSatisfy(p -> assertThat(p.why()).isEmpty());
        assertThat(a.products().isEmpty() || !a.text().contains("similar")).as(a.text()).isTrue();
    }

    @Test
    @DisplayName("사진: 찾은 결과에 없는 상품, 건수, 사람과 글씨(이름, 전화)를 답의 어느 칸에 넣어도 화면에 없다")
    void nothingFromThePhoto() {
        String leak = "Kim Minji 010-1234-5678";
        Rows r = run(SearchState.EMPTY, "", "colors", "BLACK");
        AiAnswer a = AiAnswerReader.read("{\"text\":\"" + leak + "\",\"checkPoints\":[\"" + leak + "\"],\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"" + leak + "\"},{\"styleNo\":\"MW26FWCT999\",\"why\":\"\"}],"
                + "\"tables\":[{\"ref\":\"r1\",\"title\":\"" + leak + "\",\"columns\":[\"styleNo\"],\"rows\":[0]}],\"sources\":[\"" + leak + "\"],\"choices\":{\"question\":\"" + leak + "\",\"options\":[{\"kind\":\"TEXT\",\"value\":\"" + leak + "\"},{\"kind\":\"COLOR\",\"value\":\"BLACK\"},{\"kind\":\"COLOR\",\"value\":\"NAVY\"}]},"
                + "\"imageFeatures\":{\"type\":\"COAT\",\"color\":\"" + leak + "\",\"fit\":\"" + leak + "\"}}", "", Map.of("r1", outcome(r)), new AiAnswerReader.Rules(List.of(), Map.of(), Map.of(), Map.of(), false, false, true, true));
        assertThat(JSON.writeValueAsString(a)).doesNotContain("Minji", "1234", "MW26FWCT999");
    }
}
