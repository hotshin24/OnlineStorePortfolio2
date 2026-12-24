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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 상품 찾기: 도구 → 답 검사 → 저장 → 다음 질문의 상태 (AI-103~AI-111). 모델과 DB 없이 */
class FindToolsTest {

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
            return List.of(n);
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

    private static Outcome outcome(Rows r) { return new Outcome("find_products", null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 24, 21, 0), r.rows(), r.summary(), r.conditions(), r.totalCnt(), false, r.state()); }

    private static AiAnswer answer(String json, Rows... searches) {
        Map<String, Outcome> evidence = new LinkedHashMap<>();
        for (Rows r : searches) evidence.put("r" + (evidence.size() + 1), outcome(r));
        return AiAnswerReader.read(json, "wool coat under 2,000,000", evidence, RULES);
    }

    private static JsonNode saved(AiAnswer a) { return JSON.readTree(JSON.writeValueAsString(a)); }

    @Test
    @DisplayName("말하지 않은 조건은 이어지고, 이미 필수인 조건은 모델이 선호로 낮추지 못한다")
    void carriesConditions() {
        SearchState s = SearchState.EMPTY.set(Kind.COLOR, List.of("BLACK"), true).set(Kind.MAX_PRICE, List.of("300000"), true);
        Rows r = run(s, "in cotton", "materials", "COTTON");
        assertThat(r.conditions()).containsEntry("COLOR", "BLACK").containsEntry("MAX_PRICE", "300000").containsEntry("MATERIAL", "COTTON");
        assertThat(r.rows()).hasSize(4);
        assertThat(run(s, "", "colors", "BLACK", "prefer", "COLOR").conditions()).as("선호로 낮추지 못함").containsEntry("COLOR", "BLACK");
        assertThat(FIND.params()).extracting(AiTool.Param::name).as("필수를 지우는 인자는 없다").doesNotContain("remove", "reset", "relax");
    }

    @Test
    @DisplayName("예산은 고객이 말한 값으로만 올린다: 말하지 않은 금액이면 받지 않고, 낮추는 것은 된다")
    void budget() {
        SearchState s = SearchState.EMPTY.set(Kind.MAX_PRICE, List.of("300000"), true);
        assertThatThrownBy(() -> run(s, "show me nicer ones", "maxPrice", 1_000_000)).isInstanceOf(AiTool.BadArgument.class);
        for (String said : List.of("up to 1,000,000 is fine", "100만 원까지 괜찮아요", "up to 1m won", "₩1000k")) assertThat(run(s, said, "maxPrice", 1_000_000).conditions()).as(said).containsEntry("MAX_PRICE", "1000000");
        assertThat(run(s, "cheaper", "priceBelow", 200_000).conditions()).containsEntry("PRICE_BELOW", "200000").doesNotContainKey("MAX_PRICE");
        assertThatThrownBy(() -> run(SearchState.EMPTY, "", "maxPrice", 1, "priceBelow", 2)).isInstanceOf(AiTool.BadArgument.class);
    }

    @Test
    @DisplayName("답: 마지막 조건으로 찾은 상품만 4개까지, 까닭은 그 상품의 소재와 숫자만. 전체 건수와 후보 수를 나눈다")
    void answerKeepsOnlyFound() {
        Rows wide = run(SearchState.EMPTY, ""), wool = run(SearchState.EMPTY, "", "materials", "WOOL");
        AiAnswer a = answer("""
                {"text":"2 wool coats.","products":[{"styleNo":"MW26FWCT101","why":"100% wool, belted"},{"styleNo":"MW26FWCT103","why":"cotton"},{"styleNo":"MW26FWCT102","why":"Soft cashmere"}]}""", wide, wool);
        assertThat(a.products()).extracting(AiAnswer.Product::styleNo, AiAnswer.Product::why).containsExactly(org.assertj.core.groups.Tuple.tuple("MW26FWCT101", "100% wool, belted"), org.assertj.core.groups.Tuple.tuple("MW26FWCT102", ""));
        assertThat(a.search()).satisfies(s -> { assertThat(s.totalCount()).isEqualTo(2); assertThat(s.remainingCount()).isZero(); assertThat(s.candidateCount()).isEqualTo(2); assertThat(s.last()).containsExactly("MW26FWCT101", "MW26FWCT102"); });
        String all = "{\"text\":\"Here\",\"products\":[" + String.join(",", CARDS.stream().map(p -> "{\"styleNo\":\"" + p.styleNo + "\",\"why\":\"\"}").toList()) + "]}";
        assertThat(answer(all, wide)).satisfies(x -> { assertThat(x.products()).hasSize(4); assertThat(x.search().totalCount()).isEqualTo(6); assertThat(x.search().remainingCount()).isEqualTo(2); });
        assertThat(answer("{\"text\":\"These are cashmere coats.\",\"products\":[{\"styleNo\":\"MW26FWCT101\",\"why\":\"\"}]}", wide).text()).as("자료에 없는 소재를 말한 글은 뺀다").doesNotContain("cashmere");
        assertThat(answer("{\"text\":\"169만 원짜리 울 코트입니다.\"}", wide)).as("만 단위도 같은 금액").isNotNull();
        assertThat(answer("{\"text\":\"170만 원입니다.\"}", wide)).isNull();
    }

    @Test
    @DisplayName("0건이면 서버가 만든 단추만 나가고, 누르면 그 조건이 바뀐다. 조건이 바뀐 뒤의 단추와 모르는 값은 거절")
    void buttons() {
        Rows none = run(SearchState.EMPTY, "", "materials", "WOOL", "maxPrice", 300_000);
        AiAnswer a = answer("{\"text\":\"Nothing matches.\",\"choices\":{\"question\":\"Try silk?\",\"options\":[{\"kind\":\"MATERIAL\",\"value\":\"SILK\"},{\"kind\":\"MATERIAL\",\"value\":\"LINEN\"}]}}", none);
        assertThat(a.products()).isEmpty();
        assertThat(a.choices().options()).extracting(SearchAnswer.Button::label, SearchAnswer.Button::count).containsExactly(org.assertj.core.groups.Tuple.tuple("Up to ₩990,000", 1), org.assertj.core.groups.Tuple.tuple("Any material", 4));
        JsonNode saved = saved(a);
        SearchState s = ProductSearchConversation.saved(saved);
        assertThat(s.values(Kind.MATERIAL)).containsExactly("WOOL");
        SearchState up = ProductSearchConversation.choose(s, saved, saved.path("choices").path("options").get(0));
        assertThat(up.values(Kind.MAX_PRICE)).containsExactly("990000");
        assertThat(run(up, "").totalCnt()).as("단추의 건수와 같다").isEqualTo(1);
        assertThatThrownBy(() -> ProductSearchConversation.choose(up, saved, saved.path("choices").path("options").get(1))).isInstanceOf(com.shop.ai.run.AiConversationState.Refused.class);
        assertThatThrownBy(() -> ProductSearchConversation.apply(s, "SET", "COLOR", "검정")).isInstanceOf(com.shop.ai.run.AiConversationState.Refused.class);
        assertThatThrownBy(() -> ProductSearchConversation.apply(s, "DELETE", "COLOR", "BLACK")).isInstanceOf(com.shop.ai.run.AiConversationState.Refused.class);
    }

    @Test
    @DisplayName("필수 조건을 빼 달라고 하면 풀지 않고 건수와 단추로 묻는다. 모델의 질문은 우리 값인 단추가 둘 이상일 때만")
    void askToRemove() {
        SearchState s = SearchState.EMPTY.set(Kind.COLOR, List.of("BLACK"), true);
        Rows r = run(s, "any color is fine", "askToRemove", "COLOR");
        assertThat(r.conditions()).containsEntry("COLOR", "BLACK");
        assertThat(answer("{\"text\":\"Sure.\"}", r).choices().options()).singleElement().satisfies(b -> { assertThat(b.op()).isEqualTo("REMOVE"); assertThat(b.count()).isEqualTo(6); });
        Rows wide = run(SearchState.EMPTY, "");
        String ask = "{\"text\":\"Here you go.\",\"choices\":{\"question\":\"Who is it for?\",\"options\":[%s]}}";
        assertThat(answer(ask.formatted("{\"kind\":\"GENDER\",\"value\":\"MALE\"},{\"kind\":\"GENDER\",\"value\":\"FEMALE\"},{\"kind\":\"CATEGORY\",\"value\":\"JUMPSUIT\"},{\"kind\":\"TEXT\",\"value\":\"Under 77 won\"}"), wide).choices().options())
                .extracting(SearchAnswer.Button::label).containsExactly("Men", "Women");
        assertThat(answer(ask.formatted("{\"kind\":\"GENDER\",\"value\":\"MALE\"}"), wide).choices()).isNull();
    }

    @Test
    @DisplayName("새로 찾지 않은 답에도 조건과 뺀 상품이 이어지고 건수는 비운다. 이때 낸 단추도 이어진 조건에서 눌린다")
    void keep() {
        SearchState s = SearchState.EMPTY.set(Kind.COLOR, List.of("BLACK"), true).exclude(List.of("MW26FWCT105")).show(List.of("MW26FWCT101", "MW26FWCT103"));
        ProductSearchConversation talk = new ProductSearchConversation(null);
        AiAnswer plain = answer("{\"text\":\"It is wool.\",\"choices\":{\"question\":\"Who is it for?\",\"options\":[{\"kind\":\"GENDER\",\"value\":\"MALE\"},{\"kind\":\"GENDER\",\"value\":\"FEMALE\"}]}}");
        JsonNode saved = saved(talk.keep(s, plain));
        SearchState next = ProductSearchConversation.saved(saved);
        assertThat(next).isEqualTo(s);
        assertThat(saved.path("search").path("totalCount").isNull()).isTrue();
        assertThat(ProductSearchConversation.choose(next, saved, saved.path("choices").path("options").get(0)).values(Kind.GENDER)).containsExactly("MALE");
        AiAnswer found = answer("{\"text\":\"Hi\"}", run(SearchState.EMPTY, ""));
        assertThat(talk.keep(s, found)).as("찾은 답은 그대로").isSameAs(found);
    }
}
