package com.shop.ai.outfit;

import com.shop.ai.outfit.OutfitState.Want;
import com.shop.ai.search.Materials;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.CategoryNode;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** STB-162: 싫은 색과 소재가 있어도 상품을 한 번만 읽고, 고른 결과는 고치기 전(색과 소재마다 따로 찾기)과 같다 */
class OutfitOneReadTest {

    private static final List<String> COLORS = List.of("BLACK", "WHITE", "GRAY", "BEIGE", "BROWN", "NAVY", "BLUE", "GREEN", "KHAKI", "RED", "PINK", "PURPLE", "YELLOW", "ORANGE", "MULTI");
    private static final List<String> FIBERS = List.of("100% Wool", "100% Cotton", "Shell: 70% Wool, 30% Nylon. Lining: 100% Polyester", "Shell: 100% Leather. Lining: 100% Cotton", "100% Linen", "60% Cotton, 40% Linen");

    private int reads;
    private List<ProductCard> cards = List.of();
    private final Map<Long, String> fibers = new LinkedHashMap<>();
    private final Set<String> sets = new HashSet<>();
    private final ProductQueryService products = new ProductQueryService(null, null, null, null) {
        @Override public Page list(SalesChannel ch, String category, Gender g, Sort s, String cursor, int size) { reads++; return new Page(cards, null, null); }
        @Override public List<CategoryNode> categories(SalesChannel ch) { return List.of(); }
        @Override public Map<String, String> colorFamilies() { Map<String, String> m = new LinkedHashMap<>(); COLORS.forEach(c -> m.put(c.substring(0, 3), c)); return m; }
        @Override public List<SearchText> searchTexts(List<Long> ids) { return ids.stream().filter(fibers::containsKey).map(i -> new SearchText(i, fibers.get(i), "plain")).toList(); }
        @Override public Set<String> setStyleNos() { return sets; }
    };
    private final ProductSearch search = new ProductSearch(products);
    private final Outfits outfits = new Outfits(products, search);
    private final OutfitTools tools = new OutfitTools(products, outfits);

    private void shelf(Random r) {
        List<ProductCard> out = new ArrayList<>();
        fibers.clear();
        sets.clear();
        for (int i = 0; i < 25; i++) {
            ProductCard p = new ProductCard();
            p.styleId = (long) i;
            p.styleNo = p.styleNm = "MW26FWCT%03d".formatted(i);
            List<String> all = new ArrayList<>(COLORS);
            java.util.Collections.shuffle(all, r);
            for (String color : all.subList(0, 1 + r.nextInt(6))) {
                ProductCard.ColorChip c = new ProductCard.ColorChip();
                c.colorCd = c.colorDisplayNm = color.substring(0, 3);
                for (String size : List.of("S", "M", "L")) {
                    ProductCard.Size z = new ProductCard.Size();
                    z.sizeCd = size;
                    z.purchasable = r.nextInt(4) > 0;
                    z.salePriceAmt = BigDecimal.valueOf(10_000L * (1 + r.nextInt(6)));   // 같은 값이 많게: 차례까지 같은지 본다
                    c.sizes.add(z);
                }
                p.colors.add(c);
            }
            if (r.nextInt(8) > 0) fibers.put(p.styleId, FIBERS.get(r.nextInt(FIBERS.size())));
            if (r.nextInt(12) == 0) sets.add(p.styleNo);
            out.add(p);
        }
        cards = out;
    }

    @Test
    @DisplayName("무작위 상품과 조건 3,000가지: 상품, 색, 값, 사이즈, 차례가 모두 같고 한 번만 읽는다")
    void same() {
        Random r = new Random(162);
        int some = 0, narrowed = 0;
        for (int n = 0; n < 3_000; n++) {
            shelf(r);
            List<Want> wants = new ArrayList<>();
            if (r.nextInt(4) == 0) wants.add(new Want("OUTER", Kind.COLOR, COLORS.get(r.nextInt(COLORS.size())), r.nextBoolean()));
            if (r.nextInt(4) == 0) wants.add(new Want("OUTER", Kind.MATERIAL, List.of("WOOL", "COTTON").get(r.nextInt(2)), r.nextBoolean()));
            if (r.nextInt(3) == 0) wants.add(new Want("OUTER", Kind.SIZE, "M", true));
            List<String> refused = new ArrayList<>();
            for (int i = r.nextInt(4); i > 0; i--) refused.add((r.nextInt(3) == 0 ? "OUTER:" : "") + "COLOR=" + COLORS.get(r.nextInt(COLORS.size())));
            for (int i = r.nextInt(3); i > 0; i--) refused.add((r.nextInt(3) == 0 ? "TOP:" : "") + "MATERIAL=" + List.of("WOOL", "COTTON", "LINEN", "POLYESTER").get(r.nextInt(4)));
            OutfitState s = OutfitState.EMPTY.gender("MALE").parts(List.of("OUTER", "TOP")).wants(wants).refused(refused).exclude(r.nextInt(5) == 0 ? List.of("MW26FWCT003") : List.of());
            boolean soft = r.nextBoolean();
            List<Hit> was = before(s, "OUTER", soft);
            reads = 0;
            assertThat(tools.find(s, "OUTER", soft)).as(n + " " + s).isEqualTo(was);
            assertThat(reads).isEqualTo(1);
            if (!was.isEmpty()) some++;
            if (was.size() < search(s, "OUTER", soft).size()) narrowed++;
        }
        assertThat(some).as("상품이 있던 것").isGreaterThan(1_500);
        assertThat(narrowed).as("싫은 것을 뺀 것").isGreaterThan(500);
    }

    @Test
    @DisplayName("읽을 상품이 다른 조건은 한 번에 찾지 않는다")
    void onlySameRead() {
        SearchState a = SearchState.EMPTY.set(Kind.CATEGORY, List.of("OUTER"), true), b = SearchState.EMPTY.set(Kind.CATEGORY, List.of("TOP"), true);
        for (SearchState x : List.of(b, a.set(Kind.GENDER, List.of("MALE"), true), a.exclude(List.of("MW26FWCT003")))) org.assertj.core.api.Assertions.assertThatThrownBy(() -> search.each(List.of(a, x))).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- 고치기 전의 코드 그대로(299e6362a의 OutfitTools.find, Outfits.candidates)

    private List<Hit> search(OutfitState s, String part, boolean softToo) {
        Set<String> sets = products.setStyleNos();
        return search.search(s.search(part, softToo), false, false, Integer.MAX_VALUE).hits().stream().filter(h -> !sets.contains(h.styleNo())).toList();
    }

    private List<Hit> before(OutfitState s, String part, boolean softToo) {
        List<Hit> all = search(s, part, softToo);
        for (String m : Materials.names().split("\\|")) if (s.refuses(part, Kind.MATERIAL, m)) {
            Set<String> with = new HashSet<>(search(s.wants(plus(s.wants(), new Want(part, Kind.MATERIAL, m, true), Kind.MATERIAL)), part, softToo).stream().map(Hit::styleNo).toList());
            all = all.stream().filter(h -> !with.contains(h.styleNo())).toList();
        }
        if (COLORS.stream().noneMatch(v -> s.refuses(part, Kind.COLOR, v)) || s.wants().stream().anyMatch(w -> w.part().equals(part) && w.kind() == Kind.COLOR && (w.must() || softToo))) return all;
        List<String> rest = COLORS.stream().filter(v -> !s.refuses(part, Kind.COLOR, v)).toList();
        Set<String> kept = new HashSet<>(all.stream().map(Hit::styleNo).toList());
        Map<String, Hit> out = new LinkedHashMap<>();
        for (int i = 0; i < rest.size(); i += SearchState.MAX_VALUES) {
            List<Want> wants = new ArrayList<>(s.wants().stream().filter(w -> !(w.part().equals(part) && w.kind() == Kind.COLOR)).toList());
            rest.subList(i, Math.min(rest.size(), i + SearchState.MAX_VALUES)).forEach(v -> wants.add(new Want(part, Kind.COLOR, v, true)));
            search(s.wants(wants), part, softToo).stream().filter(h -> kept.contains(h.styleNo())).forEach(h -> out.merge(h.styleNo(), h, (a, b) -> b.price().compareTo(a.price()) < 0 ? b : a));
        }
        return out.values().stream().sorted(Comparator.comparing(Hit::price)).toList();
    }

    private static List<Want> plus(List<Want> wants, Want w, Kind only) {
        List<Want> all = new ArrayList<>(wants.stream().filter(x -> !(x.part().equals(w.part()) && x.kind() == only)).toList());
        all.add(w);
        return all;
    }
}
