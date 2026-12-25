package com.shop.ai.search;

import com.shop.ai.search.HitOrder.Doc;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 의미 점수의 돌아가는 규칙: 바뀐 글만 다시, 실패하면 지금 방법. 벡터는 손으로 정한 것이라 검색 품질의 근거가 아니다 (품질은 SearchEvalTest) */
class MeaningOrderTest {

    @TempDir Path dir;
    final List<String> made = new ArrayList<>();

    /** "비"가 들어 있으면 한쪽, 아니면 다른 쪽을 보는 벡터 */
    TextEmbedder fake(String id) {
        return new TextEmbedder() {
            @Override public String id() { return id; }
            @Override public float[] query(String w) { return v(w); }
            @Override public float[] passage(String t) { made.add(t); return v(t); }
            private float[] v(String s) { return TextEmbedder.unit(s.contains("비") ? new float[]{1, 0.1f} : new float[]{0.1f, 1}); }
        };
    }

    static Doc doc(String no, String name) { return new Doc(no, name, "면", null); }

    @Test
    @DisplayName("글이 바뀐 상품의 벡터만 다시 만들고, 서버가 다시 켜져도 파일에서 읽는다. 모델이 바뀌면 모두 다시 만든다")
    void onlyChanged() {
        Path file = dir.resolve("a/vectors.bin");
        List<Doc> docs = List.of(doc("A", "비옷"), doc("B", "셔츠"));
        try (MeaningOrder m = new MeaningOrder(() -> fake("one"), new FileVectorStore(file), 0)) {
            assertThat(m.prepare(docs)).isEqualTo(2);
            assertThat(m.prepare(docs)).isZero();
            double[] s = m.scores("비 오는 날", docs);
            assertThat(s[0]).isGreaterThan(s[1]);
            assertThat(m.scores("비 오는 날", docs)).isEqualTo(s);
        }
        made.clear();
        try (MeaningOrder m = new MeaningOrder(() -> fake("one"), new FileVectorStore(file), 0)) {
            assertThat(m.prepare(List.of(docs.get(0), doc("B", "비 막는 셔츠")))).isEqualTo(1);
            assertThat(made).containsExactly("비 막는 셔츠 면 ");
        }
        try (MeaningOrder m = new MeaningOrder(() -> fake("two"), new FileVectorStore(file), 0)) {
            assertThat(m.prepare(docs)).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("모델을 열지 못하거나 벡터가 아직 없으면 예외이고, 합치는 쪽은 낱말 점수만으로 셈한다")
    void fallsBack() {
        List<Doc> docs = List.of(doc("A", "red coat"), doc("B", "blue shirt"));
        double[] words = new RankFusion(List.of(new WordOrder())).scores("coat", docs);
        try (MeaningOrder m = new MeaningOrder(() -> { throw new IllegalStateException("파일 없음"); }, new FileVectorStore(null), 0)) {
            assertThat(m.prepare(docs)).isEqualTo(-1);
            assertThatThrownBy(() -> m.scores("coat", docs)).isInstanceOf(IllegalStateException.class);
            assertThat(new RankFusion(List.of(new WordOrder(), m)).scores("coat", docs)).isEqualTo(words);
        }
        try (MeaningOrder m = new MeaningOrder(() -> fake("one"), new FileVectorStore(null), 0)) {
            m.prepare(List.of());   // 모델이 열릴 때까지
            assertThatThrownBy(() -> m.scores("coat", docs)).isInstanceOf(IllegalStateException.class);
            m.prepare(List.of());   // 뒤에서 만들던 것이 끝날 때까지
            assertThat(m.scores("coat", docs)).hasSize(2);
        }
    }

    @Test
    @DisplayName("이보다 멀면 근거 없음: 기준을 뺀 점수가 0 이하가 된다")
    void least() {
        List<Doc> docs = List.of(doc("A", "비옷"), doc("B", "셔츠"));
        try (MeaningOrder m = new MeaningOrder(() -> fake("one"), new FileVectorStore(null), 0.5)) {
            m.prepare(docs);
            double[] s = m.scores("비", docs);
            assertThat(s[0]).isPositive();
            assertThat(s[1]).isNegative();
        }
    }

    @Test
    @DisplayName("깨진 벡터 파일은 버리고 다시 만든다. 지문이 다른 모델 파일과 목록에 없는 모델은 열지 않는다")
    void broken() throws Exception {
        Path file = dir.resolve("vectors.bin");
        new FileVectorStore(file).save(List.of(new VectorStore.Item("A", "s", new float[]{1, 0})));
        assertThat(new FileVectorStore(file).stamps(List.of("A", "B"))).containsOnlyKeys("A");
        byte[] b = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(b, b.length - 3));
        assertThat(new FileVectorStore(file).stamps(List.of("A"))).isEmpty();

        Path model = Files.write(dir.resolve("model.onnx"), new byte[]{1, 2, 3});
        assertThatThrownBy(() -> LocalModel.check(model, "00", 3)).hasMessageContaining("지문");
        assertThatThrownBy(() -> LocalModel.check(model, "00", 4)).hasMessageContaining("크기");
        assertThatThrownBy(() -> LocalModel.open(dir, "몰래-넣은-모델", 512, 1)).hasMessageContaining("목록에 없는");
        assertThatThrownBy(() -> LocalModel.open(dir, "e5-small", 512, 1)).hasMessageContaining("모델 파일이 없거나");
    }
}
