package com.shop.ai.agent;

import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FindToolsTest {

    /** 상품 1 = 컬러 (코드, 가격, "사이즈" 살 수 있음 / "-사이즈" 품절) */
    private static ProductCard card(String no, Object... colors) {
        ProductCard p = new ProductCard();
        p.styleNo = no;
        p.styleNm = no;
        for (int i = 0; i < colors.length; i += 3) {
            ProductCard.ColorChip c = new ProductCard.ColorChip();
            c.colorCd = c.colorDisplayNm = (String) colors[i];
            c.salePriceAmt = BigDecimal.valueOf((Integer) colors[i + 1]);
            for (String z : ((String) colors[i + 2]).split(" ")) {
                ProductCard.Size s = new ProductCard.Size();
                s.purchasable = !z.startsWith("-");
                s.sizeCd = z.replace("-", "");
                s.salePriceAmt = c.salePriceAmt;
                c.sizes.add(s);
            }
            p.colors.add(c);
        }
        return p;
    }

    private static final List<ProductCard> CARDS = List.of(card("A", "BK", 190_000, "-M L", "WH", 190_000, "M"), card("B", "BK", 150_000, "M"), card("C", "NV", 90_000, "S"));

    private static final AiTool FIND = new FindTools(new ProductQueryService(null, null, null, null) {
        @Override public Page list(SalesChannel ch, String category, Gender g, Sort s, String cursor, int size) { return new Page(CARDS, null, 3); }
        @Override public Map<String, String> colorFamilies() { return Map.of("BK", "BLACK", "WH", "WHITE", "NV", "NAVY"); }
    }).find();

    private static Rows run(Object... kv) {
        Map<String, Object> args = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) args.put((String) kv[i], kv[i + 1]);
        return FIND.query().run(new AiTool.Call(null, args, null));
    }

    private static List<Object> nos(Rows r) { return r.rows().stream().map(m -> m.get("styleNo")).toList(); }

    @Test
    @DisplayName("가격: maxPrice는 그 값까지, priceBelow는 미만. 둘을 함께 주거나 최저가가 더 크면 받지 않는다")
    void price() {
        assertThat(nos(run("maxPrice", 190_000))).containsExactly("A", "B", "C");
        assertThat(nos(run("priceBelow", 190_000))).containsExactly("B", "C");
        assertThat(nos(run("minPrice", 150_000, "sort", "PRICE_ASC"))).containsExactly("B", "A");
        assertThatThrownBy(() -> run("maxPrice", 1, "priceBelow", 2)).isInstanceOf(AiTool.BadArgument.class);
        assertThatThrownBy(() -> run("minPrice", 3, "maxPrice", 2)).isInstanceOf(AiTool.BadArgument.class);
    }

    @Test
    @DisplayName("컬러와 사이즈는 같은 컬러 안에서 함께 맞아야 한다: A는 흰색만 M이 남아 '검은색 M 재고'에 맞지 않는다")
    void sameColor() {
        Rows r = run("colorFamily", "BLACK", "size", "M", "inStockOnly", "Y");
        assertThat(nos(r)).containsExactly("B");
        assertThat(r.summary()).isEmpty();
        assertThat(nos(run("colorFamily", "BLACK", "size", "M"))).as("품절이어도 있는 사이즈").containsExactly("A", "B");
        assertThat(run("colorFamily", "BLACK").rows().getFirst()).containsEntry("colors", List.of("BK")).containsEntry("sizesInStock", List.of("L"));
    }

    @Test
    @DisplayName("0건이면 사이즈 → 컬러 → 가격 순으로 하나만 풀고, 적용한 조건에서 그것을 뺀다. 그래도 없으면 0건")
    void relax() {
        Rows size = run("colorFamily", "NAVY", "size", "XL");
        assertThat(nos(size)).containsExactly("C");
        assertThat(size.summary()).containsEntry("relaxed", "size");
        assertThat(size.conditions()).containsKey("colorFamily").doesNotContainKey("size");
        Rows color = run("colorFamily", "RED", "size", "S");
        assertThat(color.summary()).containsEntry("relaxed", "colorFamily");
        Rows price = run("priceBelow", 1_000);
        assertThat(price.summary()).containsEntry("relaxed", "price");
        assertThat(price.conditions()).doesNotContainKey("priceBelow");
        assertThat(run("colorFamily", "RED", "size", "XL", "priceBelow", 1_000)).satisfies(r -> { assertThat(r.rows()).isEmpty(); assertThat(r.summary()).isEmpty(); });
        assertThat(run("limit", 1)).satisfies(r -> { assertThat(r.rows()).hasSize(1); assertThat(r.totalCnt()).isEqualTo(3); });
    }
}
