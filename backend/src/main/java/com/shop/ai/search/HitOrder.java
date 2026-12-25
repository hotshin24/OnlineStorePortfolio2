package com.shop.ai.search;

import java.util.List;

/**
 * 조건에 맞은 상품이 고객의 상황 말(wish)에 얼마나 맞는지 점수를 매긴다 (STB-131). 차례만 정한다: 상품을 넣거나 빼지 못하고 가격과 재고를 알지 못한다.
 * 같은 말과 같은 상품이면 늘 같은 점수여야 한다. 더 보기와 정렬이 모델 없이 다시 찾기 때문이다. 고객의 말을 밖으로 보내지 않는다.
 */
public interface HitOrder {

    /** 점수를 매길 상품의 글. 바뀌는 값(가격, 재고, 할인)은 넣지 않는다 */
    record Doc(String styleNo, String name, String materials, String summary) {
        String text() { return String.join(" ", name == null ? "" : name, materials == null ? "" : materials, summary == null ? "" : summary); }
    }

    /** @return docs와 같은 수, 같은 차례의 점수. 클수록 맞고, 0 이하는 "근거 없음"이라 차례를 바꾸지 않는다 */
    double[] scores(String wish, List<Doc> docs);
}
