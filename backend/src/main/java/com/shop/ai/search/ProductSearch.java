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

    /** 스타일리스트가 색을 나눠 읽던 차례. 같은 가격의 후보와 대표 컬러가 바뀌지 않게 유지한다. */
    public static final List<String> COLOR_FAMILIES = List.of("BLACK", "WHITE", "GRAY", "BEIGE", "BROWN", "NAVY", "BLUE", "GREEN", "KHAKI", "RED", "PINK", "PURPLE", "YELLOW", "ORANGE", "MULTI");

    /**
     * 끝까지 읽는다(AI-124 A: 일치 상품과 건수가 빠지지 않게). 이 수는 서버 메모리를 지키는 마지막 선이고, 걸리면 exact=false로 밝힌다.
     * ponytail: 분류와 성별만 SQL로 거르고 나머지는 카드에서 고른다. SQL로 옮기는 기준은 검토서 01_기술설계의 AI-124
     */
    static final int MAX_CARDS = 10_000;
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
     * @param options    0건이거나 고객에게 물어야 할 때 바꿀 수 있는 조건
     * @param categories 지금 상품이 있는 분류: 경로 → 이름
     * @param notApplied 고객이 말했지만 적용하지 못한 조건의 이름
     * @param withoutPrice 가격 조건만 뺐을 때의 수. 가격 조건이 없거나 다 읽지 못했으면 null
     * @param removed 고객이 빼 달라고 해서 이번에 뺀 조건 (조건철회-1 A)
     */
    public record Result(SearchState state, List<Condition> relaxed, int total, int remaining, List<Hit> hits, boolean exact, int soldOut, List<Hit> soldOutHits, List<Option> options, Map<String, String> categories, List<String> notApplied, Integer withoutPrice, List<Condition> removed) {
        public Result telling(List<String> notes, List<Condition> gone) { return new Result(state, relaxed, total, remaining, hits, exact, soldOut, soldOutHits, options, categories, List.copyOf(notes), withoutPrice, List.copyOf(gone)); }

        /** 이 상품들을 보인 뒤에 남는 수 */
        public int remainingAfter(java.util.Collection<String> showing) {
            return remaining - (int) hits.stream().filter(h -> !h.seen && showing.contains(h.styleNo)).count();
        }
    }

    private final ProductQueryService products;

    public ProductSearch(ProductQueryService products) { this.products = products; }

    /** 한 번 읽은 것. 조건을 바꿔 가며 세는 동안 다시 읽지 않는다 */
    private record Read(List<ProductCard> cards, Map<String, String> families, Map<Long, SearchText> texts, boolean cut, SalesChannel channel) {}

    public Result search(SearchState asked, boolean more, boolean withSoldOut, int limit) { return search(asked, more, withSoldOut, limit, List.of(), List.of()); }

    /**
     * @param more        이미 보인 상품을 뺀다 (더 보기). 아니면 안 보인 상품을 앞에 두고 보인 것에 표시한다
     * @param withSoldOut 품절도 따로
     * @param remove      고객이 빼고 싶어 하는 필수 조건. 빼지 않고, 빼면 몇 개인지만 센다. 누르는 것이 동의다 (AI-104 B)
     * @param change      고객이 말한 것을 확인하지 못한 필수 조건의 새 값. 마찬가지로 세기만 한다
     */
    public Result search(SearchState asked, boolean more, boolean withSoldOut, int limit, Collection<Kind> remove, Collection<Condition> change) {
        return search(SalesChannel.PC, asked, more, withSoldOut, limit, remove, change);
    }

    public Result search(SalesChannel channel, SearchState asked, boolean more, boolean withSoldOut, int limit) {
        return search(channel, asked, more, withSoldOut, limit, List.of(), List.of());
    }

    public Result search(SalesChannel channel, SearchState asked, boolean more, boolean withSoldOut, int limit, Collection<Kind> remove, Collection<Condition> change) {
        Read read = read(channel, asked);

        SearchState used = asked;
        List<Condition> relaxed = new ArrayList<>();
        List<Hit> all = match(read, used, true);
        // 선호 조건만 뒤에서부터 하나씩 푼다. 필수는 풀지 않는다 (AI-104 B)
        List<Condition> soft = asked.conditions().stream().filter(c -> !c.must()).toList().reversed();
        for (Condition c : soft) {
            if (!all.isEmpty()) break;
            if (c.kind() == Kind.CATEGORY || c.kind() == Kind.GENDER) continue;   // 읽을 때 이미 거른 조건
            used = used.remove(c.kind(), c.value());
            if (used.has(c.kind())) continue;   // "그중 하나"인 나머지 선호 값과 함께 풀려야 한다
            all = match(read, used, true);
            relaxed.addAll(asked.conditions().stream().filter(x -> x.kind() == c.kind()).toList());
        }
        if (all.isEmpty()) {   // 다 풀어도 없으면 고객이 말한 조건을 그대로 둔다
            used = asked;
            relaxed.clear();
        }
        List<Hit> sold = match(read, used, false);
        Set<String> seen = new HashSet<>(asked.shown());
        int remaining = (int) all.stream().filter(h -> !seen.contains(h.styleNo)).count();
        List<Hit> rows = new ArrayList<>(all.stream().map(h -> seen.contains(h.styleNo) ? seen(h) : h).toList());
        if (more) rows.removeIf(Hit::seen);
        else if (used.sort() == Sort.MATCH) rows.sort(Comparator.comparing(Hit::seen).thenComparing(Hit::liningOnly));   // 정렬을 골랐으면 그 차례를 지킨다
        return new Result(used, List.copyOf(relaxed), all.size(), remaining, List.copyOf(rows.subList(0, Math.min(limit, rows.size()))), !read.cut, sold.size(),
                withSoldOut ? List.copyOf(sold.subList(0, Math.min(limit, sold.size()))) : List.of(), options(read, used, all.isEmpty(), remove, change), categories(channel), List.of(), withoutPrice(read, used), List.of());
    }

    /** 코디의 기존 후보 계산 순서를 유지한다. STB-162의 단일 조회 최적화는 선호 완화 동등성을 위해 철회했다. */
    public List<Hit> candidates(SearchState asked, Collection<String> refusedColors, Collection<String> refusedMaterials) {
        List<Hit> all = search(asked, false, false, Integer.MAX_VALUE).hits();
        for (String material : refusedMaterials) {
            SearchState withMaterial = asked.remove(Kind.MATERIAL, null).set(Kind.MATERIAL, List.of(material), true);
            Set<String> with = new HashSet<>(search(withMaterial, false, false, Integer.MAX_VALUE).hits().stream().map(Hit::styleNo).toList());
            all = all.stream().filter(h -> !with.contains(h.styleNo())).toList();
        }
        if (refusedColors.isEmpty() || asked.has(Kind.COLOR)) return all;
        List<String> rest = COLOR_FAMILIES.stream().filter(c -> !refusedColors.contains(c)).toList();
        Set<String> kept = new HashSet<>(all.stream().map(Hit::styleNo).toList());
        Map<String, Hit> out = new LinkedHashMap<>();
        for (int i = 0; i < rest.size(); i += SearchState.MAX_VALUES) {
            SearchState colors = asked.set(Kind.COLOR, rest.subList(i, Math.min(rest.size(), i + SearchState.MAX_VALUES)), true);
            search(colors, false, false, Integer.MAX_VALUE).hits().stream().filter(h -> kept.contains(h.styleNo())).forEach(h -> out.merge(h.styleNo(), h, (a, b) -> b.price().compareTo(a.price()) < 0 ? b : a));
        }
        return out.values().stream().sorted(Comparator.comparing(Hit::price)).toList();
    }

    private static Integer withoutPrice(Read read, SearchState s) {
        SearchState free = s.remove(Kind.MAX_PRICE, null).remove(Kind.PRICE_BELOW, null).remove(Kind.MIN_PRICE, null);
        return read.cut || free.conditions().size() == s.conditions().size() ? null : (Integer) match(read, free, true).size();
    }

    private Read read(SalesChannel channel, SearchState s) {
        boolean[] cut = {false};
        List<ProductCard> cards = load(channel, s, cut);
        Set<String> not = new HashSet<>(s.excluded());
        cards.removeIf(p -> not.contains(p.styleNo));
        Map<Long, SearchText> texts = new HashMap<>();
        products.searchTexts(cards.stream().map(p -> p.styleId).toList()).forEach(t -> texts.put(t.styleId(), t));
        return new Read(cards, products.colorFamilies(), texts, cut[0], channel);
    }

    private Map<String, String> categories(SalesChannel channel) {
        Map<String, String> out = new LinkedHashMap<>();
        products.categories(channel).forEach(n -> walk(n, out));
        return out;
    }

    private static void walk(com.shop.product.domain.CategoryNode n, Map<String, String> out) {
        if (n.styleCnt == 0) return;
        out.put(n.pathKey, n.name);
        n.children.forEach(c -> walk(c, out));
    }

    private static Hit seen(Hit h) { return new Hit(h.styleNo, h.styleNm, h.price, h.discountRt, h.colorCd, h.colors, h.sizesInStock, h.materials, h.summary, h.liningOnly, true); }

    /** 분류가 여럿이면 합쳐 신상품부터. 상위와 하위 분류를 함께 줘도 한 번만 센다 */
    private List<ProductCard> load(SalesChannel channel, SearchState s, boolean[] cut) {
        List<String> categories = s.values(Kind.CATEGORY);
        ProductQueryService.Gender gender = s.has(Kind.GENDER) ? ProductQueryService.Gender.valueOf(s.values(Kind.GENDER).getFirst()) : null;
        Map<String, ProductCard> byNo = new LinkedHashMap<>();
        for (String category : categories.isEmpty() ? java.util.Collections.<String>singletonList(null) : categories) {
            String cursor = null;
            int read = 0;
            do {
                ProductQueryService.Page p = products.list(channel, category, gender, ProductQueryService.Sort.NEW, cursor, 100);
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
    private static List<Hit> match(Read read, SearchState s, boolean buyable) {
        BigDecimal min = s.price(Kind.MIN_PRICE), max = s.price(Kind.MAX_PRICE), below = s.price(Kind.PRICE_BELOW);
        List<String> colors = s.values(Kind.COLOR), sizes = s.values(Kind.SIZE), materials = s.values(Kind.MATERIAL);
        boolean sale = s.has(Kind.ON_SALE);
        List<Hit> out = new ArrayList<>();
        for (ProductCard p : read.cards) {
            SearchText t = read.texts.get(p.styleId);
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
                if (!colors.isEmpty() && !colors.contains(read.families.get(ch.colorCd))) continue;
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

    /** 바꿀 수 있는 조건. 0건이면 하나씩 풀어 보고, 아니면 고객에게 물을 것만 센다 */
    private List<Option> options(Read read, SearchState s, boolean none, Collection<Kind> remove, Collection<Condition> change) {
        List<Option> out = new ArrayList<>();
        for (Condition c : change) {
            out.add(new Option("SET", c.kind(), c.value(), count(read, s.set(c.kind(), List.of(c.value()), true), c.kind())));   // 0개여도 보인다: 찾은 것이 없다는 답이다
        }
        for (Kind k : remove) if (s.has(k)) out.add(new Option("REMOVE", k, null, count(read, s.remove(k, null), k)));
        if (none) {
            if (s.has(Kind.GENDER)) removal(out, read, s, Kind.GENDER);
            Kind top = s.has(Kind.MAX_PRICE) ? Kind.MAX_PRICE : s.has(Kind.PRICE_BELOW) ? Kind.PRICE_BELOW : null;
            // 예산은 나머지 조건에 맞는 가장 싼 값으로 올려 본다
            BigDecimal cheapest = top == null ? null : match(read, s.remove(top, null), true).stream().map(Hit::price).min(Comparator.naturalOrder()).orElse(null);
            if (cheapest != null) {
                String won = cheapest.toBigInteger().toString();
                out.add(new Option("SET", Kind.MAX_PRICE, won, match(read, s.set(Kind.MAX_PRICE, List.of(won), true), true).size()));
            }
            for (Kind k : List.of(Kind.COLOR, Kind.SIZE, Kind.MATERIAL, Kind.ON_SALE, Kind.MIN_PRICE)) removal(out, read, s, k);
        }
        List<Option> one = new ArrayList<>();
        for (Option o : out) if (one.stream().noneMatch(x -> x.op.equals(o.op) && x.kind == o.kind && java.util.Objects.equals(x.value, o.value))) one.add(o);
        return List.copyOf(one.subList(0, Math.min(OPTIONS, one.size())));
    }

    private void removal(List<Option> out, Read read, SearchState s, Kind k) {
        int n = s.has(k) ? count(read, s.remove(k, null), k) : 0;
        if (n > 0) out.add(new Option("REMOVE", k, null, n));
    }

    /** 이미 읽은 카드로 센다. 분류와 성별은 읽을 때 거르는 조건이라 다시 읽는다: 모자처럼 모두 공용이면 성별을 고른 목록에 없다 */
    private int count(Read read, SearchState to, Kind changed) {
        return match(changed == Kind.CATEGORY || changed == Kind.GENDER ? read(read.channel(), to) : read, to, true).size();
    }
}
