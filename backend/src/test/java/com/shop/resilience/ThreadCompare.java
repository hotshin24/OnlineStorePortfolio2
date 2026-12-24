package com.shop.resilience;

import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.engine.AiRunAllowance;
import com.shop.ai.engine.AiRunExecutor;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.anthropic.AnthropicModelClient;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiToolGate;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 플랫폼 스레드와 가상 스레드 비교 (구현 IM-1073). 실제 실행기, 허가, 실행 반복, SDK 연결부를 쓰고 모델만 가짜 서버다. DB와 도구는 없다.
 * 한 조건 = JVM 하나. 인자: platform|virtual, 동시 실행 수, 실행 건수, 가짜 모델 주소. 결과는 JSON 한 줄.
 */
public final class ThreadCompare {

    private ThreadCompare() {}

    private static final class NoTx extends AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object t, TransactionDefinition d) {}
        @Override protected void doCommit(DefaultTransactionStatus s) {}
        @Override protected void doRollback(DefaultTransactionStatus s) {}
    }

    public static void main(String[] a) throws Exception {
        boolean platform = switch (a[0]) { case "platform" -> true; case "virtual" -> false; default -> throw new IllegalArgumentException(a[0]); };
        int together = Integer.parseInt(a[1]), runs = Integer.parseInt(a[2]);
        AiModelClient model = AnthropicModelClient.create("not-a-real-key", Loopback.require(a[3]).toString());
        AiEngineLimits limits = new AiEngineLimits(new AiEngineLimits.Lane(together, runs), new AiEngineLimits.Lane(1, 0), together, 2,
                Duration.ofSeconds(2), Duration.ofSeconds(30), Duration.ofSeconds(5), platform);
        NoTx noTx = new NoTx();
        AiCallPermits permits = new AiCallPermits(limits, noTx);
        try (AiRunExecutor executor = new AiRunExecutor(limits)) {
            AiRunLoop loop = new AiRunLoop(model, permits, new AiToolGate(permits, null, s -> true, Clock.systemDefaultZone()), executor);
            batch(loop, executor, noTx, Math.min(together, 6), Math.min(together, 6));   // 클래스 읽기 몫을 빼려고 먼저 조금 돌린다
            var threads = ManagementFactory.getThreadMXBean();
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            threads.resetPeakThreadCount();
            long rss0 = rssKb(), cpu0 = os.getProcessCpuTime(), t0 = System.nanoTime();
            Out o = batch(loop, executor, noTx, runs, together);
            double sec = (System.nanoTime() - t0) / 1e9;
            long[] ms = o.nanos.stream().mapToLong(x -> x).sorted().toArray();
            System.out.printf(Locale.ROOT, "{\"mode\":\"%s\",\"together\":%d,\"runs\":%d,\"succeeded\":%d,\"seconds\":%.3f,\"perSecond\":%.2f,\"p50Ms\":%.1f,\"p95Ms\":%.1f,\"cpuMsPerRun\":%.2f,\"peakPlatformThreads\":%d,\"rssStartKb\":%d,\"rssPeakKb\":%d}%n",
                    a[0], together, runs, o.ok.get(), sec, runs / sec, at(ms, .5), at(ms, .95), (os.getProcessCpuTime() - cpu0) / 1e6 / runs, threads.getPeakThreadCount(), rss0, o.rss);
        }
        System.exit(0);   // SDK의 연결 스레드를 기다리지 않는다
    }

    private static final class Out {
        final ConcurrentLinkedQueue<Long> nanos = new ConcurrentLinkedQueue<>();
        final AtomicInteger ok = new AtomicInteger();
        long rss;
    }

    private static Out batch(AiRunLoop loop, AiRunExecutor executor, NoTx noTx, int runs, int together) throws Exception {
        var prices = new AiRunAllowance.Prices(BigDecimal.ONE, new BigDecimal("5"), new BigDecimal("0.1"), new BigDecimal("1.25"));
        var agent = new AiRunLoop.Agent("THREAD_COMPARE", "fake-model", "시험", List.of(), AiRunLoop.Timing.initial(), AiModelClient.Options.DEFAULT, null, Map.of());
        Out out = new Out();
        CountDownLatch done = new CountDownLatch(runs);
        ActorContext.runAs(Actor.admin(1), () -> {
            for (int i = 0; i < runs; i++) new TransactionTemplate(noTx).executeWithoutResult(s -> executor.submitAfterCommit(AiRunExecutor.Lane.REALTIME, () -> {
                long t = System.nanoTime();   // 차례가 온 때부터. 줄 선 시간은 방식이 아니라 건수의 몫이라 넣지 않는다
                try {
                    var caps = new AiRunAllowance.Caps(2, 0, 60_000, 8_000, 30_000, 1_000, new BigDecimal("1"), prices);
                    if (loop.run(agent, new AiRunAllowance(caps), new AiSubject.Admin(1, 1), "질문", () -> false, new AiRunLoop.Recorder() {}).end() == AiRunLoop.End.SUCCEEDED) out.ok.incrementAndGet();
                } finally {
                    out.nanos.add(System.nanoTime() - t);
                    done.countDown();
                }
            }));
        });
        while (!done.await(200, java.util.concurrent.TimeUnit.MILLISECONDS)) out.rss = Math.max(out.rss, rssKb());
        out.rss = Math.max(out.rss, rssKb());
        return out;
    }

    private static double at(long[] sorted, double q) { return sorted[Math.min(sorted.length - 1, (int) (sorted.length * q))] / 1e6; }

    private static long rssKb() {
        try {
            Process p = new ProcessBuilder("ps", "-o", "rss=", "-p", String.valueOf(ProcessHandle.current().pid())).start();
            return Long.parseLong(new String(p.getInputStream().readAllBytes()).strip());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
