package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 서블릿 컨테이너(임의 포트)에서 관리자 로그인·로그아웃 응답의 Set-Cookie (IM-123 A, IM-125 A).
 * MockMvc는 쿠키를 머리글과 따로 담아, 세션 쿠키가 CSRF 쿠키 머리글을 덮어쓰는 문제를 잡지 못했다(2026-12-08 로컬 확인에서 찾음).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
class AdminHttpTest {

    static final String PW = "Shop!Pass2026";

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    long maxSession, maxCode, maxLog;
    Map<String, Object> saved;

    @BeforeEach
    void save() {
        maxSession = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_SESSION_ID), 0) FROM SYS_ADMIN_SESSION", Long.class);
        maxCode = jdbc.queryForObject("SELECT COALESCE(MAX(VERIFICATION_CODE_ID), 0) FROM SYS_VERIFICATION_CODE", Long.class);
        maxLog = jdbc.queryForObject("SELECT COALESCE(MAX(PII_ACCESS_LOG_ID), 0) FROM SYS_PII_ACCESS_LOG", Long.class);
        saved = jdbc.queryForMap("SELECT PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, LOGIN_FAIL_CNT, LAST_LOGIN_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT"
                + " FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 21");
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, LOGIN_FAIL_CNT = 0 WHERE ADMIN_USER_ID = 21",
                passwords.encode(PW), cipher.encrypt("01090000021"));
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, LOGIN_FAIL_CNT = ?, LAST_LOGIN_AT = ?, UPDATED_BY_TYPE_CD = ?,"
                        + " UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = 21", saved.get("PASSWORD_HASH"), saved.get("MOBILE_PHONE_NUMBER_ENC"),
                saved.get("LOGIN_FAIL_CNT"), saved.get("LAST_LOGIN_AT"), saved.get("UPDATED_BY_TYPE_CD"), saved.get("UPDATED_BY"), saved.get("UPDATED_AT"));
    }

    @Test
    @DisplayName("실제 HTTP: 로그인 응답에 세션·CSRF 쿠키 둘 다, 뒤이은 GET이 CSRF 쿠키를 지우지 않음, CSRF 머리글로 로그아웃하면 두 쿠키를 지움")
    void cookiesOverRealHttp() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        String base = "http://127.0.0.1:" + port + "/api/admin";
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(URI.create(base + "/auth/login")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"loginId\": \"wh.ich\", \"password\": \"" + PW + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        List<String> cookies = login.headers().allValues("Set-Cookie");
        String session = value(cookies, "SHOP_ADMIN_SESSION");
        String csrf = value(cookies, "SHOP_ADMIN_CSRF");
        assertThat(session).isNotBlank();
        assertThat(csrf).isNotBlank();
        assertThat(cookies).anySatisfy(c -> assertThat(c).startsWith("SHOP_ADMIN_SESSION=").contains("HttpOnly").contains("SameSite=Strict").contains("Path=/api/admin"));
        assertThat(cookies).anySatisfy(c -> assertThat(c).startsWith("SHOP_ADMIN_CSRF=").doesNotContain("HttpOnly").contains("Path=/;"));   // 관리자 화면이 읽는 CSRF 쿠키 (IM-538 A 반영 해석)

        // 로그인 뒤 GET(화면이 단계·데모 번호를 읽는 요청)이 CSRF 쿠키를 지우지 않아야 다음 쓰기 요청이 통과한다 (관리자 01 화면 확인에서 찾음)
        HttpResponse<String> get = http.send(HttpRequest.newBuilder(URI.create(base + "/auth/mfa/demo-code"))
                .header("Cookie", "SHOP_ADMIN_SESSION=" + session + "; SHOP_ADMIN_CSRF=" + csrf).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(get.statusCode()).as(get.body()).isEqualTo(200);
        assertThat(get.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("SHOP_ADMIN_CSRF="));

        HttpResponse<String> noHeader = http.send(HttpRequest.newBuilder(URI.create(base + "/auth/logout"))
                .header("Cookie", "SHOP_ADMIN_SESSION=" + session + "; SHOP_ADMIN_CSRF=" + csrf).POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(noHeader.statusCode()).isEqualTo(403);
        HttpResponse<String> logout = http.send(HttpRequest.newBuilder(URI.create(base + "/auth/logout"))
                .header("Cookie", "SHOP_ADMIN_SESSION=" + session + "; SHOP_ADMIN_CSRF=" + csrf).header("X-CSRF-Token", csrf)
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(logout.statusCode()).as(logout.body()).isEqualTo(204);
        List<String> cleared = logout.headers().allValues("Set-Cookie");
        assertThat(cleared).anySatisfy(c -> assertThat(c).startsWith("SHOP_ADMIN_SESSION=;").contains("Max-Age=0"));
        assertThat(cleared).anySatisfy(c -> assertThat(c).startsWith("SHOP_ADMIN_CSRF=;").contains("Max-Age=0"));
    }

    private static String value(List<String> cookies, String name) {
        return cookies.stream().filter(c -> c.startsWith(name + "=")).map(c -> c.substring(name.length() + 1, c.indexOf(';'))).findFirst().orElse(null);
    }
}
