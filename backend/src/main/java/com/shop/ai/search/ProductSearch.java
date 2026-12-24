package com.shop.ai.search;

import com.shop.ai.search.SearchState.Condition;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Sort;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.domain.ProductCard.ColorChip;
import com.shop.product.domain.ProductCard.Size;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.ProductQueryService.SearchText;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 조건으로 상품을 찾는다. 모델의 도구와 고객이 누르는 더 보기·정렬·조건 바꾸기가 같이 쓴다 (AI-108 B).
 * 부를 때마다 상품, 가격, 재고, 노출을 다시 읽는다. 컬러, 사이즈, 가격은 같은 컬러 안에서 함께 맞아야 한다.
 */
@Service
public class ProductSearch {

    /** ponytail: 분류와 성별만 SQL로 거르고 나머지는 카드에서 고른다. 상품이 이 수를 넘으면 건수를 정확하다고 하지 않고, 자주 넘으면 조건을 SQL로 옮긴다 */
    static final int MAX_CARDS = 500;
    /** 모델에 주는 후보의 수 (AI-107 B). 전체 검색 결과가 아니다 */
    public static final int CANDIDATES = 20;
    /** 화면에 보이는 상품의 수, 단추의 수 */
    public static final int SHOWN = 4, OPTIONS = 5;

    /** 맞은 상품 하나. colorCd는 조건에 맞은 첫 컬러, 컬러 조건이 없으면 null. liningOnly는 찾는 소재가 안감에만 있음 */
    public record Hit(String styleNo, String styleNm, BigDecimal price, int discountRt, String colorCd, List<String> colors, List<String> sizesInStock, String materials, String summary, boolean liningOnly, boolean seen) {}

    /** 조건 하나를 바꾸면 몇 개인지. value가 있는 REMOVE는 그 값만 뺀다 */
    public record Option(String op, Kind kind, String value, int count) {}

    /**
     * @param state      실제로 쓴 상태. 푼 선호 조건은 빠져 있다
     * @param relaxed    서버가 푼 선호 조건
     * @param total      조건에 맞는 전체 (고객이 뺀 상품은 세지 않음)
     * @param remaining  이번에 보이기 전까지 보이지 않은 수
     * @param hits       앞에서부터 limit개
     * @param exact      읽기 한도에 걸리지 않아 건수가 정확한가
     * @param soldOut    다른 조건은 맞지만 품절인 수. soldOutHits는 고객이 달라고 했을 때만 찬다
     * @param options    0건이거나 조건을 빼 달라고 했을 때 바꿀 수 있는 조건
     * @param categories 지금 상품이 있는 분류: 경로 → 이름
     */
    public record Result(SearchState state, List<Condition> relaxed, int total, int remaining, List<Hit> hits, boolean exact, int soldOut, List<Hit> soldOutHits, List<Option> options, Map<String, String> categories) {
        /** 이 상품들을 보인 뒤에 남는 수 */
        public int remainingAfter(java.util.Collection<String> showing) {
            return remaining - (int) hits.stream().filter(h -> !h.seen && showing.contains(h.styleNo)).count();
        }
    }

    private final ProductQueryService products;

    public ProductSearch(ProductQueryService products) { this.products = products; }

    /**
     * @param more        이미 보인 상품을 뺀다 (더 보기). 아니면 안 보인 상품을 앞에 두고 보인 것에 표시한다
     * @param withSoldOut 품절도 따로
     */
    public Result search(SearchState asked, boolean more, boolean withSoldOut, int limit) {
        boolean[] cut = {false};
        List<ProductCard> cards = load(asked, cut);
        Map<String, String> families = products.colorFamilies();
        Map<Long, SearchText> texts = new HashMap<>();
        products.searchTexts(cards.stream().map(p -> p.styleId).toList()).forEach(t -> texts.put(t.styleId(), t));
        Set<String> not = new HashSet<>(asked.excluded());
        cards.removeIf(p -> not.contains(p.styleNo));

        SearchState used = asked;
        List<Condition> relaxed = new ArrayList<>();
        List<Hit> all = match(cards, used, families, texts, true);
        // 선호 조건만 뒤에서부터 하나씩 푼다. 필수는 풀지 않는다 (AI-104 B)
        List<Condition> soft = asked.conditions().stream().filter(c -> !c.must()).toList().reversed();
        for (Condition c : soft) {
            if (!all.isEmpty()) break;
            if (c.kind() == Kind.CATEGORY || c.kind() == Kind.GENDER) continue;   // 읽을 때 이미 거른 조건
            used = used.remove(c.kind(), c.value());
            if (used.has(c.kind())) continue;   // "그중 하나"인 나머지 선호 값과 함께 풀려야 한다
            all = match(cards, used, families, texts, true);
            relaxed.addAll(asked.conditions().stream().filter(x -> x.kind() == c.kind()).toList());
        }
        if (all.isEmpty()) {   // 다 풀어도 없으면 고객이 말한 조건을 그대로 둔다
            used = asked;
            relaxed.clear();
        }
        List<Hit> sold = match(cards, used, families, texts, false);
        Set<String> seen = new HashSet<>(asked.shown());
        int remaining = (int) all.stream().filter(h -> !seen.contains(h.styleNo)).count();
        List<Hit> rows = new ArrayList<>(all.stream().map(h -> seen.contains(h.styleNo) ? seen(h) : h).toList());
        if (more) rows.removeIf(Hit::seen);
        else if (used.sort() == Sort.MATCH) rows.sort(Comparator.comparing(Hit::seen).thenComparing(Hit::liningOnly));   // 정렬을 골랐으면 그 차례를 지킨다
        return new Result(used, List.copyOf(relaxed), all.size(), remaining, List.copyOf(rows.subList(0, Math.min(limit, rows.size()))), !cut[0], sold.size(),
                withSoldOut ? List.copyOf(sold.subList(0, Math.min(limit, sold.size()))) : List.of(), all.isEmpty() ? options(cards, asked, families, texts) : List.of(), categories());
    }

    private Map<String, String> categories() {
        Map<String, String> out = new LinkedHashMap<>();
        products.categories(SalesChannel.PC).forEach(n -> walk(n, out));
        return out;
    }

    private static void walk(com.shop.product.domain.CategoryNode n, Map<String, String> out) {
        if (n.styleCnt == 0) return;
        out.put(n.pathKey, n.name);
        n.children.forEach(c -> walk(c, out));
    }

    /** 고객이 필수 조건을 빼고 싶어 할 때: 풀지 않고, 빼면 몇 개인지만 센다. 누르는 것이 동의다 (AI-104 B) */
    public Result withRemovals(Result r, Collection<Kind> kinds) {
        List<Option> out = new ArrayList<>(r.options);
        for (Kind k : kinds) if (r.state.has(k) && out.stream().noneMatch(o -> o.kind == k)) out.add(new Option("REMOVE", k, null, search(r.state.remove(k, null), false, false, 0).total()));
        return new Result(r.state, r.relaxed, r.total, r.remaining, r.hits, r.exact, r.soldOut, r.soldOutHits, List.copyOf(out.subList(0, Math.min(OPTIONS, out.size()))), r.categories);
    }

    private static Hit seen(Hit h) { return new Hit(h.styleNo, h.styleNm, h.price, h.discountRt, h.colorCd, h.colors, h.sizesInStock, h.materials, h.summary, h.liningOnly, true); }

    /** 분류가 여럿이면 합쳐 신상품부터. 상위와 하위 분류를 함께 줘도 한 번만 센다 */
    private List<ProductCard> load(SearchState s, boolean[] cut) {
        List<String> categories = s.values(Kind.CATEGORY);
        ProductQueryService.Gender gender = s.has(Kind.GENDER) ? ProductQueryService.Gender.valueOf(s.values(Kind.GENDER).getFirst()) : null;
        Map<String, ProductCard> byNo = new LinkedHashMap<>();
        for (String category : categories.isEmpty() ? java.util.Collections.<String>singletonList(null) : categories) {
            String cursor = null;
            int read = 0;
            do {
                ProductQueryService.Page p = products.list(SalesChannel.PC, category, gender, ProductQueryService.Sort.NEW, cursor, 100);
                p.items().forEach(c -> byNo.putIfAbsent(c.styleNo, c));
                read += p.items().size();
                cursor = p.nextCursor();
            } while (cursor != null && read < MAX_CARDS);
            if (cursor != null) cut[0] = true;
        }
        List<ProductCard> out = new ArrayList<>(byNo.values());
        if (categories.size() > 1) out.sort(Comparator.comparing((ProductCard p) -> p.firstDisplayedAt, Comparator.nullsLast(Comparator.reverseOrder())));
        return out;
    }

    /** @param buyable true면 지금 살 수 있는 상품, false면 조건은 맞지만 품절인 상품 */
    private static List<Hit> match(List<ProductCard> cards, SearchState s, Map<String, String> families, Map<Long, SearchText> texts, boolean buyable) {
        BigDecimal min = s.price(Kind.MIN_PRICE), max = s.price(Kind.MAX_PRICE), below = s.price(Kind.PRICE_BELOW);
        List<String> colors = s.values(Kind.COLOR), sizes = s.values(Kind.SIZE), materials = s.values(Kind.MATERIAL);
        boolean sale = s.has(Kind.ON_SALE);
        List<Hit> out = new ArrayList<>();
        for (ProductCard p : cards) {
            SearchText t = texts.get(p.styleId);
            boolean lining = false;
            if (!materials.isEmpty()) {
                List<Materials.Where> at = t == null ? List.of() : materials.stream().map(m -> Materials.find(t.materials(), m)).filter(java.util.Objects::nonNull).toList();
                if (at.isEmpty()) continue;
                lining = !at.contains(Materials.Where.SHELL);
            }
            BigDecimal price = null;
            int discount = 0;
            String first = null;
            boolean anyBuyable = false;
            Set<String> names = new java.util.LinkedHashSet<>(), left = new java.util.LinkedHashSet<>();
            for (ColorChip ch : p.colors) {
                if (!colors.isEmpty() && !colors.contains(families.get(ch.colorCd))) continue;
                int rate = ch.discountRt == null ? 0 : ch.discountRt;
                if (sale && rate == 0) continue;
                BigDecimal best = null;
                boolean colorBuyable = false;
                for (Size z : ch.sizes) {
                    BigDecimal at = z.salePriceAmt != null ? z.salePriceAmt : ch.salePriceAmt != null ? ch.salePriceAmt : p.salePriceAmt;
                    if (at == null || !sizes.isEmpty() && !sizes.contains(z.sizeCd)) continue;
                    if (min != null && at.compareTo(min) < 0 || max != null && at.compareTo(max) > 0 || below != null && at.compareTo(below) >= 0) continue;
                    if (z.purchasable && !colorBuyable) {   // 살 수 있는 사이즈가 있으면 그 값만 본다
                        colorBuyable = true;
                        best = null;
                    }
                    if (z.purchasable == colorBuyable) best = best == null ? at : best.min(at);
                    if (z.purchasable) left.add(z.sizeCd);
                }
                if (best == null) continue;
                anyBuyable |= colorBuyable;
                if (buyable && !colorBuyable) continue;
                price = price == null ? best : price.min(best);
                discount = Math.max(discount, rate);
                if (first == null) first = ch.colorCd;
                names.add(ch.colorDisplayNm);
            }
            if (names.isEmpty() || !buyable && anyBuyable) continue;
            out.add(new Hit(p.styleNo, p.styleNm, price, discount, colors.isEmpty() ? null : first, List.copyOf(names), List.copyOf(left), t == null ? null : t.materials(), t == null ? null : t.summary(), lining, false));
        }
        if (s.sort() == Sort.PRICE_ASC) out.sort(Comparator.comparing(Hit::price));
        return out;
    }

    /** 이미 읽은 카드로 센다. 예산은 나머지 조건에 맞는 가장 싼 값으로 올려 본다. 성별만 한 번 다시 읽는다: 모자나 스카프처럼 모두 공용이면 성별을 고른 목록에 없다 */
    private List<Option> options(List<ProductCard> cards, SearchState s, Map<String, String> families, Map<Long, SearchText> texts) {
        List<Option> out = new ArrayList<>();
        Kind top = s.has(Kind.MAX_PRICE) ? Kind.MAX_PRICE : s.has(Kind.PRICE_BELOW) ? Kind.PRICE_BELOW : null;
        if (top != null) {
            BigDecimal cheapest = match(cards, s.remove(top, null), families, texts, true).stream().map(Hit::price).min(Comparator.naturalOrder()).orElse(null);
            if (cheapest != null) {
                SearchState up = s.set(Kind.MAX_PRICE, List.of(cheapest.toBigInteger().toString()), true);
                out.add(new Option("SET", Kind.MAX_PRICE, cheapest.toBigInteger().toString(), match(cards, up, families, texts, true).size()));
            }
        }
        for (Kind k : List.of(Kind.COLOR, Kind.SIZE, Kind.MATERIAL, Kind.ON_SALE, Kind.MIN_PRICE)) {
            if (!s.has(k)) continue;
            int n = match(cards, s.remove(k, null), families, texts, true).size();
            if (n > 0) out.add(new Option("REMOVE", k, null, n));
        }
        if (s.has(Kind.GENDER)) {
            int n = search(s.remove(Kind.GENDER, null), false, false, 0).total();
            if (n > 0) out.add(0, new Option("REMOVE", Kind.GENDER, null, n));
        }
        return List.copyOf(out.subList(0, Math.min(OPTIONS, out.size())));
    }
}
