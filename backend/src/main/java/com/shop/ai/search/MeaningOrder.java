package com.shop.ai.search;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 의미 점수: 고객의 상황 말과 상품의 글이 뜻으로 얼마나 가까운가 (STB-131). 한국어로 물어도 영어 글을 찾는다.
 * 모델은 뒤에서 연다. 아직 열리지 않았거나, 벡터가 없거나, 붐비면 예외를 던지고, 부르는 쪽(RankFusion)이 이 점수 없이 셈한다.
 */
final class MeaningOrder implements HitOrder, AutoCloseable {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MeaningOrder.class);
    /** 고객의 글을 한꺼번에 셈하는 수, 자리가 없을 때 기다리는 시간 */
    private static final int AT_ONCE = 2, WAIT_MS = 300;

    private final VectorStore store;
    private final double least;
    private final Semaphore seats = new Semaphore(AT_ONCE);
    private final AtomicBoolean filling = new AtomicBoolean();
    private final ExecutorService behind = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("search-embed").factory());
    private volatile TextEmbedder model;

    /** @param least 이보다 멀면 "근거 없음". 코사인은 관계없는 글끼리도 0보다 크다 */
    MeaningOrder(Supplier<TextEmbedder> open, VectorStore store, double least) {
        this.store = store;
        this.least = least;
        behind.execute(() -> {
            try {
                long t = System.nanoTime();
                model = open.get();
                log.info("검색 의미 모델을 엶: {} {}ms", model.id(), (System.nanoTime() - t) / 1_000_000);
            } catch (RuntimeException | LinkageError e) {   // 파일이 없거나 이 컴퓨터에서 돌지 않아도 서버는 켜진다
                log.warn("검색 의미 모델을 열지 못해 쓰지 않음: {}", e.toString());
            }
        });
    }

    @Override
    public double[] scores(String wish, List<Doc> docs) {
        TextEmbedder m = model;
        if (m == null) throw new IllegalStateException("모델이 없음");
        if (docs.isEmpty()) return new double[0];
        if (!stale(m, docs).isEmpty()) {
            if (filling.compareAndSet(false, true)) behind.execute(() -> {
                try {
                    fill(m, docs);
                } catch (RuntimeException e) {
                    log.warn("상품 벡터를 만들지 못함: {}", e.toString());
                } finally {
                    filling.set(false);
                }
            });
            throw new IllegalStateException("벡터를 만드는 중");
        }
        float[] q;
        try {
            if (!seats.tryAcquire(WAIT_MS, TimeUnit.MILLISECONDS)) throw new IllegalStateException("붐빔");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("멈춤");
        }
        try {
            q = m.query(wish);
        } finally {
            seats.release();
        }
        double[] s = store.scores(q, docs.stream().map(Doc::styleNo).toList());
        for (int i = 0; i < s.length; i++) s[i] -= least;
        return s;
    }

    /** 뒤에서 하던 일이 끝난 뒤, 글이 바뀌었거나 없는 상품의 벡터만 만든다. 서버가 켜진 뒤와 시험에서 부른다. @return 새로 만든 수, 모델이 없으면 -1 */
    int prepare(List<Doc> docs) {
        try {
            return behind.submit(() -> model == null ? -1 : fill(model, docs)).get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        } catch (java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException("상품 벡터를 만들지 못함", e.getCause());
        }
    }

    private int fill(TextEmbedder m, List<Doc> docs) {
        List<Doc> todo = stale(m, docs);
        if (!todo.isEmpty()) store.save(todo.stream().map(d -> new VectorStore.Item(d.styleNo(), stamp(m, d), m.passage(d.text()))).toList());
        return todo.size();
    }

    private List<Doc> stale(TextEmbedder m, List<Doc> docs) {
        Map<String, String> have = store.stamps(docs.stream().map(Doc::styleNo).toList());
        return docs.stream().filter(d -> !stamp(m, d).equals(have.get(d.styleNo()))).toList();
    }

    private static String stamp(TextEmbedder m, Doc d) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((m.id() + "\n" + d.text()).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        behind.shutdownNow();
        try {
            behind.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        TextEmbedder m = model;
        model = null;
        if (m != null && seats.tryAcquire(AT_ONCE)) m.close();   // 셈하는 중이면 닫지 않고 둔다. 서버가 꺼지는 때라 운영체제가 거둔다
    }
}
