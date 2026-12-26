package com.shop.ai.verify;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 검증 상태의 조회를 실제 서블릿 포트와 Gradle이 만든 지문 파일로 (센터-2 A). 테스트 모델이라 비용이 없다 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "shop.ai.model.mode=FAKE")
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AiVerificationHttpTest {

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clean() { jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'verify-test'"); }

    private String login(long adminId) {
        String token = UUID.randomUUID().toString();
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = NOW(6) WHERE ADMIN_USER_ID = ?", adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, NOW(6), NOW(6) + INTERVAL 8 HOUR, NOW(6), NOW(6), '127.0.0.1', 'SYSTEM', 'verify-test')", adminId, Hasher.sha256(token));
        return token;
    }

    private HttpResponse<String> get(String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin/ai/verifications")).GET();
        if (token != null) b.header("Cookie", "SHOP_ADMIN_SESSION=" + token);
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @DisplayName("로그인하지 않으면 401, AI 관리 권한이 없으면 403, 있으면 15개를 화면과 맞춘 칸으로 준다")
    void read() throws Exception {
        assertThat(get(null).statusCode()).isEqualTo(401);
        assertThat(get(login(21)).statusCode()).as("물류 담당").isEqualTo(403);
        HttpResponse<String> r = get(login(1));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        JsonNode body = JsonMapper.builder().build().readTree(r.body());
        assertThat(body.get("readAt").asString()).isNotBlank();
        assertThat(body.get("items").size()).isEqualTo(15);
        for (JsonNode i : body.get("items")) {
            assertThat(i.propertyNames()).as("화면과 맞춘 칸").containsExactlyInAnyOrder("agentCd", "state", "agentVer", "commit", "modelNm", "promptVer", "fake", "result", "verifiedDt", "verifiedBy", "unverifiedItems", "limits", "recheckReason");
            assertThat(i.get("state").asString()).isIn("VERIFIED_TEST", "RECHECK", "UNVERIFIED");   // 실제 AI로 검증한 기록은 아직 없다
            assertThat(i.get("unverifiedItems").isArray()).isTrue();
            if (i.get("state").asString().equals("UNVERIFIED")) assertThat(i.get("commit").isNull()).isTrue();
        }
    }
}
