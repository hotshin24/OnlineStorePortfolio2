package com.shop.ai.outfit;

import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.product.service.ProductQueryService;

import java.util.List;

/** 잴 때만: 고치기 전(299e6362a)의 찾기 */
public class OutfitsBefore extends Outfits {
    private final ProductQueryService products;
    private final ProductSearch search;

    public OutfitsBefore(ProductQueryService products, ProductSearch search) {
        super(products, search);
        this.products = products;
        this.search = search;
    }

    @Override List<Hit> candidates(OutfitState s, String part, boolean softToo) {
        java.util.Set<String> sets = products.setStyleNos();
        return search.search(s.search(part, softToo), false, false, Integer.MAX_VALUE).hits().stream().filter(h -> !sets.contains(h.styleNo())).toList();
    }
}
