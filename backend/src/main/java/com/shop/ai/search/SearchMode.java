package com.shop.ai.search;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** 상품 찾기의 차례를 정하는 방법 (STB-131). HYBRID는 낱말과 의미를 합치고, MEANING은 의미만 쓴다(4번이 숨긴 시험에 올리기로 한 방식). 그 밖의 값이면 모두 지금 방법(신상품부터)이고, 도구와 지시문도 지금과 같다 */
@Configuration(proxyBeanMethods = false)
class SearchMode {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(SearchMode.class);

    /** 비어 있으면 차례를 바꾸지 않는다. meaning은 서버가 켜진 뒤 상품의 벡터를 미리 만들 때만 쓴다 */
    record Ranking(Optional<HitOrder> order, Optional<MeaningOrder> meaning, Optional<RerankOrder> rerank) implements AutoCloseable {
        static final Ranking NONE = new Ranking(Optional.empty(), Optional.empty(), Optional.empty());

        @Override public void close() {
            rerank.ifPresent(RerankOrder::close);
            meaning.ifPresent(MeaningOrder::close);
        }
    }

    /**
     * @param model   의미 점수에 쓸 모델 이름(ai/local-models.tsv). 비면 낱말 점수만이고 모델 파일을 건드리지 않는다
     * @param models  모델 파일을 둔 폴더
     * @param rerank  재정렬 모델 이름. 비면 재정렬만 꺼지고 나머지는 그대로다 (검색재정렬-1 A)
     * @param top     재정렬할 앞의 상품 수 (2~20)
     * @param vectors 상품의 벡터를 남길 파일. 비면 메모리에만
     */
    @Bean
    Ranking searchRanking(@Value("${shop.ai.search.mode:CONDITION}") String mode, @Value("${shop.ai.search.embed-model:}") String model,
                          @Value("${shop.ai.search.models-dir:}") String models, @Value("${shop.ai.search.vector-file:}") String vectors,
                          @Value("${shop.ai.search.least:0}") double least,
                          @Value("${shop.ai.search.rerank-model:}") String rerank, @Value("${shop.ai.search.rerank-top:10}") int top) {
        boolean meaningOnly = "MEANING".equals(mode);
        if (!meaningOnly && !"HYBRID".equals(mode)) return Ranking.NONE;
        if (meaningOnly && (model.isBlank() || models.isBlank())) {
            log.warn("의미만 쓰는 방식인데 모델 이름이나 폴더가 없어 지금 차례를 씀");
            return Ranking.NONE;
        }
        if (model.isBlank() || models.isBlank()) return ranking(new RankFusion(List.of(new WordOrder())), null, models, rerank, top);
        MeaningOrder meaning = new MeaningOrder(() -> TextEmbedder.open(Path.of(models), model, 2), new FileVectorStore(vectors.isBlank() ? null : Path.of(vectors)), least);
        // 의미만일 때도 합치기를 거친다: 모델이 아직 열리지 않았거나 실패하면 모두 0이라 지금 차례가 남는다
        return ranking(new RankFusion(meaningOnly ? List.of(meaning) : List.of(new WordOrder(), meaning)), meaning, models, rerank, top);
    }

    private static Ranking ranking(HitOrder order, MeaningOrder meaning, String models, String rerank, int top) {
        if (rerank.isBlank() || models.isBlank()) return new Ranking(Optional.of(order), Optional.ofNullable(meaning), Optional.empty());
        RerankOrder r = RerankOrder.opening(order, () -> LocalModel.open(Path.of(models), rerank, 512, 2), Math.clamp(top, 2, 20));
        return new Ranking(Optional.of(r), Optional.ofNullable(meaning), Optional.of(r));
    }

    /** 서버가 켜진 뒤 뒤에서 상품의 벡터를 미리 만든다. 첫 고객이 기다리지 않게 하고, 실패해도 찾기는 지금 방법으로 된다 */
    @Bean
    ApplicationListener<ApplicationReadyEvent> searchWarmUp(Ranking ranking, ObjectProvider<ProductSearch> search) {
        return ready -> ranking.meaning().ifPresent(m -> Thread.ofVirtual().name("search-warm-up").start(() -> {
            try {
                log.info("상품 벡터 준비: 새로 만든 수 {}", m.prepare(ProductSearch.docs(search.getObject().search(SearchState.EMPTY, false, false, Integer.MAX_VALUE).hits())));
            } catch (RuntimeException e) {
                log.warn("상품 벡터를 미리 만들지 못함: {}", e.toString());
            }
        }));
    }
}
