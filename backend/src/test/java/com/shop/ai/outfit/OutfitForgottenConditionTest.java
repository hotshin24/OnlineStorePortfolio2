package com.shop.ai.outfit;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.tool.AiTool;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.CategoryNode;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** HX-23: 스타일리스트가 고객이 또렷이 말한 총액, 색, 소재를 모델이 빠뜨리거나 바꾸면 말없이 어긴다 (12번, 12-26). HX-13과 같은 종류인데 STB-159의 고침은 찾기 도구에만 있다 */
class OutfitForgottenConditionTest {

    /** 부위마다 검정 울(비쌈)과 흰 면(쌈)과 흰 면(아주 비쌈) */
    private static List<ProductCard> shelf(String category) {
        List<ProductCard> out = new ArrayList<>();
        Object[][] rows = {{"BK", 200_000}, {"WH", 100_000}, {"WH", 900_000}};
        for (int i = 0; i < rows.length; i++) {
            ProductCard p = new ProductCard();
            p.styleId = (long) (Math.abs(category.hashCode() % 1000) * 10 + i);
            p.styleNo = p.styleNm = ("MW26FW" + category.charAt(0) + category.charAt(1) + "10" + i).toUpperCase();
            ProductCard.ColorChip c = new ProductCard.ColorChip();
            c.colorCd = c.colorDisplayNm = (String) rows[i][0];
            ProductCard.Size s = new ProductCard.Size();
            s.purchasable = true;
            s.sizeCd = "M";
            s.salePriceAmt = BigDecimal.valueOf((Integer) rows[i][1]);
            c.sizes.add(s);
            p.colors.add(c);
            out.add(p);
        }
        return out;
    }

    private static final ProductQueryService PRODUCTS = new ProductQueryService(null, null, null, null) {
        @Override public Page list(SalesChannel ch, String category, Gender g, Sort s, String cursor, int size) { return new Page(shelf(category), null, null); }
        @Override public List<CategoryNode> categories(SalesChannel ch) { return List.of(); }
        @Override public Map<String, String> colorFamilies() { return Map.of("BK", "BLACK", "WH", "WHITE"); }
        @Override public List<SearchText> searchTexts(List<Long> ids) { return ids.stream().map(i -> new SearchText(i, i % 10 == 0 ? "100% Wool" : "100% Cotton", "plain")).toList(); }
        @Override public Set<String> setStyleNos() { return Set.of(); }
    };
    private static final AiTool SETS = new OutfitTools(PRODUCTS, new Outfits(PRODUCTS, new ProductSearch(PRODUCTS))).sets();

    static AiTool.Rows run(String said, Object... kv) {
        Map<String, Object> args = new LinkedHashMap<>(Map.of("gender", "MALE", "parts", "TOP,BOTTOM"));
        for (int i = 0; i < kv.length; i += 2) args.put((String) kv[i], kv[i + 1]);
        return SETS.query().run(new AiTool.Call(null, args, null, null, new AiTool.Talk(said, null)));
    }

    /** 나온 묶음의 합계 */
    @SuppressWarnings("unchecked")
    static List<Long> totals(AiTool.Rows r) { return ((List<String>) r.summary().getOrDefault("sets", List.of())).stream().map(x -> Long.valueOf(x.substring(x.lastIndexOf(' ') + 1))).toList(); }

    static List<Object> colors(AiTool.Rows r) { return r.rows().stream().map(m -> m.get("colors")).distinct().toList(); }

    @Test
    @DisplayName("바탕: 모델이 바르게 부르면 총액과 색을 지킨다")
    void rightCall() {
        assertThat(totals(run("A men's top and bottoms, up to 300,000 won", "maxTotal", 300_000))).isNotEmpty().allMatch(t -> t <= 300_000);
        assertThat(totals(run("A men's top and bottoms, under 300,000 won", "totalBelow", 300_000))).isNotEmpty().allMatch(t -> t < 300_000);
        assertThat(colors(run("men's black top and black bottoms", "want", "TOP:COLOR=BLACK,BOTTOM:COLOR=BLACK"))).hasSize(1);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-23: 말한 총액을 모델이 빠뜨리면, 넘는 묶음을 말없이 내지 않는다")
    @CsvSource(delimiter = '|', value = {"A men's top and bottoms, up to 300,000 won|300000", "A men's top and bottoms, under ₩300,000|299999", "남자 상의와 하의, 총 30만 원 이하로|300000", "남자 상의와 하의를 30만 원 미만으로 맞춰 줘|299999"})
    void budgetDropped(String said, long max) {
        assertThat(totals(run(said))).as("말한 총액 " + max).allMatch(t -> t <= max);
    }

    @ParameterizedTest(name = "{0} / {1}={2}")
    @DisplayName("HX-23: 말한 총액과 다른 총액을 모델이 넣으면 쓰지 않는다")
    @CsvSource(delimiter = '|', value = {"A men's top and bottoms, up to 300,000 won|maxTotal|3000000|300000", "A men's top and bottoms, under 300,000 won|maxTotal|300000|299999", "남자 상의와 하의, 총 30만 원 이하로|maxTotal|1000000|300000",
            "남자 상의와 하의를 30만 원 미만으로 맞춰 줘|maxTotal|300000|299999"})
    void budgetChanged(String said, String arg, int value, long max) {
        assertThat(totals(run(said, arg, value))).as("말한 총액 " + max).allMatch(t -> t <= max);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("HX-23: 말한 색을 모델이 빠뜨리면, 다른 색만으로 된 묶음을 말없이 내지 않는다")
    @CsvSource(delimiter = '|', value = {"An all-black men's outfit: a top and bottoms", "남자 상의와 하의, 모두 검정으로"})
    void colorDropped(String said) {
        assertThat(colors(run(said))).as("검정이 아닌 상품").allMatch(c -> c.toString().contains("BK"));
    }
}
