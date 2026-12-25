package com.shop.ai.outfit;

import com.shop.ai.outfit.OutfitBuilder.Outfit;
import com.shop.ai.outfit.OutfitBuilder.Piece;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.outfit.OutfitState.Want;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.Said;
import com.shop.ai.search.SearchAnswer.Button;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.BadArgument;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.web.SalesChannel;
import com.shop.product.service.ProductQueryService;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/**
 * 스타일리스트의 도구. 예산과 재고를 지키는 묶음은 서버가 만들고 모델은 그 번호를 고른다. 가격을 더하는 것도 서버다.
 * 성별, 예산, 사이즈는 고객이 말한 것만 받는다. 모델이 짐작한 것은 쓰지 않고 notApplied로 알린다 (AI-104 B, AI-126).
 */
public class OutfitTools {

    static final int SETS = 12;
    private static final int WON = 100_000_000;
    private static final String PART = String.join("|", OutfitState.PARTS.keySet());

    private final ProductQueryService products;
    private final Outfits outfits;

    public OutfitTools(ProductQueryService products, Outfits outfits) {
        this.products = products;
        this.outfits = outfits;
    }

    /**
     * 한 실행 안에서: 앞 호출이 바꾼 상태와 이미 준 묶음. 묶음은 같은 조건으로 다시 부를 때만 이어진다: 조건이 바뀌면 앞의 것은 고를 수 없다
     *
     * @param count 지금까지 붙인 번호. 조건이 바뀌어도 이어 가서 앞의 번호가 다른 묶음을 가리키지 않는다
     */
    private record Memo(OutfitState state, List<String> keep, Map<String, List<Item>> sets, int count) {
        Memo failed(OutfitState s) { return new Memo(s, List.of(), Map.of(), count); }
    }

    private static String some(String one, int max) { return "(?:" + one + ")(?:,(?:" + one + ")){0," + (max - 1) + "}"; }

    public AiTool sets() {
        return new AiTool("outfit_sets", "Build complete outfits from products that can be bought now. Every set keeps the budget; the total is calculated here. Give only what the shopper just added or changed; the rest stays as it was. "
                + "\"sets\" lists the choices like \"S3: styleNo + styleNo = total\". The rows describe each product once. If there are no sets, \"problem\" says why and the shopper gets buttons. \"notApplied\" lists values you gave that the shopper did not say; they were ignored.",
                List.of(Param.code("gender", "MALE for men, FEMALE for women, only if the shopper said it", false, Set.of("MALE", "FEMALE")).notKept(),
                        Param.no("parts", "2-6 of " + PART.replace("|", ", ") + ". DRESS replaces TOP and BOTTOM. First call: required. Things the shopper already owns are not parts", false, some(PART, 6)),
                        Param.number("maxTotal", "Total price at most, in won (\"up to\", \"around\")", false, 1, WON).notKept(), Param.number("totalBelow", "Total price less than, in won (\"under\")", false, 2, WON).notKept(),
                        Param.no("want", "Per part, e.g. TOP:COLOR=BLACK,SHOES:SIZE=S250. COLOR is one of the color families, MATERIAL a fiber such as WOOL, SIZE a size the shopper said", false, some("(?:" + PART + "):(?:COLOR|MATERIAL|SIZE)=[A-Z0-9]{1,20}", 8)).notKept(),
                        Param.no("keep", "Parts of the current outfit to keep when only the others should change", false, some(PART, 5)),
                        Param.code("startWithThis", "Y to build around the product the shopper is looking at. Its part must be in parts", false, Set.of("Y")),
                        Param.no("exclude", "styleNo of products the shopper does not want", false, some(SearchState.STYLE_NO.pattern(), 10)),
                        Param.code("more", "Y for different sets than the ones already given", false, Set.of("Y"))),
                null, Scope.NONE, true, Set.of("part", "styleNo", "styleNm", "price", "colors", "materials", "summary", "sets", "cheapestTotal", "problem", "notApplied", "relaxed", "soldOutParts"), SETS * 6, this::run);
    }

    private Rows run(Call c) {
        if (c.args().get("maxTotal") != null && c.args().get("totalBelow") != null) throw new BadArgument("maxTotal과 totalBelow");
        Memo memo = c.talk().run() != null && c.talk().run().get() instanceof Memo m ? m : new Memo(c.talk().state() instanceof OutfitState x ? x : OutfitState.EMPTY, List.of(), Map.of(), 0);
        List<String> notApplied = new ArrayList<>(), keep = new ArrayList<>(list(c, "keep"));
        OutfitState s;
        try {
            s = change(c, memo.state, new Said(c.talk().said(), () -> products.categories(SalesChannel.PC)), notApplied);
            if (c.code("startWithThis") != null && c.talk().screen().styleNo() != null) {
                var d = products.detail(SalesChannel.PC, c.talk().screen().styleNo());
                String part = OutfitState.partOf(d.categoryPathKeyVal);
                if (part == null || !s.parts().contains(part)) throw new BadArgument(part == null ? "이 상품으로는 코디를 만들 수 없음" : "parts에 " + part + "를 넣어 주세요");
                s = s.start(new Item(part, d.styleNo, null));
                if (s.gender() == null && Kind.GENDER.accepts(d.targetGenderCd)) s = s.gender(d.targetGenderCd);   // 보고 있는 상품의 성별
                keep.add(part);
            }
        } catch (IllegalArgumentException e) {
            throw new BadArgument(e.getMessage());
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        if (!notApplied.isEmpty()) summary.put("notApplied", notApplied);
        if (s.gender() == null) return none(c, memo.failed(s), summary, "ASK_GENDER", new Choices("Is this for men or women?", List.of(new Button(1, "SET", "GENDER", "MALE", "Men", null), new Button(2, "SET", "GENDER", "FEMALE", "Women", null)), ""));

        List<List<Piece>> parts = new ArrayList<>();
        Map<String, Map<String, Hit>> hits = new LinkedHashMap<>();
        List<String> relaxed = new ArrayList<>(), soldOut = new ArrayList<>();
        Map<String, Outfits.Line> now = new LinkedHashMap<>();
        if (!keep.isEmpty()) outfits.lines(s).forEach(l -> now.put(l.item().part(), l));
        for (String part : s.parts()) {
            Outfits.Line kept = keep.contains(part) ? now.get(part) : null;
            if (kept != null && kept.price() == null) {
                soldOut.add(part);
                kept = null;
            }
            List<Hit> found = outfits.candidates(s, part, true);
            if (found.isEmpty() && s.wants().stream().anyMatch(w -> w.part().equals(part) && !w.must())) {   // 모델이 고른 색이나 소재만 푼다
                found = outfits.candidates(s, part, false);
                if (!found.isEmpty()) {
                    s.wants().stream().filter(w -> w.part().equals(part) && !w.must()).forEach(w -> relaxed.add(part + ":" + w.kind() + "=" + w.value()));
                    s = s.wants(s.wants().stream().filter(w -> !w.part().equals(part) || w.must()).toList());
                }
            }
            if (found.isEmpty() && kept == null) return empty(c, memo.failed(s), summary, part);
            Map<String, Hit> byNo = new LinkedHashMap<>();
            found.forEach(h -> byNo.put(h.styleNo(), h));
            hits.put(part, byNo);
            parts.add(kept != null ? List.of(new Piece(kept.item().styleNo(), kept.price())) : Outfits.pieces(found));
        }
        if (!relaxed.isEmpty()) summary.put("relaxed", relaxed);
        if (!soldOut.isEmpty()) summary.put("soldOutParts", soldOut);

        Map<String, List<Item>> before = s.equals(memo.state) && keep.equals(memo.keep) ? memo.sets : Map.of();
        boolean more = c.code("more") != null;
        Set<List<String>> given = new HashSet<>();
        if (more) {
            before.values().forEach(x -> given.add(x.stream().map(Item::styleNo).toList()));
            given.add(s.now().stream().map(Item::styleNo).toList());
        }
        OutfitBuilder.Sets made = OutfitBuilder.build(parts, s.budget(), SETS + given.size());
        List<Outfit> fresh = made.outfits().stream().filter(o -> !given.contains(o.pieces().stream().map(Piece::styleNo).toList())).limit(SETS).toList();
        if (made.cheapest() != null) summary.put("cheapestTotal", made.cheapest());
        if (made.outfits().isEmpty()) return overBudget(c, memo.failed(s), summary, made.cheapest());
        if (fresh.isEmpty()) return none(c, new Memo(s, keep, before, memo.count), summary, "NO_MORE_SETS", null);

        Map<String, List<Item>> all = new LinkedHashMap<>(before);
        int count = memo.count;
        List<String> lines = new ArrayList<>();
        Map<String, Map<String, Object>> rows = new LinkedHashMap<>();
        for (Outfit o : fresh) {
            String no = "S" + ++count;
            List<Item> items = new ArrayList<>();
            for (int i = 0; i < o.pieces().size(); i++) {
                String part = s.parts().get(i), style = o.pieces().get(i).styleNo();
                Hit h = hits.get(part).get(style);
                Outfits.Line k = now.get(part);
                items.add(new Item(part, style, h != null ? h.colorCd() : k == null ? null : k.item().colorCd()));
                rows.computeIfAbsent(style, x -> h != null ? line(part, h) : row("part", part, "styleNo", style, "styleNm", k == null || k.card() == null ? null : k.card().styleNm, "price", k == null ? null : k.price()));
            }
            all.put(no, items);
            lines.add(no + ": " + String.join(" + ", o.pieces().stream().map(Piece::styleNo).toList()) + " = " + o.total());
        }
        summary.put("sets", lines);
        remember(c, new Memo(s, keep, all, count));
        return new Rows(List.copyOf(rows.values()), rows.size(), summary, row("parts", String.join(",", s.parts())), new OutfitTurn(s, all, null));
    }

    private static OutfitState change(Call c, OutfitState s, Said said, List<String> notApplied) {
        String g = c.code("gender");
        if (g != null && !g.equals(s.gender())) {
            if (said.mentions(Kind.GENDER, g)) s = s.gender(g);
            else notApplied.add("gender");
        }
        List<String> parts = list(c, "parts");
        if (!parts.isEmpty()) s = s.parts(parts);
        else if (s.parts().isEmpty()) throw new BadArgument("parts를 주세요");
        for (String name : List.of("maxTotal", "totalBelow")) if (c.args().get(name) instanceof Integer v) {
            boolean under = name.equals("totalBelow");
            long max = under ? v - 1L : v;
            if (s.maxTotal() != null && s.maxTotal() == max) continue;
            if (said.mentions(Kind.MAX_PRICE, v.toString()) || said.money()) s = s.budget(max, under);
            else notApplied.add(name);
        }
        Map<String, List<Want>> byPart = new LinkedHashMap<>();
        for (String w : list(c, "want")) {
            String[] x = w.split("[:=]");
            Want want = new Want(x[0], Kind.valueOf(x[1]), x[2], said.mentions(Kind.valueOf(x[1]), x[2]));
            if (!s.parts().contains(want.part())) throw new BadArgument("고르지 않은 부위");
            boolean had = s.wants().stream().anyMatch(y -> y.part().equals(want.part()) && y.kind() == want.kind() && y.value().equals(want.value()));
            if (had) continue;
            if (want.kind() == Kind.SIZE && !want.must() || !want.must() && s.wants().stream().anyMatch(y -> y.part().equals(want.part()) && y.kind() == want.kind() && y.must())) {
                notApplied.add(want.part() + ":" + want.kind());   // 말하지 않은 사이즈, 고객이 정한 것을 바꾸려는 짐작
                continue;
            }
            byPart.computeIfAbsent(want.part() + want.kind(), k -> new ArrayList<>()).add(want);
        }
        if (!byPart.isEmpty()) {
            List<Want> all = new ArrayList<>(s.wants().stream().filter(y -> !byPart.containsKey(y.part() + y.kind())).toList());
            byPart.values().forEach(all::addAll);
            s = s.wants(all);
        }
        if (said.rejects()) {
            OutfitState seen = s;
            s = s.exclude(list(c, "exclude").stream().filter(no -> seen.now().stream().anyMatch(i -> i.styleNo().equals(no)) || said.styleNo(no)).toList());
        }
        return s;
    }

    /** 한 부위에 살 상품이 없다. 모자와 스카프는 공용이라 성별을 가리면 없을 수 있다: 넣지 않고 단추로 묻는다 */
    private Rows empty(Call c, Memo m, Map<String, Object> summary, String part) {
        OutfitState s = m.state;
        List<Button> out = new ArrayList<>();
        if (!s.anyGender().contains(part)) {
            int n = outfits.candidates(s.anyGender(part), part, false).size();
            if (n > 0) out.add(new Button(1, "SET", "ANY_GENDER", part, "Any gender (" + n + ")", n));
        }
        without(s, List.of(part), out);
        return none(c, m, summary, "NOTHING_FOR_" + part, out.isEmpty() ? null : new Choices("There is nothing to buy for " + name(part) + " right now. What would you like to do?", out, ""));
    }

    private Rows overBudget(Call c, Memo m, Map<String, Object> summary, long cheapest) {
        List<Button> out = new ArrayList<>();
        if (cheapest <= WON) out.add(new Button(1, "SET", "MAX_PRICE", String.valueOf(cheapest), "Up to ₩" + NumberFormat.getIntegerInstance(Locale.US).format(cheapest), null));
        without(m.state, m.state.parts().reversed(), out);
        return none(c, m, summary, "OVER_BUDGET", new Choices("The lowest total for these pieces is ₩" + NumberFormat.getIntegerInstance(Locale.US).format(cheapest) + ". What would you like to change?", out.subList(0, Math.min(4, out.size())), ""));
    }

    private static void without(OutfitState s, List<String> parts, List<Button> out) {
        if (s.parts().size() > 2) parts.forEach(p -> out.add(new Button(out.size() + 1, "REMOVE", "PART", p, "Without " + name(p), null)));
    }

    static String name(String part) {
        return switch (part) {
            case "OUTER" -> "outerwear";
            case "TOP" -> "a top";
            case "BOTTOM" -> "bottoms";
            case "DRESS" -> "a dress";
            case "SHOES" -> "shoes";
            case "HAT" -> "a hat";
            case "SCARF" -> "a scarf";
            default -> "a bag";
        };
    }

    private static Rows none(Call c, Memo m, Map<String, Object> summary, String problem, Choices offer) {
        remember(c, m);
        summary.put("problem", problem);
        return new Rows(List.of(), 0, summary, row("parts", String.join(",", m.state.parts())), new OutfitTurn(m.state, m.sets, offer));
    }

    private static void remember(Call c, Memo m) { if (c.talk().run() != null) c.talk().run().set(m); }

    private static List<String> list(Call c, String name) { return c.code(name) == null ? List.of() : Arrays.stream(c.code(name).split(",")).distinct().toList(); }

    private static Map<String, Object> line(String part, Hit h) {
        String text = h.summary() == null || h.summary().length() <= 120 ? h.summary() : h.summary().substring(0, 120);
        return row("part", part, "styleNo", h.styleNo(), "styleNm", h.styleNm(), "price", h.price(), "colors", h.colors(), "materials", h.materials(), "summary", text);
    }
}
