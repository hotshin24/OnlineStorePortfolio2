package com.shop.ai.outfit;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** 기존 다중 조회 방식을 같은 자료에서 실행하여 후보의 모든 값과 차례를 비교한다. */
class OutfitSearchEquivalenceTest {
    private static final List<String> COLORS = List.of("BLACK", "WHITE", "GRAY", "BEIGE", "BROWN", "NAVY", "BLUE", "GREEN", "KHAKI", "RED", "PINK", "PURPLE", "YELLOW", "ORANGE", "MULTI");
    private static final class Shelf extends ProductQueryService {
        final List<ProductCard> cards = new ArrayList<>();
        int reads;
        Shelf() {
            super(null, null, null, null);
            Random r = new Random(162005L);
            for (int i = 1; i <= 80; i++) {
                ProductCard card = new ProductCard();
                card.styleId = (long) i;
                card.styleNo = card.styleNm = "TOP" + String.format("%05d", i);
                for (int j = 0; j < 4; j++) {
                    ProductCard.ColorChip color = new ProductCard.ColorChip();
                    color.colorCd = color.colorDisplayNm = COLORS.get(r.nextInt(COLORS.size()));
                    for (String size : List.of("M", "L")) {
                        ProductCard.Size z = new ProductCard.Size();
                        z.sizeCd = size;
                        z.purchasable = r.nextInt(4) != 0;
                        z.salePriceAmt = BigDecimal.valueOf((r.nextInt(6) + 1) * 10_000L);
                        color.sizes.add(z);
                    }
                    card.colors.add(color);
                }
                cards.add(card);
            }
        }
        @Override public Page list(SalesChannel channel, String category, Gender gender, Sort sort, String cursor, int size) { reads++; return new Page(cards, null, null); }
        @Override public List<com.shop.product.domain.CategoryNode> categories(SalesChannel ch) { return List.of(); }
        @Override public Map<String, String> colorFamilies() { Map<String, String> m = new LinkedHashMap<>(); COLORS.forEach(c -> m.put(c, c)); return m; }
        @Override public List<SearchText> searchTexts(List<Long> ids) { return ids.stream().map(id -> new SearchText(id, id % 3 == 0 ? "Main: 100% Cotton; Lining: 100% Wool" : id % 3 == 1 ? "100% Cotton" : "100% Wool", "plain")).toList(); }
        @Override public Set<String> setStyleNos() { return Set.of("TOP00007"); }
    }

    /** C33-005 수정 전 OutfitTools.find의 순서와 병합 규칙을 그대로 둔 비교 기준. */
    private List<Hit> before(Outfits outfits, OutfitState s, String part, boolean softToo) {
        List<Hit> all = outfits.candidates(s, part, softToo);
        for (String material : com.shop.ai.search.Materials.names().split("\\|")) if (s.refuses(part, Kind.MATERIAL, material)) {
            List<OutfitState.Want> wants = new ArrayList<>(s.wants().stream().filter(w -> !(w.part().equals(part) && w.kind() == Kind.MATERIAL)).toList());
            wants.add(new OutfitState.Want(part, Kind.MATERIAL, material, true));
            Set<String> with = new HashSet<>(outfits.candidates(s.wants(wants), part, softToo).stream().map(Hit::styleNo).toList());
            all = all.stream().filter(h -> !with.contains(h.styleNo())).toList();
        }
        if (COLORS.stream().noneMatch(v -> s.refuses(part, Kind.COLOR, v)) || s.wants().stream().anyMatch(w -> w.part().equals(part) && w.kind() == Kind.COLOR && (w.must() || softToo))) return all;
        List<String> rest = COLORS.stream().filter(v -> !s.refuses(part, Kind.COLOR, v)).toList();
        Set<String> kept = new HashSet<>(all.stream().map(Hit::styleNo).toList());
        Map<String, Hit> out = new LinkedHashMap<>();
        for (int i = 0; i < rest.size(); i += SearchState.MAX_VALUES) {
            List<OutfitState.Want> wants = new ArrayList<>(s.wants().stream().filter(w -> !(w.part().equals(part) && w.kind() == Kind.COLOR)).toList());
            rest.subList(i, Math.min(rest.size(), i + SearchState.MAX_VALUES)).forEach(v -> wants.add(new OutfitState.Want(part, Kind.COLOR, v, true)));
            outfits.candidates(s.wants(wants), part, softToo).stream().filter(h -> kept.contains(h.styleNo())).forEach(h -> out.merge(h.styleNo(), h, (a, b) -> b.price().compareTo(a.price()) < 0 ? b : a));
        }
        return out.values().stream().sorted(Comparator.comparing(Hit::price)).toList();
    }

    @Test
    void singleReadKeepsEveryCandidateAndItsOrder() {
        Shelf shelf = new Shelf();
        Outfits outfits = new Outfits(shelf, new ProductSearch(shelf));
        for (List<String> refused : List.of(List.<String>of(), List.of("COLOR=BLACK"), List.of("COLOR=WHITE", "MATERIAL=WOOL"), List.of("TOP:COLOR=NAVY", "TOP:MATERIAL=COTTON"), COLORS.stream().map(c -> "COLOR=" + c).toList())) {
            for (List<OutfitState.Want> wants : List.of(List.<OutfitState.Want>of(), List.of(new OutfitState.Want("TOP", Kind.COLOR, "BLUE", true)), List.of(new OutfitState.Want("TOP", Kind.SIZE, "M", true)), List.of(new OutfitState.Want("TOP", Kind.MATERIAL, "COTTON", false)))) {
                for (boolean soft : List.of(true, false)) {
                    OutfitState state = OutfitState.EMPTY.parts(List.of("TOP", "BOTTOM")).wants(wants).refused(refused);
                    List<Hit> expected = before(outfits, state, "TOP", soft);
                    shelf.reads = 0;
                    List<Hit> actual = outfits.candidates(state, "TOP", soft, COLORS.stream().filter(c -> state.refuses("TOP", Kind.COLOR, c)).toList(), Arrays.stream(com.shop.ai.search.Materials.names().split("\\|")).filter(m -> state.refuses("TOP", Kind.MATERIAL, m)).toList());
                    assertThat(actual).as("%s %s soft=%s", refused, wants, soft).containsExactlyElementsOf(expected);
                    assertThat(shelf.reads).isEqualTo(1);
                }
            }
        }
    }
}
