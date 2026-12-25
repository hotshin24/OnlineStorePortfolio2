package com.shop.batch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.RegexPatternTypeFilter;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** 매일 검증을 따로 돌리는 스케줄러 (STB-56). DB 없이 스레드만 본다 */
class BatchSchedulingTest {

    private static final List<String> CHECKS = List.of("DLV_DAILY_CHECK", "INV_RECON", "ORD_DAILY_CHECK", "PAY_DAILY_CHECK", "PRD_DAILY_CHECK", "PRM_DAILY_CHECK", "PRM_DISPLAY_DAILY_CHECK", "PRM_REVIEW_DAILY_CHECK", "SCM_SOURCING_DAILY_CHECK", "SYS_CODE_DAILY_CHECK", "SYS_DAILY_CHECK");

    private final ApplicationContextRunner apart = new ApplicationContextRunner().withPropertyValues("shop.batch.scheduling.enabled=true", "shop.batch.check.shutdown-wait=5s")
            .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class)).withUserConfiguration(BatchScheduling.class, Jobs.class);

    @Test
    @DisplayName("정기 작업 전부의 목록: 검증 전용 스케줄러에는 매일 검증과 재고 대사만 있고, 나머지는 스케줄러를 적지 않아 업무용에서 돈다")
    void everyJob() throws Exception {
        var scan = new ClassPathScanningCandidateComponentProvider(false);
        scan.addIncludeFilter(new RegexPatternTypeFilter(Pattern.compile(".*")));
        Map<String, String> found = new TreeMap<>();
        for (var b : scan.findCandidateComponents("com.shop"))
            for (Method m : Class.forName(b.getBeanClassName(), false, getClass().getClassLoader()).getDeclaredMethods()) {
                Scheduled s = m.getAnnotation(Scheduled.class);
                if (s == null || m.getDeclaringClass().getName().contains("BatchSchedulingTest")) continue;
                BatchJob j = m.getAnnotation(BatchJob.class);
                found.put(j == null ? m.toString() : j.value(), s.scheduler());
            }
        assertThat(found).as("작업을 찾았는지").hasSizeGreaterThan(25).containsKeys("BATCH_MONITOR", "PAY_MONITOR", "PAY_REFUND_PROCESS");
        assertThat(found.values()).containsOnly("", BatchScheduling.CHECK);
        assertThat(found.entrySet().stream().filter(e -> e.getValue().equals(BatchScheduling.CHECK)).map(Map.Entry::getKey)).containsExactlyElementsOf(CHECKS);
    }

    @Test
    @DisplayName("검증이 멈춰 있어도 업무 작업은 제때 돈다. 업무 작업은 scheduling- 하나, 검증은 batch-check- 하나에서만. 끌 때는 도는 검증을 기다리고, 내일 예약은 기다리지 않는다")
    void apart() {
        Jobs[] kept = new Jobs[1];
        long[] closing = new long[1];
        apart.run(c -> {
            assertThat(c.getBeansOfType(TaskScheduler.class)).containsOnlyKeys("taskScheduler", BatchScheduling.CHECK);
            Jobs j = kept[0] = c.getBean(Jobs.class);
            assertThat(j.started.await(5, TimeUnit.SECONDS)).isTrue();
            int before = j.ticks.size();
            Thread.sleep(600);
            assertThat(j.ticks.size() - before).as("검증이 막힌 600ms 동안 50ms마다 도는 업무 작업").isGreaterThanOrEqualTo(6);
            assertThat(j.ticks).containsOnly("scheduling-1");
            assertThat(j.other).containsOnly("scheduling-1");
            assertThat(j.checks).containsExactly("batch-check-1");
            new Thread(() -> { sleep(700); j.go.countDown(); }).start();
            closing[0] = System.nanoTime();
        });
        assertThat(Duration.ofNanos(System.nanoTime() - closing[0])).as("도는 검증이 끝날 때까지만 기다림").isBetween(Duration.ofMillis(600), Duration.ofSeconds(4));
        assertThat(kept[0].finished).as("검증이 끝까지 돌았다").isTrue();
        assertThat(kept[0].checks).as("다음 검증은 시작하지 않았다").hasSize(1);
    }

    @Test
    @DisplayName("끄는 시간: 끝나지 않는 검증이 있으면 shutdown-wait만큼만 기다린다. 스프링의 종료 단계 시간은 더해지지 않는다")
    void closingTime() {
        long[] at = new long[1];
        apart.withPropertyValues("shop.batch.check.shutdown-wait=1s", "spring.lifecycle.timeout-per-shutdown-phase=2s")
                .withConfiguration(AutoConfigurations.of(org.springframework.boot.autoconfigure.context.LifecycleAutoConfiguration.class)).run(c -> {
            assertThat(c.getBean(Jobs.class).started.await(5, TimeUnit.SECONDS)).isTrue();
            at[0] = System.nanoTime();
        });
        assertThat(Duration.ofNanos(System.nanoTime() - at[0])).isBetween(Duration.ofMillis(900), Duration.ofMillis(1_900));
    }

    @Test
    @DisplayName("대조군: 스케줄러가 하나면(바꾸기 전) 검증이 막힌 동안 업무 작업이 멈춘다")
    void together() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class)).withUserConfiguration(Before.class).run(c -> {
            OneJobs j = c.getBean(OneJobs.class);
            assertThat(j.started.await(5, TimeUnit.SECONDS)).isTrue();
            int before = j.ticks.size();
            Thread.sleep(600);
            assertThat(j.ticks.size() - before).isZero();
            j.go.countDown();
        });
    }

    @Test
    @DisplayName("정기 실행을 끄면 스케줄러가 하나도 생기지 않는다")
    void off() {
        new ApplicationContextRunner().withPropertyValues("shop.batch.scheduling.enabled=false").withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
                .withUserConfiguration(BatchScheduling.class, Jobs.class).run(c -> {
                    assertThat(c.getBeansOfType(TaskScheduler.class)).isEmpty();
                    assertThat(c.getBean(Jobs.class).ticks).isEmpty();
                });
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    static class Ticks {
        final List<String> ticks = new CopyOnWriteArrayList<>(), other = new CopyOnWriteArrayList<>(), checks = new CopyOnWriteArrayList<>();
        final CountDownLatch started = new CountDownLatch(1), go = new CountDownLatch(1);
        volatile boolean finished;

        void block() {
            checks.add(Thread.currentThread().getName());
            started.countDown();
            try {
                finished = go.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Configuration
    @EnableConfigurationProperties(BatchProperties.class)
    static class Jobs extends Ticks {
        @Bean Object dataSource() { return new Object(); }

        @Scheduled(fixedDelay = 50) void refund() { ticks.add(Thread.currentThread().getName()); }

        @Scheduled(fixedDelay = 70) void inquiry() { other.add(Thread.currentThread().getName()); }

        @Scheduled(fixedDelay = 10, initialDelay = 100, scheduler = BatchScheduling.CHECK) void check() { block(); }

        @Scheduled(cron = "0 0 1 1 1 *", scheduler = BatchScheduling.CHECK) void tomorrow() { checks.add("tomorrow"); }
    }

    @Configuration
    @EnableScheduling
    static class Before {
        @Bean OneJobs jobs() { return new OneJobs(); }
    }

    static class OneJobs extends Ticks {
        @Scheduled(fixedDelay = 50) void refund() { ticks.add(Thread.currentThread().getName()); }

        @Scheduled(fixedDelay = 10, initialDelay = 100) void check() { block(); }
    }
}
