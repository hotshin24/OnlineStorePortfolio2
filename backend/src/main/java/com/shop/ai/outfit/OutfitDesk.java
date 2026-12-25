package com.shop.ai.outfit;

import com.shop.ai.outfit.OutfitBuilder.Piece;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.run.AiRunService;
import com.shop.ai.search.PerMinute;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.SearchState;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.product.domain.BagSku;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 고객이 코디의 한 부위를 바꾸거나 사이즈를 고를 때. 모델을 부르지 않고 저장하지 않는다. 가격, 재고, 합계는 누를 때마다 서버가 다시 낸다 */
@Service
public class OutfitDesk {

    static final int SWAPS = 3;

    /**
     * @param items    화면의 코디. 부위의 수와 차례는 답과 같아야 하고 상품은 고객이 바꾼 것일 수 있다
     * @param swapPart 바꿀 상품을 볼 부위, 합계만 다시 내면 null
     * @param skip     이미 본 후보
     */
    public record Request(String conversationNo, String runNo, List<Picked> items, String swapPart, List<String> skip) {}

    /**
     * @param skuId   고른 사이즈, 고르기 전이면 null
     * @param include 합계에 넣고 담을 것인가. 고객이 체크를 끄면 false, 비우면 넣는다 (AI-245 B)
     */
    public record Picked(String part, String styleNo, String colorCd, Long skuId, Boolean include) {
        public Picked(String part, String styleNo, String colorCd, Long skuId) { this(part, styleNo, colorCd, skuId, null); }

        boolean in() { return !Boolean.FALSE.equals(include); }
    }

    /** @param cheapestTotalAmt 예산 안에 바꿀 것이 없을 때, 바꾸면 가장 싼 합계 */
    public record Swaps(List<Map<String, Object>> products, Long cheapestTotalAmt) {}

    public record Response(Map<String, Object> outfit, Swaps swaps) {}

    private final AiRunService runs;
    private final Outfits outfits;
    private final ProductQueryService products;
    private final PerMinute limit;

    public OutfitDesk(AiRunService runs, Outfits outfits, ProductQueryService products, Clock clock) {
        this.runs = runs;
        this.outfits = outfits;
        this.products = products;
        this.limit = new PerMinute(60, clock);
    }

    public Response change(AiSubject.Member me, SalesChannel channel, Request q) {
        runs.requireSignedIn(me, OutfitConversation.AGENT);
        limit.check(me.memberId());
        AiRunService.LastAnswer last = runs.lastAnswer(me, OutfitConversation.AGENT, q.conversationNo());
        OutfitState saved = OutfitConversation.saved(last.answer());
        if (!last.runNo().equals(q.runNo()) || saved.now().isEmpty()) throw new BusinessException(ErrorCode.AI_STATE_CHANGED, "Your outfit has changed. Please check the latest answer and try again.");
        if (q.items() == null || !q.items().stream().map(Picked::part).toList().equals(saved.now().stream().map(Item::part).toList())
                || q.items().stream().anyMatch(i -> i.styleNo() == null || !SearchState.STYLE_NO.matcher(i.styleNo()).matches() || i.colorCd() != null && !i.colorCd().matches("[A-Z0-9]{1,10}"))
                || q.items().stream().map(Picked::styleNo).distinct().count() < q.items().size() || q.skip() != null && q.skip().size() > 100) throw invalid();

        OutfitState s = saved.pick(q.items().stream().map(i -> new Item(i.part(), i.styleNo(), i.colorCd())).toList());
        List<Outfits.Line> lines = outfits.lines(s);
        List<Long> skuIds = q.items().stream().map(Picked::skuId).filter(java.util.Objects::nonNull).toList();
        Map<Long, BagSku> skus = skuIds.isEmpty() ? Map.of() : products.bagSkus(channel, skuIds).stream().collect(Collectors.toMap(k -> k.skuId, Function.identity()));
        List<Map<String, Object>> items = new ArrayList<>();
        List<Long> prices = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Outfits.Line l = lines.get(i);
            Long id = q.items().get(i).skuId();
            BagSku k = id == null ? null : skus.get(id);
            if (k != null && !k.styleNo.equals(l.item().styleNo())) throw invalid();
            Long price = id == null ? l.price() : k == null || !k.purchasable ? null : Long.valueOf(k.salePriceAmt.longValueExact());
            boolean in = q.items().get(i).in();
            prices.add(in ? price : Long.valueOf(0));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("part", l.item().part());
            m.put("styleNo", l.item().styleNo());
            m.put("colorCd", k != null ? k.colorCd : l.colorCd());
            m.put("skuId", id);
            m.put("included", in);
            m.put("sizeCd", k == null ? null : k.sizeCd);
            m.put("perOrderLimitQty", k == null ? null : k.perOrderLimitQty);
            m.put("priceAmt", price);
            m.put("inStock", price != null);
            m.put("sizes", s.sizes(l.item().part()));
            m.put("product", l.card());
            items.add(m);
        }
        return new Response(Outfits.totals(s, items, prices), q.swapPart() == null ? null : swaps(channel, s, q, prices));
    }

    /** 고객이 말한 조건과 예산을 지키는 것 가운데 지금 값과 비슷한 순서로 셋 */
    private Swaps swaps(SalesChannel channel, OutfitState s, Request q, List<Long> prices) {
        int at = s.now().stream().map(Item::part).toList().indexOf(q.swapPart());
        if (at < 0) throw invalid();
        List<Piece> now = new ArrayList<>();
        // 품절인 다른 줄은 0원으로 두면 예산을 잘못 남긴다: 그 줄을 먼저 바꿔야 합계를 안다. 바꾸는 줄 자신은 품절이어도 된다
        boolean unknown = false;
        for (int i = 0; i < prices.size(); i++) {
            unknown |= i != at && prices.get(i) == null;
            now.add(new Piece(s.now().get(i).styleNo(), prices.get(i) == null ? 0 : prices.get(i)));
        }
        long rest = now.stream().mapToLong(Piece::price).sum() - now.get(at).price(), was = now.get(at).price();
        List<Hit> hits = outfits.candidates(s, q.swapPart(), true);
        List<Piece> ok = OutfitBuilder.swaps(now, at, Outfits.pieces(hits), s.budget());
        List<String> skip = q.skip() == null ? List.of() : q.skip();
        Map<String, Hit> byNo = hits.stream().collect(Collectors.toMap(Hit::styleNo, Function.identity()));
        List<Piece> three = ok.stream().filter(p -> !skip.contains(p.styleNo())).sorted(Comparator.comparingLong(p -> Math.abs(p.price() - was))).limit(SWAPS).toList();
        Map<String, Long> price = three.stream().collect(Collectors.toMap(Piece::styleNo, Piece::price));
        boolean total = !unknown;
        List<Map<String, Object>> cards = products.cards(channel, three.stream().map(Piece::styleNo).toList()).stream().map(c -> card(c, byNo.get(c.styleNo), price.get(c.styleNo), total ? rest + price.get(c.styleNo) : null)).toList();
        Long cheapest = !ok.isEmpty() || unknown ? null : hits.stream().filter(h -> now.stream().noneMatch(p -> p.styleNo().equals(h.styleNo()))).map(h -> rest + h.price().longValueExact()).min(Comparator.naturalOrder()).orElse(null);
        return new Swaps(cards, cheapest);
    }

    private static Map<String, Object> card(ProductCard c, Hit h, long price, Long total) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("product", c);
        m.put("colorCd", h.colorCd());
        m.put("priceAmt", price);
        m.put("totalAmt", total);
        return m;
    }

    private static BusinessException invalid() { return new BusinessException(ErrorCode.AI_INPUT_INVALID, "Please check your outfit and try again."); }
}
