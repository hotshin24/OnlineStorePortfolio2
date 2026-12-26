package com.shop.dashboard;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.run.AiUsageService;
import com.shop.ops.AiOpsService;
import com.shop.ops.OpsReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI 관제와 AI 사용량의 숫자를 손으로 센 값과 대조한다. 기대값의 근거는 docs/대시보드_기대값_2026-12-26.md 1장.
 * 다른 자료가 없는 날(2027-03-10)로 시계를 옮기고 그날에 접수한 행만 만든다. 화면의 응답과 같은 서비스를 바로 부른다.
 */
@SpringBootTest(properties = "shop.ai.model.mode=FAKE")
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiOpsNumbersTest.Clocks.class})
class AiOpsNumbersTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDate DAY = LocalDate.of(2027, 3, 10);
    static final LocalDateTime T = DAY.atTime(10, 0);
    static final String BY = "dbn-test";

    static class FixedDayClock extends Clock {
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return DAY.atTime(12, 0).atZone(KST).toInstant(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary FixedDayClock aiNumbersClock() { return new FixedDayClock(); }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired AiOpsService ops;
    @Autowired AiUsageService usage;
    @Autowired OpsReader reader;

    long version;

    @BeforeEach
    void setUp() {
        clean();
        version = jdbc.queryForObject("SELECT MIN(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION", Long.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ACCEPTED_AT >= '2027-03-01'", Integer.class)).as("이 날에는 다른 자료가 없어야 한다").isZero();
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM SYS_AI_MODEL_CALL WHERE CREATED_BY = ? AND RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", BY);
        jdbc.update("DELETE FROM SYS_AI_MODEL_CALL WHERE CREATED_BY = ?", BY);
        jdbc.update("DELETE FROM SYS_AI_RUN WHERE CREATED_BY = ? AND PARENT_AI_RUN_ID IS NOT NULL", BY);
        jdbc.update("DELETE FROM SYS_AI_RUN WHERE CREATED_BY = ?", BY);
        ReflectionTestUtils.invokeMethod(reader, "forget");   // 관제는 10초 동안 같은 값을 준다
    }

    // ---------------------------------------------------------------- 도우미

    /** started나 ended가 null이면 아직 시작하지 않았거나 끝나지 않은 실행 */
    private long run(String no, Long parent, int childSn, long versionId, String status, LocalDateTime accepted, LocalDateTime started, LocalDateTime ended, String expected, String actual) {
        jdbc.update("INSERT INTO SYS_AI_RUN (RUN_NO, PARENT_AI_RUN_ID, CHILD_SN, AI_AGENT_VERSION_ID, AI_USER_TYPE_CD, ADMIN_USER_ID, REQUEST_KEY_VAL, AI_RUN_STATUS_CD, FAILURE_REASON_CD, ACCEPTED_AT, STARTED_AT, ENDED_AT, EXPIRES_AT,"
                        + " AI_BUDGET_TYPE_CD, EXPECTED_COST_AMT, ACTUAL_COST_AMT, PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " VALUES (?, ?, ?, ?, 'ADMIN', 1, ?, ?, ?, ?, ?, ?, '2027-12-31 00:00:00', 'ADMIN', ?, ?, 'AI_CONVERSATION', '2027-03-10', '2027-04-09', 'ADMIN', ?)",
                no, parent, childSn, versionId, parent == null ? no : null, status, "FAILED".equals(status) ? "TIMEOUT" : null, accepted, started, ended, new BigDecimal(expected), new BigDecimal(actual), BY);
        return jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO = ?", Long.class, no);
    }

    private long done(String no, String actual) { return run(no, null, 0, version, "SUCCEEDED", T, T, T.plusSeconds(10), "0.05", actual); }

    /** 성공한 호출. 입력 100, 출력 10 토큰 */
    private void call(long runId, int sn, String cost) {
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, MODEL_CALL_STATUS_CD, STOP_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT, USAGE_VERIFIED_YN, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, 'SUCCEEDED', 'END', ?, ?, 100, 10, 'Y', ?, 'ADMIN', ?)", runId, sn, sn, T, T.plusSeconds(1), new BigDecimal(cost), BY);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> today() { return ((OpsReader.Reading<Map<String, Object>>) ops.now().get("today")).value(); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> todayCalls() { return (Map<String, Object>) today().get("calls"); }

    @SuppressWarnings("unchecked")
    private long statusCnt(String status) {
        return ((List<Map<String, Object>>) today().get("statuses")).stream().filter(x -> status == null || status.equals(x.get("status"))).mapToLong(x -> n(x.get("cnt"))).sum();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> used(LocalDate day, String part) { return (Map<String, Object>) usage.usage(day, day).get(part); }

    private static long n(Object v) { return ((Number) v).longValue(); }
    private static BigDecimal usd(Object v) { return new BigDecimal(v.toString()); }

    /** 회의 하나: 부모 1 + 도우미 4. 비용은 부모가 맡고(실제 0.006) 도우미의 예상·실제는 0 */
    private void meeting() {
        long parent = run("dbn-meeting", null, 0, version, "SUCCEEDED", T, T, T.plusSeconds(10), "0.05", "0.006");
        call(parent, 1, "0.002");
        for (int i = 1; i <= 4; i++) call(run("dbn-helper-" + i, parent, i, version, "SUCCEEDED", T, T, T.plusSeconds(6), "0", "0"), 1, "0.001");
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("회의 하나와 도우미 넷은 실행 1건이다. 관제와 사용량이 같다")
    void meetingIsOneRun() {
        meeting();
        // 부모 1 + 도우미 4 = 5행, 질문은 하나 → 1건
        assertThat(statusCnt(null)).isEqualTo(1);
        assertThat(n(used(DAY, "runs").get("totalCnt"))).isEqualTo(1);
    }

    @Test
    @DisplayName("회의의 호출과 비용은 부모와 도우미 것을 한 번씩만 더한다")
    void meetingCostOnce() {
        meeting();
        // 호출 1 + 4 = 5번, 비용 0.002 + 0.001 × 4 = 0.006 (부모의 0.006을 또 더하면 0.012)
        assertThat(n(todayCalls().get("modelCallCnt"))).isEqualTo(5);
        assertThat(usd(today().get("settledUsd"))).isEqualByComparingTo("0.006");
        assertThat(usd(used(DAY, "cost").get("actualUsd"))).isEqualByComparingTo("0.006");
    }

    @Test
    @DisplayName("상태마다 센다. 접수와 실행 중은 성공이나 실패에 들지 않는다")
    void statuses() {
        done("dbn-s1", "0");
        done("dbn-s2", "0");
        run("dbn-p", null, 0, version, "PARTIALLY_SUCCEEDED", T, T, T.plusSeconds(1), "0.05", "0");
        run("dbn-f", null, 0, version, "FAILED", T, T, T.plusSeconds(1), "0.05", "0");
        run("dbn-c", null, 0, version, "CANCELED", T, null, T.plusSeconds(1), "0.05", "0");
        run("dbn-r", null, 0, version, "RUNNING", T, T, null, "0.05", "0");
        run("dbn-a", null, 0, version, "ACCEPTED", T, null, null, "0.05", "0");
        // 성공 2, 일부 1, 실패 1, 취소 1, 실행 중 1, 접수 1 = 7
        assertThat(List.of(statusCnt("SUCCEEDED"), statusCnt("PARTIALLY_SUCCEEDED"), statusCnt("FAILED"), statusCnt("CANCELED"), statusCnt("RUNNING"), statusCnt("ACCEPTED"))).containsExactly(2L, 1L, 1L, 1L, 1L, 1L);
        Map<String, Object> r = used(DAY, "runs");
        assertThat(List.of(n(r.get("totalCnt")), n(r.get("activeCnt")), n(r.get("succeededCnt")), n(r.get("failedCnt")))).as("도는 것 = 실행 중 1 + 접수 1").containsExactly(7L, 2L, 2L, 1L);
    }

    @Test
    @DisplayName("다시 부른 호출도 호출 수, 토큰, 비용에 든다. 확인되지 않은 비용은 추정으로 나뉜다")
    void retryCounts() {
        long id = done("dbn-retry", "0.0007");
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, MODEL_CALL_STATUS_CD, FAILURE_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT, USAGE_VERIFIED_YN, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 1, 1, 'FAILED', 'RATE_LIMIT', ?, ?, 200, 40, 'N', 0.000400, 'ADMIN', ?)", id, T, T.plusSeconds(1), BY);
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, RETRY_OF_AI_MODEL_CALL_ID, ATTEMPT_SN, MODEL_CALL_STATUS_CD, STOP_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT,"
                + " CACHE_READ_TOKEN_CNT, CACHE_WRITE_TOKEN_CNT, USAGE_VERIFIED_YN, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT AI_RUN_ID, 2, 1, AI_MODEL_CALL_ID, 2, 'SUCCEEDED', 'END', ?, ?, 100, 10, 20, 5, 'Y', 0.000300, 'ADMIN', ? FROM SYS_AI_MODEL_CALL WHERE AI_RUN_ID = ?", T.plusSeconds(2), T.plusSeconds(3), BY, id);
        Map<String, Object> c = todayCalls();
        // 호출 2(다시 1, 실패 1), 입력 200 + (100 + 캐시 20 + 5) = 325, 출력 40 + 10 = 50
        assertThat(List.of(n(c.get("modelCallCnt")), n(c.get("retryCnt")), n(c.get("failedCallCnt")), n(c.get("inputTokens")), n(c.get("outputTokens")))).containsExactly(2L, 1L, 1L, 325L, 50L);
        Map<String, Object> cost = used(DAY, "cost");
        // 확인됨 0.0003, 추정 0.0004, 합 0.0007 = 실행의 실제 비용
        assertThat(usd(cost.get("actualUsd"))).isEqualByComparingTo("0.0003");
        assertThat(usd(cost.get("estimatedUsd"))).isEqualByComparingTo("0.0004");
        assertThat(usd(today().get("settledUsd"))).isEqualByComparingTo("0.0007");
    }

    @Test
    @DisplayName("비용은 소수 6자리까지 그대로 더한다")
    void costScale() {
        long id = done("dbn-scale", "0.000003");
        for (int i = 1; i <= 3; i++) call(id, i, "0.000001");
        // 0.000001 × 3 = 0.000003. 센트로 반올림하면 0이 된다
        assertThat(usd(used(DAY, "cost").get("actualUsd"))).isEqualByComparingTo("0.000003");
        assertThat(usd(today().get("settledUsd"))).isEqualByComparingTo("0.000003");
    }

    @Test
    @DisplayName("끝난 실행은 실제 비용, 도는 실행은 예약한 비용을 한도에서 뺀다. 사용량 화면의 셋을 더한 값과 같다")
    void reservedAndSettled() {
        call(done("dbn-ended", "0.0123"), 1, "0.0123");
        call(run("dbn-running", null, 0, version, "RUNNING", T, T, null, "0.05", "0"), 1, "0.01");
        Map<String, Object> t = today();
        assertThat(usd(t.get("settledUsd"))).isEqualByComparingTo("0.0123");
        assertThat(usd(t.get("reservedUsd"))).isEqualByComparingTo("0.05");
        // 한도 − 남은 한도 = 0.0123 + 0.05 = 0.0623
        assertThat(usd(t.get("limitUsd")).subtract(usd(t.get("remainingUsd")))).isEqualByComparingTo("0.0623");
        Map<String, Object> c = used(DAY, "cost");
        // 실제 0.0123 + 0.01, 추정 0, 남은 예약 0.05 − 0.01 = 0.04 → 0.0623
        assertThat(usd(c.get("actualUsd")).add(usd(c.get("estimatedUsd"))).add(usd(c.get("reservedUsd")))).isEqualByComparingTo("0.0623");
    }

    @Test
    @DisplayName("자정을 넘긴 실행은 접수한 날에만 든다")
    void midnight() {
        call(run("dbn-midnight", null, 0, version, "SUCCEEDED", DAY.minusDays(1).atTime(23, 59, 50), DAY.minusDays(1).atTime(23, 59, 55), DAY.atTime(0, 0, 20), "0.05", "0.001"), 1, "0.001");
        // 접수 3월 9일 → 9일 1건, 10일 0건
        assertThat(n(used(DAY.minusDays(1), "runs").get("totalCnt"))).isEqualTo(1);
        assertThat(n(used(DAY, "runs").get("totalCnt"))).isZero();
        assertThat(statusCnt(null)).as("오늘(10일)의 관제").isZero();
        assertThat(usd(today().get("settledUsd"))).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("실행이 없는 날은 빈칸이 아니라 0이다")
    void emptyDay() {
        Map<String, Object> c = todayCalls(), cost = used(DAY, "cost");
        for (String k : List.of("modelCallCnt", "retryCnt", "failedCallCnt", "inputTokens", "outputTokens")) assertThat(n(c.get(k))).as(k).isZero();
        for (String k : List.of("actualUsd", "estimatedUsd", "reservedUsd")) assertThat(usd(cost.get(k))).as(k).isEqualByComparingTo("0");
        assertThat(n(used(DAY, "runs").get("totalCnt"))).isZero();
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("가짜 모델과 실제 모델의 비용은 모델별 줄에서 섞이지 않는다")
    void fakeApartFromReal() {
        long real = jdbc.queryForObject("SELECT MAX(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION", Long.class);
        assertThat(real).as("버전이 둘은 있어야 한다").isNotEqualTo(version);
        String before = jdbc.queryForObject("SELECT MODEL_VENDOR_CD FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_VERSION_ID = ?", String.class, real);
        try {
            jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET MODEL_VENDOR_CD = 'ANTHROPIC' WHERE AI_AGENT_VERSION_ID = ?", real);
            call(done("dbn-fake", "0.001"), 1, "0.001");
            call(run("dbn-real", null, 0, real, "SUCCEEDED", T, T, T.plusSeconds(1), "0.05", "0.02"), 1, "0.02");
            List<Map<String, Object>> models = (List<Map<String, Object>>) usage.usage(DAY, DAY).get("models");
            // 가짜 0.001, 실제 0.02. 합친 0.021이 한 줄에 나오면 안 된다
            assertThat(models).hasSize(2);
            for (Map<String, Object> m : models) assertThat(usd(m.get("actualUsd"))).as("fake=" + m.get("fake")).isEqualByComparingTo(Boolean.TRUE.equals(m.get("fake")) ? "0.001" : "0.02");
        } finally {
            jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET MODEL_VENDOR_CD = ? WHERE AI_AGENT_VERSION_ID = ?", before, real);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("처리 시간은 시작부터 끝까지다. 함께 돈 도우미의 시간을 더하지 않고, 기다린 시간은 따로 준다")
    void duration() {
        long parent = run("dbn-time", null, 0, version, "SUCCEEDED", T, T.plusSeconds(2), T.plusSeconds(12), "0.05", "0");
        for (int i = 1; i <= 4; i++) run("dbn-time-" + i, parent, i, version, "SUCCEEDED", T.plusSeconds(2), T.plusSeconds(2), T.plusSeconds(8), "0", "0");
        Map<String, Object> r = (Map<String, Object>) ops.run("dbn-time").value().get("run");
        // 12초 − 2초 = 10초 (도우미 6초 × 4 = 24초를 더하지 않음), 대기 2초 − 0초 = 2초
        assertThat(n(r.get("durationMs"))).isEqualTo(10_000);
        assertThat(n(r.get("queueMs"))).isEqualTo(2_000);
    }
}
