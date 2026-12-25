package com.shop.ai.search;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * 재정렬: 앞 단계가 고른 앞의 몇 개만, 고객의 말과 상품의 글을 함께 읽는 모델로 다시 차례를 매긴다 (STB-131, 검색재정렬-1 A).
 * 앞의 몇 개 밖의 차례와 상품의 수는 바뀌지 않는다. 모델이 실패하면 앞 단계의 차례 그대로다.
 */
final class RerankOrder implements HitOrder, AutoCloseable {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RerankOrder.class);

    /** 고객의 글을 한꺼번에 다시 매기는 수, 자리가 없을 때 기다리는 시간. 붐비면 앞 단계의 차례로 답한다 */
    private static final int AT_ONCE = 2, WAIT_MS = 300;

    private final HitOrder first;
    private final Semaphore seats = new Semaphore(AT_ONCE);
    private volatile LocalModel model;
    private boolean closed;
    private final int top;

    RerankOrder(HitOrder first, LocalModel model, int top) {
        this.first = first;
        this.model = model;
        this.top = top;
    }

    /** 서버에서 쓴다: 모델은 뒤에서 열고, 다 열릴 때까지와 열지 못했을 때는 앞 단계의 차례 그대로다 */
    static RerankOrder opening(HitOrder first, Supplier<LocalModel> open, int top) {
        RerankOrder r = new RerankOrder(first, null, top);
        Thread.ofPlatform().daemon().name("search-rerank").start(() -> {
            try {
                r.opened(open.get());
            } catch (RuntimeException | LinkageError e) {   // 파일이 없거나 이 컴퓨터에서 돌지 않아도 서버는 켜진다
                log.warn("재정렬 모델을 열지 못해 쓰지 않음: {}", e.toString());
            }
        });
        return r;
    }

    private synchronized void opened(LocalModel m) {
        if (closed) m.close();
        else model = m;
    }

    @Override
    public synchronized void close() {
        closed = true;
        LocalModel m = model;
        model = null;
        seats.acquireUninterruptibly(AT_ONCE);   // 셈하던 것이 끝난 뒤 닫는다
        if (m != null) m.close();
    }

    @Override
    public double[] scores(String wish, List<Doc> docs) {
        double[] s = first.scores(wish, docs);
        // 근거가 없는(0 이하) 상품은 앞으로 올리지 않는다
        int[] head = IntStream.range(0, s.length).filter(i -> s[i] > 0).boxed().sorted(Comparator.comparingDouble((Integer i) -> s[i]).reversed()).limit(top).mapToInt(Integer::intValue).toArray();
        if (head.length < 2 || model == null) return s;
        boolean seated = false;
        try {
            seated = seats.tryAcquire(WAIT_MS, TimeUnit.MILLISECONDS);
            LocalModel m = model;
            if (!seated || m == null) return s;
            double[] again = new double[head.length];
            for (int i = 0; i < head.length; i++) {
                again[i] = m.run(wish, docs.get(head[i]).text(), "logits")[0][0];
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
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return s;
        } finally {
            if (seated) seats.release();
        }
    }
}
