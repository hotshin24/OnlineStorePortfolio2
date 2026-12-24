package com.shop.ai.agent;

import com.shop.ai.search.Amounts;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Sort;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.BadArgument;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.CategoryNode;
import com.shop.product.service.ProductQueryService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.shop.ai.tool.AiTool.row;

/**
 * 고객 상품 찾기(#1)의 도구 (AI-103~AI-110, 검토서 01의 5장). 모델은 이번 말에서 달라진 조건만 준다.
 * 말하지 않은 조건은 대화 상태에서 이어지고, 필수 조건을 지우는 인자는 없다.
 */
class FindTools {

    private static final int WON = 100_000_000;
    /** 품절을 따로 달라고 했을 때 주는 수 */
    private static final int SOLD_OUT = 4;
    private static final String FAMILY = "BLACK|WHITE|GRAY|BEIGE|BROWN|NAVY|BLUE|GREEN|KHAKI|RED|PINK|PURPLE|YELLOW|ORANGE|MULTI";
    private static final String FIBER = "COTTON|WOOL|CASHMERE|SILK|LINEN|MOHAIR|ALPACA|VISCOSE|POLYESTER|NYLON|ACRYLIC|CUPRO|LEATHER|SUEDE|DOWN";
    private static final String KINDS = "COLOR|SIZE|MATERIAL|ON_SALE|MIN_PRICE";

    private final ProductQueryService products;
    private final ProductSearch search;

    FindTools(ProductQueryService products, ProductSearch search) {
        this.products = products;
        this.search = search;
    }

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

    /** 쉼표로 1~max개 */
    private static String some(String one, int max) { return "(?:" + one + ")(?:,(?:" + one + ")){0," + (max - 1) + "}"; }

    private static final Map<String, Kind> LISTS = new LinkedHashMap<>();
    static {
        LISTS.put("categories", Kind.CATEGORY);
        LISTS.put("gender", Kind.GENDER);
        LISTS.put("colors", Kind.COLOR);
        LISTS.put("sizes", Kind.SIZE);
        LISTS.put("materials", Kind.MATERIAL);
        LISTS.put("onSale", Kind.ON_SALE);
    }

    AiTool find() {
        return new AiTool("find_products", "Search products that can be bought now. Give only what the shopper just added or changed; earlier filters stay on. Lists use commas and mean any of them. "
                + "\"under X\" is priceBelow, \"up to X\" is maxPrice. The rows are the first candidates, not all matches: totalCount is the number of matches. "
                + "Filters are required unless named in prefer; only preferred ones are dropped when nothing matches, and \"relaxed\" names them. You cannot drop a required filter: name it in askToRemove and the shopper gets a button",
                List.of(Param.no("categories", "1-3 keys from [Categories], e.g. ACC/HAT,ACC/SCARF", false, some("[A-Z_]{2,30}(?:/[A-Z_]{2,30}){0,2}", 3)),
                        Param.code("gender", "MALE for men, FEMALE for women. Omit if not asked", false, Set.of("MALE", "FEMALE")),
                        Param.number("minPrice", "At least, in won", false, 0, WON), Param.number("maxPrice", "At most, in won (this price included)", false, 0, WON), Param.number("priceBelow", "Less than, in won (this price not included)", false, 1, WON),
                        Param.no("colors", "1-3 of " + FAMILY.replace("|", ", "), false, some(FAMILY, 3)), Param.no("sizes", "1-3 sizes: XS to XXL, FREE, waist like W30, shoes like S250", false, some("[A-Z0-9]{1,10}", 3)),
                        Param.no("materials", "1-3 of " + FIBER.replace("|", ", "), false, some(FIBER, 3)), Param.code("onSale", "Y for discounted items only", false, Set.of("Y")),
                        Param.no("prefer", "Which of these filters the shopper only prefers (\"ideally\", \"if possible\", \"되도록\"): " + KINDS.replace("|", ", "), false, some(KINDS, 5)),
                        Param.no("askToRemove", "Required filters the shopper may want to drop: " + KINDS.replace("|", ", ") + ", GENDER, MAX_PRICE", false, some(KINDS + "|GENDER|MAX_PRICE", 5)),
                        Param.no("exclude", "styleNo of products the shopper does not want", false, some(SearchState.STYLE_NO.pattern(), 10)),
                        Param.code("more", "Y when the shopper asks for other products with the same filters", false, Set.of("Y")), Param.code("soldOut", "Y only when the shopper asks to see sold-out products too", false, Set.of("Y")),
                        Param.code("sort", "NEW or PRICE_ASC (cheapest first) when asked. MATCH goes back to best match", false, Set.of("MATCH", "NEW", "PRICE_ASC"))),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "price", "discountRt", "colors", "sizesInStock", "materials", "summary", "note", "relaxed", "totalCount", "remainingCount", "candidateCount", "soldOutCount", "moreThanCounted"),
                ProductSearch.CANDIDATES + SOLD_OUT, this::run);
    }

    private static List<String> list(Call c, String name) { return c.code(name) == null ? List.of() : List.of(c.code(name).split(",")); }

    private Rows run(Call c) {
        SearchState s = c.talk().state() instanceof SearchState x ? x : SearchState.EMPTY;
        Set<Kind> soft = list(c, "prefer").stream().map(Kind::valueOf).collect(Collectors.toSet());
        if (c.args().get("maxPrice") != null && c.args().get("priceBelow") != null) throw new BadArgument("maxPrice와 priceBelow");
        try {
            for (Map.Entry<String, Kind> e : LISTS.entrySet()) if (c.code(e.getKey()) != null) s = set(s, e.getValue(), new LinkedHashSet<>(list(c, e.getKey())), soft);
            if (c.args().get("minPrice") instanceof Integer v) s = set(s, Kind.MIN_PRICE, Set.of(v.toString()), soft);
            for (Map.Entry<String, Kind> e : Map.of("maxPrice", Kind.MAX_PRICE, "priceBelow", Kind.PRICE_BELOW).entrySet()) if (c.args().get(e.getKey()) instanceof Integer v) {
                if (raisesBudget(s, v) && !Amounts.in(c.talk().said()).contains(v.longValue())) throw new BadArgument("고객이 말하지 않은 예산");
                s = set(s, e.getValue(), Set.of(v.toString()), soft);
            }
        } catch (BadArgument e) {
            throw e;
        } catch (IllegalArgumentException e) {
            throw new BadArgument(e.getMessage());
        }
        if (!list(c, "exclude").isEmpty()) s = s.exclude(list(c, "exclude"));
        if (c.code("sort") != null) s = s.sort(Sort.valueOf(c.code("sort")));

        Result r = search.search(s, c.code("more") != null, c.code("soldOut") != null, ProductSearch.CANDIDATES);
        List<Kind> ask = list(c, "askToRemove").stream().map(Kind::valueOf).map(k -> k == Kind.MAX_PRICE && !r.state().has(k) ? Kind.PRICE_BELOW : k).toList();
        Result shown = ask.isEmpty() ? r : search.withRemovals(r, ask);
        List<Map<String, Object>> rows = Stream.concat(r.hits().stream().map(h -> line(h, h.liningOnly() ? "the material is only in the lining" : h.seen() ? "already shown" : null)),
                r.soldOutHits().stream().limit(SOLD_OUT).map(h -> line(h, "sold out"))).toList();
        Map<String, Object> summary = row("totalCount", r.total(), "remainingCount", r.remaining(), "candidateCount", r.hits().size(), "soldOutCount", r.soldOut());
        if (!r.relaxed().isEmpty()) summary.put("relaxed", r.relaxed().stream().map(x -> x.kind() + "=" + x.value()).toList());
        if (!r.exact()) summary.put("moreThanCounted", true);
        Map<String, Object> used = new LinkedHashMap<>();
        r.state().conditions().forEach(x -> used.merge(x.kind().name() + (x.must() ? "" : " (preferred)"), x.value(), (a, b) -> a + "," + b));
        used.put("sort", r.state().sort().name());
        return new Rows(rows, r.total() + r.soldOutHits().size(), summary, used, new SearchAnswer.Turn(shown));
    }

    /** 이미 정한 예산보다 올리거나, "미만"을 같은 값의 "이하"로 바꾸는가 */
    private static boolean raisesBudget(SearchState s, int to) {
        return Stream.of(Kind.MAX_PRICE, Kind.PRICE_BELOW).flatMap(k -> s.values(k).stream()).anyMatch(v -> to > Long.parseLong(v));
    }

    /** 이미 필수로 정한 같은 값은 모델이 선호로 낮추지 못한다 */
    private static SearchState set(SearchState s, Kind k, Set<String> values, Set<Kind> soft) {
        boolean kept = s.conditions().stream().anyMatch(c -> c.kind() == k && c.must()) && new LinkedHashSet<>(s.values(k)).equals(values);
        return s.set(k, values, kept || !soft.contains(k));
    }

    private static Map<String, Object> line(Hit h, String note) {
        String text = h.summary() == null || h.summary().length() <= 200 ? h.summary() : h.summary().substring(0, 200);
        Map<String, Object> m = row("styleNo", h.styleNo(), "styleNm", h.styleNm(), "price", h.price(), "discountRt", h.discountRt(), "colors", h.colors(), "sizesInStock", h.sizesInStock(), "materials", h.materials(), "summary", text);
        if (note != null) m.put("note", note);
        return m;
    }
}
