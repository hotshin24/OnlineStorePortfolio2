package com.shop.product.search;

import com.shop.common.web.SalesChannel;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 낱말로 스타일을 찾는 부분. 지금은 이름에서 낱말을 찾고({@link NameStyleFinder}), 상품이 많아지면 MySQL 전문 검색(ngram)으로 바꿀 수 있게 떼어 둔다 (검색-방식 수정 B).
 * 사전, 오타, 값 읽기, 순서, 커서, 한도는 바깥({@link ProductSearchService})에 있어 어느 쪽이든 같다.
 * <p>지킬 것: 고객에게 보이는 상품만(목록과 같은 조건), 낱말이 모두 맞는 상품만, 점수는 0보다 크게, 같은 점수는 상품 번호가 큰 것부터.
 */
public interface StyleFinder {

    enum Sort { RELEVANCE, NEW, PRICE_ASC }

    /** @param after 앞 쪽의 마지막 상품. 첫 쪽은 null이고 그때만 전체 수를 센다 */
    List<Found> find(SalesChannel channel, LocalDateTime now, List<SearchTerm> terms, String gender, PriceRange price, Sort sort, Found after, int limit);

    class Found {
        public Long styleId;
        public String styleNo;
        public int score;
        public BigDecimal price;
        public LocalDateTime firstDisplayedAt;
        /** 첫 쪽에서만 */
        public Integer totalCnt;
    }

    /** @param below 이 값보다 작은 것 (미만) */
    record PriceRange(BigDecimal min, BigDecimal max, BigDecimal below) {
        public static final PriceRange ANY = new PriceRange(null, null, null);
    }
}
