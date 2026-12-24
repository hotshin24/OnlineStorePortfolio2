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
@TestPropertySource(properties = {"shop.admin.cookie-secure=false", "spring.servlet.multipart.max-file-size=100KB", "spring.servlet.multipart.max-request-size=200KB"})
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
        saved = jdbc.queryForMap("SELECT PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT"
                + " FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 21");
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = 21",
                passwords.encode(PW), cipher.encrypt("01090000021"));
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?, UPDATED_BY_TYPE_CD = ?,"
                        + " UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = 21", saved.get("PASSWORD_HASH"), saved.get("MOBILE_PHONE_NUMBER_ENC"),
                saved.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), saved.get("LAST_LOGIN_AT"), saved.get("UPDATED_BY_TYPE_CD"), saved.get("UPDATED_BY"), saved.get("UPDATED_AT"));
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

    @Test
    @DisplayName("고객의 진짜 IP(IM-877 A): 내부망을 거친 요청은 X-Forwarded-For의 오른쪽 첫 외부 주소, 머리글이 없으면 접속한 주소. 고객이 앞에 끼워 넣은 주소는 쓰지 않음")
    void forwardedIp() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        String[][] cases = {{null, "127.0.0.1"}, {"203.0.113.7", "203.0.113.7"}, {"203.0.113.7, 10.0.0.5", "203.0.113.7"}, {"1.2.3.4, 203.0.113.8, 10.0.0.5", "203.0.113.8"}};
        for (String[] c : cases) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin/auth/login")).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"loginId\": \"no.such\", \"password\": \"x\"}"));
            if (c[0] != null) b.header("X-Forwarded-For", c[0]);
            assertThat(http.send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
            assertThat(jdbc.queryForObject("SELECT ACCESS_IP FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ? ORDER BY PII_ACCESS_LOG_ID DESC LIMIT 1", String.class, maxLog))
                    .as(String.valueOf(c[0])).isEqualTo(c[1]);
        }
    }

    @Test
    @DisplayName("파일 올리기 (STB-88): 파일을 받지 않는 주소는 415, CSRF 머리글이 없으면 403, 한도를 넘으면 413, 한도 안이면 본문을 읽음. 오류 로그는 남지 않음")
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void uploads(org.springframework.boot.test.system.CapturedOutput out) throws Exception {
        assertThat(upload("/auth/login", null, null, 300_000)).startsWith("415 ").contains("UNSUPPORTED_MEDIA_TYPE");
        assertThat(upload("/no-such", null, null, 300_000)).startsWith("403 ").contains("CSRF_INVALID");   // 로그인 확인보다 CSRF 확인이 앞

        HttpClient http = HttpClient.newHttpClient();
        String base = "http://127.0.0.1:" + port + "/api/admin";
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(URI.create(base + "/auth/login")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"loginId\": \"wh.ich\", \"password\": \"" + PW + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
        String session = value(login.headers().allValues("Set-Cookie"), "SHOP_ADMIN_SESSION"), csrf = value(login.headers().allValues("Set-Cookie"), "SHOP_ADMIN_CSRF");
        String cookie = "SHOP_ADMIN_SESSION=" + session + "; SHOP_ADMIN_CSRF=" + csrf;
        String shown = http.send(HttpRequest.newBuilder(URI.create(base + "/auth/mfa/demo-code")).header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofString()).body();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{6}").matcher(shown);
        assertThat(m.find()).as(shown).isTrue();
        HttpResponse<String> mfa = http.send(HttpRequest.newBuilder(URI.create(base + "/auth/mfa")).header("Cookie", cookie).header("X-CSRF-Token", csrf)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"code\": \"" + m.group() + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(mfa.statusCode()).as(mfa.body()).isLessThan(300);

        String path = "/opening-stocks/excel/check";
        assertThat(upload(path, cookie, null, 300_000)).startsWith("403 ").contains("CSRF_INVALID");
        assertThat(upload(path, cookie, csrf, 300_000)).startsWith("413 ").contains("CONTENT_TOO_LARGE");
        assertThat(upload(path, cookie, csrf, 1_000)).startsWith("400 ").contains("EXCEL_FILE_INVALID");   // 엑셀이 아닌 파일: 본문을 읽고 업무 검사까지 감
        assertThat(out.getAll()).doesNotContain("처리하지 못한 오류");
    }

    /** 파일 한 개를 multipart로 보낸 응답 "상태 본문" */
    private String upload(String path, String cookie, String csrf, int size) throws Exception {
        String head = "--b0\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.xlsx\"\r\nContent-Type: application/octet-stream\r\n\r\n";
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/admin" + path)).header("Content-Type", "multipart/form-data; boundary=b0")
                .POST(HttpRequest.BodyPublishers.ofString(head + "x".repeat(size) + "\r\n--b0--\r\n"));
        if (cookie != null) b.header("Cookie", cookie);
        if (csrf != null) b.header("X-CSRF-Token", csrf);
        HttpResponse<String> r = HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
        return r.statusCode() + " " + r.body();
    }

    private static String value(List<String> cookies, String name) {
        return cookies.stream().filter(c -> c.startsWith(name + "=")).map(c -> c.substring(name.length() + 1, c.indexOf(';'))).findFirst().orElse(null);
    }
}
