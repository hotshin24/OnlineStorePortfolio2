package com.shop.designreview;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.Hasher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 설계 검토 주소: 개발 환경에서 켰을 때만, 최고 관리자만, 읽기만. 저장소의 실제 결과 파일과 시험 DB로 본다 */
@SpringBootTest(properties = {"shop.design-review.enabled=true", "shop.design-review.dir=../docs/검토기록", "shop.design-review.commit=abc", "shop.batch.scheduling.enabled=false", "shop.test.db.event-scheduler=OFF"})
// 읽기 전후 행 내용에는 DB 이벤트의 포인트·예치금 정리도 섞이면 안 된다.
// 이 읽기 전용 시험의 전용 DB만 이벤트를 끄며, 다른 시험은 기본 ON을 유지한다.
// 전후 행 내용 비교는 각 메서드가 새 컨텍스트와 전용 DB에서 수행한다.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class DesignReviewHttpTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String BASE = "/api/admin/design-review/";
    private static final List<String> PATHS = List.of("screens", "summary", "domains/PAY", "tables/PAY_PAYMENT", "findings", "compare?left=DOC&right=FILE", "history", "impact?table=PAY_PAYMENT", "schema-check");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void clean() { jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE CREATED_BY = 'review-test'"); }

    @Test
    @DisplayName("로그인하지 않으면 401, 최고 관리자가 아니면 403, 최고 관리자는 200. 고치는 메서드는 없고, 부른 뒤에도 업무 자료가 그대로다")
    void access() throws Exception {
        // 근거: C34-044 읽기 전후 대사 — 전용 DB의 이벤트 OFF를 실제 서버 변수로 확인한 뒤 비교한다.
        assertThat(jdbc.queryForObject("SELECT @@GLOBAL.event_scheduler", String.class)).isEqualTo("OFF");
        String root = login(1), md = login(3), ich = login(21);
        Map<String, List<String>> before = tables();
        for (String path : PATHS) {
            assertThat(status(null, get(BASE + path))).as(path).isEqualTo(401);
            assertThat(status(md, get(BASE + path))).as(path).isEqualTo(403);
            assertThat(status(ich, get(BASE + path))).as(path).isEqualTo(403);
            JsonNode b = body(root, path);
            if (!path.equals("screens")) assertThat(b.path("serverCommit").asString()).as(path).isEqualTo("abc");
            assertThat(status(root, post(BASE + path).header("X-CSRF-Token", "c"))).as(path).isEqualTo(405);
        }
        for (String path : List.of("domains/XXX", "tables/NO_SUCH", "tables/pay_payment'--", "impact?table=PAY_PAYMENT&column=NO_SUCH")) assertThat(status(root, get(BASE + path))).as(path).isEqualTo(404);
        assertThat(tables()).isEqualTo(before);
    }

    @Test
    @DisplayName("실제 결과: 검사하지 않은 도메인의 수는 null이고, 확인하지 않은 잠금 후보의 메서드 이름이 어느 답에도 없다")
    void realResult() throws Exception {
        String root = login(1);
        JsonNode s = body(root, "summary");
        assertThat(s.path("rejectedWhy").isNull()).as(s.path("rejectedWhy").toString()).isTrue();
        assertThat(s.at("/counts/MATCH").asLong()).isGreaterThan(5_000);
        for (JsonNode d : s.path("domains")) if (d.path("domain").asString().equals("PRM")) assertThat(d.at("/counts/MISMATCH").isNull()).isTrue();
        assertThat(body(root, "tables/PAY_PAYMENT").toString()).contains("LOCK_ORDER", "동시에 돌려 보는 시험").doesNotContainPattern("[A-Za-z]+Service\\.[a-z]+");
        assertThat(body(root, "schema-check").at("/counts/MATCH").asLong()).isPositive();
    }

    @Test
    @DisplayName("끄면 주소가 없고, 운영 환경이면 켜도 없다")
    void off() {
        ApplicationContextRunner app = new ApplicationContextRunner().withUserConfiguration(DesignReviewController.class)
                .withBean(DesignReviewService.class, () -> mock(DesignReviewService.class)).withBean(com.shop.admin.service.AdminAuthorization.class, () -> mock(com.shop.admin.service.AdminAuthorization.class));
        app.withPropertyValues("shop.environment=local").run(c -> assertThat(c).doesNotHaveBean(DesignReviewController.class));
        app.withPropertyValues("shop.environment=production", "shop.design-review.enabled=true").run(c -> assertThat(c).doesNotHaveBean(DesignReviewController.class));
        app.withPropertyValues("shop.environment=local", "shop.design-review.enabled=true").run(c -> assertThat(c).hasSingleBean(DesignReviewController.class));
    }

    private String login(long adminId) {
        String token = UUID.randomUUID().toString();
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = NOW(6) WHERE ADMIN_USER_ID = ?", adminId);
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, SECOND_FACTOR_VERIFIED_AT, LOGIN_IP, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, ?, NOW(6), NOW(6) + INTERVAL 8 HOUR, NOW(6), NOW(6), '127.0.0.1', 'SYSTEM', 'review-test')", adminId, Hasher.sha256(token));
        return token;
    }

    private MockHttpServletResponse call(String token, MockHttpServletRequestBuilder r) throws Exception {
        if (token != null) r.cookie(new jakarta.servlet.http.Cookie("SHOP_ADMIN_SESSION", token), new jakarta.servlet.http.Cookie("SHOP_ADMIN_CSRF", "c"));
        return mvc.perform(r).andReturn().getResponse();
    }

    private int status(String token, MockHttpServletRequestBuilder r) throws Exception { return call(token, r).getStatus(); }

    private JsonNode body(String token, String path) throws Exception {
        MockHttpServletResponse r = call(token, get(BASE + path));
        String s = r.getContentAsString(StandardCharsets.UTF_8);
        assertThat(r.getStatus()).as(path + " " + s).isEqualTo(200);
        return JSON.readTree(s);
    }

    /** 근거: 검토-5 수정 B / C34-051 — 조회는 읽기 전용. 세션 외 모든 표의 모든 칸과 중복 행까지 대사한다. */
    private Map<String, List<String>> tables() {
        Map<String, List<String>> snapshot = new LinkedHashMap<>();
        for (String table : jdbc.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_NAME <> 'SYS_ADMIN_SESSION' ORDER BY TABLE_NAME", String.class)) {
            List<String> columns = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION", String.class, table);
            assertThat(columns).as(table + " columns").isNotEmpty();
            // HEX는 이진 값·구분자를 손실 없이 보존한다. NULL은 빈 문자열과 구별하며 생성 칸도 빼지 않는다.
            String select = columns.stream().map(c -> "HEX(CAST(" + quoted(c) + " AS BINARY))").collect(java.util.stream.Collectors.joining(","));
            List<String> rows = jdbc.query("SELECT " + select + " FROM " + quoted(table), (rs, rowNum) -> {
                List<String> values = new ArrayList<>();
                for (int i = 1; i <= columns.size(); i++) {
                    String value = rs.getString(i);
                    values.add(value == null ? "NULL" : value);
                }
                return String.join(":", values);
            });
            // PK가 없는 표도 행 순서의 영향을 받지 않고, 같은 행 여러 개의 개수는 유지한다.
            rows.sort(String::compareTo);
            snapshot.put(table + columns, rows);
        }
        return snapshot;
    }

    private static String quoted(String identifier) { return "`" + identifier.replace("`", "``") + "`"; }
}
