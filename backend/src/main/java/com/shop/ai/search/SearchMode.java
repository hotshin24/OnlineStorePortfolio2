package com.shop.ai.search;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.Optional;

/** 상품 찾기의 차례를 정하는 방법 (STB-131). HYBRID가 아니면 모두 지금 방법(신상품부터)이고, 도구와 지시문도 지금과 같다 */
@Configuration(proxyBeanMethods = false)
class SearchMode {

    /** 비어 있으면 차례를 바꾸지 않는다 */
    record Ranking(Optional<HitOrder> order) {
        static final Ranking NONE = new Ranking(Optional.empty());
    }

    @Bean
    Ranking searchRanking(@Value("${shop.ai.search.mode:CONDITION}") String mode) {
        return "HYBRID".equals(mode) ? new Ranking(Optional.of(new RankFusion(List.of(new WordOrder())))) : Ranking.NONE;   // 의미 점수는 임베딩 모델이 승인된 뒤 더한다
    }
}
