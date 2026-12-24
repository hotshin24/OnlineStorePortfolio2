package com.shop.ai;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.service.AdminSessionService;
import com.shop.ai.agent.OperationsTools;
import com.shop.ai.engine.AiCallPermits;
import com.shop.ai.engine.AiEngineLimits;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.tool.AiTool;
import com.shop.ai.tool.AiTool.Rows;
import com.shop.ai.tool.AiTool.Scope;
import com.shop.ai.tool.AiToolGate;
import com.shop.ai.tool.AiToolGate.Denial;
import com.shop.ai.tool.AiToolGate.Outcome;
import com.shop.common.actor.ActorContext;
import com.shop.order.service.SupplyDeadlineService;
import com.shop.stat.service.StatService;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 도구 관문을 실제 DB로 (AI-76 A, 인계 10장 4·6번, 5번 R2). <b>연결 풀을 1개로 줄여</b> 연결을 둘 쓰는 도구가 있으면 2초 뒤 실패한다.
 * 관리자 1 = 최고 관리자, 21 = 이천 물류. 시각 2026-12-06 12:00 고정.
 */
@SpringBootTest(properties = {"spring.datasource.hikari.maximum-pool-size=1", "spring.datasource.hikari.connection-timeout=2000"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiToolDbTest.FixedClock.class})
class AiToolDbTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(NOW.atZone(kst).toInstant(), kst);
        }
    }

    interface SleepMapper {
        @Select("SELECT SLEEP(4)")
        Integer sleep();
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager tx;
    @Autowired AdminAuthorization authz;
    @Autowired AdminSessionService sessions;
    @Autowired AdminHomeService home;
    @Autowired SupplyDeadlineService supply;
    @Autowired AdminQueryService queries;
    @Autowired StatService stats;
    @Autowired SqlSessionFactory sqlSessions;

    AiToolGate gate;
    Map<String, AiTool> tools;
    AiSubject.Admin root, ich;
    long maxSession;

    @BeforeEach
    void ready() {
        maxSession = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_SESSION_ID), 0) FROM SYS_ADMIN_SESSION", Long.class);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID IN (1, 21)", NOW.minusDays(1));
        AiEngineLimits l = new AiEngineLimits(new AiEngineLimits.Lane(2, 2), new AiEngineLimits.Lane(1, 1), 2, 1, Duration.ofMillis(500), Duration.ofSeconds(5), Duration.ofSeconds(2), false);
        gate = new AiToolGate(new AiCallPermits(l, tx), authz, s -> s instanceof AiSubject.Admin a && sessions.isAlive(a.adminUserId(), a.adminSessionId()));
        tools = AiToolGate.index(new OperationsTools(home, supply, queries).all());
        root = login(1);
        ich = login(21);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_USER_STATUS_CD = 'ACTIVE', LOCK_REASON_CD = NULL WHERE ADMIN_USER_ID IN (1, 21)");
        jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_FROM_AT = VALID_FROM_AT - INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 21 AND VALID_FROM_AT > '2100-01-01'");
    }

    private AiSubject.Admin login(long adminUserId) {
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP,"
                + " CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), ?, ?, ?, ?, '127.0.0.1', 'ADMIN', ?)",
                adminUserId, NOW.minusHours(1), NOW.plusHours(8), NOW.minusMinutes(5), NOW.minusHours(1), adminUserId);
        return new AiSubject.Admin(adminUserId, jdbc.queryForObject("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ?", Long.class, adminUserId));
    }

    private Outcome call(AiSubject who, Map<String, AiTool> from, String name) {
        return ActorContext.callAs(who.actor(), () -> {
            try { return gate.call(who, from, name, Map.of()); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        });
    }

    private Outcome call(AiSubject who, String name) { return call(who, tools, name); }

    private static Map<String, AiTool> one(String name, boolean readOnly, AiTool.Query q) {
        return AiToolGate.index(List.of(new AiTool(name, name, List.of(), null, Scope.NONE, readOnly, Set.of("v"), 5, q)));
    }

    @Test
    @DisplayName("운영 도구는 모두 연결 하나로 끝나고, 화면이 쓰는 서비스와 같은 값을 준다")
    void toolsUseOneConnection() {
        for (String t : tools.keySet()) assertThat(call(root, t).denial()).as(t).isNull();
        Outcome d = call(root, "supply_deadlines");
        assertThat(d.totalCnt()).isEqualTo(supply.list(null, 1, 20).totalCnt());
        assertThat(d.rows()).isNotEmpty().allSatisfy(r -> assertThat(r.keySet()).contains("orderNo", "dueDt").doesNotContain("shipmentRequestId", "orderItemId"));
        assertThat(call(root, "today_todo").rows()).hasSize(home.todo(1).counts().size());
        assertThat(((Number) call(ich, "shipment_stalls").rows().getFirst().get("cutoffMissed")).longValue()).isEqualTo(queries.shipmentStallCounts(List.of(1L)).cutoffMissedCnt());
    }

    @Test
    @DisplayName("이천 물류는 주문 조회 권한이 없어 공급 기한을 못 보고, 담당 창고 기간이 끝나면 출고 건수도 바로 막힌다")
    void permissionAndScope() {
        assertThat(call(ich, "supply_deadlines").denial()).isEqualTo(Denial.PERMISSION);
        assertThat(call(ich, "shipment_stalls").denial()).isNull();
        jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_TO_AT = NULL, VALID_FROM_AT = VALID_FROM_AT + INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 21");
        assertThat(call(ich, "shipment_stalls").denial()).isEqualTo(Denial.SCOPE);
    }

    @Test
    @DisplayName("세션 종료·비활동·절대 만료·계정 정지·남의 세션이면 어떤 도구도 막히고, 확인이 활동 시각을 늘리지 않는다")
    void deadSubjects() {
        assertThat(call(ich, "shipment_stalls").ok()).isTrue();
        assertThat(jdbc.queryForObject("SELECT LAST_ACTIVITY_AT FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID = ?", LocalDateTime.class, ich.adminSessionId())).isEqualTo(NOW.minusMinutes(5));
        assertThat(call(new AiSubject.Admin(21, root.adminSessionId()), "shipment_stalls").denial()).as("남의 세션").isEqualTo(Denial.SUBJECT);
        jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_USER_STATUS_CD = 'LOCKED', LOCK_REASON_CD = 'ADMIN_SUSPENDED' WHERE ADMIN_USER_ID = 1");
        assertThat(call(root, "today_todo").denial()).as("정지").isEqualTo(Denial.SUBJECT);
        AiSubject.Admin a = login(21), b = login(21);
        jdbc.update("UPDATE SYS_ADMIN_SESSION SET ENDED_AT = ?, SESSION_END_REASON_CD = 'LOGOUT' WHERE ADMIN_SESSION_ID = ?", NOW, ich.adminSessionId());
        jdbc.update("UPDATE SYS_ADMIN_SESSION SET LAST_ACTIVITY_AT = ISSUED_AT WHERE ADMIN_SESSION_ID = ?", a.adminSessionId());
        jdbc.update("UPDATE SYS_ADMIN_SESSION SET ABSOLUTE_EXPIRES_AT = ? WHERE ADMIN_SESSION_ID = ?", NOW, b.adminSessionId());
        for (AiSubject.Admin s : List.of(ich, a, b)) assertThat(call(s, "shipment_stalls").denial()).as("세션 " + s.adminSessionId()).isEqualTo(Denial.SUBJECT);
    }

    @Test
    @DisplayName("시간 제한 2초가 JDBC와 MyBatis 조회를 실제로 끊는다")
    void queryTimeout() {
        if (!sqlSessions.getConfiguration().hasMapper(SleepMapper.class)) sqlSessions.getConfiguration().addMapper(SleepMapper.class);
        SleepMapper m = new SqlSessionTemplate(sqlSessions).getMapper(SleepMapper.class);
        for (var t : List.of(one("jdbc", true, c -> Rows.of(List.of(Map.of("v", jdbc.queryForObject("SELECT SLEEP(4)", Integer.class))))),
                one("mybatis", true, c -> Rows.of(List.of(Map.of("v", m.sleep())))))) {
            long s = System.nanoTime();
            assertThat(call(root, t, t.keySet().iterator().next()).denial()).isEqualTo(Denial.FAILED);
            assertThat(Duration.ofNanos(System.nanoTime() - s)).isBetween(Duration.ofMillis(900), Duration.ofMillis(3500));
        }
        assertThat(call(root, "today_todo").ok()).as("끊긴 뒤 연결을 다시 쓸 수 있음").isTrue();
    }

    @Test
    @DisplayName("읽기 전용 도구에서는 쓰기가 막힌다. 연결을 하나 더 쓰는 도구는 실패한다. 통계는 읽기 전용이 아닐 때 된다")
    void readOnlyAndSecondConnection() {
        String before = jdbc.queryForObject("SELECT ADMIN_NM FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 1", String.class);
        assertThat(call(root, one("w", true, c -> Rows.of(List.of(Map.of("v", jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_NM = '바뀜' WHERE ADMIN_USER_ID = 1"))))), "w").denial()).isEqualTo(Denial.FAILED);
        assertThat(jdbc.queryForObject("SELECT ADMIN_NM FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 1", String.class)).isEqualTo(before);
        var second = new org.springframework.transaction.support.TransactionTemplate(tx);
        second.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        assertThat(call(root, one("two", true, c -> second.execute(s -> Rows.of(List.of()))), "two").denial()).isEqualTo(Denial.FAILED);
        AiTool.Query sum = c -> Rows.of(List.of(Map.of("v", stats.summary(1).size())));
        assertThat(call(root, one("stat", false, sum), "stat").denial()).as("통계, 읽기 전용 아님").isNull();
        assertThat(call(root, one("stat", true, sum), "stat").denial()).as("통계는 임시 테이블을 만들어 읽기 전용이면 안 된다").isEqualTo(Denial.FAILED);
    }

    @Test
    @DisplayName("AI 코드는 아직 앱에 연결되지 않았다: Bean이 없어 가짜 모델이 답할 길이 없고, 정기 배치의 스케줄러 자리를 차지하지 않는다")
    void notWiredYet(@Autowired org.springframework.context.ApplicationContext app) {
        assertThat(app.getBeansOfType(com.shop.ai.model.AiModelClient.class)).isEmpty();
        assertThat(java.util.Arrays.stream(app.getBeanDefinitionNames()).map(app::getType).filter(java.util.Objects::nonNull)
                .map(Class::getName).filter(n -> n.startsWith("com.shop.ai.") && !n.contains("Test"))).isEmpty();
        assertThat(app.getBeansOfType(java.util.concurrent.ScheduledExecutorService.class)).isEmpty();
    }
}
