package com.shop.ai.search;

import com.shop.ai.search.HitOrder.Doc;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 실제 로컬 모델을 연 채로 검색 스위치를 켜고 끈다 (STB-131, 검색재정렬-1 A). 품질은 재지 않는다: 품질은 SearchEvalTest와 독립 채점이 본다.
 * 모델 파일을 둔 폴더(SHOP_AI_MODELS_DIR)가 있을 때만 돈다. DB와 네트워크를 쓰지 않는다.
 */
@EnabledIfEnvironmentVariable(named = "SHOP_AI_MODELS_DIR", matches = ".+")
class RerankLiveTest {

    static final String DIR = System.getenv("SHOP_AI_MODELS_DIR"), WISH = "something waterproof for a rainy day";
    static final int TOP = 5;

    /** 상품 24개. 비옷은 뒤쪽에 한 벌뿐 */
    static final List<Doc> DOCS = IntStream.range(0, 24).mapToObj(i -> i == 19
            ? new Doc("S19", "Hooded Rain Jacket", "Nylon", "Waterproof shell that keeps you dry in heavy rain")
            : new Doc("S" + i, List.of("Wool Coat", "Silk Dress", "Linen Shirt", "Denim Jeans", "Leather Bag", "Cotton Tee").get(i % 6) + " " + i, "Fabric " + i, "Everyday piece number " + i)).toList();

    /** 앞 단계의 자리에 놓는 차례. 비옷은 TOP 안의 네 번째 */
    static final HitOrder FIRST = (w, d) -> IntStream.range(0, d.size()).mapToDouble(i -> i == 19 ? 21.5 : 24 - i).toArray();

    private static List<Integer> order(double[] s) {
        return IntStream.range(0, s.length).boxed().sorted(Comparator.comparingDouble((Integer i) -> -s[i])).toList();
    }

    private static void model(String name) { assumeTrue(Files.isDirectory(Path.of(DIR, name)), name + " 파일이 없음"); }

    /** 뒤에서 여는 모델이 열려 차례가 바뀔 때까지 */
    private static double[] untilChanged(HitOrder o, String wish, List<Doc> docs, double[] before) throws InterruptedException {
        long end = System.nanoTime() + Duration.ofMinutes(3).toNanos();
        double[] s = o.scores(wish, docs);
        while (Arrays.equals(s, before) && System.nanoTime() < end) {
            Thread.sleep(200);
            s = o.scores(wish, docs);
        }
        return s;
    }

    @ParameterizedTest
    @ValueSource(strings = {"rerank-mminilm-int8", "rerank-gte-int8"})
    @DisplayName("재정렬을 켜면 앞의 5개 안에서만 차례가 바뀌고, 말에 맞는 상품이 맨 앞으로 온다. 여는 동안에는 앞 단계의 차례이고, 같은 말이면 늘 같다")
    void reordersOnlyTheHead(String name) throws Exception {
        model(name);
        double[] before = FIRST.scores(WISH, DOCS);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        try (RerankOrder r = RerankOrder.opening(FIRST, () -> {
            try { go.await(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
            return LocalModel.open(Path.of(DIR), name, 512, 2);
        }, TOP)) {
            assertThat(r.scores(WISH, DOCS)).as("모델이 열리기 전").isEqualTo(before);
            go.countDown();
            double[] after = untilChanged(r, WISH, DOCS, before);
            List<Integer> was = order(before), now = order(after);
            System.out.println("LIVE " + name + " 앞 " + was.subList(0, TOP + 2) + " → " + now.subList(0, TOP + 2));
            assertThat(now.getFirst()).as("비옷").isEqualTo(19);
            assertThat(now.subList(0, TOP)).containsExactlyInAnyOrderElementsOf(was.subList(0, TOP));
            assertThat(now.subList(TOP, now.size())).as("뒤는 그대로").isEqualTo(was.subList(TOP, was.size()));
            for (int i = 0; i < 5; i++) assertThat(r.scores(WISH, DOCS)).isEqualTo(after);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"rerank-mminilm-int8", "rerank-gte-int8"})
    @DisplayName("고객 16명이 한꺼번에 물어도 모두 답을 받고, 답은 재정렬한 차례나 앞 단계의 차례 둘 중 하나다. 셈하는 중에 꺼도 서버가 멈추지 않고 그 뒤에는 앞 단계의 차례다")
    void crowdedAndClosed(String name) throws Exception {
        model(name);
        double[] before = FIRST.scores(WISH, DOCS);
        RerankOrder r = RerankOrder.opening(FIRST, () -> LocalModel.open(Path.of(DIR), name, 512, 2), 20);
        double[] after = untilChanged(r, WISH, DOCS, before);
        try (var pool = Executors.newFixedThreadPool(16)) {
            List<Future<double[]>> all = new ArrayList<>();
            long t = System.nanoTime();
            for (int i = 0; i < 48; i++) all.add(pool.submit(() -> r.scores(WISH, DOCS)));
            int again = 0;
            for (Future<double[]> f : all) {
                double[] s = f.get();
                assertThat(Arrays.equals(s, after) || Arrays.equals(s, before)).isTrue();
                if (Arrays.equals(s, after)) again++;
            }
            System.out.printf("LIVE %s 48번 가운데 재정렬 %d번, 모두 %.0fms%n", name, again, (System.nanoTime() - t) / 1e6);
            assertThat(again).isPositive();
            List<Future<double[]>> late = new ArrayList<>();
            for (int i = 0; i < 16; i++) late.add(pool.submit(() -> r.scores(WISH, DOCS)));
            assertThatCode(r::close).doesNotThrowAnyException();
            for (Future<double[]> f : late) {
                double[] s = f.get();
                assertThat(Arrays.equals(s, after) || Arrays.equals(s, before)).as("꺼지는 동안의 답").isTrue();
            }
        }
        assertThat(r.scores(WISH, DOCS)).as("끈 뒤").isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"bge-m3", "bge-m3-int8"})
    @DisplayName("설정만 바꿔 켠다: MEANING은 의미 점수의 차례와 같고, 재정렬 이름을 비우면 재정렬만 꺼진다. 모델 이름이 틀리면 지금 차례")
    void switches(String name) throws Exception {
        model(name);
        double[] zero = new double[DOCS.size()];
        try (SearchMode.Ranking on = new SearchMode().searchRanking("MEANING", name, DIR, "", 0, "", 10)) {
            MeaningOrder m = on.meaning().orElseThrow();
            assertThat(on.rerank()).isEmpty();
            assertThat(m.prepare(DOCS)).isEqualTo(DOCS.size());
            double[] got = on.order().orElseThrow().scores(WISH, DOCS);
            assertThat(order(got)).as("4번이 고른 방식과 서버의 차례").isEqualTo(order(m.scores(WISH, DOCS)));
            assertThat(order(got).getFirst()).isEqualTo(19);
        }
        try (SearchMode.Ranking wrong = new SearchMode().searchRanking("MEANING", "no-such-model", DIR, "", 0, "no-such-model", 10)) {
            assertThat(wrong.meaning().orElseThrow().prepare(DOCS)).isEqualTo(-1);
            assertThat(wrong.order().orElseThrow().scores(WISH, DOCS)).as("모두 0이면 지금 차례가 남는다").isEqualTo(zero);
        }
    }
}
