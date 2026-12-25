package com.shop.ai.agent;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiTool;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 코드를 한 곳씩 틀리게 바꿔도 기존 시험이 알아채지 못한 자리 (12번, 12-26). 도구가 아니라 검색 자체를 본다 */
class ProductSearchBoundaryTest {

    private static ProductCard card(long id, String no, int price, int day) {
        ProductCard p = new ProductCard();
        p.styleId = id;
        p.styleNo = p.styleNm = no;
        p.firstDisplayedAt = LocalDateTime.of(2026, 11, day, 0, 0);
        ProductCard.ColorChip c = new ProductCard.ColorChip();
        c.colorCd = c.colorDisplayNm = "BK";
        ProductCard.Size s = new ProductCard.Size();
        s.purchasable = true;
        s.sizeCd = "M";
        s.salePriceAmt = BigDecimal.valueOf(price);
        c.sizes.add(s);
        p.colors.add(c);
        return p;
    }

    private static final ProductCard CARD_SOLD = card(2, "HAT_10", 199_999, 10);

    /** 분류마다 신상품부터 주는 목록 */
    private static final Map<String, List<ProductCard>> SHELF = Map.of("HAT", List.of(card(1, "HAT_20", 200_000, 20), CARD_SOLD), "KNIT", List.of(card(3, "KNIT_25", 300_000, 25), card(4, "KNIT_15", 200_001, 15)));

    private static final ProductQueryService PRODUCTS = new ProductQueryService(null, null, null, null) {
        @Override public Page list(SalesChannel ch, String category, Gender g, Sort s, String cursor, int size) { return new Page(SHELF.get(category), null, null); }
        @Override public List<com.shop.product.domain.CategoryNode> categories(SalesChannel ch) { return List.of(); }
        @Override public Map<String, String> colorFamilies() { return Map.of("BK", "BLACK"); }
        @Override public List<SearchText> searchTexts(List<Long> ids) { return List.of(); }
    };
    private static final ProductSearch SEARCH = new ProductSearch(PRODUCTS);

    private static List<String> find(SearchState s) { return SEARCH.search(s, false, false, 20).hits().stream().map(ProductSearch.Hit::styleNo).toList(); }

    private static SearchState both() { return SearchState.EMPTY.set(Kind.CATEGORY, List.of("HAT", "KNIT"), true); }

    @Test
    @DisplayName("\"이상\"은 그 가격을 넣고, \"이하\"도 넣고, \"미만\"은 뺀다")
    void priceBoundaries() {
        assertThat(find(both().set(Kind.MIN_PRICE, List.of("200000"), true))).containsExactlyInAnyOrder("HAT_20", "KNIT_25", "KNIT_15");
        assertThat(find(both().set(Kind.MAX_PRICE, List.of("200000"), true))).containsExactlyInAnyOrder("HAT_20", "HAT_10");
        assertThat(find(both().set(Kind.PRICE_BELOW, List.of("200000"), true))).containsExactly("HAT_10");
    }

    @Test
    @DisplayName("분류가 여럿이면 분류의 차례가 아니라 합쳐서 신상품부터다")
    void categoriesAreMixedByDate() { assertThat(find(both())).containsExactly("KNIT_25", "HAT_20", "KNIT_15", "HAT_10"); }

    @Test
    @DisplayName("더 보기는 이미 보여 준 상품을 빼고, 더 보기가 아니면 뒤에 남긴다")
    void more() {
        SearchState seen = both().show(List.of("KNIT_25", "HAT_20"));
        assertThat(SEARCH.search(seen, true, false, 20).hits().stream().map(ProductSearch.Hit::styleNo)).containsExactly("KNIT_15", "HAT_10");
        assertThat(find(seen)).containsExactly("KNIT_15", "HAT_10", "KNIT_25", "HAT_20");
    }

    @Test
    @DisplayName("도구에 온 '더 보기'가 검색까지 전해진다: 이미 보여 준 상품은 다시 나오지 않는다")
    void moreThroughTool() {
        var find = new FindTools(PRODUCTS, SEARCH).find();
        var seen = both().show(List.of("KNIT_25", "HAT_20"));
        assertThat(find.query().run(new AiTool.Call(null, Map.of("more", "Y"), null, null, new AiTool.Talk("show me more", seen))).rows()).extracting(r -> r.get("styleNo")).containsExactly("KNIT_15", "HAT_10");
        assertThat(find.query().run(new AiTool.Call(null, Map.of(), null, null, new AiTool.Talk("hats or knits", seen))).rows()).hasSize(4);
    }

    @Test
    @DisplayName("품절 상품은 고객이 달라고 했고 도구에도 왔을 때만 따로 준다")
    void soldOutThroughTool() {
        var none = both().set(Kind.PRICE_BELOW, List.of("200000"), true);
        CARD_SOLD.colors.getFirst().sizes.getFirst().purchasable = false;
        try {
            var find = new FindTools(PRODUCTS, SEARCH).find();
            assertThat(find.query().run(new AiTool.Call(null, Map.of("soldOut", "Y"), null, null, new AiTool.Talk("show sold out ones too", none))).rows()).extracting(r -> r.get("styleNo")).containsExactly("HAT_10");
            assertThat(find.query().run(new AiTool.Call(null, Map.of(), null, null, new AiTool.Talk("show sold out ones too", none))).rows()).isEmpty();
            assertThat(find.query().run(new AiTool.Call(null, Map.of("soldOut", "Y"), null, null, new AiTool.Talk("hats or knits", none))).rows()).isEmpty();
        } finally {
            CARD_SOLD.colors.getFirst().sizes.getFirst().purchasable = true;
        }
    }
}
