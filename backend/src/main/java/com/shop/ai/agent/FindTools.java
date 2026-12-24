package com.shop.ai.agent;

import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.BadArgument;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.CategoryNode;
import com.shop.product.domain.ProductCard;
import com.shop.product.domain.ProductCard.ColorChip;
import com.shop.product.domain.ProductCard.Size;
import com.shop.product.service.ProductQueryService;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/**
 * 고객 상품 찾기(#1)의 도구 (구현 명세 3-2). 상품 목록과 같은 서비스를 읽으므로 보이는 상품, 가격, 품절 판정이 화면과 같다.
 * 컬러, 사이즈, 가격은 같은 컬러 안에서 함께 맞아야 한다: 검은색은 L만 있고 M은 흰색뿐이면 "검은색 M"에 맞지 않는다.
 */
class FindTools {

    /** ponytail: 분류와 성별만 SQL로 거르고 나머지는 카드에서 고른다. 한 조건의 상품이 이 수를 넘으면 컬러·가격 조건을 SQL로 옮긴다 */
    private static final int MAX_CARDS = 500;
    private static final Set<String> FAMILIES = Set.of("BLACK", "WHITE", "GRAY", "BEIGE", "BROWN", "NAVY", "BLUE", "GREEN", "KHAKI", "RED", "PINK", "PURPLE", "YELLOW", "ORANGE", "MULTI");
    private static final int WON = 100_000_000;

    private final ProductQueryService products;

    FindTools(ProductQueryService products) { this.products = products; }

    /** 질문과 함께 줄 분류 목록: 지금 상품이 있는 것만 */
    String categories() {
        List<String> out = new ArrayList<>();
        products.categories(SalesChannel.PC).forEach(n -> walk(n, out));
        return "[Categories: " + String.join(", ", out) + "]";
    }

    private static void walk(CategoryNode n, List<String> out) {
        if (n.styleCnt == 0) return;
        out.add(n.pathKey + " " + n.name);
        n.children.forEach(c -> walk(c, out));
    }

    private record Filter(BigDecimal min, BigDecimal max, BigDecimal below, String family, String size, boolean inStock) {
        boolean price(BigDecimal p) {
            return p != null && (min == null || p.compareTo(min) >= 0) && (max == null || p.compareTo(max) <= 0) && (below == null || p.compareTo(below) < 0);
        }

        boolean hasPrice() { return min != null || max != null || below != null; }
    }

    AiTool find() {
        return new AiTool("find_products", "Search products on sale. Give only the filters the shopper asked for. category must be a key from [Categories]. \"under X\" is priceBelow, \"up to X\" is maxPrice; use one of them. "
                + "If nothing matches, one filter is dropped (size, then color, then price) and \"relaxed\" names it",
                List.of(Param.no("category", "Category key, e.g. TOP/KNIT", false, "[A-Z_]{2,30}(?:/[A-Z_]{2,30}){0,2}"), Param.code("gender", "MALE for men, FEMALE for women. Omit if not asked", false, Set.of("MALE", "FEMALE")),
                        Param.number("minPrice", "At least, in won", false, 0, WON), Param.number("maxPrice", "At most, in won (this price included)", false, 0, WON), Param.number("priceBelow", "Less than, in won (this price not included)", false, 1, WON),
                        Param.code("colorFamily", "Color", false, FAMILIES), Param.no("size", "Size code: XS to XXL, FREE, or shoes like S250", false, "[A-Z0-9]{1,10}"), Param.code("inStockOnly", "Y to skip sold-out sizes", false, Set.of("Y")),
                        Param.code("sort", "NEW (default) or PRICE_ASC (cheapest first)", false, Set.of("NEW", "PRICE_ASC")), Param.number("limit", "Rows, default 6", false, 1, 6)),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "price", "discountRt", "colors", "sizesInStock", "relaxed"), 6, this::run);
    }

    private static BigDecimal won(Call c, String name) { return c.args().get(name) instanceof Integer i ? BigDecimal.valueOf(i) : null; }

    private Rows run(Call c) {
        Filter f = new Filter(won(c, "minPrice"), won(c, "maxPrice"), won(c, "priceBelow"), c.code("colorFamily"), c.code("size"), c.code("inStockOnly") != null);
        if (f.max() != null && f.below() != null) throw new BadArgument("maxPrice와 priceBelow");
        BigDecimal top = f.max() != null ? f.max() : f.below();
        if (f.min() != null && top != null && f.min().compareTo(top) > 0) throw new BadArgument("minPrice");

        List<ProductCard> cards = new ArrayList<>();
        ProductQueryService.Gender gender = c.code("gender") == null ? null : ProductQueryService.Gender.valueOf(c.code("gender"));
        String cursor = null;
        do {
            ProductQueryService.Page p = products.list(SalesChannel.PC, c.code("category"), gender, ProductQueryService.Sort.NEW, cursor, 100);
            cards.addAll(p.items());
            cursor = p.nextCursor();
        } while (cursor != null && cards.size() < MAX_CARDS);

        Map<String, String> families = f.family() == null ? Map.of() : products.colorFamilies();
        boolean cheapest = "PRICE_ASC".equals(c.code("sort"));
        // 맞는 것이 없으면 조건 하나만 풀어 본다
        Map<String, Filter> tries = new LinkedHashMap<>();
        tries.put("", f);
        if (f.size() != null) tries.put("size", new Filter(f.min(), f.max(), f.below(), f.family(), null, f.inStock()));
        if (f.family() != null) tries.put("colorFamily", new Filter(f.min(), f.max(), f.below(), null, f.size(), f.inStock()));
        if (f.hasPrice()) tries.put("price", new Filter(null, null, null, f.family(), f.size(), f.inStock()));
        Map<String, Object> applied = new LinkedHashMap<>(c.args());
        applied.put("sort", cheapest ? "PRICE_ASC" : "NEW");
        for (Map.Entry<String, Filter> t : tries.entrySet()) {
            List<Map<String, Object>> rows = match(cards, t.getValue(), families, cheapest);
            if (rows.isEmpty()) continue;
            if (t.getKey().equals("price")) applied.keySet().removeAll(Set.of("minPrice", "maxPrice", "priceBelow"));
            else applied.remove(t.getKey());
            return new Rows(rows.stream().limit(c.number("limit", 6)).toList(), rows.size(), t.getKey().isEmpty() ? Map.of() : row("relaxed", t.getKey()), applied);
        }
        return new Rows(List.of(), 0, Map.of(), applied);
    }

    /** 조건에 맞는 컬러가 있는 상품. 가격은 맞은 컬러(사이즈를 골랐으면 그 사이즈) 가운데 가장 싼 값 */
    private static List<Map<String, Object>> match(List<ProductCard> cards, Filter f, Map<String, String> families, boolean cheapest) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ProductCard p : cards) {
            BigDecimal price = null;
            int discount = 0;
            Set<String> colors = new LinkedHashSet<>(), sizes = new LinkedHashSet<>();
            for (ColorChip ch : p.colors) {
                if (f.family() != null && !f.family().equals(families.get(ch.colorCd))) continue;
                BigDecimal at = ch.salePriceAmt == null ? p.salePriceAmt : ch.salePriceAmt;
                if (f.size() != null || f.inStock()) {
                    List<Size> hit = ch.sizes.stream().filter(z -> (f.size() == null || f.size().equals(z.sizeCd)) && (!f.inStock() || z.purchasable)).toList();
                    if (hit.isEmpty()) continue;
                    if (f.size() != null && hit.getFirst().salePriceAmt != null) at = hit.getFirst().salePriceAmt;
                }
                if (f.hasPrice() ? !f.price(at) : at == null) continue;
                price = price == null ? at : price.min(at);
                discount = Math.max(discount, ch.discountRt == null ? 0 : ch.discountRt);
                colors.add(ch.colorDisplayNm);
                ch.sizes.stream().filter(z -> z.purchasable).map(z -> z.sizeCd).forEach(sizes::add);
            }
            if (!colors.isEmpty()) out.add(row("styleNo", p.styleNo, "styleNm", p.styleNm, "price", price, "discountRt", discount, "colors", List.copyOf(colors), "sizesInStock", List.copyOf(sizes)));
        }
        if (cheapest) out.sort(Comparator.comparing(m -> (BigDecimal) m.get("price")));
        return out;
    }
}
