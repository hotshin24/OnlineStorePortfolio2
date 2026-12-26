package com.shop.ai.agent;

import com.shop.ai.search.BagPick;
import com.shop.ai.search.Said;
import com.shop.ai.search.SearchState;
import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SpokenBag;
import com.shop.ai.search.SpokenColors;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Call;
import com.shop.ai.tool.AiTool.Param;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.domain.ProductDetail.Color;
import com.shop.product.domain.ProductDetail.Sku;
import com.shop.product.service.ProductQueryService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.ai.tool.AiTool.row;

/**
 * 음성 쇼핑(#9)에서 담을 것 하나를 정하는 도구. 담지는 않는다: 담는 것은 화면이 한다.
 * 모델이 준 값은 후보일 뿐이고, 상품·컬러·사이즈·수량마다 고객이 말했거나 화면에서 골랐는지를 서버가 따로 확인한다 (AI-100 A).
 */
class BagTools {

    private final ProductQueryService products;

    BagTools(ProductQueryService products) { this.products = products; }

    AiTool choose() {
        return new AiTool("choose_item", "담거나 고를 상품 하나를 확인한다. 고객이 말한 것만 넣고 말하지 않은 칸은 비운다. ready가 true일 때만 담을 수 있다. needs는 고객에게 물어야 할 것, problem은 담을 수 없는 까닭", List.of(
                ToolKit.styleNo(true), Param.text("color", "컬러 이름", false, 1, 40), Param.no("size", "사이즈. 예: M, W30, S250, FREE", false, "[A-Z0-9]{1,10}").notKept(), Param.number("qty", "수량", false, 1, 99)),
                null, Scope.NONE, true, Set.of("styleNo", "styleNm", "color", "size", "price", "qty", "ready", "needs", "problem", "colorOptions", "sizeOptions"), 1, this::run);
    }

    private Rows run(Call c) {
        String no = c.code("styleNo");
        Map<String, Object> cond = row("styleNo", no);
        ProductDetail d = ToolKit.visible(products, SalesChannel.PC, no);
        if (d == null) return new Rows(List.of(), 0, Map.of(), cond);
        Picking p = new Picking(d, c.talk(), products.colorFamilies());
        BagPick b = p.pick(c.text("color"), c.code("size"), c.number("qty", 0));
        Sku k = p.sku;
        return new Rows(List.of(row("styleNo", no, "styleNm", d.styleNm, "color", b.color(), "size", b.size(), "price", k == null ? null : ToolKit.won(k.salePriceAmt), "qty", b.qty(), "ready", b.ready(), "needs", b.needs(), "problem", b.problem(),
                "colorOptions", b.colors(), "sizeOptions", b.sizes())), 1, Map.of(), cond, b);
    }

    /** 상품 하나에서 고르기. 확인은 이번 말, 화면에서 고른 것, 앞에서 확인해 둔 것의 차례로 한다 */
    private static final class Picking {
        private final ProductDetail d;
        private final AiTool.Screen screen;
        private final SearchState state;
        private final SpokenBag spoken;
        private final Said said;
        private final Map<String, String> families;
        private final BagPick.Pending before;
        private Sku sku;

        Picking(ProductDetail d, AiTool.Talk talk, Map<String, String> families) {
            this.d = d;
            this.screen = talk.screen();
            this.state = talk.state() instanceof SearchState s ? s : SearchState.EMPTY;
            this.spoken = new SpokenBag(talk.said());
            this.said = new Said(spoken.text(), List::of);
            this.families = families;
            BagPick.Pending b = screen.pending();
            this.before = b != null && b.styleNo().equals(d.styleNo) && !spoken.refuses() && (spoken.asks() || spoken.acknowledgement() || answers()) ? b : null;
        }

        /** 되물은 것에 답했는가: 수량, 이 상품의 색이나 사이즈를 말했다. 다른 이야기로 넘어갔으면 앞의 부탁을 잇지 않는다 */
        private boolean answers() {
            return spoken.qty() != null || d.colors.stream().anyMatch(this::named) || d.colors.stream().flatMap(x -> x.skus.stream()).anyMatch(k -> said.mentions(Kind.SIZE, k.sizeCd));
        }

        BagPick pick(String color, String size, int qty) {
            List<String> needs = new ArrayList<>();
            if (!product()) needs.add("PRODUCT");
            String problem = null;

            Color picked = color(color);
            if (picked == null && color != null) problem = "NOT_FOUND";
            if (picked == null || !colorTold(picked)) needs.add("COLOR");

            List<Sku> all = picked == null ? List.of() : picked.skus;
            List<String> spokenSizes = d.colors.stream().flatMap(x -> x.skus.stream()).map(k -> k.sizeCd).distinct().filter(z -> said.mentions(Kind.SIZE, z)).toList();
            String wanted = size != null ? size : spokenSizes.size() == 1 ? spokenSizes.getFirst() : before != null && before.size() != null ? before.size() : screen.sku() != null && screen.sku().styleNo().equals(d.styleNo) ? screen.sku().sizeCd() : null;
            sku = all.size() == 1 && wanted == null ? all.getFirst() : all.stream().filter(k -> k.sizeCd.equals(wanted)).findFirst().orElse(null);
            if (sku == null && picked != null && wanted != null) problem = "NOT_FOUND";
            if ((wanted == null && sku == null) || !sizeTold(sku == null ? wanted : sku.sizeCd, all.size() == 1)) needs.add("SIZE");

            Integer told = spoken.qty() != null ? spoken.qty() : before == null ? null : before.qty();
            int n = told != null ? told : qty > 0 ? qty : 1;   // 들은 수가 모델이 준 수와 다르면 들은 수를 쓴다
            if (told == null) needs.add("QTY");

            if (sku != null && problem == null) problem = !sku.purchasable ? "SOLD_OUT" : n > Math.min(99, limit(sku)) ? "LIMIT" : null;
            if (problem == null && d.colors.stream().flatMap(x -> x.skus.stream()).noneMatch(k -> k.purchasable)) problem = "SOLD_OUT";
            return new BagPick(d.styleNo, d.styleNm, picked == null ? null : picked.colorCd, picked == null ? null : picked.colorDisplayNm, sku == null ? wanted : sku.sizeCd, sku == null ? null : sku.skuId, n, List.copyOf(needs), problem,
                    spoken.asks() || before != null, d.colors.stream().filter(x -> x.skus.stream().anyMatch(k -> k.purchasable)).map(x -> x.colorDisplayNm).toList(), all.stream().filter(k -> k.purchasable).map(k -> k.sizeCd).toList());
        }

        private int limit(Sku k) { return k.perOrderLimitQty != null ? k.perOrderLimitQty : d.perOrderLimitQty != null ? d.perOrderLimitQty : 99; }

        /** 어느 상품인지: 차례를 말했으면 그 차례만 본다. 아니면 보고 있는 상품, 품번, 화면에 하나뿐인 상품 */
        private boolean product() {
            if (spoken.ordered()) return d.styleNo.equals(spoken.nth(state.last()));
            if (before != null || said.styleNo(d.styleNo)) return true;
            if (screen.styleNo() != null) return screen.styleNo().equals(d.styleNo);
            return screen.sku() != null ? screen.sku().styleNo().equals(d.styleNo) : state.last().equals(List.of(d.styleNo));
        }

        private Color color(String asked) {
            List<Color> named = d.colors.stream().filter(this::named).toList();
            if (named.size() == 1 && (asked == null || asked.equalsIgnoreCase(families.get(named.getFirst().colorCd)))) return named.getFirst();
            if (asked != null) {
                List<Color> same = d.colors.stream().filter(x -> asked.equalsIgnoreCase(x.colorDisplayNm) || asked.equalsIgnoreCase(x.colorCd)).toList();
                if (same.isEmpty()) same = d.colors.stream().filter(x -> asked.equalsIgnoreCase(families.get(x.colorCd))).toList();
                return same.size() == 1 ? same.getFirst() : null;
            }
            if (d.colors.size() == 1) return d.colors.getFirst();
            String code = before != null && before.colorCd() != null ? before.colorCd() : screen.sku() != null && screen.sku().styleNo().equals(d.styleNo) ? screen.sku().colorCd() : null;
            return code == null ? null : d.colors.stream().filter(x -> x.colorCd.equals(code)).findFirst().orElse(null);
        }

        private boolean colorTold(Color x) {
            if (d.colors.size() == 1) return true;
            List<Color> named = d.colors.stream().filter(this::named).toList();
            if (!named.isEmpty()) return named.equals(List.of(x));   // 말한 색이 이 상품의 하나만 가리킬 때
            if (before != null && x.colorCd.equals(before.colorCd())) return true;
            if (screen.sku() != null) return screen.sku().styleNo().equals(d.styleNo) && screen.sku().colorCd().equals(x.colorCd);
            List<String> asked = state.values(Kind.COLOR);   // 앞에서 "검은 코트"를 찾았고 그 색이 하나뿐일 때
            return state.required(Kind.COLOR) && asked.size() == 1 && d.colors.stream().filter(y -> asked.getFirst().equals(families.get(y.colorCd))).toList().equals(List.of(x));
        }

        private boolean named(Color x) {
            List<Color> exact = d.colors.stream().filter(c -> SpokenColors.exact(spoken.text(), c.colorDisplayNm)).toList();
            if (!exact.isEmpty()) return exact.contains(x);
            String f = families.get(x.colorCd), name = x.colorDisplayNm == null ? "" : x.colorDisplayNm.toLowerCase(java.util.Locale.ROOT);
            return SpokenColors.mentions(spoken.text(), name) || f != null && Kind.COLOR.accepts(f) && said.mentions(Kind.COLOR, f);
        }

        private boolean sizeTold(String size, boolean only) {
            if (size == null) return false;
            if (only) return true;
            List<String> named = d.colors.stream().flatMap(x -> x.skus.stream()).map(k -> k.sizeCd).distinct().filter(z -> said.mentions(Kind.SIZE, z)).toList();
            if (!named.isEmpty()) return named.equals(List.of(size));
            if (before != null && size.equals(before.size())) return true;
            if (screen.sku() != null) return screen.sku().styleNo().equals(d.styleNo) && screen.sku().sizeCd().equals(size);
            return state.required(Kind.SIZE) && state.values(Kind.SIZE).equals(List.of(size));
        }
    }
}
