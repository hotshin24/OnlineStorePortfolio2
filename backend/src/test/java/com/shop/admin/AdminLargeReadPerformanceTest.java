package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.admin.home.AdminHomeService;
import com.shop.stat.service.StatService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** 대용량 자료를 올린 검증 환경에서만 실행한다. 작은 자료로 성능 통과를 대신하지 않는다. */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AdminLargeReadPerformanceTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminHomeService home;
    @Autowired AdminDashboardService dashboards;
    @Autowired StatService stats;
    @Autowired com.shop.admin.home.AdminHomeMapper homeMapper;
    @Autowired com.shop.order.service.SupplyDeadlineService supply;

    @Test
    void overdueCountMatchesExistingSupplyList() {
        assertThat(homeMapper.countSupplyOverdue(LocalDate.now()))
                .isEqualTo((long) supply.list(null, 1, 1).overdueCnt());
    }

    private void requireLargeDatabase() {
        assumeTrue(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class) >= 1_900_000L,
                "주문 190만 건 미만: 대용량 성능 판정 보류");
    }

    @Test
    void homeTodoWithinThreeSeconds() throws Exception {
        requireLargeDatabase();
        timed("home/todo", () -> home.todo(1));
    }

    @Test
    void notificationsWithinThreeSeconds() throws Exception {
        requireLargeDatabase();
        timed("dashboards/notifications", () -> dashboards.dashboard(1, "notifications", null));
    }

    @Test
    void analyticsWithinThreeSeconds() throws Exception {
        requireLargeDatabase();
        timed("dashboards/analytics", () -> dashboards.dashboard(1, "analytics", 30));
    }

    @Test
    void summaryAndConcurrentMembersWithinThreeSeconds() throws Exception {
        requireLargeDatabase();
        LocalDate today = LocalDate.now();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            var summary = pool.submit(() -> { start.await(); return timed("stats/summary", () -> stats.summary(1)); });
            var members = pool.submit(() -> { start.await(); return timed("stats/members 동시 조회", () -> stats.members(today, today, null)); });
            start.countDown();
            summary.get(35, TimeUnit.SECONDS);
            members.get(35, TimeUnit.SECONDS);
        }
    }

    private Object timed(String name, Callable<?> action) throws Exception {
        long started = System.nanoTime();
        Object value = action.call();
        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        System.out.println("[C33-078] " + name + " " + millis + "ms");
        assertThat(millis).as(name).isLessThan(3_000L);
        return value;
    }
}
