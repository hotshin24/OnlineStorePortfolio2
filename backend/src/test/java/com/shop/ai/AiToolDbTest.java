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
    @Autowired com.shop.admin.query.AdminPaymentQueryService payments;
    @Autowired com.shop.admin.query.AdminStockQueryService stocks;
    @Autowired com.shop.batch.admin.BatchAdminService batches;
    @Autowired com.shop.inventory.service.StockExceptionService exceptions;
    @Autowired com.shop.member.service.MemberGuard members;
    @Autowired com.shop.common.code.CodeCache codes;
    @Autowired Clock clock;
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
        gate = new AiToolGate(new AiCallPermits(l, tx), authz, new com.shop.ai.tool.AiSubjects(sessions, members, clock), clock);
        tools = AiToolGate.index(java.util.stream.Stream.concat(new OperationsTools(home, supply, queries, payments, stocks, codes).all().stream(),
                new com.shop.ai.agent.BatchTools(batches, exceptions, Map.of(), codes, clock).all().stream()).toList());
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

    private Outcome call(AiSubject who, Map<String, AiTool> from, String name) { return call(who, from, name, Map.of()); }

    private Outcome call(AiSubject who, Map<String, AiTool> from, String name, Map<String, Object> args) {
        return ActorContext.callAs(who.actor(), () -> {
            try { return gate.call(who, from, name, args); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        });
    }

    private Outcome call(AiSubject who, String name) { return call(who, tools, name); }

    private static Map<String, AiTool> one(String name, boolean readOnly, AiTool.Query q) {
        return AiToolGate.index(List.of(new AiTool(name, name, List.of(), null, Scope.NONE, readOnly, Set.of("v"), 5, q)));
    }

    @Test
    @DisplayName("운영 도구는 모두 연결 하나로 끝나고, 화면이 쓰는 서비스와 같은 값을 준다")
    void toolsUseOneConnection() {
        for (String t : tools.keySet()) if (!t.equals("batch_run")) assertThat(call(root, t).denial()).as(t).isNull();
        Outcome d = call(root, "supply_deadlines");
        assertThat(d.totalCnt()).isEqualTo(supply.list(null, 1, 20).totalCnt());
        assertThat(d.rows()).isNotEmpty().allSatisfy(r -> assertThat(r.keySet()).contains("orderNo", "dueDt").doesNotContain("shipmentRequestId", "orderItemId"));
        assertThat(call(root, "today_todo").rows()).hasSize(home.todo(1).counts().size());
        assertThat(((Number) call(ich, "shipment_stalls").rows().getFirst().get("cutoffMissed")).longValue()).isEqualTo(queries.shipmentStallCounts(List.of(1L)).cutoffMissedCnt());
    }

    @Test
    @DisplayName("E10: 표에 나가는 값에 영문 코드가 남지 않는다. 다시 부를 때 쓰는 작업 코드와 규칙 이름, 화면 코드만 그대로")
    void koreanNames() {
        for (String t : tools.keySet()) {
            Outcome o = call(root, tools, t, t.equals("batch_run") ? Map.of("runId", 1) : t.equals("batch_runs") || t.equals("recon_runs") ? Map.of("days", 31) : Map.of());
            java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary(), o.conditions())).forEach(r -> r.forEach((k, v) -> {
                if (v instanceof String s && !Set.of("jobCd", "ruleCd", "screen", "skuNo", "sku", "styleNo", "orderNo", "paymentNo", "size", "errorSummary").contains(k)) assertThat(s).as(t + "." + k).doesNotMatch("[A-Z][A-Z_]{2,}");
            }));
        }
        assertThat(OperationsTools.TODO_CODES).containsAll(home.todo(1).counts().keySet());
    }

    @Test
    @DisplayName("E12: 도구가 쓸 수 없다고 한 인자는 조회 실패가 아니라 인자 거절")
    void badArgument() {
        assertThat(call(root, one("p", true, c -> { throw new AiTool.BadArgument("기간"); }), "p").denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(call(root, one("p", true, c -> { throw new AiTool.NotPermitted(); }), "p").denial()).as("0건이 아니라 권한 거절 (HX-32)").isEqualTo(Denial.PERMISSION);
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
    @DisplayName("담당 브랜드: 전체 담당은 전체, 담당이 끝나면 거절, 상위 브랜드를 담당하면 라인도 함께. 결과가 기존 검사(hasBrand)와 같다")
    void brandScope() {
        List<Long> all = jdbc.queryForList("SELECT BRAND_ID FROM PRD_BRAND", Long.class);
        for (long admin : jdbc.queryForList("SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER", Long.class)) {
            List<Long> ids = authz.brandScopes(admin);
            for (long b : all) assertThat(ids.contains(-1L) || ids.contains(b)).as(admin + "/" + b).isEqualTo(authz.hasBrand(admin, b));
        }
        List<AiTool.Brands> seen = new java.util.ArrayList<>();
        Map<String, AiTool> t = AiToolGate.index(List.of(new AiTool("b", "b", List.of(), "INV_STOCK", Scope.BRAND, true, Set.of("v"), 5, c -> { seen.add(c.brands()); return Rows.of(List.of()); })));
        Outcome o = call(root, t, "b");
        assertThat(o.denial()).isNull();
        assertThat(o.conditions()).containsEntry("scope", "전체");
        assertThat(seen.getFirst().forService()).isNull();
        jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_FROM_AT = VALID_FROM_AT + INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 1 AND SCOPE_TYPE_CD='BRAND'");
        try {
            assertThat(call(root, t, "b").denial()).isEqualTo(Denial.SCOPE);
            assertThat(seen).as("담당이 없으면 조회하지 않는다").hasSize(1);
        } finally {
            jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_FROM_AT = VALID_FROM_AT - INTERVAL 100 YEAR WHERE ADMIN_USER_ID = 1 AND SCOPE_TYPE_CD='BRAND'");
        }
    }

    @Test
    @DisplayName("날짜·소수·글 인자: 형식과 범위를 벗어나면 거절. 글의 값은 결과와 조건에 남지 않고 길이만 남는다")
    void newArguments() {
        List<AiTool.Call> seen = new java.util.ArrayList<>();
        Map<String, AiTool> t = AiToolGate.index(List.of(new AiTool("a", "a", List.of(AiTool.Param.date("from", "시작", true), AiTool.Param.decimal("cm", "길이", false, 1, 300), AiTool.Param.text("words", "찾을 말", false, 2, 10)),
                null, Scope.NONE, true, Set.of("v"), 5, c -> { seen.add(c); return Rows.of(List.of()); })));
        Outcome o = call(root, t, "a", Map.of("from", "2026-12-01", "cm", 52.5, "words", "비밀글"));
        assertThat(o.denial()).isNull();
        assertThat(seen.getFirst().date("from")).isEqualTo(java.time.LocalDate.of(2026, 12, 1));
        assertThat(seen.getFirst().decimal("cm")).isEqualByComparingTo("52.5");
        assertThat(seen.getFirst().text("words")).isEqualTo("비밀글");
        assertThat(o.freeTextChars()).isEqualTo(3);
        assertThat(o.toString()).as("글과 옷 치수는 기록할 인자와 조건에 없다").doesNotContain("비밀글").doesNotContain("52.5");
        for (Map<String, Object> bad : List.<Map<String, Object>>of(Map.of("from", "2026-02-30"), Map.of("from", "26-12-01"), Map.of("from", "2026-12-01", "cm", 52.55), Map.of("from", "2026-12-01", "cm", 301),
                Map.of("from", "2026-12-01", "words", "가"), Map.of("from", "2026-12-01", "words", "가나\n다"), Map.of("from", 20261201)))
            assertThat(call(root, t, "a", bad).denial()).as(bad.toString()).isEqualTo(Denial.ARGUMENT);
        assertThat(seen).hasSize(1);
    }

    @Test
    @DisplayName("기본은 꺼짐: 모델도 도우미도 없고 접수는 503이며 설정 버전도 등록하지 않는다. AI 스레드와 허가를 Bean으로 내놓지 않는다")
    void offByDefault(@Autowired org.springframework.context.ApplicationContext app, @Autowired com.shop.ai.run.AiEngine engine, @Autowired com.shop.ai.run.AiRunService runs) {
        assertThat(engine.definitions()).isEmpty();
        assertThat(runs.agents(root)).isEmpty();
        assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(com.shop.common.web.BusinessException.class, () -> runs.accept(root, null, "key-off-1",
                new com.shop.ai.run.AiRunService.Start("OPERATIONS_ASSISTANT", null, "질문", null))).code()).isEqualTo(com.shop.common.web.ErrorCode.AI_UNAVAILABLE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_AGENT_VERSION", Integer.class)).isZero();
        assertThat(app.getBeansOfType(com.shop.ai.model.AiModelClient.class)).isEmpty();
        assertThat(app.getBeansOfType(com.shop.ai.engine.AiRunExecutor.class)).isEmpty();
        assertThat(app.getBeansOfType(AiCallPermits.class)).isEmpty();
        assertThat(app.getBeansOfType(java.util.concurrent.ScheduledExecutorService.class)).isEmpty();
        assertThat(java.util.Arrays.stream(com.shop.ai.run.AiRunService.class.getDeclaredMethods()).filter(m -> m.isAnnotationPresent(org.springframework.scheduling.annotation.Scheduled.class))).isEmpty();
    }

    @Test
    @DisplayName("보류 사유별 건수의 합 = 주문 목록의 보류 중 건수, 결제 예외 건수 = 오늘 할 일의 결제 예외")
    void operationsToolsMatchScreens() {
        List<Map<String, Object>> before = jdbc.queryForList("SELECT ORDER_ID, HELD_AT, HOLD_REASON_CD, HOLD_RELEASED_AT, HOLD_RELEASE_REASON_CD, HOLD_RELEASED_BY_ADMIN_USER_ID FROM ORD_ORDER WHERE ORDER_ID IN (1, 2, 3)");
        String set = "UPDATE ORD_ORDER SET HELD_AT = ?, HOLD_REASON_CD = ?, HOLD_RELEASED_AT = ?, HOLD_RELEASE_REASON_CD = ?, HOLD_RELEASED_BY_ADMIN_USER_ID = ? WHERE ORDER_ID = ?";
        try {
            jdbc.update(set, NOW, "CUSTOMER_REQUEST", null, null, null, 1);
            jdbc.update(set, NOW, "CUSTOMER_REQUEST", null, null, null, 2);
            jdbc.update(set, NOW, "RESALE_SUSPECTED", null, null, null, 3);
            Outcome h = call(root, "hold_reasons");
            long held = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE HOLD_YN = 'Y'", Long.class);
            assertThat(((Number) h.summary().get("total")).longValue()).isEqualTo(held).isGreaterThanOrEqualTo(3);
            assertThat(h.rows()).contains(Map.of("reason", codes.find("ORDER_HOLD_REASON", "CUSTOMER_REQUEST").codeNm, "count", 2L), Map.of("reason", codes.find("ORDER_HOLD_REASON", "RESALE_SUSPECTED").codeNm, "count", 1L));
        } finally {
            for (Map<String, Object> b : before) jdbc.update(set, b.get("HELD_AT"), b.get("HOLD_REASON_CD"), b.get("HOLD_RELEASED_AT"), b.get("HOLD_RELEASE_REASON_CD"), b.get("HOLD_RELEASED_BY_ADMIN_USER_ID"), b.get("ORDER_ID"));
        }
        assertThat(call(root, "payment_exceptions").totalCnt()).isEqualTo(((Number) home.todo(1).counts().get("PAYMENT_EXCEPTION")).longValue());
        assertThat(call(root, tools, "payment_exceptions", Map.of("kind", "REFUND")).rows()).allSatisfy(r -> assertThat(r.get("kind")).isEqualTo("환불"));
        Outcome p = call(root, "payment_exceptions");
        assertThat(((Number) p.summary().get("paymentCnt")).longValue() + ((Number) p.summary().get("refundCnt")).longValue()).isEqualTo(p.totalCnt());
        assertThat(call(root, tools, "payment_exceptions", Map.of("kind", "REFUND")).summary()).containsOnlyKeys("refundCnt", "refundAmt");
    }

    @Test
    @DisplayName("재고 도구: 이천 담당에게는 이천 행만, 전체 담당에게는 모든 창고. 합계는 줄이 아니라 조건 전체의 합")
    void stockScope() {
        Outcome all = call(root, "stock_search"), mine = call(ich, "stock_search");
        String cnt = "SELECT COUNT(*) FROM INV_STOCK", sum = "SELECT SUM(GENERAL_ORDERABLE_QTY) FROM INV_STOCK";
        assertThat(all.totalCnt()).isEqualTo(jdbc.queryForObject(cnt, Long.class));
        assertThat(mine.totalCnt()).isEqualTo(jdbc.queryForObject(cnt + " WHERE WAREHOUSE_ID = 1", Long.class)).isLessThan(all.totalCnt());
        assertThat(((Number) mine.summary().get("orderableQty")).longValue()).isEqualTo(jdbc.queryForObject(sum + " WHERE WAREHOUSE_ID = 1", Long.class));
        assertThat(mine.rows()).allSatisfy(r -> assertThat(r).hasSize(9).doesNotContainValue(null));
        assertThat(mine.warehouses().ids()).containsExactly(1L);
        assertThat(all.warehouses().all()).isTrue();
        assertThat(call(root, tools, "stock_search", Map.of("styleNo", "' OR 1=1 --")).denial()).isEqualTo(Denial.ARGUMENT);
        assertThat(call(ich, "stock_exceptions").totalCnt()).isEqualTo(exceptions.list(null, null, List.of(1L), null, null).size());
    }

    @Test
    @DisplayName("배치 도구: 위반 규칙은 이름·건수·뜻만 나오고 위반한 행 번호는 나오지 않는다. 없는 실행은 0건, 권한이 없으면 거절")
    void batchRun() {
        long id = jdbc.queryForObject("SELECT MAX(BATCH_RUN_ID) FROM SYS_BATCH_RUN WHERE BATCH_RUN_STATUS_CD = 'SUCCEEDED'", Long.class);
        String before = jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, id);
        try {
            jdbc.update("UPDATE SYS_BATCH_RUN SET RESULT_SUMMARY_JSON = ? WHERE BATCH_RUN_ID = ?",
                    "{\"checks\":[{\"rule\":\"PRICE_CACHE\",\"violations\":2,\"rows\":[\"ORDER 20261201-ABCDEF\"]},{\"rule\":\"SELF_REFERENCE\",\"violations\":0}]}", id);
            Outcome o = call(root, tools, "batch_run", Map.of("runId", (int) id));
            assertThat(o.summary()).containsEntry("checkedRuleCnt", 2).containsEntry("status", "성공");
            assertThat(o.rows().toString()).contains("PRICE_CACHE", "count=2", "설명이 준비되지 않았습니다").doesNotContain("20261201", "SELF_REFERENCE");
        } finally {
            jdbc.update("UPDATE SYS_BATCH_RUN SET RESULT_SUMMARY_JSON = ? WHERE BATCH_RUN_ID = ?", before, id);
        }
        assertThat(call(root, tools, "batch_run", Map.of("runId", 999_999_999)).rows()).isEmpty();
        assertThat(call(ich, tools, "batch_run", Map.of("runId", (int) id)).denial()).isEqualTo(Denial.PERMISSION);
        assertThat(call(root, tools, "batch_runs", Map.of("days", 31)).totalCnt()).isEqualTo(batches.runs(null, null, NOW.toLocalDate().minusDays(30), NOW.toLocalDate(), 1, 1).totalCnt());
        // 오늘 돌지 않은 검사 작업의 까닭 (IM-1093). 결제 매일 검증은 12-04 09:30에 마지막으로 시작했고, 회원 탈퇴 확정은 돈 기록이 없다
        assertThat(call(root, tools, "batch_runs", Map.of("jobCd", "PAY_DAILY_CHECK")).conditions().get("note").toString()).contains("결제 매일 검증(늦음, 정해진 때 매일 05:30, 마지막 시작 2026-12-04T09:30", "지금은 2026-12-06T12:00");
        assertThat(call(root, tools, "batch_runs", Map.of("jobCd", "MBR_WITHDRAWAL_BATCH")).conditions().get("note").toString()).contains("회원 탈퇴 확정(실행 기록이 없음");
        assertThat(call(root, tools, "batch_runs", Map.of("jobCd", "DLV_DAILY_CHECK")).conditions().get("note").toString()).contains("배송 매일 검증(실행 기록이 없음");
    }

    @Test
    @DisplayName("회원: 로그아웃한 기기, 만료된 로그인, 남의 기기, 본인인증을 다시 해야 하는 회원이면 막힌다. 관리자 도구는 회원에게 주어도 거절된다")
    void memberSubject() {
        Map<String, Object> t = jdbc.queryForList("SELECT DEVICE_SESSION_ID, PARENT_DEVICE_SESSION_ID, MEMBER_ID, REFRESH_TOKEN_EXPIRES_AT, REFRESH_TOKEN_REVOKED_AT, REFRESH_TOKEN_REVOCATION_REASON_CD FROM MBR_DEVICE_SESSION t"
                + " WHERE DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN' AND MEMBER_ID = 1 AND DEVICE_SESSION_ID = (SELECT MAX(x.DEVICE_SESSION_ID) FROM MBR_DEVICE_SESSION x WHERE x.PARENT_DEVICE_SESSION_ID = t.PARENT_DEVICE_SESSION_ID) LIMIT 1").getFirst();
        String token = "UPDATE MBR_DEVICE_SESSION SET REFRESH_TOKEN_EXPIRES_AT = ?, REFRESH_TOKEN_REVOKED_AT = ?, REFRESH_TOKEN_REVOCATION_REASON_CD = ? WHERE DEVICE_SESSION_ID = ?";
        String status = "UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = ? WHERE MEMBER_ID = 1";
        String was = jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = 1", String.class);
        long id = (long) t.get("DEVICE_SESSION_ID"), device = (long) t.get("PARENT_DEVICE_SESSION_ID");
        AiSubject me = new AiSubject.Member(1, device), other = new AiSubject.Member(2, device);
        Map<String, AiTool> open = one("open", true, c -> Rows.of(List.of(Map.of("v", 1))));
        try {
            jdbc.update(status, "ACTIVE");
            jdbc.update(token, NOW.plusDays(1), null, null, id);
            assertThat(call(me, open, "open").ok()).isTrue();
            assertThat(call(me, tools, "hold_reasons").denial()).isEqualTo(Denial.PERMISSION);
            assertThat(call(other, open, "open").denial()).as("남의 기기").isEqualTo(Denial.SUBJECT);
            jdbc.update(token, NOW.plusDays(1), NOW, "LOGOUT", id);
            assertThat(call(me, open, "open").denial()).as("로그아웃").isEqualTo(Denial.SUBJECT);
            jdbc.update(token, NOW, null, null, id);
            assertThat(call(me, open, "open").denial()).as("만료").isEqualTo(Denial.SUBJECT);
            jdbc.update(token, NOW.plusDays(1), null, null, id);
            jdbc.update("UPDATE MBR_MEMBER_DETAIL SET IDENTITY_REVERIFICATION_REQUIRED_YN = 'Y' WHERE MEMBER_ID = 1");
            assertThat(call(me, open, "open").denial()).as("본인인증을 다시 해야 함").isEqualTo(Denial.SUBJECT);
        } finally {
            jdbc.update(status, was);
            jdbc.update("UPDATE MBR_MEMBER_DETAIL SET IDENTITY_REVERIFICATION_REQUIRED_YN = 'N' WHERE MEMBER_ID = 1");
            jdbc.update(token, t.get("REFRESH_TOKEN_EXPIRES_AT"), t.get("REFRESH_TOKEN_REVOKED_AT"), t.get("REFRESH_TOKEN_REVOCATION_REASON_CD"), id);
        }
    }
}
