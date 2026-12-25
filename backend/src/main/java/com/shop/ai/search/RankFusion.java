package com.shop.ai.search;

import java.util.List;
import java.util.stream.IntStream;

/**
 * 여러 점수를 합친다 (Reciprocal Rank Fusion): 점수의 크기가 아니라 등수로 더한다. 낱말 점수와 의미 점수는 크기의 뜻이 달라 바로 더할 수 없다.
 * 하나가 실패하면 나머지로 셈하고, 모두 실패하면 모두 0이라 지금 차례가 그대로 남는다.
 */
final class RankFusion implements HitOrder {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RankFusion.class);
    /** 흔히 쓰는 값. 앞의 몇 등이 지나치게 커지지 않게 한다 [제안: 평가의 조율용 질문으로 다시 정함] */
    private static final int K = 60;

    private final List<HitOrder> orders;

    RankFusion(List<HitOrder> orders) { this.orders = List.copyOf(orders); }

    @Override
    public double[] scores(String wish, List<Doc> docs) {
        double[] out = new double[docs.size()];
        for (HitOrder o : orders) {
            double[] s;
            try {
                s = o.scores(wish, docs);
                if (s.length != docs.size()) throw new IllegalStateException("점수의 수");
            } catch (RuntimeException e) {
                log.warn("검색 차례 점수 실패: {} {}", o.getClass().getSimpleName(), e.getClass().getSimpleName());   // 고객의 말은 적지 않는다
                continue;
            }
            for (int i = 0; i < out.length; i++) if (s[i] > 0) {
                double mine = s[i];
                out[i] += 1.0 / (K + 1 + IntStream.range(0, s.length).filter(j -> s[j] > mine).count());   // 같은 점수는 같은 등수
            }
        }
        return out;
    }
}
