package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.Cookie;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** 날마다의 AI 실행과 비용 (GET /api/admin/ai/usage/daily). 행을 직접 넣어 모델은 한 번도 부르지 않는다 */
@SpringBootTest(properties = "shop.ai.model.mode=FAKE")
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@SuppressWarnings("unchecked")
class AiUsageDailyTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 3, 10), FROM = TODAY.minusDays(4);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final List<String> COUNTS = List.of("runCnt", "succeededCnt", "partialCnt", "failedCnt", "canceledCnt", "activeCnt", "modelCallCnt", "retryCnt"), AMOUNTS = List.of("actualUsd", "estimatedUsd", "reservedUsd");

    @Autowired JdbcTemplate jdbc;
    @Autowired AiUsageMapper usageMapper;
    @Autowired AiMapper mapper;
    @Autowired AiProperties props;
    @Autowired SqlSessionFactory sessions;
    @Autowired MockMvc mvc;

    AiUsageService usage;
    long fake, real;
    int made;

    @BeforeEach
    void start() {
        clean();
        usage = new AiUsageService(usageMapper, mapper, props, Clock.fixed(TODAY.atTime(15, 0).atZone(KST).toInstant(), KST));
        fake = jdbc.queryForObject("SELECT MIN(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION WHERE MODEL_VENDOR_CD = 'FAKE' AND AI_AGENT_CD = 'OPERATIONS_ASSISTANT'", Long.class);
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'SYS_AI_AGENT_VERSION' AND EXTRA = '' AND COLUMN_NAME NOT IN"
                + " ('AGENT_VER', 'MODEL_VENDOR_CD', 'AGENT_VERSION_STATUS_CD', 'USE_STARTED_AT', 'USE_STARTED_BY_ADMIN_USER_ID', 'USE_ENDED_AT')", String.class);
        String c = String.join(", ", cols);
        jdbc.update("INSERT INTO SYS_AI_AGENT_VERSION (" + c + ", AGENT_VER, MODEL_VENDOR_CD, AGENT_VERSION_STATUS_CD) SELECT " + c + ", 9001, 'ANTHROPIC', 'REGISTERED' FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_VERSION_ID = ?", fake);
        real = jdbc.queryForObject("SELECT AI_AGENT_VERSION_ID FROM SYS_AI_AGENT_VERSION WHERE AGENT_VER = 9001", Long.class);
    }

    @AfterEach
    void clean() {
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL", "SYS_AI_RUN", "SYS_AI_AGENT_VERSION WHERE AGENT_VER = 9001"))
            jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-daily-test'");
    }

    /** status가 ACCEPTED나 RUNNING이면 끝나지 않은 실행 */
    private long run(LocalDateTime at, long version, String status, String budget, String expected, Long parent, int child) {
        String no = "daily-" + ++made;
        boolean open = List.of("ACCEPTED", "RUNNING").contains(status);
        jdbc.update("INSERT INTO SYS_AI_RUN (RUN_NO, PARENT_AI_RUN_ID, CHILD_SN, AI_AGENT_VERSION_ID, AI_USER_TYPE_CD, ADMIN_USER_ID, REQUEST_KEY_VAL, AI_RUN_STATUS_CD, FAILURE_REASON_CD, ACCEPTED_AT, STARTED_AT, ENDED_AT, EXPIRES_AT, AI_BUDGET_TYPE_CD,"
                + " EXPECTED_COST_AMT, PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, ?, ?, 'ADMIN', 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'AI_CONVERSATION', ?, ?, 'ADMIN', '1')",
                no, parent, child, version, parent == null ? no : null, status, status.equals("FAILED") ? "MODEL_ERROR" : null, at, status.equals("ACCEPTED") ? null : at, open ? null : at.plusSeconds(5), at.plusMinutes(5), budget, expected, at.toLocalDate(), at.toLocalDate().plusDays(30));
        return jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO = ?", Long.class, no);
    }

    private long run(LocalDateTime at, long version, String status) { return run(at, version, status, "ADMIN", "0.05", null, 0); }

    /** 업체가 사용량을 알려 준 호출(실제) */
    private void call(long run, int sn, LocalDateTime at, String cost) {
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, MODEL_CALL_STATUS_CD, STOP_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT, USAGE_VERIFIED_YN, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, 'SUCCEEDED', 'END', ?, ?, 100, 10, 'Y', ?, 'ADMIN', '1')", run, sn, sn, at, at, cost);
    }

    /** 실패해 최대 금액으로 적은 호출(추정). 앞의 호출을 다시 부른 것이면 retryOf */
    private long failed(long run, int sn, int turn, LocalDateTime at, String cost, Long retryOf) {
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, ATTEMPT_SN, RETRY_OF_AI_MODEL_CALL_ID, MODEL_CALL_STATUS_CD, FAILURE_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, ?, ?, 'FAILED', 'SERVER_ERROR', ?, ?, 100, 10, ?, 'ADMIN', '1')", run, sn, turn, retryOf == null ? 1 : 2, retryOf, at, at, cost);
        return jdbc.queryForObject("SELECT AI_MODEL_CALL_ID FROM SYS_AI_MODEL_CALL WHERE AI_RUN_ID = ? AND CALL_SN = ?", Long.class, run, sn);
    }

    private void sample() {
        call(run(FROM.atStartOfDay().minusNanos(1000), real, "SUCCEEDED"), 1, FROM.atStartOfDay(), "0.9");   // 기간 앞
        call(run(TODAY.plusDays(1).atStartOfDay(), real, "SUCCEEDED"), 1, TODAY.plusDays(1).atStartOfDay(), "0.9");   // 기간 뒤

        LocalDateTime late = FROM.plusDays(1).atStartOfDay().minusNanos(1000);   // 자정 바로 앞. 호출은 다음 날이지만 접수한 날로 센다
        long a = run(late, real, "SUCCEEDED");
        long first = failed(a, 1, 1, late.plusSeconds(2), "0.02", null);
        failed(a, 2, 1, late.plusSeconds(3), "0.02", first);
        call(a, 3, late.plusSeconds(4), "0.003");
        run(FROM.plusDays(1).atStartOfDay(), real, "FAILED");   // 자정. 모델을 부르지 못하고 끝남

        LocalDateTime meet = FROM.plusDays(1).atTime(23, 59, 59);   // 회의: 도우미가 자정을 넘겨도 총괄의 날에 한 건
        long chief = run(meet, fake, "PARTIALLY_SUCCEEDED");
        call(chief, 1, meet, "0.001");
        for (int i = 1; i <= 2; i++) call(run(meet.plusSeconds(3), fake, "SUCCEEDED", "ADMIN", "0", chief, i), 1, meet.plusSeconds(4), "0.002");

        LocalDateTime y = TODAY.minusDays(1).atTime(9, 0);
        run(y, fake, "CANCELED");
        long group = run(y, fake, "SUCCEEDED", "TEST", "0", null, 0);   // 가상 고객 시험을 묶는 행은 세지 않는다
        for (int i = 1; i <= 2; i++) call(run(y, fake, "SUCCEEDED", "TEST", "0.04", group, i), 1, y, "0.004");

        LocalDateTime now = TODAY.atTime(14, 59);
        call(run(now, real, "RUNNING"), 1, now, "0.01");   // 0.05를 잡고 0.01을 씀
        run(now, fake, "ACCEPTED");
    }

    private static Map<String, Object> side(Map<String, Object> m, LocalDate day, String side) {
        return (Map<String, Object>) ((List<Map<String, Object>>) m.get("days")).stream().filter(d -> d.get("dt").equals(day.toString())).findFirst().orElseThrow().get(side);
    }

    private static String line(Map<String, Object> m) {
        return String.join(" ", COUNTS.stream().map(k -> m.get(k).toString()).toList()) + " | " + String.join(" ", AMOUNTS.stream().map(k -> new BigDecimal(m.get(k).toString()).stripTrailingZeros().toPlainString()).toList());
    }

    @Test
    @DisplayName("날마다: 결과 다섯을 나누고 실제 모델과 테스트 모델을 섞지 않는다. 자정은 접수한 날, 회의는 총괄의 날에 한 건, 빈 날은 0, 오늘은 집계 중")
    void days() {
        sample();
        Map<String, Object> m = usage.daily(FROM, TODAY);
        assertThat((List<Map<String, Object>>) m.get("days")).extracting(d -> d.get("dt") + "/" + d.get("counting"))
                .containsExactly("2027-03-06/false", "2027-03-07/false", "2027-03-08/false", "2027-03-09/false", "2027-03-10/true");
        String none = "0 0 0 0 0 0 0 0 | 0 0 0";
        //                                                    실행 성공 부분 실패 취소 진행 호출 재시도 | 실제 추정 예약
        assertThat(line(side(m, FROM, "real"))).isEqualTo("1 1 0 0 0 0 3 1 | 0.003 0.04 0");
        assertThat(line(side(m, FROM, "fake"))).isEqualTo(none);
        assertThat(line(side(m, FROM.plusDays(1), "real"))).isEqualTo("1 0 0 1 0 0 0 0 | 0 0 0");
        assertThat(line(side(m, FROM.plusDays(1), "fake"))).isEqualTo("1 0 1 0 0 0 3 0 | 0.005 0 0");
        assertThat(line(side(m, FROM.plusDays(2), "real"))).isEqualTo(none);
        assertThat(line(side(m, FROM.plusDays(2), "fake"))).isEqualTo(none);
        assertThat(line(side(m, TODAY.minusDays(1), "fake"))).isEqualTo("3 2 0 0 1 0 2 0 | 0.008 0 0");
        assertThat(line(side(m, TODAY, "real"))).isEqualTo("1 0 0 0 0 1 1 0 | 0.01 0 0.04");
        assertThat(line(side(m, TODAY, "fake"))).isEqualTo("1 0 0 0 0 1 0 0 | 0 0 0.05");
        assertThat(m.toString()).doesNotContain("daily-");   // 실행 번호도 나오지 않는다
    }

    @Test
    @DisplayName("같은 기간의 /usage와 꼭 맞는다: 날의 합 = 전체 합 = 에이전트의 합 = 사용량 화면의 실행, 호출, 재시도, 실제·추정·예약")
    void sameAsUsage() {
        sample();
        for (LocalDate[] p : List.of(new LocalDate[]{FROM, TODAY}, new LocalDate[]{FROM, FROM}, new LocalDate[]{FROM.plusDays(1), TODAY.minusDays(1)}, new LocalDate[]{TODAY.minusDays(91), TODAY}, new LocalDate[]{TODAY, TODAY.plusDays(3)})) {
            Map<String, Object> m = usage.daily(p[0], p[1]), u = usage.usage(p[0], p[1]), total = (Map<String, Object>) m.get("total");
            List<Map<String, Object>> days = (List<Map<String, Object>>) m.get("days"), agents = (List<Map<String, Object>>) m.get("agents"), models = (List<Map<String, Object>>) u.get("models");
            for (String s : List.of("real", "fake")) for (String k : concat()) {
                BigDecimal t = num((Map<String, Object>) total.get(s), k);
                assertThat(days.stream().map(d -> num((Map<String, Object>) d.get(s), k)).reduce(BigDecimal.ZERO, BigDecimal::add)).as(s + " " + k).isEqualByComparingTo(t);
                assertThat(agents.stream().filter(a -> a.get("fake").equals(s.equals("fake"))).map(a -> num(a, k)).reduce(BigDecimal.ZERO, BigDecimal::add)).as("에이전트 " + s + " " + k).isEqualByComparingTo(t);
                if (List.of("modelCallCnt", "retryCnt", "actualUsd", "estimatedUsd").contains(k))
                    assertThat(models.stream().filter(x -> x.get("fake").equals(s.equals("fake"))).map(x -> num(x, k)).reduce(BigDecimal.ZERO, BigDecimal::add)).as("모델 " + s + " " + k).isEqualByComparingTo(t);
            }
            Map<String, Object> runs = (Map<String, Object>) u.get("runs"), cost = (Map<String, Object>) u.get("cost");
            for (String k : List.of("runCnt", "succeededCnt", "partialCnt", "failedCnt", "canceledCnt", "activeCnt")) assertThat(both(total, k)).as(k).isEqualByComparingTo(num(runs, k.equals("runCnt") ? "totalCnt" : k));
            for (String k : AMOUNTS) assertThat(both(total, k)).as(k).isEqualByComparingTo(num(cost, k));
            assertThat(both(total, "runCnt")).as("결과 다섯의 합").isEqualByComparingTo(List.of("succeededCnt", "partialCnt", "failedCnt", "canceledCnt", "activeCnt").stream().map(k -> both(total, k)).reduce(BigDecimal.ZERO, BigDecimal::add));
        }
    }

    private static List<String> concat() { return java.util.stream.Stream.concat(COUNTS.stream(), AMOUNTS.stream()).toList(); }

    private static BigDecimal num(Map<String, Object> m, String k) { return new BigDecimal(m.get(k).toString()); }

    private static BigDecimal both(Map<String, Object> total, String k) { return num((Map<String, Object>) total.get("real"), k).add(num((Map<String, Object>) total.get("fake"), k)); }

    @Test
    @DisplayName("기간은 /usage와 같다: 기본 최근 7일, 92일까지, 거꾸로거나 93일이면 거절. 기록이 없어도 모든 날이 0으로 나온다")
    void period() {
        assertThat((List<?>) usage.daily(null, null).get("days")).hasSize(7);
        assertThat((List<?>) usage.daily(TODAY.minusDays(91), TODAY).get("days")).hasSize(92);
        assertThat((List<?>) usage.daily(null, null).get("agents")).isEmpty();
        for (LocalDate from : List.of(TODAY.minusDays(92), TODAY.plusDays(1)))
            assertThat(catchThrowableOfType(BusinessException.class, () -> usage.daily(from, TODAY)).code()).isEqualTo(ErrorCode.AI_INPUT_INVALID);
    }

    private int status(Long admin, String query) throws Exception {
        var r = get("/api/admin/ai/usage/daily" + query);
        if (admin != null) {
            String token = UUID.randomUUID().toString();
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = NOW(6) WHERE ADMIN_USER_ID = ?", admin);
            jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " VALUES (?, ?, NOW(6), NOW(6) + INTERVAL 8 HOUR, NOW(6), NOW(6), '127.0.0.1', 'SYSTEM', 'ai-daily-test')", admin, Hasher.sha256(token));
            r.cookie(new Cookie("SHOP_ADMIN_SESSION", token));
        }
        return mvc.perform(r).andReturn().getResponse().getStatus();
    }

    @Test
    @DisplayName("권한: AI 사용량을 볼 수 있는 관리자만 200, 권한이 없으면 403, 로그인하지 않으면 401. 잘못된 기간은 400")
    void permission() throws Exception {
        assertThat(status(1L, "")).isEqualTo(200);
        assertThat(status(1L, "?from=2026-12-01&to=2026-12-06")).isEqualTo(200);
        assertThat(status(21L, "")).as("물류").isEqualTo(403);
        assertThat(status(null, "")).isEqualTo(401);
        for (String bad : List.of("?from=2026-12-07&to=2026-12-01", "?from=2026-01-01&to=2026-12-01", "?from=abc")) assertThat(status(1L, bad)).as(bad).isEqualTo(400);
    }

    @Test
    @DisplayName("실행계획: 실행 4만 건 가운데 7일을 볼 때 접수 일시 색인으로 시작하고, 호출은 실행 번호 색인으로 찾는다. 호출 전체를 읽지 않는다")
    void plan() {
        jdbc.update("INSERT /*+ SET_VAR(cte_max_recursion_depth = 50000) */ INTO SYS_AI_RUN (RUN_NO, AI_AGENT_VERSION_ID, AI_USER_TYPE_CD, ADMIN_USER_ID, REQUEST_KEY_VAL, AI_RUN_STATUS_CD, ACCEPTED_AT, STARTED_AT, ENDED_AT, EXPIRES_AT, AI_BUDGET_TYPE_CD, EXPECTED_COST_AMT,"
                + " PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " WITH RECURSIVE n AS (SELECT 1 AS i UNION ALL SELECT i + 1 FROM n WHERE i < 40000)"
                + " SELECT CONCAT('plan-', i), IF(i % 2, ?, ?), 'ADMIN', 1, CONCAT('plan-', i), 'SUCCEEDED', t.at, t.at, t.at, t.at, 'ADMIN', 0.05, 'AI_CONVERSATION', DATE(t.at), DATE(t.at), 'ADMIN', '1'"
                + " FROM n JOIN LATERAL (SELECT TIMESTAMP(?) - INTERVAL (i * 13) MINUTE AS at) t", fake, real, TODAY.atTime(14, 0));
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, MODEL_CALL_STATUS_CD, STOP_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT, USAGE_VERIFIED_YN, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT r.AI_RUN_ID, k.i, k.i, 'SUCCEEDED', 'END', r.ACCEPTED_AT, r.ACCEPTED_AT, 100, 10, 'Y', 0.001, 'ADMIN', '1' FROM SYS_AI_RUN r JOIN (SELECT 1 AS i UNION ALL SELECT 2 UNION ALL SELECT 3) k");
        jdbc.execute("ANALYZE TABLE SYS_AI_RUN, SYS_AI_MODEL_CALL");
        var range = Map.of("from", TODAY.minusDays(6).atStartOfDay(), "until", TODAY.plusDays(1).atStartOfDay());
        for (String id : List.of("countDaily", "sumDaily", "sumDailyReserved")) {
            var bound = sessions.getConfiguration().getMappedStatement("com.shop.ai.run.AiUsageMapper." + id).getBoundSql(range);
            Object[] args = bound.getParameterMappings().stream().map(x -> range.get(x.getProperty())).toArray();
            String plan = String.join("\n", jdbc.queryForList("EXPLAIN ANALYZE " + bound.getSql(), String.class, args));
            System.out.println("[계획] " + id + "\n" + plan);
            assertThat(plan).as(id).doesNotContain("Table scan on m ").doesNotContain("Table scan on o ").doesNotContain("Table scan on r ");
        }
        long t = System.nanoTime();
        Map<String, Object> m = usage.daily(TODAY.minusDays(91), TODAY);
        System.out.println("[시간] 92일 " + (System.nanoTime() - t) / 1_000_000 + "ms, 실행 " + both((Map<String, Object>) m.get("total"), "runCnt"));
    }
}
