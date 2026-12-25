package com.shop.ai.search;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 상품의 벡터를 두고 견주는 곳. 지금은 메모리와 파일 하나이고(검색임베딩-2 A), 전용 벡터 DB로 바꿀 때는 이것만 새로 만든다 (사용자 조건).
 * 벡터와 품번만 안다: 고객의 글, 가격, 재고, 모델을 모른다.
 */
interface VectorStore {

    /** @param stamp 이 벡터를 만든 글과 모델의 지문. 글이나 모델이 바뀌면 달라진다 */
    record Item(String id, String stamp, float[] vector) {}

    /** 가진 것의 지문. 없는 것은 빠진다 */
    Map<String, String> stamps(Collection<String> ids);

    /** 같은 품번이 있으면 바꾼다 */
    void save(List<Item> items);

    /** 품번마다 질문과 가까운 정도, 같은 수와 같은 차례. 하나라도 없으면 예외 */
    double[] scores(float[] query, List<String> ids);
}
