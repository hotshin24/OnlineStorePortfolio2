package com.shop.ops;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 관제 API를 실제 서블릿 포트와 실제 DB로 (구현 IM-1050~IM-1055). 모델은 가짜라 비용이 없다 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "shop.ai.model.mode=FAKE")
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class OpsHttpTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final List<String> PATHS = List.of("/api/admin/ops/system", "/api/admin/ops/ai", "/api/admin/ops/ai/runs/none", "/api/admin/ops/integrity", "/api/admin/ops/test-results", "/api/admin/ops/storage");
    private static final String QUESTION = "관제에 나오면 안 되는 질문 글";

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired SystemMonitor monitor;
    @Autowired OpsReader reader;
    @Autowired StorageService storage;
    @Autowired StorageRecordService storageRecord;
    @Autowired StorageAlert storageAlert;

    final HttpClient http = HttpClient.newHttpClient();

    @AfterEach
    void clean() {
        reader.forget();
        for (String t : new String[]{"SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL WHERE RETRY_OF_AI_MODEL_CALL_ID IS NOT NULL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN WHERE PARENT_AI_RUN_ID IS NOT NULL", "SYS_AI_RUN", "SYS_AI_CONVERSATION"}) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ops-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE CREATED_BY = 'ops-test'");
        jdbc.update("DELETE FROM SYS_ADMIN_ROLE_PERMISSION WHERE CREATED_BY = 'ops-test'");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE EXECUTION_SERVER_NM = 'ops-test'");
        jdbc.update("DELETE r FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j USING (BATCH_JOB_ID) WHERE j.JOB_CD = 'SYS_STORAGE_DAILY_RECORD'");
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE '%:STORAGE\\_%'");
    }

    private String login(long adminId) {
        String token = UUID.randomUUID().toString();
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = NOW(6) WHERE ADMIN_USER_ID = ?", adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, NOW(6), NOW(6) + INTERVAL 8 HOUR, NOW(6), NOW(6), '127.0.0.1', 'SYSTEM', 'ops-test')", adminId, Hasher.sha256(token));
        return token;
    }

    private HttpResponse<String> send(String token, String method, String path, Object body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (body != null) b.header("Content-Type", "application/json");
        if (token != null) b.header("Cookie", "SHOP_ADMIN_SESSION=" + token + "; SHOP_ADMIN_CSRF=c").header("X-CSRF-Token", "c");
        for (int i = 0; i < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode get(String token, String path) throws Exception {
        HttpResponse<String> r = send(token, "GET", path, null);
        assertThat(r.statusCode()).as(path + " " + r.body()).isEqualTo(200);
        return JSON.readTree(r.body());
    }

    @Test
    @DisplayName("로그인하지 않으면 401, 권한 없는 관리자는 403, 로그아웃한 세션은 401. 고치는 메서드는 없다")
    void access() throws Exception {
        String ich = login(21), root = login(1);
        for (String p : PATHS) {
            assertThat(send(null, "GET", p, null).statusCode()).as(p).isEqualTo(401);
            assertThat(send(null, "GET", p, null, "Authorization", "Bearer not-a-token").statusCode()).as(p).isEqualTo(401);
            assertThat(send(ich, "GET", p, null).statusCode()).as(p).isEqualTo(403);
            assertThat(send(root, "POST", p, Map.of()).statusCode()).as(p).isEqualTo(405);
        }
        assertThat(send(root, "GET", "/api/admin/ops/ai/runs/none", null).statusCode()).isEqualTo(404);
        assertThat(send(root, "GET", "/api/admin/ops/test-results", null).statusCode()).isEqualTo(200);
        assertThat(send(root, "GET", "/api/admin/ops/ai/runs/%27%20OR%201%3D1", null).statusCode()).isEqualTo(404);
        send(root, "POST", "/api/admin/auth/logout", null);
        assertThat(send(root, "GET", PATHS.getFirst(), null).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("배치 조회 권한만 있는 개인정보 보호 담당은 배치 화면은 보지만 관제는 하나도 보지 못한다 (최고 관리자만)")
    void privacyOfficer() throws Exception {
        String officer = login(21);
        assertThat(get(login(1), "/api/admin/me").path("superAdmin").asBoolean()).isTrue();
        assertThat(get(officer, "/api/admin/me").path("superAdmin").asBoolean(true)).isFalse();
        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT 21, ADMIN_ROLE_ID, '2026-10-01 09:00:00', 1, 'SYSTEM', 'ops-test' FROM SYS_ADMIN_ROLE WHERE ROLE_CD = 'PRIVACY_OFFICER'");
        assertThat(send(officer, "GET", "/api/admin/batch-jobs", null).statusCode()).isEqualTo(200);
        for (String p : PATHS) assertThat(send(officer, "GET", p, null).statusCode()).as(p).isEqualTo(403);
        jdbc.update("INSERT INTO SYS_ADMIN_ROLE_PERMISSION (ADMIN_ROLE_ID, ADMIN_PERMISSION_ID, CREATED_BY_TYPE_CD, CREATED_BY) SELECT r.ADMIN_ROLE_ID, p.ADMIN_PERMISSION_ID, 'SYSTEM', 'ops-test'"
                + " FROM SYS_ADMIN_ROLE r JOIN SYS_ADMIN_PERMISSION p ON p.MENU_CD = 'SYS_AI' AND p.PERMISSION_ACTION_CD = 'READ' WHERE r.ROLE_CD = 'PRIVACY_OFFICER'");
        assertThat(send(officer, "GET", "/api/admin/ai/usage?from=2026-12-24&to=2026-12-24", null).statusCode()).as("SYS_AI 조회를 준 것은 맞음").isEqualTo(200);
        for (String p : PATHS) assertThat(send(officer, "GET", p, null).statusCode()).as("SYS_AI 조회를 줘도 " + p).isEqualTo(403);
    }

    @Test
    @DisplayName("관리 주소(actuator)는 고객이 쓰는 포트에서 하나도 열리지 않는다")
    void actuatorClosed() throws Exception {
        for (String p : List.of("", "/health", "/env", "/heapdump", "/threaddump", "/configprops", "/loggers", "/metrics", "/prometheus", "/beans", "/shutdown"))
            assertThat(send(null, "GET", "/actuator" + p, null).statusCode()).as(p).isEqualTo(404);
    }

    @Test
    @DisplayName("응답 머리글과 오류 본문의 추적 번호가 같고, 바깥에서 보낸 번호는 쓰지 않는다")
    void trace() throws Exception {
        HttpResponse<String> r = send(null, "GET", "/api/products/NO-SUCH-STYLE", null, "X-Sales-Channel", "PC", "X-Trace-Id", "from-outside");
        assertThat(r.statusCode()).isEqualTo(404);
        String id = r.headers().firstValue("X-Trace-Id").orElseThrow();
        assertThat(id).matches("[0-9a-f]{16}");
        assertThat(JSON.readTree(r.body()).path("traceId").asString()).isEqualTo(id);
        assertThat(r.headers().allValues("X-Trace-Id")).hasSize(1);
        assertThat(send(null, "GET", PATHS.getFirst(), null).headers().firstValue("X-Trace-Id")).as("보안 필터의 401에도").isPresent();
    }

    @Test
    @DisplayName("보낸 요청 수와 오류 수가 지표와 같고, JVM·연결 풀 값이 실제로 나온다. 주소는 틀로만 나온다")
    void system() throws Exception {
        String root = login(1);
        JsonNode before = get(root, "/api/admin/ops/system?points=0").at("/sinceStart/CUSTOMER");
        for (int i = 0; i < 20; i++) assertThat(send(null, "GET", "/api/categories", null, "X-Sales-Channel", "PC").statusCode()).isEqualTo(200);
        for (int i = 0; i < 3; i++) assertThat(send(null, "GET", "/api/products/NO-SUCH-" + i, null, "X-Sales-Channel", "PC").statusCode()).isEqualTo(404);
        monitor.sample();
        JsonNode s = get(root, "/api/admin/ops/system");
        JsonNode after = s.at("/sinceStart/CUSTOMER");
        assertThat(after.path("requests").asLong() - before.path("requests").asLong()).isEqualTo(23);
        assertThat(after.path("clientErrors").asLong() - before.path("clientErrors").asLong()).isEqualTo(3);
        assertThat(after.path("serverErrors").asLong()).isEqualTo(before.path("serverErrors").asLong());
        assertThat(after.path("p95").asDouble()).isPositive();
        JsonNode now = s.path("now");
        assertThat(s.path("collecting").asBoolean()).isTrue();
        assertThat(s.path("respondedAt").asString()).as("물어본 때와 잰 때는 다르다").isGreaterThan(now.path("at").asString());
        for (String k : List.of("heapUsedMb", "threads", "dbActive", "dbIdle", "dbWaiting", "gcCount")) assertThat(now.path(k).isNumber()).as(k + " " + now).isTrue();
        assertThat(s.path("heapMaxMb").asLong()).isPositive();
        assertThat(s.at("/db/max").asInt()).isEqualTo(((HikariDataSource) dataSource).getMaximumPoolSize());
        assertThat(s.at("/db/acquireAvgMs").isNumber()).isTrue();
        assertThat(s.at("/db/timeouts").asLong()).isZero();
        assertThat(s.path("slowest").toString()).contains("/api/products/{").doesNotContain("NO-SUCH");
    }

    @Test
    @DisplayName("AI 실행 한 건의 호출 수, 토큰, 비용이 DB 기록과 같고 질문·답·이용자·도구 인자는 나오지 않는다")
    void aiRun() throws Exception {
        String root = login(1);
        for (JsonNode v : get(root, "/api/admin/ai/agent-versions")) send(root, "POST", "/api/admin/ai/agent-versions/" + v.path("aiAgentVersionId").asLong() + "/start", null);
        HttpResponse<String> a = send(root, "POST", "/api/admin/ai/runs", Map.of("agentCd", "OPERATIONS_ASSISTANT", "question", QUESTION, "context", Map.of("screenCd", "HOME")), "Idempotency-Key", "ops-key-1");
        assertThat(a.statusCode()).as(a.body()).isEqualTo(202);
        String runNo = JSON.readTree(a.body()).path("runNo").asString();
        JsonNode d = null;
        for (int i = 0; i < 200; i++) {
            d = get(root, "/api/admin/ops/ai/runs/" + runNo);
            if (!d.at("/value/run/endedAt").isNull() && !d.at("/value/run/endedAt").isMissingNode()) break;
            Thread.sleep(50);
        }
        JsonNode run = d.at("/value/run"), calls = run.path("calls");
        assertThat(run.path("status").asString()).as(d.toString()).isEqualTo("SUCCEEDED");
        assertThat(run.path("fake").asBoolean()).isTrue();
        List<JsonNode> model = new ArrayList<>(), tool = new ArrayList<>();
        int last = 0;
        for (JsonNode c : calls) {
            ("MODEL".equals(c.path("kind").asString()) ? model : tool).add(c);
            assertThat(c.path("sn").asInt()).isGreaterThan(last);
            last = c.path("sn").asInt();
            assertThat(c.path("durationMs").isNumber()).isTrue();
        }
        Map<String, Object> db = jdbc.queryForMap("SELECT COUNT(*) AS N, SUM(m.INPUT_TOKEN_CNT + m.CACHE_READ_TOKEN_CNT + m.CACHE_WRITE_TOKEN_CNT) AS I, SUM(m.OUTPUT_TOKEN_CNT) AS O, SUM(m.COST_AMT) AS C FROM SYS_AI_MODEL_CALL m JOIN SYS_AI_RUN r USING (AI_RUN_ID) WHERE r.RUN_NO = ?", runNo);
        assertThat(model).hasSize(((Number) db.get("N")).intValue()).isNotEmpty();
        assertThat(tool).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_TOOL_CALL t JOIN SYS_AI_RUN r USING (AI_RUN_ID) WHERE r.RUN_NO = ?", Integer.class, runNo)).isNotEmpty();
        assertThat(model.stream().mapToLong(c -> c.path("inputTokens").asLong()).sum()).isEqualTo(((Number) db.get("I")).longValue());
        assertThat(model.stream().mapToLong(c -> c.path("outputTokens").asLong()).sum()).isEqualTo(((Number) db.get("O")).longValue());
        assertThat(model.stream().map(c -> c.path("costUsd").decimalValue()).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)).isEqualByComparingTo((java.math.BigDecimal) db.get("C"));

        reader.forget();
        JsonNode now = get(root, "/api/admin/ops/ai");
        assertThat(now.at("/runs/value/ended").toString()).contains(runNo);
        assertThat(now.at("/today/value/calls/modelCallCnt").asInt()).isEqualTo(model.size());
        assertThat(now.at("/engine/modelCallsMax").asInt()).isEqualTo(8);
        for (JsonNode x : List.of(d, now)) assertThat(x.toString()).doesNotContain(QUESTION).doesNotContainIgnoringCase("memberId").doesNotContainIgnoringCase("adminUserId")
                .doesNotContainIgnoringCase("parameter").doesNotContainIgnoringCase("evidence").doesNotContainIgnoringCase("question").doesNotContainIgnoringCase("answer").doesNotContain("\"id\"");
    }

    @Test
    @DisplayName("자식이 있는 실행: 질문 하나를 1건으로 세고, 자식의 호출과 비용은 합계에 한 번만 들어간다. 자식은 부모 밑에 나온다")
    void children() throws Exception {
        String root = login(1);
        long version = jdbc.queryForObject("SELECT MIN(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION", Long.class);
        long parent = insertRun("ops-parent", null, 0, version, "0.05", "0.003"), child = insertRun("ops-child", parent, 1, version, "0", "0");
        insertCall(parent, "0.001");
        insertCall(child, "0.002");
        JsonNode v = get(root, "/api/admin/ops/ai/runs/ops-parent").path("value");
        assertThat(v.at("/run/calls")).hasSize(1);
        assertThat(v.path("children")).hasSize(1);
        assertThat(v.at("/children/0/runNo").asString()).isEqualTo("ops-child");
        assertThat(v.at("/children/0/parentRunNo").asString()).isEqualTo("ops-parent");
        assertThat(v.at("/children/0/calls")).hasSize(1);
        assertThat(v.at("/run/usage/costUsd").decimalValue()).as("부모 줄에는 부모 것만").isEqualByComparingTo("0.001");
        assertThat(v.at("/total/costUsd").decimalValue()).as("합계는 한 번씩").isEqualByComparingTo("0.003");
        assertThat(v.at("/total/modelCallCnt").asInt()).isEqualTo(2);
        assertThat(v.at("/total/inputTokens").asLong()).isEqualTo(200);
        JsonNode today = get(root, "/api/admin/ops/ai").at("/today/value");
        assertThat(today.path("statuses")).hasSize(1);
        assertThat(today.at("/statuses/0/cnt").asInt()).as("질문 하나").isEqualTo(1);
        assertThat(today.at("/calls/modelCallCnt").asInt()).as("자식의 호출까지").isEqualTo(2);
        assertThat(today.path("settledUsd").decimalValue()).as("호출 비용의 합과 같고 두 번 더하지 않음").isEqualByComparingTo("0.003");
        assertThat(today.path("reservedUsd").decimalValue()).isEqualByComparingTo("0");
        assertThat(get(root, "/api/admin/ops/ai").at("/runs/value/ended")).as("자식은 끝난 목록에 따로 나오지 않음").hasSize(1);
    }

    @Test
    @DisplayName("회의에서 참여하지 못한 도우미(권한 없음, 쓸 수 없음)는 성공에도 실패에도 세지 않고 따로 센다. 걸린 시간은 0이 아니라 null이고, 돌다가 실패한 자식은 여기에 세지 않는다 (AI-226 B)")
    void notJoined() throws Exception {
        String root = login(1);
        long version = jdbc.queryForObject("SELECT MIN(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION", Long.class);
        long parent = insertRun("ops-parent", null, 0, version, "0.05", "0.003");
        String[] why = {"NOT_PERMITTED", "NOT_PERMITTED", "NOT_AVAILABLE", "TIMEOUT"};
        for (int i = 0; i < why.length; i++) {
            long child = insertRun("ops-child-" + i, parent, i + 1, version, "0", "0");
            jdbc.update("UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD = 'FAILED', FAILURE_REASON_CD = ?, STARTED_AT = IF(? = 'TIMEOUT', STARTED_AT, NULL) WHERE AI_RUN_ID = ?", why[i], why[i], child);
        }
        JsonNode today = get(root, "/api/admin/ops/ai").at("/today/value");
        assertThat(today.path("statuses")).hasSize(1);
        assertThat(today.at("/statuses/0/status").asString()).as("실패로 세지 않음").isEqualTo("SUCCEEDED");
        assertThat(today.path("notJoined")).hasSize(2);
        assertThat(today.at("/notJoined/0/failureCd").asString()).isEqualTo("NOT_PERMITTED");
        assertThat(today.at("/notJoined/0/cnt").asInt()).isEqualTo(2);
        assertThat(today.at("/notJoined/1/cnt").asInt()).isEqualTo(1);
        JsonNode v = get(root, "/api/admin/ops/ai/runs/ops-parent").path("value");
        assertThat(v.path("children")).hasSize(4);
        assertThat(v.at("/children/0/durationMs").isNull()).isTrue();
        assertThat(v.at("/children/3/durationMs").isNull()).isFalse();
        assertThat(v.at("/total/modelCallCnt").asInt()).isZero();
    }

    @Test
    @DisplayName("가상 고객 시험: 부모는 성공이어도 세지 않고 고객만 시험으로 따로 센다. 비용은 한 번만")
    void virtualCustomers() throws Exception {
        String root = login(1);
        long version = jdbc.queryForObject("SELECT MIN(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION", Long.class);
        long parent = insertRun("ops-parent", null, 0, version, "0", "0"), child = insertRun("ops-child", parent, 1, version, "0.05", "0.002");
        jdbc.update("UPDATE SYS_AI_RUN SET AI_BUDGET_TYPE_CD = 'TEST' WHERE AI_RUN_ID IN (?, ?)", parent, child);
        jdbc.update("UPDATE SYS_AI_RUN SET AI_RUN_STATUS_CD = 'FAILED', FAILURE_REASON_CD = 'TIMEOUT' WHERE AI_RUN_ID = ?", child);
        JsonNode today = get(root, "/api/admin/ops/ai").at("/today/value");
        assertThat(today.path("statuses")).hasSize(1);
        assertThat(today.at("/statuses/0/status").asString()).isEqualTo("FAILED");
        assertThat(today.at("/statuses/0/test").asBoolean()).isTrue();
        assertThat(today.at("/statuses/0/cnt").asInt()).isEqualTo(1);
        assertThat(today.path("settledUsd").decimalValue()).isEqualByComparingTo("0.002");
    }

    @Test
    @DisplayName("이어 물은 회차: 같은 대화의 실행이 물은 차례로 나오고, 다른 대화와 대화가 없는 실행은 섞이지 않는다. 질문의 글은 없다")
    void turns() throws Exception {
        String root = login(1);
        long version = jdbc.queryForObject("SELECT MIN(AI_AGENT_VERSION_ID) FROM SYS_AI_AGENT_VERSION", Long.class);
        for (JsonNode v : get(root, "/api/admin/ai/agent-versions")) send(root, "POST", "/api/admin/ai/agent-versions/" + v.path("aiAgentVersionId").asLong() + "/start", null);
        List<String> mine = new ArrayList<>();
        String conversation = null;
        for (String key : List.of("ops-turn-1", "ops-turn-2", "ops-other-1")) {
            Map<String, Object> body = new java.util.HashMap<>(Map.of("agentCd", "OPERATIONS_ASSISTANT", "question", QUESTION, "context", Map.of("screenCd", "HOME")));
            if (key.equals("ops-turn-2")) body.put("conversationNo", conversation);
            JsonNode a = JSON.readTree(send(root, "POST", "/api/admin/ai/runs", body, "Idempotency-Key", key).body());
            assertThat(a.path("runNo").asString()).as(a.toString()).isNotBlank();
            mine.add(a.path("runNo").asString());
            if (conversation == null) conversation = a.path("conversationNo").asString();
            for (int i = 0; i < 200 && jdbc.queryForObject("SELECT COUNT(*) FROM SYS_AI_RUN WHERE RUN_NO = ? AND ENDED_AT IS NULL", Integer.class, mine.getLast()) > 0; i++) Thread.sleep(50);
        }
        for (String no : mine.subList(0, 2)) {
            JsonNode d = get(root, "/api/admin/ops/ai/runs/" + no), t = d.at("/value/turns");
            assertThat(t.valueStream().map(x -> x.path("runNo").asString()).toList()).as(no).isEqualTo(mine.subList(0, 2));
            assertThat(t.get(0).path("fake").asBoolean()).isTrue();
            assertThat(t.get(0).path("childCnt").asInt()).isZero();
            assertThat(d.toString()).doesNotContain(QUESTION);
        }
        assertThat(get(root, "/api/admin/ops/ai/runs/" + mine.get(2)).at("/value/turns")).hasSize(1);
        insertRun("ops-alone", null, 0, version, "0", "0");
        assertThat(get(root, "/api/admin/ops/ai/runs/ops-alone").at("/value/turns")).isEmpty();
    }

    private long insertRun(String runNo, Long parent, int childSn, long version, String expected, String actual) {
        jdbc.update("INSERT INTO SYS_AI_RUN (RUN_NO, PARENT_AI_RUN_ID, CHILD_SN, AI_AGENT_VERSION_ID, AI_USER_TYPE_CD, ADMIN_USER_ID, REQUEST_KEY_VAL, AI_RUN_STATUS_CD, ACCEPTED_AT, STARTED_AT, ENDED_AT, EXPIRES_AT, AI_BUDGET_TYPE_CD,"
                + " EXPECTED_COST_AMT, ACTUAL_COST_AMT, PII_RETENTION_REASON_CD, PII_RETENTION_BASE_DT, PII_RETENTION_END_DT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, ?, ?, 'ADMIN', 1, ?, 'SUCCEEDED', NOW(6), NOW(6), NOW(6), NOW(6) + INTERVAL 5 MINUTE, 'ADMIN', ?, ?, 'AI_CONVERSATION', CURDATE(), CURDATE() + INTERVAL 30 DAY, 'ADMIN', '1')",
                runNo, parent, childSn, version, parent == null ? runNo : null, expected, actual);
        return jdbc.queryForObject("SELECT AI_RUN_ID FROM SYS_AI_RUN WHERE RUN_NO = ?", Long.class, runNo);
    }

    private void insertCall(long run, String cost) {
        jdbc.update("INSERT INTO SYS_AI_MODEL_CALL (AI_RUN_ID, CALL_SN, MODEL_TURN_SN, MODEL_CALL_STATUS_CD, STOP_REASON_CD, REQUESTED_AT, RESPONDED_AT, INPUT_TOKEN_CNT, OUTPUT_TOKEN_CNT, USAGE_VERIFIED_YN, COST_AMT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 1, 1, 'SUCCEEDED', 'END', NOW(6), NOW(6), 100, 10, 'Y', ?, 'ADMIN', '1')", run, cost);
    }

    @Test
    @DisplayName("무결성: 오래된 결과는 미검증, 방금 0건이면 정상, 위반이면 결함. 위반한 행의 키는 나오지 않고 화면을 열어도 배치는 돌지 않는다")
    void integrity() throws Exception {
        String root = login(1);
        jdbc.update("INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, ENDED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, TARGET_CNT, SUCCESS_CNT, RESULT_SUMMARY_JSON, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT BATCH_JOB_ID, 'SUCCEEDED', NOW(6), NOW(6), NOW(6), 'SCHEDULED', 2, 2, ?, 'ops-test', 'SYSTEM', 'ops-test' FROM SYS_BATCH_JOB WHERE JOB_CD = 'ORD_DAILY_CHECK'",
                "{\"checks\":[{\"rule\":\"ORDER_DETAIL_MISSING\",\"violations\":0},{\"rule\":\"STATUS_CURRENT\",\"violations\":2,\"rows\":[\"SECRET-ORDER-KEY\"]}]}");
        long runs = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN", Long.class);
        JsonNode v = get(root, "/api/admin/ops/integrity");
        JsonNode order = null, ai = null, delivery = null;
        for (JsonNode d : v.at("/value/domains")) switch (d.path("domain").asString()) {
            case "ORDER" -> order = d;
            case "AI" -> ai = d;
            case "DELIVERY" -> delivery = d;
            default -> { }
        }
        assertThat(order.path("status").asString()).isEqualTo("DEFECT");
        assertThat(order.path("defectCnt").asInt()).isEqualTo(1);
        assertThat(order.path("normalCnt").asInt()).isEqualTo(1);
        assertThat(order.path("unverifiedCnt").asInt()).as("결과가 없는 나머지 규칙").isEqualTo(order.path("rules").size() - 2 - order.path("notBuiltCnt").asInt());
        assertThat(v.at("/value/planned")).hasSize(25);
        assertThat(v.at("/value/recons").size()).as("기록이 없는 대사도 줄이 나옴").isGreaterThanOrEqualTo(3);
        assertThat(delivery.path("status").asString()).isEqualTo("UNVERIFIED");
        assertThat(ai.path("status").asString()).isEqualTo("UNVERIFIED");
        assertThat(ai.path("rules")).as("AI 규칙은 줄이 있고, 배치가 돌기 전에는 통과가 아니다").isNotEmpty();
        assertThat(ai.path("normalCnt").asInt()).isZero();
        assertThat(v.at("/value/stockExceptions")).isNotEmpty();
        assertThat(v.toString()).doesNotContain("SECRET-ORDER-KEY").doesNotContain("rows");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_RUN", Long.class)).isEqualTo(runs);
    }

    @Test
    @DisplayName("저장 용량: 켜지 않으면 값이 없다고 답하고, 읽으면 표와 합계가 실제 DB와 맞는다. 보관 목록의 표, 정책값, 작업이 모두 실제로 있고 화면을 열어도 새로 읽지 않는다")
    void storage() throws Exception {
        String root = login(1);
        JsonNode off = get(root, "/api/admin/ops/storage");
        assertThat(off.path("enabled").asBoolean(true)).as("기본은 꺼짐").isFalse();
        assertThat(off.at("/database/readAt").isNull()).isTrue();
        assertThat(off.path("database").has("total")).as("읽지 않았으면 0이 아니라 칸이 없음").isFalse();
        assertThat(off.at("/outside/state").asString()).isEqualTo("OFF");

        String run = "INSERT INTO SYS_BATCH_RUN (BATCH_JOB_ID, BATCH_RUN_STATUS_CD, STARTED_AT, ENDED_AT, LAST_PROGRESS_AT, EXECUTION_TRIGGER_CD, TARGET_CNT, SUCCESS_CNT, EXECUTION_SERVER_NM, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT BATCH_JOB_ID, ?, NOW(6), NOW(6), NOW(6), 'SCHEDULED', ?, ?, 'ops-test', 'SYSTEM', 'ops-test' FROM SYS_BATCH_JOB WHERE JOB_CD = 'ORD_PII_PURGE'";
        jdbc.update(run, "SUCCEEDED", 7, 7);
        assertThat(storage.refresh()).isTrue();
        JsonNode v = get(root, "/api/admin/ops/storage"), db = v.path("database");
        List<String> names = jdbc.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'", String.class);
        List<String> shown = new ArrayList<>();
        long data = 0, index = 0, domainTotal = 0, domainTables = 0;
        for (JsonNode t : db.path("tables")) {
            shown.add(t.path("name").asString());
            data += t.path("dataBytes").asLong();
            index += t.path("indexBytes").asLong();
            assertThat(t.path("domain").asString()).as(t.path("name").asString()).isNotEqualTo(t.path("name").asString().startsWith("flyway") ? "" : "OTHER");
        }
        for (JsonNode d : db.path("domains")) {
            domainTotal += d.path("totalBytes").asLong();
            domainTables += d.path("tableCnt").asLong();
        }
        assertThat(shown).containsExactlyInAnyOrderElementsOf(names);
        assertThat(data).isPositive();
        assertThat(db.at("/total/totalBytes").asLong()).as("전체 = 표의 합 = 도메인의 합").isEqualTo(data + index).isEqualTo(domainTotal);
        assertThat(db.at("/total/tableCnt").asLong()).isEqualTo(names.size()).isEqualTo(domainTables);

        JsonNode mine = null;
        for (JsonNode r : v.path("retention")) {
            assertThat(names).contains(r.path("table").asString());
            if (!r.path("jobCd").isNull()) assertThat(r.at("/job/jobNm").asString()).as(r.toString()).isNotBlank();
            if ("ORD_PII_PURGE".equals(r.path("jobCd").asString())) mine = r;
            if (r.path("periodText").asString().matches(".*(부터|함께)$|보통 알림")) assertThat(r.path("periodValue").asString("")).as("정책값이 있어야 하는 줄 " + r).isNotBlank();
        }
        assertThat(mine.at("/job/lastStatus").asString()).isEqualTo("SUCCEEDED");
        assertThat(mine.at("/job/successCnt").asInt()).isEqualTo(7);
        jdbc.update(run, "FAILED", 0, 0);
        assertThat(get(root, "/api/admin/ops/storage").at("/database/readAt").asString()).as("화면을 열어도 새로 읽지 않음").isEqualTo(db.path("readAt").asString());
        storage.refresh();
        for (JsonNode r : get(root, "/api/admin/ops/storage").path("retention")) if ("ORD_PII_PURGE".equals(r.path("jobCd").asString())) assertThat(r.at("/job/lastStatus").asString()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("저장 용량 하루 기록: 실행 결과 칸에 도메인·표 크기가 남고, 같은 날 두 번 돌지 않고, 화면의 기록과 같다. 수집을 켜지 않은 바깥은 건너뜀")
    void storageRecord() throws Exception {
        var run = storageRecord.record();
        assertThat(run.batchRunStatusCd).as(run.errorSummaryCn).isEqualTo("SUCCEEDED");
        assertThat(run.successCnt).isEqualTo(1);
        assertThat(run.skipCnt).isEqualTo(1);
        JsonNode saved = JSON.readTree(jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID = ?", String.class, run.batchRunId));
        assertThat(saved.path("tables").size()).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'", Integer.class));
        assertThat(saved.has("disks")).isFalse();
        assertThat(saved.toString().length()).as("하루치 글자 수").isLessThan(20_000);
        assertThat(storageRecord.record().batchRunStatusCd).isEqualTo("SKIPPED");
        assertThat(storage.refresh()).isTrue();
        JsonNode h = get(login(1), "/api/admin/ops/storage").path("history");
        assertThat(h).hasSize(1);
        long sum = 0;
        for (JsonNode d : saved.path("domains")) sum += d.path("bytes").asLong();
        assertThat(h.get(0).path("totalBytes").asLong()).isPositive().isEqualTo(sum);
        assertThat(h.get(0).path("domains").has("ORDER")).isTrue();
    }

    @Test
    @DisplayName("저장 공간 알림: 최고 관리자에게만, 같은 까닭과 단계는 하루 한 번. 주의가 위험이 되면 다시 보내고, 내려간 것은 다시 보내지 않는다")
    void storageAlert() {
        var warn = List.of(new StorageAlarm.Alarm(StorageAlarm.Kind.DISK_FREE, StorageAlarm.Level.WARN, "INTERNAL", 19.0));
        var danger = List.of(new StorageAlarm.Alarm(StorageAlarm.Kind.DISK_FREE, StorageAlarm.Level.DANGER, "INTERNAL", 9.0));
        var external = new StorageAlarm.Alarm(StorageAlarm.Kind.DISK_FREE, StorageAlarm.Level.WARN, "EXTERNAL", 15.0);
        List<Long> supers = jdbc.queryForList("SELECT DISTINCT u.ADMIN_USER_ID FROM SYS_ADMIN_USER u JOIN SYS_ADMIN_USER_ROLE x USING (ADMIN_USER_ID) JOIN SYS_ADMIN_ROLE r USING (ADMIN_ROLE_ID) WHERE r.ROLE_CD = 'SUPER_ADMIN' AND u.ADMIN_USER_STATUS_CD = 'ACTIVE' AND x.REVOKED_AT IS NULL", Long.class);
        assertThat(supers).isNotEmpty();
        assertThat(storageAlert.send(List.of())).isZero();
        assertThat(storageAlert.send(warn)).isEqualTo(supers.size());
        assertThat(storageAlert.send(warn)).as("같은 날 같은 까닭").isZero();
        assertThat(storageAlert.send(danger)).as("더 심해짐").isEqualTo(supers.size());
        assertThat(storageAlert.send(danger)).isZero();
        assertThat(storageAlert.send(warn)).as("내려간 것").isZero();
        assertThat(storageAlert.send(List.of(danger.getFirst(), external))).as("내장이 이미 위험이어도 외장의 새 주의는 보냄").isEqualTo(supers.size());
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT ADMIN_USER_ID, NOTIFICATION_CHANNEL_CD, CAST(TEMPLATE_VARIABLE_JSON AS CHAR) AS V FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE '%:STORAGE\\_%'");
        assertThat(rows).extracting(r -> ((Number) r.get("ADMIN_USER_ID")).longValue()).containsOnlyElementsOf(supers);
        assertThat(rows).allSatisfy(r -> assertThat(r.get("NOTIFICATION_CHANNEL_CD")).isEqualTo("EMAIL"));
        assertThat(rows.toString()).contains("위험: 내장 디스크 남은 공간 9.0%", "주의: 외장 디스크 남은 공간 15.0%");
    }

    @Test
    @DisplayName("화면 10개가 함께 다시 읽어도 1초 안에 답하고 연결 풀에서 기다리는 요청이 쌓이지 않는다")
    void manyScreens() throws Exception {
        String root = login(1);
        for (String p : PATHS) if (!p.endsWith("none")) get(root, p);
        AtomicInteger failed = new AtomicInteger();
        List<Long> took = java.util.Collections.synchronizedList(new ArrayList<>());
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 100; i++) {
                String p = List.of(PATHS.get(0), PATHS.get(1), PATHS.get(3)).get(i % 3);
                pool.submit(() -> {
                    long from = System.nanoTime();
                    if (send(root, "GET", p, null).statusCode() != 200) failed.incrementAndGet();
                    return took.add((System.nanoTime() - from) / 1_000_000);
                });
            }
        }
        assertThat(failed.get()).isZero();
        assertThat(took).hasSize(100);
        List<Long> sorted = took.stream().sorted().toList();
        System.out.println("[관제 조회] 100번 p50 " + sorted.get(50) + "ms, p95 " + sorted.get(95) + "ms, 가장 긴 것 " + sorted.getLast() + "ms");
        assertThat(sorted.get(95)).isLessThan(1000);
        assertThat(((HikariDataSource) dataSource).getHikariPoolMXBean().getThreadsAwaitingConnection()).isZero();
    }
}
