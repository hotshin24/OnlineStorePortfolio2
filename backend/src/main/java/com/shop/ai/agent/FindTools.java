package com.shop.ai.agent;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.Said;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Condition;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.shop.ai.tool.AiTool.row;

/**
 * 고객 상품 찾기(#1)의 도구 (AI-103~AI-110, 검토서 01의 5장). 모델은 이번 말에서 달라진 조건만 준다.
 * 말하지 않은 조건은 대화 상태에서 이어지고, 필수 조건은 모델의 인자만으로 풀리지 않는다.
 */
class FindTools {

    private static final int WON = 100_000_000;
    /** 품절을 따로 달라고 했을 때 주는 수 */
    private static final int SOLD_OUT = 4;
    private static final String FAMILY = "BLACK|WHITE|GRAY|BEIGE|BROWN|NAVY|BLUE|GREEN|KHAKI|RED|PINK|PURPLE|YELLOW|ORANGE|MULTI";
    private static final String FIBER = com.shop.ai.search.Materials.names();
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

    private static final Map<String, Kind> LISTS = new LinkedHashMap<>(), PRICES = new LinkedHashMap<>();
    static {
        LISTS.put("categories", Kind.CATEGORY);
        LISTS.put("gender", Kind.GENDER);
        LISTS.put("colors", Kind.COLOR);
        LISTS.put("sizes", Kind.SIZE);
        LISTS.put("materials", Kind.MATERIAL);
        LISTS.put("onSale", Kind.ON_SALE);
        PRICES.put("minPrice", Kind.MIN_PRICE);
        PRICES.put("maxPrice", Kind.MAX_PRICE);
        PRICES.put("priceBelow", Kind.PRICE_BELOW);
    }

    AiTool find() {
        return new AiTool("find_products", "Search products that can be bought now. Give only what the shopper just added or changed; earlier filters stay on. Lists use commas and mean any of them. "
                + "\"under X\" is priceBelow, \"up to X\" is maxPrice. The rows are the first candidates, not all matches: totalCount is the number of matches. "
                + "Filters are required unless named in prefer; only preferred ones are dropped when nothing matches, and \"relaxed\" names them. You cannot drop a required filter: name it in askToRemove and the shopper gets a button. \"notApplied\" lists changes that were not made because the shopper did not say them; the shopper gets a button for those too",
                params(List.of(Param.no("categories", "1-3 keys from [Categories], e.g. ACC/HAT,ACC/SCARF", false, some("[A-Z_]{2,30}(?:/[A-Z_]{2,30}){0,2}", 3)),
                        Param.code("gender", "MALE for men, FEMALE for women. Omit if not asked", false, Set.of("MALE", "FEMALE")).notKept(),
                        Param.number("minPrice", "At least, in won", false, 0, WON).notKept(), Param.number("maxPrice", "At most, in won (this price included)", false, 0, WON).notKept(), Param.number("priceBelow", "Less than, in won (this price not included)", false, 1, WON).notKept(),
                        Param.no("colors", "1-3 of " + FAMILY.replace("|", ", "), false, some(FAMILY, 3)), Param.no("sizes", "1-3 sizes: XS to XXL, FREE, waist like W30, shoes like S250", false, some("[A-Z0-9]{1,10}", 3)).notKept(),
                        Param.no("materials", "1-3 of " + FIBER.replace("|", ", "), false, some(FIBER, 3)), Param.code("onSale", "Y for discounted items only", false, Set.of("Y")),
                        Param.no("prefer", "Which of these filters the shopper only prefers (\"ideally\", \"if possible\", \"되도록\"): " + KINDS.replace("|", ", "), false, some(KINDS, 5)),
                        Param.no("askToRemove", "Required filters the shopper may want to drop: " + KINDS.replace("|", ", ") + ", GENDER, MAX_PRICE", false, some(KINDS + "|GENDER|MAX_PRICE", 5)),
                        Param.no("exclude", "styleNo of products the shopper does not want", false, some(SearchState.STYLE_NO.pattern(), 10)),
                        Param.code("more", "Y when the shopper asks for other products with the same filters", false, Set.of("Y")), Param.code("soldOut", "Y only when the shopper asks to see sold-out products too", false, Set.of("Y")),
                        Param.code("sort", "NEW or PRICE_ASC (cheapest first) when asked. MATCH goes back to best match", false, Set.of("MATCH", "NEW", "PRICE_ASC")))),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "price", "discountRt", "colors", "sizesInStock", "materials", "summary", "note", "relaxed", "totalCount", "remainingCount", "candidateCount", "soldOutCount", "moreThanCounted", "notApplied", "dropped"),
                ProductSearch.CANDIDATES + SOLD_OUT, this::run);
    }

    /** 상황 말은 차례를 바꾸는 방법이 켜져 있을 때만 모델에게 보인다 (STB-131). 값은 도구 기록에 남지 않는다 */
    private List<Param> params(List<Param> now) {
        return !search.ranks() ? now : Stream.concat(now.stream(), Stream.of(Param.text("wish", "The occasion, season or feeling the shopper describes, as a few English words, e.g. \"job interview, formal\". It only orders the candidates. Never put filters, names, numbers or body details here. Give it when it is new or changes; NONE clears it", false, 2, 100))).toList();
    }

    private static Stream<String> keys(List<com.shop.product.domain.CategoryNode> all) { return all.stream().flatMap(n -> Stream.concat(Stream.of(n.pathKey), keys(n.children))); }

    private static List<String> list(Call c, String name) { return c.code(name) == null ? List.of() : List.of(c.code(name).split(",")); }

    /** 이 말에서 받아들인 조건 가운데 고객이 직접 말한 것. 같은 실행의 다음 호출에도 이어진다 */
    private record Change(Kind kind, List<String> values, boolean must) {}

    /**
     * 필수 조건은 서버의 상태가 기준이다 (AI-104 B, 검토서 01의 5-7). 좁히는 것까지 고객이 그 값으로 바꿔 달라고 했을 때만 바꾼다.
     * 아니면 그대로 두고, 바꾸면 몇 개인지 단추로 묻는다. 새로 더하는 조건은 고객의 글에 있으면 필수, 모델이 짐작했으면 선호다.
     */
    private Rows run(Call c) {
        if (c.args().get("maxPrice") != null && c.args().get("priceBelow") != null) throw new BadArgument("maxPrice와 priceBelow");
        List<List<com.shop.product.domain.CategoryNode>> read = new ArrayList<>(1);
        java.util.function.Supplier<List<com.shop.product.domain.CategoryNode>> tree = () -> {   // 한 번 부를 때 분류 목록은 한 번만 읽는다
            if (read.isEmpty()) read.add(products.categories(SalesChannel.PC));
            return read.getFirst();
        };
        // 있는 분류만: 분류 자리에 쓴 다른 말(성별 등)이 도구 기록에 남지 않고, 모델이 고쳐 다시 부른다 (AI-126)
        if (c.code("categories") != null && !keys(tree.get()).toList().containsAll(list(c, "categories"))) throw new BadArgument("없는 분류");
        Said said = new Said(c.talk().said(), tree);
        Set<Kind> soft = said.prefers() ? list(c, "prefer").stream().map(Kind::valueOf).collect(Collectors.toSet()) : Set.of();   // 고객이 "되도록"이라고 하지 않았으면 모두 필수
        SearchState s = c.talk().state() instanceof SearchState x ? x : SearchState.EMPTY;
        for (Change x : earlier(c)) s = s.set(x.kind, x.values, x.must);
        List<Change> accepted = new ArrayList<>();
        List<Condition> asked = new ArrayList<>();
        List<String> notApplied = new ArrayList<>(), dropped = new ArrayList<>();
        try {
            for (Change x : wanted(c, soft)) {
                boolean required = s.required(x.kind), told = told(said, x, s);
                if (required && x.values.size() == s.values(x.kind).size() && s.values(x.kind).containsAll(x.values)) continue;   // 이미 그 조건이다
                boolean must = required || x.must && told;
                SearchState next = s.set(x.kind, x.values, must);
                // 최소 가격이 예산을 넘는 것처럼 서로 어긋나면 한쪽을 조용히 지우지 않는다
                boolean drops = s.required(Kind.MIN_PRICE) && !next.required(Kind.MIN_PRICE) || s.required(Kind.MAX_PRICE) && !next.required(Kind.MAX_PRICE)
                        || s.required(Kind.SIZE) && !next.required(Kind.SIZE) && x.kind == Kind.CATEGORY && !x.values.stream().allMatch(v -> said.wants(Kind.CATEGORY, v));   // 짐작한 분류로 바꾸며 필수 사이즈를 잃지 않게
                boolean guess = x.kind.alwaysMust() && !required && !told && !said.money();   // 예산은 늘 필수라, 금액 이야기가 없는데 짐작한 예산은 넣지 않는다
                if (drops || guess || required && !told) {
                    SearchState now = s;
                    x.values.stream().filter(v -> x.kind.single() || !now.values(x.kind).contains(v) || now.values(x.kind).containsAll(x.values)).forEach(v -> asked.add(new Condition(x.kind, v, true)));
                    x.values.forEach(v -> notApplied.add(x.kind + "=" + v));
                    continue;
                }
                if (s.has(Kind.SIZE) && !next.has(Kind.SIZE)) dropped.addAll(s.values(Kind.SIZE).stream().map(v -> "SIZE=" + v).toList());   // 대분류가 바뀌면 사이즈 이름의 뜻이 달라진다
                s = next;
                if (told) accepted.add(new Change(x.kind, x.values, must));
            }
        } catch (IllegalArgumentException e) {
            throw new BadArgument(e.getMessage());
        }
        if (c.talk().run() != null && !accepted.isEmpty()) c.talk().run().updateAndGet(old -> Stream.concat(old instanceof List<?> l ? l.stream() : Stream.empty(), accepted.stream()).toList());
        for (String no : s.excluded()) if (said.styleNo(no) && !said.rejects()) s = s.include(no);   // 뺀 상품을 품번으로 다시 찾았다
        SearchState seen = s;
        List<String> not = !said.rejects() ? List.of() : list(c, "exclude").stream().filter(no -> seen.shown().contains(no) || said.styleNo(no)).toList();   // 싫다는 말이 있고, 보였거나 품번으로 말한 상품만
        if (!not.isEmpty()) s = s.exclude(not);
        if (c.code("sort") != null) s = s.sort(Sort.valueOf(c.code("sort")));

        if (search.ranks() && c.args().get("wish") instanceof String w) s = s.wish(w.strip().equalsIgnoreCase("NONE") ? null : w);

        SearchState state = s;
        List<Kind> remove = list(c, "askToRemove").stream().map(Kind::valueOf).map(k -> k == Kind.MAX_PRICE && !state.has(k) ? Kind.PRICE_BELOW : k).toList();
        Result r = search.search(s, c.code("more") != null, c.code("soldOut") != null && said.soldOut(), ProductSearch.CANDIDATES, remove, asked);
        List<Map<String, Object>> rows = Stream.concat(r.hits().stream().map(h -> line(h, h.liningOnly() ? "the material is only in the lining" : h.seen() ? "already shown" : null)),
                r.soldOutHits().stream().limit(SOLD_OUT).map(h -> line(h, "sold out"))).toList();
        Map<String, Object> summary = row("totalCount", r.total(), "remainingCount", r.remaining(), "candidateCount", r.hits().size(), "soldOutCount", r.soldOut());
        if (!r.relaxed().isEmpty()) summary.put("relaxed", r.relaxed().stream().map(x -> x.kind() + "=" + x.value()).toList());
        if (!r.exact()) summary.put("moreThanCounted", true);
        if (!dropped.isEmpty()) summary.put("dropped", dropped);
        if (!notApplied.isEmpty()) summary.put("notApplied", notApplied);
        Map<String, Object> used = new LinkedHashMap<>();
        r.state().conditions().forEach(x -> used.merge(x.kind().name() + (x.must() ? "" : " (preferred)"), x.value(), (a, b) -> a + "," + b));
        used.put("sort", r.state().sort().name());
        return new Rows(rows, r.total() + r.soldOutHits().size(), summary, used, new SearchAnswer.Turn(r));
    }

    /** 모델이 준 조건들 */
    private static List<Change> wanted(Call c, Set<Kind> soft) {
        List<Change> out = new ArrayList<>();
        LISTS.forEach((name, k) -> { if (c.code(name) != null) out.add(new Change(k, list(c, name).stream().distinct().toList(), !soft.contains(k))); });
        PRICES.forEach((name, k) -> { if (c.args().get(name) instanceof Integer v) out.add(new Change(k, List.of(v.toString()), !soft.contains(k))); });
        return out;
    }

    private static List<Change> earlier(Call c) { return c.talk().run() != null && c.talk().run().get() instanceof List<?> l ? l.stream().map(x -> (Change) x).toList() : List.of(); }

    /** 새 조건이면 낱말이 있는지, 필수를 바꾸는 것이면 바꿔 달라고 했는지. 더 넓히는 것이면 더해지는 값만 본다 */
    private static boolean told(Said said, Change x, SearchState s) {
        if (!s.required(x.kind)) return x.values.stream().allMatch(v -> said.mentions(x.kind, v));
        List<String> now = s.values(x.kind), added = x.values.stream().filter(v -> !now.contains(v)).toList();
        return (added.isEmpty() || !x.values.containsAll(now) ? x.values : added).stream().allMatch(v -> said.wants(x.kind, v));
    }

    private static Map<String, Object> line(Hit h, String note) {
        String text = h.summary() == null || h.summary().length() <= 200 ? h.summary() : h.summary().substring(0, 200);
        Map<String, Object> m = row("styleNo", h.styleNo(), "styleNm", h.styleNm(), "price", h.price(), "discountRt", h.discountRt(), "colors", h.colors(), "sizesInStock", h.sizesInStock(), "materials", h.materials(), "summary", text);
        if (note != null) m.put("note", note);
        return m;
    }
}
