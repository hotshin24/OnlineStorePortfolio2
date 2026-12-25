package com.shop.ai.search;

import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Option;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Sort;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 상품 찾기의 조건, 건수, 완화 (AI-103~AI-110). DB 없이 */
class ProductSearchTest {

    /** 컬러 (코드, 가격, "사이즈" 살 수 있음 / "-사이즈" 품절) */
    private static ProductCard card(long id, String no, Object... colors) {
        ProductCard p = new ProductCard();
        p.styleId = id;
        p.styleNo = p.styleNm = no;
        p.firstDisplayedAt = java.time.LocalDateTime.of(2026, 11, 30, 0, 0).minusDays(id);
        for (int i = 0; i < colors.length; i += 3) {
            ProductCard.ColorChip c = new ProductCard.ColorChip();
            c.colorCd = c.colorDisplayNm = (String) colors[i];
            for (String z : ((String) colors[i + 2]).split(" ")) {
                ProductCard.Size s = new ProductCard.Size();
                s.purchasable = !z.startsWith("-");
                s.sizeCd = z.replace("-", "");
                s.salePriceAmt = BigDecimal.valueOf((Integer) colors[i + 1]);
                c.sizes.add(s);
            }
            p.colors.add(c);
        }
        return p;
    }

    private static final Map<Long, String> MATERIALS = Map.of(1L, "Main: 90% Wool | 10% Cashmere; Lining: 100% Cupro", 2L, "Main: 100% Cotton; Lining: 100% Wool", 3L, "100% Lambswool");

    private static ProductSearch over(List<ProductCard> cards) { return over(cards, null); }

    private static ProductSearch over(List<ProductCard> cards, HitOrder order) {
        return new ProductSearch(new ProductQueryService(null, null, null, null) {
            @Override public Page list(SalesChannel ch, String category, Gender g, Sort s, String cursor, int size) {
                if (g != null) return new Page(List.of(), null, 0);   // 모두 공용인 분류
                int from = cursor == null ? 0 : Integer.parseInt(cursor), to = Math.min(cards.size(), from + size);
                return new Page(cards.subList(from, to), to < cards.size() ? "" + to : null, null);
            }
            @Override public List<com.shop.product.domain.CategoryNode> categories(SalesChannel ch) { return List.of(); }
            @Override public Map<String, String> colorFamilies() { return Map.of("BK", "BLACK", "WH", "WHITE", "NV", "NAVY"); }
            @Override public List<SearchText> searchTexts(List<Long> ids) { return ids.stream().filter(i -> i != 5).map(i -> new SearchText(i, MATERIALS.get(i), "about " + i)).toList(); }
        }, order);
    }

    private static final ProductSearch SEARCH = over(List.of(card(1, "COAT0001", "BK", 300_000, "M -L", "WH", 280_000, "L"), card(2, "COAT0002", "BK", 150_000, "M"),
            card(3, "KNIT0003", "NV", 90_000, "S"), card(4, "SOLD0004", "BK", 80_000, "-M"), card(5, "NOTE0005", "WH", 70_000, "S")));

    private static SearchState with(Object... kindValueMust) {
        SearchState s = SearchState.EMPTY;
        for (int i = 0; i < kindValueMust.length; i += 3) s = s.set((Kind) kindValueMust[i], List.of((String) kindValueMust[i + 1]), (Boolean) kindValueMust[i + 2]);
        return s;
    }

    private static Result run(SearchState s) { return SEARCH.search(s, false, false, 20); }

    private static List<String> nos(List<Hit> hits) { return hits.stream().map(Hit::styleNo).toList(); }

    @Test
    @DisplayName("살 수 있는 상품만: 품절은 수만 알리고, 달라고 할 때만 따로 준다. 품절된 사이즈의 값은 가격 조건에 쓰지 않는다")
    void buyableOnly() {
        assertThat(nos(run(SearchState.EMPTY).hits())).containsExactly("COAT0001", "COAT0002", "KNIT0003", "NOTE0005");
        assertThat(run(SearchState.EMPTY)).satisfies(r -> { assertThat(r.total()).isEqualTo(4); assertThat(r.soldOut()).isEqualTo(1); assertThat(r.soldOutHits()).isEmpty(); });
        assertThat(nos(SEARCH.search(SearchState.EMPTY, false, true, 20).soldOutHits())).containsExactly("SOLD0004");
        assertThat(nos(run(with(Kind.COLOR, "BLACK", true, Kind.SIZE, "L", true)).hits())).as("검은색 L은 품절, 흰색 L만 있음").isEmpty();
        assertThat(run(with(Kind.COLOR, "WHITE", true)).hits().getFirst()).satisfies(h -> { assertThat(h.price()).isEqualByComparingTo("280000"); assertThat(h.colorCd()).isEqualTo("WH"); });
    }

    @Test
    @DisplayName("소재: 겉감이 앞이고, 안감에만 있으면 뒤에 두고 표시한다. 밑창만이면 빠지고 Lambswool은 울이다. 소재 글이 없는 상품도 오류가 아니다")
    void material() {
        assertThat(run(with(Kind.MATERIAL, "WOOL", true)).hits()).extracting(Hit::styleNo, Hit::liningOnly)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("COAT0001", false), org.assertj.core.groups.Tuple.tuple("KNIT0003", false), org.assertj.core.groups.Tuple.tuple("COAT0002", true));
        assertThat(run(with(Kind.MATERIAL, "CUPRO", true)).hits()).singleElement().satisfies(h -> assertThat(h.liningOnly()).isTrue());
        assertThat(Materials.find("Main: 100% Polyester; Padding: 100% Down Feathers", "DOWN")).isEqualTo(Materials.Where.SHELL);
        assertThat(Materials.find("Outsole: 100% Calf Leather; Outer: 100% Silk; Lining: 100% Silk", "LEATHER")).isNull();
        assertThat(Materials.find("Main: 64% Cotton | 36% Silk; Contrast 1: 65% Acetate", "SILK")).isEqualTo(Materials.Where.SHELL);
        assertThat(Materials.find("Main: 95% Cotton | 5% Elastane", "ELASTANE")).isEqualTo(Materials.Where.SHELL);
        assertThat(Materials.supported("A sturdy canvas tote", "100% Cotton")).as("고를 수 없는 소재도 자료에 없으면 지어낸 것").isFalse();
        assertThat(Materials.supported("A sturdy canvas tote", "Canvas tote in cotton")).isTrue();
        assertThat(Materials.supported("Soft stretch from spandex", "95% Cotton | 5% Elastane")).isTrue();
    }

    @Test
    @DisplayName("선호 조건만 뒤에서부터 풀고 필수와 예산은 풀지 않는다. 예산은 선호로 적어도 필수가 된다")
    void relaxOnlyPreferred() {
        Result r = run(with(Kind.COLOR, "NAVY", true, Kind.MATERIAL, "COTTON", false, Kind.SIZE, "M", false));
        assertThat(nos(r.hits())).containsExactly("KNIT0003");
        assertThat(r.relaxed()).extracting(c -> c.kind().name()).containsExactly("SIZE", "MATERIAL");
        assertThat(r.state().conditions()).extracting(c -> c.kind().name()).containsExactly("COLOR");
        assertThat(run(with(Kind.COLOR, "BLACK", true, Kind.MATERIAL, "WOOL", false)).relaxed()).as("맞는 것이 하나라도 있으면 풀지 않는다").isEmpty();
        SearchState budget = with(Kind.MAX_PRICE, "50000", false);
        assertThat(budget.conditions().getFirst().must()).isTrue();
        assertThat(run(budget).hits()).isEmpty();
    }

    @Test
    @DisplayName("필수 때문에 0건이면 조건마다 바꾸면 몇 개인지 세어 주고, 상태는 고객이 말한 그대로 둔다")
    void optionsWhenNone() {
        SearchState s = with(Kind.MATERIAL, "CASHMERE", true, Kind.COLOR, "BLACK", true, Kind.PRICE_BELOW, "200000", true, Kind.SIZE, "S", false);
        Result r = run(s);
        assertThat(r.total()).isZero();
        assertThat(r.relaxed()).isEmpty();
        assertThat(r.state()).isEqualTo(s);
        SearchState noSize = s.remove(Kind.SIZE, null);
        assertThat(run(noSize).options()).containsExactly(new Option("SET", Kind.MAX_PRICE, "300000", 1), new Option("REMOVE", Kind.MATERIAL, null, 1));
        assertThat(run(noSize.set(Kind.MAX_PRICE, List.of("300000"), true)).total()).as("단추의 건수와 누른 결과가 같다").isEqualTo(1);
    }

    @Test
    @DisplayName("성별을 고르면 공용 상품이 빠져 0건일 때: 몰래 풀지 않고 성별을 뺀 건수를 단추로 준다")
    void unisex() {
        Result r = run(with(Kind.GENDER, "MALE", true, Kind.COLOR, "BLACK", true));
        assertThat(r.hits()).isEmpty();
        assertThat(r.options()).containsExactly(new Option("REMOVE", Kind.GENDER, null, 2));
    }

    @Test
    @DisplayName("더 보기에서만 본 상품을 빼고, 정렬은 본 상품도 차례대로. 뺀 상품은 전체에서도 빠진다")
    void moreSortExclude() {
        SearchState s = SearchState.EMPTY.show(List.of("NOTE0005", "COAT0001"));
        assertThat(SEARCH.search(s, true, false, 4)).satisfies(r -> {
            assertThat(nos(r.hits())).containsExactly("COAT0002", "KNIT0003");
            assertThat(r.total()).isEqualTo(4);
            assertThat(r.remaining()).isEqualTo(2);
            assertThat(r.remainingAfter(List.of("COAT0002"))).isEqualTo(1);
        });
        assertThat(nos(run(s.sort(Sort.PRICE_ASC)).hits())).containsExactly("NOTE0005", "KNIT0003", "COAT0002", "COAT0001");
        assertThat(nos(run(s).hits())).as("말에 맞는 순서면 안 본 상품이 앞").containsExactly("COAT0002", "KNIT0003", "COAT0001", "NOTE0005");
        assertThat(run(s.exclude(List.of("COAT0002")))).satisfies(r -> { assertThat(r.total()).isEqualTo(3); assertThat(nos(r.hits())).doesNotContain("COAT0002"); });
        assertThat(SEARCH.search(SearchState.EMPTY.show(List.of("COAT0001", "COAT0002", "KNIT0003", "NOTE0005")), true, false, 4)).satisfies(r -> { assertThat(r.hits()).isEmpty(); assertThat(r.total()).isEqualTo(4); });
    }

    @Test
    @DisplayName("전체 건수는 후보 20개와 다르고, 500개가 넘어도 끝까지 읽는다(AI-124). 마지막 선에 걸리면 정확하지 않다고 알린다")
    void totalIsNotCandidates() {
        List<ProductCard> many = new ArrayList<>();
        for (int i = 1; i <= 130; i++) many.add(card(i + 100, "MANY%04d".formatted(i), "BK", 1_000 + i, "M"));
        assertThat(over(many).search(SearchState.EMPTY, false, false, ProductSearch.CANDIDATES)).satisfies(r -> { assertThat(r.total()).isEqualTo(130); assertThat(r.hits()).hasSize(20); assertThat(r.exact()).isTrue(); });
        for (int i = 131; i <= 650; i++) many.add(card(i + 100, "MANY%04d".formatted(i), "BK", 1_000 + i, "M"));
        many.add(card(9_999, "LAST0001", "WH", 500, "M"));
        assertThat(over(many).search(SearchState.EMPTY, false, false, 20)).satisfies(r -> { assertThat(r.total()).isEqualTo(651); assertThat(r.exact()).isTrue(); });
        assertThat(nos(over(many).search(SearchState.EMPTY.set(Kind.COLOR, List.of("WHITE"), true), false, false, 20).hits())).as("651번째 상품").containsExactly("LAST0001");
        assertThat(nos(over(many).search(SearchState.EMPTY.sort(Sort.PRICE_ASC), false, false, 1).hits())).containsExactly("LAST0001");
        for (int i = 651; i <= ProductSearch.MAX_CARDS + 100; i++) many.add(card(i + 100_000, "MANY%05d".formatted(i), "BK", 1_000 + i, "M"));
        assertThat(over(many).search(SearchState.EMPTY, false, false, 20).exact()).isFalse();
    }

    @Test
    @DisplayName("상황 말은 차례만 바꾼다: 상품의 수, 건수, 품절은 그대로. 정렬을 골랐거나 말이 없거나 점수를 못 구하면 지금 차례 (STB-131)")
    void ranked() {
        List<ProductCard> cards = List.of(card(1, "COAT0001", "BK", 300_000, "M"), card(2, "COAT0002", "BK", 150_000, "M"), card(3, "COAT0003", "BK", 200_000, "M"), card(4, "COAT0004", "BK", 100_000, "-M"));
        HitOrder third = (w, d) -> d.stream().mapToDouble(x -> x.styleNo().equals("COAT0003") ? 2 : 0).toArray();
        ProductSearch on = over(cards, third), off = over(cards);
        SearchState wish = SearchState.EMPTY.wish("job interview");
        Result r = on.search(wish, false, false, 20), now = off.search(wish, false, false, 20);
        assertThat(r.hits()).extracting(Hit::styleNo).containsExactly("COAT0003", "COAT0001", "COAT0002");
        assertThat(now.hits()).extracting(Hit::styleNo).containsExactly("COAT0001", "COAT0002", "COAT0003");
        assertThat(r.hits()).containsExactlyInAnyOrderElementsOf(now.hits());
        assertThat(List.of(r.total(), r.remaining(), r.soldOut())).isEqualTo(List.of(now.total(), now.remaining(), now.soldOut()));
        assertThat(on.search(wish.show(List.of("COAT0003")), true, false, 20).hits()).as("더 보기").extracting(Hit::styleNo).containsExactly("COAT0001", "COAT0002");
        assertThat(on.search(SearchState.EMPTY, false, false, 20)).isEqualTo(off.search(SearchState.EMPTY, false, false, 20));
        assertThat(on.search(wish.sort(Sort.PRICE_ASC), false, false, 20).hits().getFirst().styleNo()).isEqualTo("COAT0002");
        for (HitOrder bad : List.<HitOrder>of((w, d) -> { throw new IllegalStateException(); }, (w, d) -> new double[1])) assertThat(over(cards, bad).search(wish, false, false, 20)).isEqualTo(now);
    }
}
