package com.shop.dashboard;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 일별 AI 사용량(GET /api/admin/ai/usage/daily)의 독립 확인 (13번). 서버 코드를 보기 전에 2026-12-26에 썼다. 기대값은 모두 손으로 셌다.
 * 응답: { readAt, days: [{ dt, counting, real, fake }], total: { real, fake }, agents: [{ dt, fake, agentCd, 수 }] }. 18번이 글로 알려 준 모양에 읽는 곳만 맞췄고 기대값은 고치지 않았다.
 * 모든 시험이 agents의 합과 days, total이 같은지 함께 본다.
 * 시계는 다른 자료가 없는 2027-03-10 12:00(한국)이고, HTTP로만 확인해 안쪽 구조에 기대지 않는다. 모델은 부르지 않는다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "shop.ai.model.mode=FAKE")
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiUsageDaily13Test.Clocks.class})
class AiUsageDaily13Test {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDate DAY = LocalDate.of(2027, 3, 10);
    static final LocalDateTime T = DAY.atTime(10, 0);
    static final String BY = "aud-test", PATH = "/api/admin/ai/usage/daily";
    static final List<String> COUNTS = List.of("runCnt", "succeededCnt", "partialCnt", "failedCnt", "canceledCnt", "activeCnt", "modelCallCnt", "retryCnt");
    static final List<String> COSTS = List.of("actualUsd", "estimatedUsd", "reservedUsd");

    static class NoonClock extends Clock {
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return DAY.atTime(12, 0).atZone(KST).toInstant(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary NoonClock usageDailyClock() { return new NoonClock(); }
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    final HttpClient http = HttpClient.newHttpClient();
    long fakeVer, realVer;
    String fakeAgent, realAgent, vendorOfFake, vendorOfReal, root;

    @BeforeEach
    void setUp() {
        clean();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE ACCEPTED_AT >= '2026-12-01' AND ACCEPTED_AT < '2027-04-01'", Integer.class)).as("조회할 기간에 다른 자료가 없어야 한다").isZero();
        fakeVer = jdbc.queryForObject("SELECT MIN(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION", Long.class);
        fakeAgent = agentOf(fakeVer);
        realVer = jdbc.queryForObject("SELECT MAX(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_CD <> ?", Long.class, fakeAgent);
        realAgent = agentOf(realVer);
        vendorOfFake = vendor(fakeVer);
        vendorOfReal = vendor(realVer);
        vendor(fakeVer, "FAKE");
        vendor(realVer, "ANTHROPIC");
        root = login(1);
    }

    @AfterEach
    void clean() {
        if (vendorOfFake != null) { vendor(fakeVer, vendorOfFake); vendor(realVer, vendorOfReal); }
        jdbc.update("DELETE FROM SYS_AI_MODEL_CALL WHERE CREATED_BY = ? AND RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", BY);
        jdbc.update("DELETE FROM SYS_AI_MODEL_CALL WHERE CREATED_BY = ?", BY);
        jdbc.update("DELETE FROM SYS_AI_RUN WHERE CREATED_BY = ? AND PARENT_AI_RUN_ID IS NOT NULL", BY);
        jdbc.update("DELETE FROM SYS_AI_RUN WHERE CREATED_BY = ?", BY);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = ?", BY);
    }

    // ---------------------------------------------------------------- 도우미

    private String agentOf(long v) { return jdbc.queryForObject("SELECT AI_AGENT_CD FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_VERSION_ID = ?", String.class, v); }
    private String vendor(long v) { return jdbc.queryForObject("SELECT MODEL_VENDOR_CD FROM SYS_AI_AGENT_VERSION WHERE AI_AGENT_VERSION_ID = ?", String.class, v); }
    private void vendor(long v, String cd) { jdbc.update("UPDATE SYS_AI_AGENT_VERSION SET MODEL_VENDOR_CD = ? WHERE AI_AGENT_VERSION_ID = ?", cd, v); }

    private String login(long adminId) {
        String token = UUID.randomUUID().toString();
        LocalDateTime at = DAY.atTime(11, 59);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = ?", at, adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, ?, ?, ?, '127.0.0.1', 'SYSTEM', ?)", adminId, Hasher.sha256(token), at, at.plusHours(8), at, at, BY);
        return token;
    }

    /** 비용을 맡는 부모는 expected > 0, 부모가 비용을 맡는 자식은 "0" */
    private long run(String no, Long parent, int childSn, long ver, String budget, String status, LocalDateTime accepted, LocalDateTime ended, String expected) {
        jdbc.update("INSERT INTO SYS_AI_RUN (RUN_NO, PARENT_AI_RUN_ID, CHILD_SN, AI_AGENT_VERSION_ID, AI_USER_TYPE_CD, ADMIN_USER_ID, REQUEST_KEY_VAL, AI_RUN_STATUS_CD, FAILURE_REASON_CD, ACCEPTED_AT, STARTED_AT, ENDED_AT, EXPIRES_AT,"
                        + " AI_BUDGET_TYPE_CD, EXPECTED_COST_AMT, ACTUAL_COST_AMT, PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY)"
                        + " VALUES (?, ?, ?, ?, 'ADMIN', 1, ?, ?, ?, ?, ?, ?, '2027-12-31 00:00:00', ?, ?, 0, 'AI_CONVERSATION', '2027-03-10', '2027-04-09', 'ADMIN', ?)",
                no, parent, childSn, ver, parent == null ? no : null, status, "FAILED".equals(status) ? "TIMEOUT" : null, accepted, "ACCEPTED".equals(status) ? null : accepted, ended, budget, new BigDecimal(expected), BY);
        return jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO = ?", Long.class, no);
    }

    private long done(String no, long ver, LocalDateTime at) { return run(no, null, 0, ver, "ADMIN", "SUCCEEDED", at, at.plusSeconds(10), "0.05"); }

    /** verified = 업체가 사용량을 알려 줌(실제), 아니면 최대 금액으로 적은 것(추정) */
    private void call(long runId, int sn, LocalDateTime at, boolean verified, String cost) {
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, MODEL_CALL_STATUS_CD, STOP_REASON_CD, FAILURE_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT, USAGE_VERIFIED_YN, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, 100, 10, ?, ?, 'ADMIN', ?)", runId, sn, sn, verified ? "SUCCEEDED" : "FAILED", verified ? "END" : null, verified ? null : "RATE_LIMIT", at, at.plusSeconds(1), verified ? "Y" : "N", new BigDecimal(cost), BY);
    }

    private HttpResponse<String> send(String token, String method, String path) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).method(method, HttpRequest.BodyPublishers.noBody());
        if (token != null) b.header("Cookie", "SHOP_ADMIN_SESSION=" + token + "; SHOP_ADMIN_CSRF=c").header("X-CSRF-Token", "c");
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode get(String path, LocalDate from, LocalDate to) throws Exception {
        HttpResponse<String> r = send(root, "GET", path + "?from=" + from + "&to=" + to);
        assertThat(r.statusCode()).as(path + " " + r.body()).isEqualTo(200);
        return JSON.readTree(r.body());
    }

    private List<JsonNode> rows(LocalDate from, LocalDate to) throws Exception {
        List<JsonNode> out = new ArrayList<>();
        JsonNode body = get(PATH, from, to), agents = body.path("agents");
        assertThat(agents.isArray()).as("agents는 목록").isTrue();
        Set<String> keys = new HashSet<>();
        for (JsonNode d : agents) {
            for (String k : COUNTS) assertThat(d.path(k).isIntegralNumber()).as(k + "는 비지 않은 정수: " + d).isTrue();
            for (String k : COSTS) assertThat(d.path(k).isNumber() || d.path(k).isString()).as(k + "는 비지 않은 금액: " + d).isTrue();
            assertThat(keys.add(d.path("dt").asString() + d.path("fake") + d.path("agentCd").asString())).as("날, 모델 구분, 에이전트마다 한 줄: " + d).isTrue();
            // 다섯 상태의 합이 실행 수다. 어느 것도 다른 칸에 숨지 않는다
            assertThat(n(d, "succeededCnt") + n(d, "partialCnt") + n(d, "failedCnt") + n(d, "canceledCnt") + n(d, "activeCnt")).as("상태의 합 = 실행 수: " + d).isEqualTo(n(d, "runCnt"));
            out.add(d);
        }
        // days는 기간의 모든 날을 하나씩 차례로, 빈 날은 0. 날마다의 값은 그날 에이전트의 합이고 total은 날의 합이다
        List<String> want = from.datesUntil(to.plusDays(1)).map(LocalDate::toString).toList(), got = new ArrayList<>();
        for (JsonNode d : body.path("days")) got.add(d.path("dt").asString());
        assertThat(got).containsExactlyElementsOf(want);
        for (JsonNode d : body.path("days")) same(d, out.stream().filter(a -> a.path("dt").asString().equals(d.path("dt").asString())).toList());
        same(body.path("total"), out);
        return out;
    }

    private static void same(JsonNode sum, List<JsonNode> parts) {
        for (boolean fake : new boolean[]{false, true}) {
            JsonNode s = sum.path(fake ? "fake" : "real");
            List<JsonNode> mine = parts.stream().filter(a -> a.path("fake").asBoolean() == fake).toList();
            for (String k : COUNTS) {
                assertThat(s.path(k).isIntegralNumber()).as(k + " " + sum).isTrue();
                assertThat(n(s, k)).as(k + " fake=" + fake + " " + sum).isEqualTo(mine.stream().mapToLong(a -> n(a, k)).sum());
            }
            for (String k : COSTS) assertThat(usd(s, k)).as(k + " fake=" + fake + " " + sum).isEqualByComparingTo(mine.stream().map(a -> usd(a, k)).reduce(BigDecimal.ZERO, BigDecimal::add));
        }
    }

    private List<String> counting(LocalDate from, LocalDate to) throws Exception {
        List<String> out = new ArrayList<>();
        for (JsonNode d : get(PATH, from, to).path("days")) {
            assertThat(d.path("counting").isBoolean()).as("모르는 것이 아니라 참/거짓: " + d).isTrue();
            if (d.path("counting").asBoolean()) out.add(d.path("dt").asString());
        }
        return out;
    }

    /** 그날 그 모델 구분의 합. 줄이 없으면 0 */
    private long cnt(LocalDate dt, Boolean fake, String key) throws Exception {
        return rows(DAY.minusDays(9), DAY).stream().filter(d -> in(d, dt, fake)).mapToLong(d -> n(d, key)).sum();
    }

    private BigDecimal cost(LocalDate dt, Boolean fake, String key) throws Exception {
        return rows(DAY.minusDays(9), DAY).stream().filter(d -> in(d, dt, fake)).map(d -> usd(d, key)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static boolean in(JsonNode d, LocalDate dt, Boolean fake) { return (dt == null || dt.toString().equals(d.path("dt").asString())) && (fake == null || fake == d.path("fake").asBoolean()); }
    private static long n(JsonNode d, String k) { return d.path(k).asLong(); }
    private static BigDecimal usd(JsonNode d, String k) { return new BigDecimal(d.path(k).asString()); }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("같은 날의 실제 모델과 테스트 모델은 실행도 호출도 비용도 섞이지 않는다")
    void fakeApartFromReal() throws Exception {
        call(done("aud-real", realVer, T), 1, T, true, "0.02");
        for (int i = 1; i <= 3; i++) call(done("aud-fake" + i, fakeVer, T), 1, T, true, "0.001");
        // 실제 1건 0.02, 테스트 모델 3건 0.003. 합친 4건이나 0.023이 한 줄에 나오면 안 된다
        assertThat(List.of(cnt(DAY, false, "runCnt"), cnt(DAY, false, "modelCallCnt"), cnt(DAY, true, "runCnt"), cnt(DAY, true, "modelCallCnt"))).containsExactly(1L, 1L, 3L, 3L);
        assertThat(cost(DAY, false, "actualUsd")).isEqualByComparingTo("0.02");
        assertThat(cost(DAY, true, "actualUsd")).isEqualByComparingTo("0.003");
        List<JsonNode> rows = rows(DAY, DAY);
        assertThat(rows).hasSize(2);
        for (JsonNode d : rows) assertThat(d.path("agentCd").asString()).isEqualTo(d.path("fake").asBoolean() ? fakeAgent : realAgent);
    }

    @Test
    @DisplayName("비용 넷: 실제, 추정, 예약, 테스트 모델이 저마다 제 칸에 있다")
    void fourCosts() throws Exception {
        long ended = done("aud-c1", realVer, T);
        call(ended, 1, T, true, "0.0003");
        call(ended, 2, T, false, "0.0004");
        call(run("aud-c2", null, 0, realVer, "ADMIN", "RUNNING", T, null, "0.05"), 1, T, true, "0.01");
        call(run("aud-c3", null, 0, fakeVer, "ADMIN", "RUNNING", T, null, "0.03"), 1, T, true, "0.002");
        // 실제 모델: 실제 0.0003 + 0.01 = 0.0103, 추정 0.0004, 예약 0.05 - 0.01 = 0.04 (끝난 실행의 예상 0.05는 예약이 아님)
        assertThat(cost(DAY, false, "actualUsd")).isEqualByComparingTo("0.0103");
        assertThat(cost(DAY, false, "estimatedUsd")).isEqualByComparingTo("0.0004");
        assertThat(cost(DAY, false, "reservedUsd")).isEqualByComparingTo("0.04");
        // 테스트 모델: 실제로 적힌 0.002, 예약 0.03 - 0.002 = 0.028
        assertThat(cost(DAY, true, "actualUsd")).isEqualByComparingTo("0.002");
        assertThat(cost(DAY, true, "estimatedUsd")).isEqualByComparingTo("0");
        assertThat(cost(DAY, true, "reservedUsd")).isEqualByComparingTo("0.028");
    }

    @Test
    @DisplayName("회의 하나와 도우미 넷은 실행 1건, 호출 5번이고 비용은 한 번씩만 더한다")
    void meetingOnce() throws Exception {
        long parent = run("aud-m", null, 0, realVer, "ADMIN", "RUNNING", T, null, "0.05");
        call(parent, 1, T, true, "0.002");
        for (int i = 1; i <= 4; i++) call(run("aud-m" + i, parent, i, realVer, "ADMIN", "SUCCEEDED", T, T.plusSeconds(6), "0"), 1, T, true, "0.001");
        assertThat(List.of(cnt(DAY, false, "runCnt"), cnt(DAY, false, "modelCallCnt"), cnt(DAY, false, "succeededCnt"), cnt(DAY, false, "activeCnt"))).as("도우미의 성공은 회의의 성공이 아니다").containsExactly(1L, 5L, 0L, 1L);
        // 0.002 + 0.001 × 4 = 0.006, 남은 예약 0.05 - 0.006 = 0.044 (도우미 것을 빼먹으면 0.048)
        assertThat(cost(DAY, false, "actualUsd")).isEqualByComparingTo("0.006");
        assertThat(cost(DAY, false, "reservedUsd")).isEqualByComparingTo("0.044");
        assertThat(rows(DAY, DAY)).hasSize(1).allMatch(d -> realAgent.equals(d.path("agentCd").asString()));
    }

    @Test
    @DisplayName("호출이 여러 번이어도 실행은 1건이고, 호출이 없는 실행도 빠지지 않는다")
    void joinTraps() throws Exception {
        long three = done("aud-j3", realVer, T);
        for (int i = 1; i <= 3; i++) call(three, i, T, true, "0.000001");
        run("aud-j0", null, 0, realVer, "ADMIN", "FAILED", T, T.plusSeconds(1), "0.05");
        // 실행 2 (성공 1, 실패 1), 호출 3, 0.000001 × 3
        assertThat(List.of(cnt(DAY, false, "runCnt"), cnt(DAY, false, "succeededCnt"), cnt(DAY, false, "failedCnt"), cnt(DAY, false, "modelCallCnt"))).containsExactly(2L, 1L, 1L, 3L);
        assertThat(cost(DAY, false, "actualUsd")).as("소수 6자리까지").isEqualByComparingTo("0.000003");
        assertThat(cost(DAY, false, "reservedUsd")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("다시 부른 호출은 호출 수와 재시도 수에 함께 들고, 앞의 추정 비용도 남는다")
    void retry() throws Exception {
        long id = done("aud-retry", realVer, T);
        call(id, 1, T, false, "0.0004");
        call(id, 2, T.plusSeconds(2), true, "0.0003");
        jdbc.update("UPDATE SYS_AI_MODEL_CALL SET MODEL_TURN_SN = 1, ATTEMPT_SN = 2, RETRY_OF_AI_MODEL_CALL_ID = ? WHERE AI_RUN_ID = ? AND CALL_SN = 2",
                jdbc.queryForObject("SELECT AI_MODEL_CALL_ID FROM SYS_AI_MODEL_CALL WHERE AI_RUN_ID = ? AND CALL_SN = 1", Long.class, id), id);
        // 실행 1, 호출 2, 재시도 1, 실제 0.0003, 추정 0.0004
        assertThat(List.of(cnt(DAY, false, "runCnt"), cnt(DAY, false, "modelCallCnt"), cnt(DAY, false, "retryCnt"))).containsExactly(1L, 2L, 1L);
        assertThat(cost(DAY, false, "actualUsd")).isEqualByComparingTo("0.0003");
        assertThat(cost(DAY, false, "estimatedUsd")).isEqualByComparingTo("0.0004");
    }

    @Test
    @DisplayName("상태 다섯을 나눈다. 일부 성공은 성공에 들지 않고, 접수와 실행 중은 진행 중이다")
    void statuses() throws Exception {
        done("aud-s1", realVer, T);
        done("aud-s2", realVer, T);
        run("aud-p", null, 0, realVer, "ADMIN", "PARTIALLY_SUCCEEDED", T, T.plusSeconds(1), "0.05");
        run("aud-f", null, 0, realVer, "ADMIN", "FAILED", T, T.plusSeconds(1), "0.05");
        run("aud-x", null, 0, realVer, "ADMIN", "CANCELED", T, T.plusSeconds(1), "0.05");
        run("aud-r", null, 0, realVer, "ADMIN", "RUNNING", T, null, "0.05");
        run("aud-a", null, 0, realVer, "ADMIN", "ACCEPTED", T, null, "0.05");
        List<Long> got = new ArrayList<>();
        for (String k : COUNTS) got.add(cnt(DAY, false, k));
        // 실행 7 = 성공 2 + 일부 1 + 실패 1 + 취소 1 + 진행 중 2, 호출 0
        assertThat(got).containsExactly(7L, 2L, 1L, 1L, 1L, 2L, 0L, 0L);
    }

    @Test
    @DisplayName("한국 시각의 날 경계: 23:59:59.999999는 그날, 00:00:00은 다음 날")
    void dayBoundary() throws Exception {
        done("aud-b1", realVer, DAY.minusDays(1).atTime(23, 59, 59, 999_999_000));
        done("aud-b2", realVer, DAY.atStartOfDay());
        // UTC로 묶으면 10일 00:00(한국)이 9일로 간다
        done("aud-b3", realVer, DAY.atTime(8, 59, 59));
        assertThat(List.of(cnt(DAY.minusDays(1), false, "runCnt"), cnt(DAY, false, "runCnt"))).containsExactly(1L, 2L);
        assertThat(rows(DAY.minusDays(1), DAY.minusDays(1)).stream().mapToLong(d -> n(d, "runCnt")).sum()).as("9일만 조회").isEqualTo(1);
        assertThat(rows(DAY, DAY).stream().mapToLong(d -> n(d, "runCnt")).sum()).as("10일만 조회").isEqualTo(2);
    }

    @Test
    @DisplayName("자정을 걸친 실행은 접수한 날에만 든다. 자정 뒤에 부른 모델의 호출과 비용도 그날 것이다")
    void acrossMidnight() throws Exception {
        long id = run("aud-n", null, 0, realVer, "ADMIN", "SUCCEEDED", DAY.minusDays(1).atTime(23, 59, 50), DAY.atTime(0, 0, 20), "0.05");
        call(id, 1, DAY.minusDays(1).atTime(23, 59, 55), true, "0.001");
        call(id, 2, DAY.atTime(0, 0, 10), true, "0.002");
        assertThat(List.of(cnt(DAY.minusDays(1), false, "runCnt"), cnt(DAY.minusDays(1), false, "modelCallCnt"), cnt(DAY, false, "runCnt"), cnt(DAY, false, "modelCallCnt"))).containsExactly(1L, 2L, 0L, 0L);
        assertThat(cost(DAY.minusDays(1), false, "actualUsd")).isEqualByComparingTo("0.003");
        assertThat(cost(DAY, false, "actualUsd")).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("실행이 없는 날은 만든 숫자가 없다: 줄이 없거나 모두 0이다")
    void emptyDay() throws Exception {
        done("aud-e", realVer, DAY.minusDays(2).atTime(10, 0));
        for (JsonNode d : rows(DAY.minusDays(3), DAY)) if (!DAY.minusDays(2).toString().equals(d.path("dt").asString())) {
            for (String k : COUNTS) assertThat(n(d, k)).as(d.toString()).isZero();
            for (String k : COSTS) assertThat(usd(d, k)).as(d.toString()).isEqualByComparingTo("0");
        }
        assertThat(cnt(null, null, "runCnt")).isEqualTo(1);
    }

    @Test
    @DisplayName("오늘은 집계 중이라고 알린다. 지난 날만 조회하면 알리지 않는다")
    void todayIsOpen() throws Exception {
        assertThat(counting(DAY.minusDays(6), DAY)).as("오늘이 든 기간").containsExactly(DAY.toString());
        assertThat(counting(DAY, DAY)).as("실행이 하나도 없는 오늘도").containsExactly(DAY.toString());
        assertThat(counting(DAY.minusDays(6), DAY.minusDays(1))).as("지난 날만").isEmpty();
    }

    @Test
    @DisplayName("날을 모두 더하면 사용량 화면(/usage)의 같은 기간과 같다")
    void equalsUsage() throws Exception {
        for (int i = 0; i < 3; i++) {
            LocalDateTime at = DAY.minusDays(i).atTime(9, 0);
            long real = done("aud-u-r" + i, realVer, at);
            call(real, 1, at, true, "0.00" + (i + 1));
            call(real, 2, at, false, "0.0005");
            call(run("aud-u-f" + i, null, 0, fakeVer, "ADMIN", "PARTIALLY_SUCCEEDED", at, at.plusSeconds(3), "0.05"), 1, at, true, "0.0001");
        }
        call(run("aud-u-run", null, 0, realVer, "ADMIN", "RUNNING", T, null, "0.05"), 1, T, true, "0.01");
        // 가상 고객 시험: 고객을 묶는 부모(비용 0)는 세지 않고, 비용을 맡는 자식 둘만 센다
        long group = run("aud-u-t", null, 0, fakeVer, "TEST", "SUCCEEDED", T, T.plusSeconds(9), "0");
        for (int i = 1; i <= 2; i++) call(run("aud-u-t" + i, group, i, fakeVer, "TEST", "SUCCEEDED", T, T.plusSeconds(5), "0.01"), 1, T, true, "0.0002");
        JsonNode u = get("/api/admin/ai/usage", DAY.minusDays(2), DAY);
        // 실제 3 + 테스트 모델 3 + 도는 것 1 + 가상 고객 2 = 9
        assertThat(cnt(null, null, "runCnt")).isEqualTo(9).isEqualTo(u.path("runs").path("totalCnt").asLong());
        for (String k : List.of("succeededCnt", "partialCnt", "failedCnt", "canceledCnt", "activeCnt")) assertThat(cnt(null, null, k)).as(k).isEqualTo(u.path("runs").path(k).asLong());
        for (String k : COSTS) assertThat(cost(null, null, k)).as(k).isEqualByComparingTo(usd(u.path("cost"), k));
        // 손으로: 실제 (0.001 + 0.002 + 0.003) + 0.0001 × 3 + 0.01 + 0.0002 × 2 = 0.0167, 추정 0.0015, 예약 0.04
        assertThat(cost(null, null, "actualUsd")).isEqualByComparingTo("0.0167");
        assertThat(cost(null, null, "estimatedUsd")).isEqualByComparingTo("0.0015");
        assertThat(cost(null, null, "reservedUsd")).isEqualByComparingTo("0.04");
        assertThat(u.path("models").size()).isEqualTo(2);
        for (JsonNode m : u.path("models")) {
            boolean fake = m.path("fake").asBoolean();
            for (String k : List.of("modelCallCnt", "retryCnt")) assertThat(cnt(null, fake, k)).as(k + " fake=" + fake).isEqualTo(m.path(k).asLong());
            for (String k : List.of("actualUsd", "estimatedUsd")) assertThat(cost(null, fake, k)).as(k + " fake=" + fake).isEqualByComparingTo(usd(m, k));
        }
        for (JsonNode a : u.path("agents")) {
            String cd = a.path("agentCd").asString();
            assertThat(rows(DAY.minusDays(2), DAY).stream().filter(d -> cd.equals(d.path("agentCd").asString())).mapToLong(d -> n(d, "runCnt")).sum()).as(cd).isEqualTo(a.path("runCnt").asLong());
        }
    }

    @Test
    @DisplayName("기간은 /usage와 같은 규칙이다: 92일까지, 거꾸로와 93일은 400")
    void period() throws Exception {
        assertThat(send(root, "GET", PATH + "?from=" + DAY.minusDays(91) + "&to=" + DAY).statusCode()).as("92일").isEqualTo(200);
        for (String q : List.of("?from=" + DAY.minusDays(92) + "&to=" + DAY, "?from=" + DAY + "&to=" + DAY.minusDays(1), "?from=%27%20OR%201%3D1&to=" + DAY))
            assertThat(send(root, "GET", PATH + q).statusCode()).as(q).isEqualTo(400).isEqualTo(send(root, "GET", "/api/admin/ai/usage" + q).statusCode());
    }

    @Test
    @DisplayName("AI 조회 권한이 있어야 본다. 고치는 메서드가 없고, 질문·이용자·실행 번호를 주지 않는다")
    void access() throws Exception {
        String q = PATH + "?from=" + DAY + "&to=" + DAY;
        assertThat(send(null, "GET", q).statusCode()).isEqualTo(401);
        assertThat(send(login(21), "GET", q).statusCode()).as("창고 담당").isEqualTo(403);
        for (String m : List.of("POST", "PUT", "DELETE")) assertThat(send(root, m, q).statusCode()).as(m).isEqualTo(405);
        call(done("aud-secret-run-no", realVer, T), 1, T, true, "0.001");
        assertThat(send(root, "GET", q).body()).doesNotContain("aud-secret-run-no").doesNotContain(BY);
        Set<String> allowed = new HashSet<>(List.of("dt", "fake", "agentCd"));
        allowed.addAll(COUNTS);
        allowed.addAll(COSTS);
        for (JsonNode d : rows(DAY, DAY)) assertThat(allowed).as("약속에 없는 칸: " + d).containsAll(d.propertyNames());
    }
}
