package com.shop.product.search;

import com.shop.common.web.SalesChannel;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/** 색인 없이 이름, 분류, 컬러에서 찾는다. 상품 2만 개까지 전문 검색과 결과가 같았다 (docs/db/2-4차구현/상품검색_시험결과_2026-12-25.md) */
@Component
class NameStyleFinder implements StyleFinder {

    private final SearchMapper mapper;

    NameStyleFinder(SearchMapper mapper) { this.mapper = mapper; }

    @Override
    public List<Found> find(SalesChannel channel, LocalDateTime now, List<SearchTerm> terms, String gender, PriceRange price, Sort sort, Found after, int limit) {
        return mapper.findByName(now, channel.name(), terms, gender, price, sort.name(), after, limit);
    }
}
