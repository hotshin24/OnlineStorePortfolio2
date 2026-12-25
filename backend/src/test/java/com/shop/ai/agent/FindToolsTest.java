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
        return AiAnswerReader.read(json, "wool coat under 2,000,000", evidence, RULES);
    }

    private static SearchState run2(SearchState s) { return s.remove(Kind.MATERIAL, null); }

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
        Rows kept = run(s, "show me nicer ones", "maxPrice", 1_000_000);
        assertThat(kept.conditions()).containsEntry("MAX_PRICE", "300000");
        assertThat(kept.summary()).containsEntry("notApplied", List.of("MAX_PRICE=1000000"));
        assertThat(answer("{\"text\":\"Ok.\"}", kept).choices().options()).extracting(SearchAnswer.Button::label, SearchAnswer.Button::count).containsExactly(org.assertj.core.groups.Tuple.tuple("Up to ₩1,000,000", 5));
        for (String said : List.of("up to 1,000,000 is fine", "100만 원까지 괜찮아요", "up to 1m won", "₩1000k")) assertThat(run(s, said, "maxPrice", 1_000_000).conditions()).as(said).containsEntry("MAX_PRICE", "1000000");
        assertThat(run(s, "under 200,000 won", "priceBelow", 200_000).conditions()).containsEntry("PRICE_BELOW", "200000").doesNotContainKey("MAX_PRICE");
        assertThatThrownBy(() -> run(SearchState.EMPTY, "", "maxPrice", 1, "priceBelow", 2)).isInstanceOf(AiTool.BadArgument.class);
    }

    @Test
    @DisplayName("D28, D31: 모델의 인자만으로는 필수 조건이 바뀌지 않는다. 종류마다 바꾸거나 넓히거나 좁히거나 선호로 낮추려 하면 그대로 두고 알린다")
    void modelCannotLoosen() {
        SearchState all = SearchState.EMPTY.set(Kind.CATEGORY, List.of("OUTER"), true).set(Kind.GENDER, List.of("MALE"), true).set(Kind.COLOR, List.of("BLACK"), true).set(Kind.SIZE, List.of("M"), true)
                .set(Kind.MATERIAL, List.of("COTTON"), true).set(Kind.MIN_PRICE, List.of("190000"), true).set(Kind.MAX_PRICE, List.of("300000"), true).exclude(List.of("MW26FWCT105"));
        Map<String, Object> before = run(all, "").conditions();
        for (Object[] bad : new Object[][]{{"categories", "ACC/HAT"}, {"categories", "OUTER,ACC/HAT"}, {"gender", "FEMALE"}, {"colors", "NAVY"}, {"colors", "BLACK,NAVY"}, {"colors", "NAVY", "prefer", "COLOR"}, {"colors", "BLACK", "prefer", "COLOR"}, {"sizes", "L"}, {"sizes", "M,L"},
                {"materials", "WOOL"}, {"materials", "WOOL,COTTON", "prefer", "MATERIAL"}, {"minPrice", 0}, {"minPrice", 100_000, "prefer", "MIN_PRICE"}, {"minPrice", 300_001}, {"maxPrice", 300_001}, {"priceBelow", 500_000}, {"maxPrice", 100_000}, {"maxPrice", 250_000}, {"minPrice", 200_000}, {"categories", "OUTER/COAT"}}) {
            Rows r = run(all, "show me something nicer", bad);
            assertThat(r.conditions()).as(List.of(bad).toString()).isEqualTo(before);
            assertThat(r.rows()).extracting(m -> m.get("styleNo")).as("뺀 상품").doesNotContain("MW26FWCT105");
            assertThat(r.summary().containsKey("notApplied")).as(List.of(bad).toString()).isEqualTo(!List.of(bad).equals(List.of("colors", "BLACK", "prefer", "COLOR")));
        }
        assertThat(run(SearchState.EMPTY, "something for winter", "materials", "WOOL").conditions()).as("모델이 짐작한 조건은 필수가 아니다").containsEntry("MATERIAL (preferred)", "WOOL");
        assertThat(run(SearchState.EMPTY, "wool coat", "materials", "WOOL", "prefer", "MATERIAL").conditions()).as("되도록이라고 하지 않았으면 필수").containsEntry("MATERIAL", "WOOL");
        assertThat(run(SearchState.EMPTY, "wool if possible", "materials", "WOOL", "prefer", "MATERIAL").conditions()).containsEntry("MATERIAL (preferred)", "WOOL");
    }

    @Test
    @DisplayName("고객이 새 값을 직접 말했으면 필수도 바뀐다. 부정한 말, 퍼센트, 사이즈 숫자는 말한 것이 아니다")
    void shopperChanges() {
        SearchState s = SearchState.EMPTY.set(Kind.MATERIAL, List.of("WOOL"), true).set(Kind.COLOR, List.of("BLACK"), true).set(Kind.SIZE, List.of("M"), true).set(Kind.GENDER, List.of("MALE"), true).set(Kind.MIN_PRICE, List.of("200000"), true).set(Kind.CATEGORY, List.of("TOP"), true);
        for (Object[] t : new Object[][]{{"cotton is fine too", "materials", "WOOL,COTTON", "MATERIAL"}, {"면도 괜찮아요", "materials", "WOOL,COTTON", "MATERIAL"}, {"make it navy instead", "colors", "NAVY", "COLOR"}, {"검정 말고 네이비로", "colors", "NAVY", "COLOR"},
                {"large please", "sizes", "L", "SIZE"}, {"it's for my girlfriend", "gender", "FEMALE", "GENDER"}, {"show me outerwear", "categories", "OUTER", "CATEGORY"}})
            assertThat(run(s, (String) t[0], t[1], t[2]).conditions()).as((String) t[0]).containsEntry((String) t[3], t[2]);
        assertThat(run(s, "from 150,000 won", "minPrice", 150_000).conditions()).containsEntry("MIN_PRICE", "150000");
        for (Object[] t : new Object[][]{{"not navy", "colors", "NAVY", "COLOR=NAVY"}, {"네이비 말고요", "colors", "NAVY", "COLOR=NAVY"}, {"without cotton or silk", "materials", "SILK", "MATERIAL=SILK"}, {"100% real please", "minPrice", 100, "MIN_PRICE=100"}, {"I'm not sure", "sizes", "L", "SIZE=L"},
                {"I hate navy", "colors", "NAVY", "COLOR=NAVY"}, {"goes with navy pants", "colors", "NAVY", "COLOR=NAVY"}, {"검정이나 네이비 말고요", "colors", "NAVY", "COLOR=NAVY"}, {"large is too big", "sizes", "L", "SIZE=L"}, {"a gift from my girlfriend", "gender", "FEMALE", "GENDER=FEMALE"},
                {"up to 150,000 won", "minPrice", 150_000, "MIN_PRICE=150000"}, {"for a wine party", "colors", "RED", "COLOR=RED"}, {"a U.S. brand?", "sizes", "S", "SIZE=S"}})
            assertThat(run(s, (String) t[0], t[1], t[2]).summary()).as((String) t[0]).containsEntry("notApplied", List.of(t[3]));
    }

    @Test
    @DisplayName("D35: 짐작한 예산은 넣지 않고 단추로 묻는다. 맞는 상품이 없는 값도 0개라고 보인다")
    void guessedBudgetAndZero() {
        Rows r = run(SearchState.EMPTY, "something nice", "maxPrice", 200_000);
        assertThat(r.conditions()).doesNotContainKey("MAX_PRICE");
        assertThat(answer("{\"text\":\"Ok.\"}", r).choices().options()).extracting(SearchAnswer.Button::label, SearchAnswer.Button::count).containsExactly(org.assertj.core.groups.Tuple.tuple("Up to ₩200,000", 2));
        assertThat(run(SearchState.EMPTY, "오십만 원까지요", "maxPrice", 500_000).conditions()).as("금액 이야기는 있는데 읽지 못함").containsEntry("MAX_PRICE", "500000");
        for (String said : List.of("something cheap", "I paid 900,000 won last year", "free shipping over 50,000 won?")) assertThat(run(SearchState.EMPTY, said, "maxPrice", 100_000).conditions()).as(said).doesNotContainKey("MAX_PRICE");
        assertThat(run(SearchState.EMPTY, "원피스 보여 주세요", "maxPrice", 200_000).conditions()).as("원피스는 금액이 아니다").doesNotContainKey("MAX_PRICE");
        Rows silk = run(SearchState.EMPTY.set(Kind.MATERIAL, List.of("WOOL"), true), "anything in silk?", "materials", "SILK");
        assertThat(answer("{\"text\":\"Ok.\"}", silk).choices().options()).extracting(SearchAnswer.Button::label, SearchAnswer.Button::count).containsExactly(org.assertj.core.groups.Tuple.tuple("Silk", 0));
        SearchState navy = SearchState.EMPTY.set(Kind.COLOR, List.of("NAVY"), true).set(Kind.MAX_PRICE, List.of("300000"), true);
        assertThat(run(navy, "what about black", "colors", "BLACK").conditions()).containsEntry("COLOR", "BLACK");
        for (String said : List.of("no more than 500,000 won", "50만 원 이하면 돼요", "50만원까지 볼게요")) assertThat(run(navy, said, "maxPrice", 500_000).conditions()).as(said).containsEntry("MAX_PRICE", "500000");
    }

    private static SearchState after(Rows r) { return ((SearchAnswer.Turn) r.state()).result().state(); }

    @Test
    @DisplayName("STB-159: 모델이 조건을 빠뜨리거나 바꿔도 고객이 말한 것으로 찾는다. 조건 밖 상품은 없다")
    void saidWins() {
        for (Object[] given : new Object[][]{{}, {"colors", "NAVY"}, {"categories", "ACC/HAT"}, {"maxPrice", 3_000_000}, {"minPrice", 250_000}, {"colors", "BLACK,NAVY"}, {"materials", "WOOL"}, {"prefer", "COLOR,MATERIAL"}, {"sizes", "L"}, {"colors", "BLACK", "maxPrice", 250_000}}) {
            Rows r = run(SearchState.EMPTY, "a black cotton coat in M, up to 250,000 won", given);
            assertThat(r.conditions()).as(List.of(given).toString()).containsEntry("COLOR", "BLACK").containsEntry("MAX_PRICE", "250000").containsEntry("MATERIAL", "COTTON").containsEntry("SIZE", "M").containsEntry("CATEGORY", "OUTER/COAT").doesNotContainKey("MIN_PRICE");
            assertThat(r.rows()).as(List.of(given).toString()).extracting(m -> m.get("styleNo")).containsExactly("MW26FWCT104", "MW26FWCT105", "MW26FWCT106");
        }
        assertThat(after(run(SearchState.EMPTY, "black coat, not MW26FWCT105")).excluded()).containsExactly("MW26FWCT105");
        assertThat(run(SearchState.EMPTY, "not a black coat", "colors", "BLACK").conditions()).as("싫다는 색으로 찾지 않는다").doesNotContainKeys("COLOR", "COLOR (preferred)");
        assertThat(run(SearchState.EMPTY, "men's black coat").conditions()).as("성별도 빠뜨리지 못한다").containsEntry("GENDER", "MALE");
        assertThat(run(SearchState.EMPTY, "men's black coat", "gender", "FEMALE").conditions()).containsEntry("GENDER", "MALE");
        assertThat(run(SearchState.EMPTY, "black coats on sale only").conditions()).containsEntry("ON_SALE", "Y");
        for (Object[] t : new Object[][]{{"남자친구 선물인데 제 옷", "gender", "MALE", "GENDER"}, {"여성용 말고", "gender", "FEMALE", "GENDER"}, {"세일 아니어도 돼요", "onSale", "Y", "ON_SALE"}}) assertThat(run(SearchState.EMPTY, (String) t[0], t[1], t[2]).conditions()).as((String) t[0]).doesNotContainKeys((String) t[3], t[3] + " (preferred)");
        assertThat(run(SearchState.EMPTY, "예산은 상관없어요", "maxPrice", 300_000).conditions()).doesNotContainKey("MAX_PRICE");
        assertThat(run(SearchState.EMPTY, "30만 원짜리 말고요", "maxPrice", 300_000).conditions()).doesNotContainKey("MAX_PRICE");
    }

    @Test
    @DisplayName("가격 조건만 뺀 수: 색과 종류는 그대로 두고 센다. 가격 조건이 없으면 없다")
    void withoutPrice() {
        int coats = answer("{\"text\":\"Ok.\"}", run(SearchState.EMPTY, "black coat")).search().totalCount();
        for (String said : List.of("black coat under 250,000 won", "black coat up to 250,000 won", "black coat between 200,000 and 250,000 won", "black coat at least 5,000,000 won")) {
            SearchAnswer.Search s = answer("{\"text\":\"Ok.\"}", run(SearchState.EMPTY, said)).search();
            assertThat(s.withoutPriceCount()).as(said).isEqualTo(coats).isGreaterThan(s.totalCount());
        }
        assertThat(answer("{\"text\":\"Ok.\"}", run(SearchState.EMPTY, "black coat")).search().withoutPriceCount()).isNull();
    }

    @Test
    @DisplayName("무대 문장: 모델이 무엇을 빠뜨리거나 잘못 넣어도 고객의 미만으로 찾고, 말하지 않은 성별과 하한은 쓰지 않는다 (HX-21)")
    void stage() {
        for (String said : List.of("Like this, but under ₩250,000.", "But under ₩250,000.", "like this but under 250k", "  like   this ,but  under   250,000   won ", "Like this, but in black - under ₩250k", "Something like this in black under 250000 won", "  like this   but in black ,under 250,000won  "))
            for (Object[] given : new Object[][]{{}, {"maxPrice", 250_000}, {"priceBelow", 250_000}, {"minPrice", 250_000}, {"maxPrice", 2_500_000}, {"gender", "FEMALE"}, {"gender", "MALE", "priceBelow", 250_000}, {"minPrice", 100_000, "priceBelow", 250_000}, {"categories", "OUTER/COAT", "gender", "FEMALE", "maxPrice", 250_000}}) {
                Rows r = run(SearchState.EMPTY, said, given);
                assertThat(r.conditions()).as(said + List.of(given)).containsEntry("PRICE_BELOW", "250000").doesNotContainKeys("MAX_PRICE", "MIN_PRICE", "MIN_PRICE (preferred)", "GENDER", "GENDER (preferred)");
                if (said.contains("black")) assertThat(r.conditions()).as(said).containsEntry("COLOR", "BLACK");
                assertThat(r.totalCnt()).as(said + List.of(given)).isEqualTo(run(SearchState.EMPTY, said, "priceBelow", 250_000).totalCnt());
            }
        assertThat(run(SearchState.EMPTY, "up to 250,000 won", "priceBelow", 250_000).conditions()).as("반대쪽").containsEntry("MAX_PRICE", "250000").doesNotContainKey("PRICE_BELOW");
        assertThat(run(SearchState.EMPTY, "a coat for my dad", "gender", "MALE").conditions()).containsEntry("GENDER", "MALE");
        for (String said : List.of("Don't show me coats over 250,000 won", "no coats over 250,000 won")) assertThat(run(SearchState.EMPTY, said, "categories", "OUTER/COAT").conditions()).as(said).containsEntry("CATEGORY", "OUTER/COAT").containsEntry("MAX_PRICE", "250000");
        for (String said : List.of("I'm tired of black", "black isn't my thing", "not a fan of black", "검정은 질렸어요", "검정만 아니면 돼요", "nothing in black please")) assertThat(run(SearchState.EMPTY, said, "colors", "BLACK").conditions()).as(said).doesNotContainKeys("COLOR", "COLOR (preferred)");
    }

    @Test
    @DisplayName("조건철회-1 A: 앞에서 뺀 종류를 모델이 다음 말에서 다시 넣어도 되살아나지 않고, 고객이 다시 말하면 들어간다")
    void staysRemoved() {
        SearchState s = SearchState.EMPTY.set(Kind.MAX_PRICE, List.of("250000"), true).set(Kind.COLOR, List.of("BLACK"), true);
        SearchState next = ProductSearchConversation.saved(saved(answer("{\"text\":\"Ok.\"}", run(s, "가격이랑 색은 상관없어요"))));
        assertThat(next.conditions()).isEmpty();
        assertThat(run(next, "show me more", "colors", "BLACK", "maxPrice", 250_000).conditions()).containsOnlyKeys("sort");
        SearchState wool = SearchState.EMPTY.set(Kind.MATERIAL, List.of("WOOL"), true);
        SearchState off = ProductSearchConversation.saved(saved(answer("{\"text\":\"Ok.\"}", run(wool, "울 빼고 면으로 보여주세요"))));
        assertThat(off.values(Kind.MATERIAL)).containsExactly("COTTON");
        assertThat(run(run2(off), "show me more", "materials", "WOOL").conditions()).as("싫다고 한 값은 되살아나지 않는다").doesNotContainKeys("MATERIAL", "MATERIAL (preferred)");
        for (String said : List.of("forget everything I said", "처음부터 다시 할게요")) assertThat(answer("{\"text\":\"Ok.\"}", run(s, said)).choices().options()).as(said).hasSize(2);
        assertThat(answer("{\"text\":\"Ok.\"}", run(SearchState.EMPTY, "a men's coat and a women's hat", "gender", "MALE")).choices().options()).as("남녀를 함께 말하면 묻는다").extracting(SearchAnswer.Button::label).contains("Men", "Women");
        SearchState worn = SearchState.EMPTY.set(Kind.GENDER, List.of("MALE"), true).set(Kind.ON_SALE, List.of("Y"), true).set(Kind.MATERIAL, List.of("WOOL"), true);
        for (String said : List.of("성별은 상관없어요", "남녀 상관없이 보여주세요")) assertThat(run(worn, said).conditions()).as(said).doesNotContainKey("GENDER").containsKeys("ON_SALE", "MATERIAL");
        for (String said : List.of("정가도 괜찮아요", "세일 아닌 것도 괜찮아요", "it doesn't have to be on sale")) assertThat(run(worn, said).conditions()).as(said).doesNotContainKey("ON_SALE").containsKeys("GENDER", "MATERIAL");
        assertThat(run(worn, "remove the wool requirement").conditions()).doesNotContainKey("MATERIAL").containsKeys("GENDER", "ON_SALE");
        assertThat(run(worn, "여성용으로 바꿔 주세요").conditions()).containsEntry("GENDER", "FEMALE");
        assertThat(run(next, "black please", "colors", "BLACK").conditions()).containsEntry("COLOR", "BLACK");
        assertThat(run(next, "up to 200,000 won").conditions()).containsEntry("MAX_PRICE", "200000");
        assertThat(run(s, "drop the budget and make it navy").conditions()).containsEntry("COLOR", "NAVY").doesNotContainKey("MAX_PRICE");
    }

    @Test
    @DisplayName("STB-159: 빼 달라고 한 값의 금액과 지난 이야기의 세일은 모델이 넣어도 쓰지 않는다")
    void notAsked() {
        for (String said : List.of("30만 원짜리 상품은 빼 주세요", "no 300,000 won items please", "not the 300,000 won one", "I don't want the 300,000 won one", "anything but the ₩300,000 one", "other than the 300,000 won one, show me something", "not the 300,000 won coat", "except the one that costs 300,000 won")) for (String arg : List.of("maxPrice", "priceBelow", "minPrice"))
            assertThat(run(SearchState.EMPTY, said, arg, 300_000).conditions()).as(said + arg).doesNotContainKeys("MAX_PRICE", "PRICE_BELOW", "MIN_PRICE");
        assertThat(run(SearchState.EMPTY, "세일 때 산 니트는 있어요. 코트요", "onSale", "Y").conditions()).doesNotContainKeys("ON_SALE", "ON_SALE (preferred)");
    }

    @Test
    @DisplayName("HX-26: 되도록이라는 말보다 먼저 말한 것은 필수, 뒤에 말한 것은 선호")
    void preferably() {
        for (Object[] given : new Object[][]{{}, {"materials", "COTTON", "prefer", "MATERIAL"}}) assertThat(run(SearchState.EMPTY, "a cotton polo, preferably black", given).conditions()).as(List.of(given).toString()).containsEntry("MATERIAL", "COTTON").containsEntry("COLOR (preferred)", "BLACK");
        assertThat(run(SearchState.EMPTY, "preferably cotton. something nice").conditions()).doesNotContainKey("MATERIAL");
    }

    @Test
    @DisplayName("HX-25: 붙여 쓴 소재도 필수다. 모델이 빠뜨리거나 넣거나 같다")
    void joined() {
        for (String said : List.of("검정색 울코트 찾아 줘", "검은색울코트 찾아 줘")) for (Object[] given : new Object[][]{{}, {"materials", "WOOL"}, {"materials", "WOOL", "colors", "BLACK"}, {"materials", "COTTON"}})
            assertThat(run(SearchState.EMPTY, said, given).conditions()).as(said + List.of(given)).containsEntry("MATERIAL", "WOOL").containsEntry("COLOR", "BLACK");
        assertThat(run(SearchState.EMPTY, "겨울코트 찾아 줘").conditions()).doesNotContainKey("MATERIAL");
    }

    @Test
    @DisplayName("STB-159: 뜻이 갈리면 넣지 않고 단추로 묻고, 거르지 못하는 말은 답에 적는다")
    void askedOrTold() {
        Rows r = run(SearchState.EMPTY, "30만 원짜리 오버핏 코트");
        assertThat(r.conditions()).doesNotContainKey("MAX_PRICE");
        assertThat(r.conditions()).containsEntry("cannotFilterBy", "Fit");
        AiAnswer a = answer("{\"text\":\"Ok.\"}", r);
        assertThat(a.choices().options()).extracting(SearchAnswer.Button::label, SearchAnswer.Button::count).containsExactly(org.assertj.core.groups.Tuple.tuple("Up to ₩300,000", 4));
        assertThat(a.search().notApplied()).containsExactly("Fit");
        assertThat(ProductSearchConversation.saved(saved(a))).as("저장했다 다시 읽어도 같은 조건").isEqualTo(a.search().state());
    }

    @Test
    @DisplayName("STB-159: 이어진 대화에서도 새로 말한 조건을 모델이 빠뜨리지 못하고, 앞의 조건은 남는다")
    void saidLater() {
        SearchState s = SearchState.EMPTY.set(Kind.MAX_PRICE, List.of("300000"), true).set(Kind.COLOR, List.of("NAVY"), true);
        assertThat(run(s, "검정 말고... 아니, 검정으로 보여 주세요").conditions()).as("부정이 섞이면 바꾸지 않고 묻는다").containsEntry("COLOR", "NAVY");
        assertThat(run(s, "블랙으로 보여 주세요").conditions()).containsEntry("COLOR", "BLACK").containsEntry("MAX_PRICE", "300000");
        assertThat(run(s, "up to 200,000 won please").conditions()).containsEntry("COLOR", "NAVY").containsEntry("MAX_PRICE", "200000");
        assertThat(run(s, "black is fine too").conditions()).containsEntry("COLOR", "NAVY,BLACK");
        assertThat(run(s, "", "more", "Y").conditions()).containsEntry("COLOR", "NAVY").containsEntry("MAX_PRICE", "300000");
    }

    @Test
    @DisplayName("조건철회-1 A: 또렷이 빼 달라고 한 조건만 바로 빼고 무엇을 뺐는지 답에 적는다. 모델이 알아듣지 못해도 된다")
    void removes() {
        SearchState s = SearchState.EMPTY.set(Kind.MAX_PRICE, List.of("250000"), true).set(Kind.COLOR, List.of("BLACK"), true).set(Kind.SIZE, List.of("M"), true);
        for (Object[] t : new Object[][]{{"가격은 상관없어요", "MAX_PRICE"}, {"price doesn't matter anymore", "MAX_PRICE"}, {"forget the budget", "MAX_PRICE"}, {"예산 조건 빼고 다시 찾아 주세요", "MAX_PRICE"}, {"사이즈 조건은 빼 주세요", "SIZE"}, {"size doesn't matter", "SIZE"}, {"can you remove the size filter?", "SIZE"}, {"사이즈 필터 좀 빼 줄래요?", "SIZE"}, {"색은 아무거나 괜찮아요", "COLOR"}, {"any color is fine", "COLOR"}, {"검정 아니어도 돼요", "COLOR"}, {"it doesn't have to be black", "COLOR"}, {"size no longer matters", "SIZE"}, {"forget what I said about the price", "MAX_PRICE"}, {"검정 조건은 빼 주세요", "COLOR"}, {"drop the black filter", "COLOR"}, {"25만 원 제한 빼 주세요", "MAX_PRICE"}, {"drop the 250,000 limit", "MAX_PRICE"}, {"색깔 필터 꺼 주세요", "COLOR"}, {"take the price limit off", "MAX_PRICE"}, {"사이즈 제한 없이 찾아 주세요", "SIZE"}, {"가격은 안 따질게요", "MAX_PRICE"}})
            for (Rows r : List.of(run(s, (String) t[0]), run(s, (String) t[0], "sort", "NEW"), run(s, (String) t[0], "colors", "BLACK", "maxPrice", 250_000, "sizes", "M"))) {
                SearchAnswer.Search a = answer("{\"text\":\"Ok.\"}", r).search();
                assertThat(a.removed()).as((String) t[0]).extracting(x -> x.kind().name()).containsExactly((String) t[1]);
                assertThat(a.conditions()).as((String) t[0]).extracting(x -> x.kind().name()).containsExactlyInAnyOrderElementsOf(java.util.stream.Stream.of("MAX_PRICE", "COLOR", "SIZE").filter(k -> !k.equals(t[1])).toList());
            }
        assertThat(answer("{\"text\":\"Ok.\"}", run(s, "가격이랑 상관없이... 사이즈는 상관없고 색도 상관없어요")).search().removed()).extracting(x -> x.kind().name()).contains("SIZE", "COLOR");
        SearchState two = SearchState.EMPTY.set(Kind.COLOR, List.of("BLACK", "NAVY"), true);
        assertThat(run(two, "검정 아니어도 돼요").conditions()).as("그 값만").containsEntry("COLOR", "NAVY");
    }

    @Test
    @DisplayName("조건철회-1 A: 남의 말, 부정문, 물음, 모델의 인자만으로는 빼지 않는다. 뜻이 갈리면 묻고, 새 값을 함께 말하면 그 값으로 바꾼다")
    void keeps() {
        SearchState s = SearchState.EMPTY.set(Kind.MAX_PRICE, List.of("250000"), true).set(Kind.COLOR, List.of("BLACK"), true).set(Kind.SIZE, List.of("M"), true);
        for (String said : List.of("친구가 가격은 상관없대", "my friend says price doesn't matter", "가격 조건을 빼면 몇 개야?", "how many are there if I drop the budget?", "가격 조건은 빼지 마세요", "don't remove the size filter", "사이즈 빼고는 마음에 들어요", "조건 하나 빼 줘", "검정은 빼 주세요", "show me nicer ones", "남편은 사이즈 상관없다고 했어요")) {
            Rows r = run(s, said, "askToRemove", "COLOR,SIZE,MAX_PRICE");
            assertThat(r.conditions()).as(said).containsEntry("COLOR", "BLACK").containsEntry("MAX_PRICE", "250000").containsEntry("SIZE", "M").doesNotContainKey("removedByShopper");
        }
        for (String said : List.of("가격 조건을 빼면 몇 개야?", "how many are there if I drop the budget?")) assertThat(answer("{\"text\":\"Ok.\"}", run(s, said)).choices().options()).as(said).extracting(SearchAnswer.Button::label).containsExactly("Any price");
        assertThat(answer("{\"text\":\"Ok.\"}", run(s, "검정은 빼 주세요")).choices().options()).extracting(SearchAnswer.Button::label).containsExactly("Any color");
        assertThat(answer("{\"text\":\"Ok.\"}", run(s, "조건 하나 빼 줘")).choices().options()).hasSize(3);
        for (String said : List.of("친구가 가격은 상관없대", "가격 조건은 빼지 마세요", "show me more")) assertThat(answer("{\"text\":\"Ok.\"}", run(s, said)).choices()).as(said).isNull();
        for (String said : List.of("검정 빼고 네이비로 보여주세요", "forget black, make it navy", "색은 상관없... 아니 네이비로")) assertThat(run(s, said).conditions()).as(said).containsEntry("COLOR", "NAVY");
        assertThat(run(s, "forget the budget, up to 5,000,000 won now").conditions()).containsEntry("MAX_PRICE", "5000000");
        assertThat(answer("{\"text\":\"Ok.\"}", run(s, "300,000 won is fine now")).choices().options()).as("예산을 올리는 말인지 확실하지 않으면 묻는다").extracting(SearchAnswer.Button::label).containsExactly("Up to ₩300,000");
        assertThat(run(SearchState.EMPTY, "코트요, 30만 원짜리 말고", "maxPrice", 300_000).conditions()).doesNotContainKey("MAX_PRICE");
    }

    @Test
    @DisplayName("사진조건-1 A: 조건의 출처는 서버가 정한다. 글이 사진보다 먼저고, 글에 없는 종류와 색만 사진에서 온다")
    void sources() {
        java.util.function.Function<SearchState, Map<Kind, SearchState.Source>> of = s -> s.conditions().stream().collect(java.util.stream.Collectors.toMap(SearchState.Condition::kind, SearchState.Condition::source, (a, b) -> a));
        Rows r = run(SearchState.EMPTY, "Like this, but in black and under ₩300,000.", "categories", "OUTER/COAT", "colors", "NAVY");   // 사진에서 남색 코트를 읽었다
        assertThat(r.conditions()).containsEntry("COLOR", "BLACK").containsEntry("PRICE_BELOW", "300000").containsEntry("CATEGORY (preferred)", "OUTER/COAT");
        assertThat(of.apply(after(r))).isEqualTo(Map.of(Kind.COLOR, SearchState.Source.MESSAGE, Kind.PRICE_BELOW, SearchState.Source.MESSAGE, Kind.CATEGORY, SearchState.Source.SUGGESTED));
        tools.jackson.databind.node.ObjectNode a = (tools.jackson.databind.node.ObjectNode) saved(answer("{\"text\":\"Hi\"}", r));
        assertThat(of.apply(ProductSearchConversation.saved(a))).as("사진이 없으면 모델의 짐작").containsEntry(Kind.CATEGORY, SearchState.Source.SUGGESTED);
        a.putObject("imageFeatures").put("type", "COAT");
        assertThat(of.apply(ProductSearchConversation.saved(a))).isEqualTo(Map.of(Kind.COLOR, SearchState.Source.MESSAGE, Kind.PRICE_BELOW, SearchState.Source.MESSAGE, Kind.CATEGORY, SearchState.Source.PHOTO));
        assertThat(ProductSearchConversation.apply(SearchState.EMPTY, "SET", "COLOR", "BLACK").conditions().getFirst().source()).isEqualTo(SearchState.Source.CHOICE);
    }

    @Test
    @DisplayName("HX-30: 출처를 적기 전에 저장한 답은 출처를 모른다고 둔다. 고객이 골랐다고 짐작하지 않는다")
    void oldAnswerHasNoSource() {
        AiAnswer now = answer("{\"text\":\"Ok.\"}", run(SearchState.EMPTY, "Like this, but in black and under ₩300,000.", "categories", "OUTER/COAT"));
        tools.jackson.databind.node.ObjectNode old = (tools.jackson.databind.node.ObjectNode) saved(now);
        old.path("search").path("conditions").forEach(c -> ((tools.jackson.databind.node.ObjectNode) c).remove("source"));
        SearchState s = ProductSearchConversation.saved(old);
        assertThat(s.conditions()).hasSize(3).allSatisfy(c -> assertThat(c.source()).isNull());
        old.putObject("imageFeatures").put("type", "COAT");
        assertThat(ProductSearchConversation.saved(old).conditions()).as("사진이 있던 옛 답도 짐작하지 않는다").allSatisfy(c -> assertThat(c.source()).isNull());
        assertThat(ProductSearchConversation.apply(s, "SET", "COLOR", "NAVY").conditions()).as("그 뒤에 누른 것만 고객이 고른 것이다")
                .filteredOn(c -> c.source() != null).extracting(SearchState.Condition::kind, SearchState.Condition::source).containsExactly(org.assertj.core.groups.Tuple.tuple(Kind.COLOR, SearchState.Source.CHOICE));
        assertThat(after(run(s, "make it navy")).conditions()).as("이어서 말한 것만 글에서 온 것이다")
                .filteredOn(c -> c.source() != null).extracting(SearchState.Condition::kind, SearchState.Condition::source).containsExactly(org.assertj.core.groups.Tuple.tuple(Kind.COLOR, SearchState.Source.MESSAGE));
    }

    @Test
    @DisplayName("대분류를 바꿔 달라고 하면 사이즈를 비우고 알린다. 모델이 짐작한 분류로는 필수 사이즈가 사라지지 않는다")
    void sizeAndCategory() {
        SearchState s = SearchState.EMPTY.set(Kind.CATEGORY, List.of("TOP"), true).set(Kind.SIZE, List.of("M"), true);
        assertThat(run(s, "show me outerwear instead", "categories", "OUTER").summary()).containsEntry("dropped", List.of("SIZE=M"));
        SearchState soft = SearchState.EMPTY.set(Kind.SIZE, List.of("M"), true).set(Kind.CATEGORY, List.of("TOP"), false);
        assertThat(run(soft, "something nicer", "categories", "OUTER")).satisfies(r -> { assertThat(r.conditions()).containsEntry("SIZE", "M"); assertThat(r.summary()).containsEntry("notApplied", List.of("CATEGORY=OUTER")); });
    }

    @Test
    @DisplayName("같은 실행에서 다시 찾아도 고객이 이번 말에서 한 조건은 남고, 모델이 짐작한 조건만 버릴 수 있다")
    void secondCallInOneRun() {
        AiTool.Talk talk = new AiTool.Talk("a wool coat", SearchState.EMPTY);
        java.util.function.Function<Map<String, Object>, Map<String, Object>> call = a -> FIND.query().run(new AiTool.Call(null, a, null, null, talk)).conditions();
        assertThat(call.apply(Map.of("materials", "WOOL", "colors", "NAVY"))).containsEntry("COLOR (preferred)", "NAVY");
        assertThat(call.apply(Map.of())).containsEntry("MATERIAL", "WOOL").doesNotContainKeys("COLOR", "COLOR (preferred)");
        assertThat(call.apply(Map.of("materials", "COTTON"))).containsEntry("MATERIAL", "WOOL");
    }

    @Test
    @DisplayName("품절은 고객이 말했을 때만, 제외는 보인 상품이나 품번으로 말한 상품만. 뺀 상품은 품번으로 다시 찾으면 풀린다")
    void soldOutAndExclude() {
        SearchState s = SearchState.EMPTY.show(List.of("MW26FWCT101")).exclude(List.of("MW26FWCT102"));
        java.util.function.Function<Rows, SearchState> after = r -> ((SearchAnswer.Turn) r.state()).result().state();
        assertThat(after.apply(run(s, "not this one", "exclude", "MW26FWCT101,MW26FWCT104")).excluded()).containsExactly("MW26FWCT102", "MW26FWCT101");
        assertThat(after.apply(run(s, "nice, more please", "exclude", "MW26FWCT101")).excluded()).as("싫다고 하지 않았다").containsExactly("MW26FWCT102");
        assertThat(after.apply(run(s, "show MW26FWCT102 again")).excluded()).isEmpty();
        assertThat(after.apply(run(s, "not MW26FWCT102")).excluded()).containsExactly("MW26FWCT102");
        assertThat(new com.shop.ai.search.Said("show sold out ones too", List::of).soldOut()).isTrue();
        assertThat(new com.shop.ai.search.Said("품절된 건 보여주지 마세요", List::of).soldOut()).isFalse();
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
        Rows none = run(SearchState.EMPTY, "wool up to 300,000 won", "materials", "WOOL", "maxPrice", 300_000);   // "under"면 미만으로 바뀐다 (stage)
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
    @DisplayName("필수 조건을 뺄지 뜻이 갈리면 풀지 않고 건수와 단추로 묻는다. 모델의 질문은 우리 값인 단추가 둘 이상일 때만")
    void askToRemove() {
        SearchState s = SearchState.EMPTY.set(Kind.COLOR, List.of("BLACK"), true);
        Rows r = run(s, "what if I drop the color?", "askToRemove", "COLOR");   // 또렷이 빼 달라는 말은 removes()가 본다 (조건철회-1 A)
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

    /** 이 시험의 조회는 DB를 읽지 않는다 */
    private static final org.springframework.transaction.PlatformTransactionManager NO_TX = new org.springframework.transaction.PlatformTransactionManager() {
        @Override public org.springframework.transaction.TransactionStatus getTransaction(org.springframework.transaction.TransactionDefinition d) { return new org.springframework.transaction.support.SimpleTransactionStatus(); }
        @Override public void commit(org.springframework.transaction.TransactionStatus s) {}
        @Override public void rollback(org.springframework.transaction.TransactionStatus s) {}
    };

    @Test
    @DisplayName("성별, 사이즈, 예산은 도구 기록에 남지 않고, 조회와 대화 상태에는 그대로 쓰인다 (AI-126)")
    void shopperValuesAreNotKept() throws Exception {
        var l = new com.shop.ai.engine.AiEngineLimits.Lane(4, 4);
        var limits = new com.shop.ai.engine.AiEngineLimits(l, l, 4, 4, java.time.Duration.ofSeconds(1), java.time.Duration.ofSeconds(5), java.time.Duration.ofSeconds(5), false);
        var gate = new com.shop.ai.tool.AiToolGate(new com.shop.ai.engine.AiCallPermits(limits, NO_TX), null, s -> true, java.time.Clock.systemDefaultZone());
        var me = new com.shop.ai.tool.AiSubject.Member(1, 1);
        Map<String, Object> asked = Map.of("gender", "FEMALE", "sizes", "M", "minPrice", 100_000, "maxPrice", 987_654, "colors", "BLACK");
        Outcome o;
        try (var ignored = com.shop.common.actor.ActorContext.open(me.actor())) {
            o = gate.call(me, Map.of("find_products", FIND), "find_products", asked, new AiTool.Talk("black coat for women in size M from ₩100,000 up to ₩987,654", SearchState.EMPTY));
        }
        assertThat(o.ok()).isTrue();
        assertThat(o.args()).isEqualTo(Map.of("colors", "BLACK"));
        try (var ignored = com.shop.common.actor.ActorContext.open(me.actor())) {
            Outcome wrong = gate.call(me, Map.of("find_products", FIND), "find_products", Map.of("categories", "FEMALE"), new AiTool.Talk("for women", SearchState.EMPTY));
            assertThat(wrong.ok()).as("분류 자리에 쓴 성별").isFalse();
            assertThat(wrong.args()).isNull();
        }
        SearchState after = ((SearchAnswer.Turn) o.state()).result().state();
        assertThat(after.values(Kind.GENDER)).containsExactly("FEMALE");
        assertThat(after.values(Kind.SIZE)).containsExactly("M");
        assertThat(after.values(Kind.MAX_PRICE)).containsExactly("987654");
    }

    @Test
    @DisplayName("답의 표가 고른 줄에서도 회원의 사이즈를 알려 주는 칸은 근거로 남기지 않는다. 관리자 재고의 사이즈는 남긴다 (AI-126)")
    void sizeIsNotEvidence() {
        String raw = "{\"text\":\"x\",\"tables\":[{\"ref\":\"r1\",\"columns\":[\"styleNo\",\"size\",\"measurements\"],\"rows\":[0]}]}";
        for (String tool : List.of("compare_products", "stock_search")) {
            Outcome o = new Outcome(tool, null, Map.of(), null, null, null, LocalDateTime.of(2026, 12, 24, 21, 0), List.of(AiTool.row("styleNo", "MW26FWCT101", "size", "XS", "measurements", "Chest 51.5 cm")), Map.of(), Map.of(), 1, false);
            String kept = AiAnswerReader.usedRows(raw, Map.of("r1", o)).toString();
            assertThat(kept).contains("MW26FWCT101");
            assertThat(kept.contains("XS")).as(tool).isEqualTo(tool.equals("stock_search"));
            assertThat(kept.contains("51.5")).as(tool).isEqualTo(tool.equals("stock_search"));
        }
        Rows found = run(SearchState.EMPTY, "coat in size M", "sizes", "M");   // 찾은 줄의 사이즈는 고객이 말한 것만 담긴다
        assertThat(found.rows().getFirst().get("sizesInStock").toString()).contains("M");
        assertThat(AiAnswerReader.usedRows(raw.replace("measurements", "sizesInStock"), Map.of("r1", outcome(found))).toString()).contains("styleNo").doesNotContain("sizesInStock");
    }
}
