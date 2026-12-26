package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 화면이 부르는 순서 그대로 HTTP로 (인계 7장). 모델은 시연용 가짜(shop.ai.model.mode=FAKE)이고 시계는 실제 */
@SpringBootTest(properties = "shop.ai.model.mode=FAKE")
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AiHttpTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clean() {
        for (String t : new String[]{"SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION"}) jdbc.update("DELETE FROM " + t);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'ai-test'");
    }

    private String login(long adminId) {
        String token = UUID.randomUUID().toString();
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = NOW(6) WHERE ADMIN_USER_ID = ?", adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, NOW(6), NOW(6) + INTERVAL 8 HOUR, NOW(6), NOW(6), '127.0.0.1', 'SYSTEM', 'ai-test')", adminId, Hasher.sha256(token));
        return token;
    }

    private record Res(int status, JsonNode body) {}

    private Res call(String token, MockHttpServletRequestBuilder r) throws Exception {
        r.cookie(new Cookie("SHOP_ADMIN_SESSION", token), new Cookie("SHOP_ADMIN_CSRF", "csrf-value")).header("X-CSRF-Token", "csrf-value");
        var res = mvc.perform(r).andReturn().getResponse();
        String s = res.getContentAsString(StandardCharsets.UTF_8);
        return new Res(res.getStatus(), s.isEmpty() ? JSON.nullNode() : JSON.readTree(s));
    }

    private static MockHttpServletRequestBuilder ask(String key, Map<String, Object> body) {
        return post("/api/admin/ai/runs").header("Idempotency-Key", key).contentType("application/json").content(JSON.writeValueAsString(body));
    }

    @Test
    @DisplayName("설정 시작 → 도우미 목록 → 접수 202 → 상태 조회 → 답. 같은 키는 200, 끝난 실행의 취소는 200, 남의 실행은 404, 로그인하지 않으면 401")
    void whole() throws Exception {
        String root = login(1), other = login(3), ich = login(21);
        assertThat(call(root, get("/api/admin/ai/agents")).body()).as("사용을 시작하기 전에는 없다").isEmpty();
        Map<String, Object> q = Map.of("agentCd", "OPERATIONS_ASSISTANT", "question", "오늘 급한 일은?", "context", Map.of("screenCd", "HOME"));
        assertThat(call(root, ask("http-key-0", q)).status()).isEqualTo(503);
        assertThat(call(ich, get("/api/admin/ai/agent-versions")).status()).isEqualTo(403);
        for (JsonNode v : call(root, get("/api/admin/ai/agent-versions")).body()) {
            assertThat(v.path("modelVendorCd").asString()).isEqualTo("FAKE");
            assertThat(call(root, post("/api/admin/ai/agent-versions/" + v.path("aiAgentVersionId").asLong() + "/start")).status()).isEqualTo(204);
        }
        assertThat(call(root, get("/api/admin/ai/test-runs")).status()).isEqualTo(200);
        assertThat(call(ich, get("/api/admin/ai/test-runs")).status()).isEqualTo(403);
        assertThat(call(root, get("/api/admin/ai/test-runs/none")).status()).isEqualTo(404);
        for (String u : List.of("/api/admin/ai/usage", "/api/admin/ai/usage/runs")) {
            assertThat(call(ich, get(u)).status()).as(u).isEqualTo(403);
            assertThat(call(root, get(u + "?from=2026-12-01&to=2026-12-06")).status()).as(u).isEqualTo(200);
            assertThat(call(root, get(u + "?from=2026-12-07&to=2026-12-01")).status()).as(u).isEqualTo(400);
        }
        assertThat(call(ich, get("/api/admin/ai/services")).status()).isEqualTo(403);
        JsonNode services = call(root, get("/api/admin/ai/services")).body();
        assertThat(services.path("services")).hasSize(15);
        assertThat(services.path("modelMode").asString()).isEqualTo("FAKE");
        assertThat(services.toString()).as("지시문과 키는 없다").doesNotContain("instruction", "Key", "apiKey");
        JsonNode agents = call(root, get("/api/admin/ai/agents")).body();
        assertThat(agents).hasSize(8);
        assertThat(agents.get(0).path("examples").size()).isPositive();
        assertThat(call(ich, get("/api/admin/ai/agents")).body()).as("물류도 출고·재고 도구를 쓸 수 있다").isNotEmpty();

        // 본문 한도(1MB)를 넘은 접수는 실행도 비용도 만들지 않고, 그 키는 쓰지 않은 것으로 남는다
        Map<String, Object> big = Map.of("agentCd", "OPERATIONS_ASSISTANT", "question", "x".repeat(1024 * 1024), "context", Map.of("screenCd", "HOME"));
        assertThat(call(root, ask("http-key-1", big)).status()).isEqualTo(413);
        for (String t : new String[]{"SYS_AI_RUN", "SYS_AI_CONVERSATION", "SYS_AI_MODEL_CALL", "SYS_AI_TOOL_CALL"})
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Integer.class)).as(t).isZero();

        Res a = call(root, ask("http-key-1", q));
        assertThat(a.status()).isEqualTo(202);
        String runNo = a.body().path("runNo").asString();
        JsonNode r = a.body();
        for (int i = 0; i < 200 && r.path("finishedAt").isNull(); i++) {
            Thread.sleep(50);
            r = call(root, get("/api/admin/ai/runs/" + runNo)).body();
        }
        assertThat(r.path("status").asString()).as(r.toString()).isEqualTo("SUCCEEDED");
        assertThat(r.at("/answer/fake").asBoolean()).isTrue();
        assertThat(r.at("/answer/tables")).isNotEmpty();
        assertThat(r.path("question").asString()).isEqualTo("오늘 급한 일은?");
        assertThat(r.toString()).doesNotContainIgnoringCase("cost").doesNotContainIgnoringCase("token");

        assertThat(call(root, ask("http-key-1", q)).status()).isEqualTo(200);
        assertThat(call(root, post("/api/admin/ai/runs/" + runNo + "/cancel")).status()).isEqualTo(200);
        Res hidden = call(other, get("/api/admin/ai/runs/" + runNo)), none = call(other, get("/api/admin/ai/runs/none"));
        assertThat(hidden.status()).isEqualTo(404);
        assertThat(hidden.body().path("detail")).isEqualTo(none.body().path("detail"));
        assertThat(call(root, ask("짧음", q)).status()).isEqualTo(400);
        assertThat(mvc.perform(get("/api/admin/ai/agents")).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(mvc.perform(get("/api/members/ai/agents")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
