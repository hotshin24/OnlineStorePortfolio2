package com.shop.ai.search;

import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * 재정렬: 앞 단계가 고른 앞의 몇 개만, 고객의 말과 상품의 글을 함께 읽는 모델로 다시 차례를 매긴다 (STB-131, 검색재정렬-1 A).
 * 앞의 몇 개 밖의 차례와 상품의 수는 바뀌지 않는다. 모델이 실패하면 앞 단계의 차례 그대로다.
 */
final class RerankOrder implements HitOrder {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RerankOrder.class);

    private final HitOrder first;
    private final LocalModel model;
    private final int top;

    RerankOrder(HitOrder first, LocalModel model, int top) {
        this.first = first;
        this.model = model;
        this.top = top;
    }

    @Override
    public double[] scores(String wish, List<Doc> docs) {
        double[] s = first.scores(wish, docs);
        // 근거가 없는(0 이하) 상품은 앞으로 올리지 않는다
        int[] head = IntStream.range(0, s.length).filter(i -> s[i] > 0).boxed().sorted(Comparator.comparingDouble((Integer i) -> s[i]).reversed()).limit(top).mapToInt(Integer::intValue).toArray();
        if (head.length < 2) return s;
        try {
            double[] again = new double[head.length];
            for (int i = 0; i < head.length; i++) {
                again[i] = model.run(wish, docs.get(head[i]).text(), "logits")[0][0];
                if (Double.isNaN(again[i])) throw new IllegalStateException("셈할 수 없는 점수");
            }
            double[] out = s.clone();
            double above = s[head[0]];   // 앞 단계의 가장 큰 점수 위에 차례대로 놓는다
            for (int i = 0; i < head.length; i++) {
                double mine = again[i];
                out[head[i]] = above + head.length - IntStream.range(0, head.length).filter(j -> again[j] > mine).count();
            }
            return out;
        } catch (RuntimeException e) {
            log.warn("재정렬 실패, 앞 단계의 차례를 씀: {}", e.getClass().getSimpleName());   // 고객의 말은 적지 않는다
            return s;
        }
    }
}
