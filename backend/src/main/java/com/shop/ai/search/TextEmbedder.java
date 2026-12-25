package com.shop.ai.search;

import java.nio.file.Path;

/** 글을 뜻의 벡터로 바꾼다. 길이는 1로 맞춰 두어, 두 벡터를 곱해 더한 값이 곧 가까운 정도(코사인)다 */
interface TextEmbedder extends AutoCloseable {

    /** 모델이 바뀌면 달라지는 이름. 다른 모델로 만든 벡터를 섞지 않게 한다 */
    String id();

    float[] query(String wish);

    float[] passage(String text);

    @Override
    default void close() {}

    /** 승인받은 두 모델. 읽는 법이 서로 다르다: e5는 앞말을 붙이고 토큰의 평균을, bge-m3는 앞말 없이 모델이 준 벡터를 쓴다 (각 모델 카드) */
    static TextEmbedder open(Path root, String name, int threads) {
        boolean e5 = name.startsWith("e5-");
        LocalModel m = LocalModel.open(root, name, 512, threads);
        return new TextEmbedder() {
            @Override public String id() { return name; }
            @Override public float[] query(String wish) { return of(e5 ? "query: " + wish : wish); }
            @Override public float[] passage(String text) { return of(e5 ? "passage: " + text : text); }
            @Override public void close() { m.close(); }
            private float[] of(String s) { return unit(mean(m.run(s, null, e5 ? "last_hidden_state" : "sentence_embedding"))); }
        };
    }

    private static float[] mean(float[][] rows) {
        float[] out = new float[rows[0].length];
        for (float[] r : rows) for (int i = 0; i < out.length; i++) out[i] += r[i];
        for (int i = 0; i < out.length; i++) out[i] /= rows.length;
        return out;
    }

    static float[] unit(float[] v) {
        double n = 0;
        for (float x : v) n += x * x;
        if (!(n > 0) || Double.isInfinite(n)) throw new IllegalStateException("셈할 수 없는 벡터");
        float k = (float) (1 / Math.sqrt(n));
        for (int i = 0; i < v.length; i++) v[i] *= k;
        return v;
    }
}
