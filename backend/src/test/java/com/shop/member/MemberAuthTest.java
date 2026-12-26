package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 회원 가입·로그인·토큰 (IM-26 A 범위). 테스트끼리 섞이지 않게 이메일·CI를 매번 새로 만든다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class MemberAuthTest {

    static final String CH = "X-Sales-Channel";

    static final String CONSENTS = """
            [{"item":"TERMS_OF_SERVICE","agreed":true,"termsVer":"2026.12"},
             {"item":"PRIVACY_NOTICE","agreed":true,"termsVer":"2026.12"},
             {"item":"ADVERTISING_EMAIL","agreed":false}]""";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired FieldCipher cipher;

    // ---- 도움 함수 ----

    private static IdentityResult person(String ci, LocalDate birth) {
        return new IdentityResult(true, null, "김민지", birth, "FEMALE", false, "010-1234-" + (1000 + Math.abs(ci.hashCode()) % 9000), "SKT", ci);
    }

    /** 본인인증을 시작·완료하고 가입 진행 쿠키를 받는다. */
    private Cookie verify(IdentityResult r) throws Exception {
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}"))
                .andExpect(status().isOk()).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, r);
        MvcResult c = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andExpect(status().isNoContent()).andReturn();
        Cookie join = c.getResponse().getCookie("SHOP_JOIN");
        assertThat(join).isNotNull();
        assertThat(join.isHttpOnly()).isTrue();
        return join;
    }

    private String signupBody(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"Shop!2026pw\",\"consents\":" + CONSENTS + "}";
    }

    private MvcResult signup(Cookie join, String email) throws Exception {
        return mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(join).contentType(MediaType.APPLICATION_JSON).content(signupBody(email))).andReturn();
    }

    private String newMember() throws Exception {
        String email = "m" + UUID.randomUUID().toString().substring(0, 8) + "@Example.com";
        MvcResult r = signup(verify(person("CI-" + UUID.randomUUID(), LocalDate.of(1995, 3, 14))), email);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return email;
    }

    private MvcResult login(String email, String password, String channel) throws Exception {
        return mvc.perform(post("/api/members/login").header(CH, channel).contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"deviceIdentifier\":\"dev-1\"}")).andReturn();
    }

    private static String code(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$.code");
    }

    private MvcResult refreshApp(String token) throws Exception {
        return mvc.perform(post("/api/members/token/refresh").header(CH, "APP").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + token + "\"}")).andReturn();
    }

    // ---- 가입 ----

    @Test
    @DisplayName("가입: 회원·상세·로그인 계정·동의를 만들고 본인인증 결과를 소비한다")
    void signupCreatesRows() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        Cookie join = verify(person(ci, LocalDate.of(1995, 3, 14)));
        MvcResult r = signup(join, "Kim.MinJi+" + UUID.randomUUID().toString().substring(0, 6) + "@Example.com");
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String memberNo = JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo");
        assertThat(memberNo).matches("M\\d{10}");

        Map<String, Object> m = jdbc.queryForMap("SELECT * FROM MBR_MEMBER WHERE MEMBER_NO = ?", memberNo);
        long id = ((Number) m.get("MEMBER_ID")).longValue();
        assertThat(m.get("MEMBER_STATUS_CD")).isEqualTo("ACTIVE");
        assertThat(m.get("MEMBER_NM")).isEqualTo("김민지");
        assertThat(m.get("CREATED_BY_TYPE_CD")).isEqualTo("MEMBER");
        assertThat(m.get("CREATED_BY")).isEqualTo(Long.toString(id)); // 본인 ID (공통 결정 8번)

        // 가입 유입 경로 (구현 IM-214 A, 회원 C-288 A): 판매 채널 머리글, 이메일 가입, 가입 당시 연령대
        assertThat(jdbc.queryForList("SELECT CONCAT(CHANGE_REASON_CD, ':', BEFORE_GRADE_ID IS NULL, ':', AFTER_GRADE_ID = (SELECT GRADE_ID FROM MBR_MEMBER WHERE MEMBER_ID = h.MEMBER_ID))"
                + " FROM MBR_MEMBER_GRADE_CHANGE_HIST h WHERE MEMBER_ID = ?", String.class, id)).containsExactly("JOIN:1:1");   // 첫 등급 이력 (구현 IM-671 A)
        Map<String, Object> ja = jdbc.queryForMap("SELECT * FROM MBR_JOIN_ATTRIBUTION WHERE MEMBER_ID = ?", id);
        assertThat(ja.get("JOIN_CHANNEL_CD")).isEqualTo("PC");
        assertThat(ja.get("JOIN_LOGIN_TYPE_CD")).isEqualTo("EMAIL");
        assertThat((String) ja.get("JOIN_AGE_GROUP_CD")).matches("AGE_(\\d{2}_\\d{2}|65_OVER)");
        assertThat(ja.get("CREATED_BY")).isEqualTo(Long.toString(id));

        Map<String, Object> d = jdbc.queryForMap("SELECT * FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", id);
        assertThat(cipher.decryptToString((byte[]) d.get("EMAIL_ENC"))).startsWith("kim.minji+").endsWith("@example.com"); // 정규화
        assertThat((byte[]) d.get("EMAIL_HASH")).hasSize(32);
        assertThat(d.get("BIRTH_MONTH_DAY_VAL")).isEqualTo("0314");
        assertThat(d.get("HASH_KEY_VER")).isEqualTo("1");

        assertThat(jdbc.queryForObject("SELECT PASSWORD_HASH FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'EMAIL'", String.class, id))
                .startsWith("$argon2id$");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CURRENT_YN = 'Y'", Integer.class, id)).isEqualTo(3);
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM MBR_EXTERNAL_IDENTITY_LOG WHERE MEMBER_ID = ?", id);
        assertThat(log.get("VERIFICATION_RESULT_USED_AT")).isNotNull();
        assertThat(log.get("VERIFICATION_RESULT_CD")).isEqualTo("SUCCESS");
        assertThat(r.getResponse().getCookie("SHOP_JOIN").getMaxAge()).isZero(); // 가입 진행 쿠키 지움
    }

    @Test
    @DisplayName("가입 유입 경로: 고객 앱이 보낸 UTM·유입 주소·OS를 다듬어 저장하고 잘못된 값은 그 칸만 비운다 (구현 IM-758 A~IM-760 A)")
    void signupStoresAttribution() throws Exception {
        String email = "utm" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String body = "{\"email\":\"" + email + "\",\"password\":\"Shop!2026pw\",\"consents\":" + CONSENTS + ",\"attribution\":{"
                + "\"firstVisitUtmSource\":\" Naver \",\"firstVisitUtmMedium\":\"CPC\",\"firstVisitUtmCampaign\":\"winter?email=kim@test.com\","
                + "\"joinUtmSource\":\"Instagram\",\"joinUtmMedium\":\"Paid_Social\",\"joinUtmCampaign\":\"" + "x".repeat(250) + "\","
                + "\"referrer\":\"https://www.google.com/search?q=coat\",\"osCd\":\"ios\"}}";
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "MOBILE_WEB").cookie(verify(person("CI-" + UUID.randomUUID(), LocalDate.of(1995, 3, 14))))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        String memberNo = JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo");
        Map<String, Object> ja = jdbc.queryForMap("SELECT a.* FROM MBR_JOIN_ATTRIBUTION a JOIN MBR_MEMBER m ON m.MEMBER_ID = a.MEMBER_ID WHERE m.MEMBER_NO = ?", memberNo);
        assertThat(ja.get("FIRST_VISIT_UTM_SOURCE_VAL")).isEqualTo("naver");          // 앞뒤 공백 제거·소문자
        assertThat(ja.get("FIRST_VISIT_UTM_MEDIUM_VAL")).isEqualTo("cpc");
        assertThat(ja.get("FIRST_VISIT_UTM_CAMPAIGN_VAL")).isNull();                   // 이메일처럼 보이는 값은 버림
        assertThat(ja.get("JOIN_UTM_SOURCE_VAL")).isEqualTo("instagram");
        assertThat(ja.get("JOIN_UTM_MEDIUM_VAL")).isEqualTo("paid_social");
        assertThat((String) ja.get("JOIN_UTM_CAMPAIGN_VAL")).hasSize(200);              // 200자로 자름
        assertThat(ja.get("REFERRER_DOMAIN_VAL")).isNull();                             // 가입 직전 UTM이 있으면 유입 도메인은 저장하지 않음 (정의서 설명)
        assertThat(ja.get("JOIN_OS_CD")).isEqualTo("IOS");
        assertThat(ja.get("JOIN_CHANNEL_CD")).isEqualTo("MOBILE_WEB");

        // UTM 없는 자연 유입: 호스트만, 우리 사이트(localhost)에서 온 것은 비움, 모르는 OS·제어 문자는 그 칸만 비움
        String e2 = "ref" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String b2 = "{\"email\":\"" + e2 + "\",\"password\":\"Shop!2026pw\",\"consents\":" + CONSENTS
                + ",\"attribution\":{\"referrer\":\"HTTPS://Search.Naver.com:443/search?query=%EC%BD%94%ED%8A%B8\",\"osCd\":\"BEOS\",\"joinUtmMedium\":\"a\\u0007b\"}}";
        MvcResult r2 = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify(person("CI-" + UUID.randomUUID(), LocalDate.of(1990, 1, 1))))
                .contentType(MediaType.APPLICATION_JSON).content(b2)).andReturn();
        assertThat(r2.getResponse().getStatus()).as(r2.getResponse().getContentAsString()).isEqualTo(201);
        Map<String, Object> j2 = jdbc.queryForMap("SELECT a.* FROM MBR_JOIN_ATTRIBUTION a JOIN MBR_MEMBER m ON m.MEMBER_ID = a.MEMBER_ID WHERE m.MEMBER_NO = ?",
                (String) JsonPath.read(r2.getResponse().getContentAsString(), "$.memberNo"));
        assertThat(j2.get("REFERRER_DOMAIN_VAL")).isEqualTo("search.naver.com");
        assertThat(j2.get("JOIN_OS_CD")).isNull();
        assertThat(j2.get("JOIN_UTM_MEDIUM_VAL")).isNull();

        String e3 = "own" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        MvcResult r3 = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify(person("CI-" + UUID.randomUUID(), LocalDate.of(1990, 1, 1))))
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + e3 + "\",\"password\":\"Shop!2026pw\",\"consents\":" + CONSENTS
                        + ",\"attribution\":{\"referrer\":\"http://localhost:3000/category\"}}")).andReturn();
        assertThat(r3.getResponse().getStatus()).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT a.REFERRER_DOMAIN_VAL FROM MBR_JOIN_ATTRIBUTION a JOIN MBR_MEMBER m ON m.MEMBER_ID = a.MEMBER_ID WHERE m.MEMBER_NO = ?",
                String.class, (String) JsonPath.read(r3.getResponse().getContentAsString(), "$.memberNo"))).isNull();
    }

    @Test
    @DisplayName("가입: 본인인증 쿠키가 없거나 이미 쓴 결과면 거부")
    void signupNeedsUnusedVerification() throws Exception {
        MvcResult none = mvc.perform(post("/api/members/signup").header(CH, "PC").contentType(MediaType.APPLICATION_JSON).content(signupBody("a@example.com"))).andReturn();
        assertThat(none.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(none)).isEqualTo("IDENTITY_VERIFICATION_INVALID");

        Cookie join = verify(person("CI-" + UUID.randomUUID(), LocalDate.of(1990, 1, 1)));
        assertThat(signup(join, "first" + UUID.randomUUID().toString().substring(0, 6) + "@example.com").getResponse().getStatus()).isEqualTo(201);
        MvcResult again = signup(join, "second" + UUID.randomUUID().toString().substring(0, 6) + "@example.com");
        assertThat(code(again)).isEqualTo("IDENTITY_VERIFICATION_INVALID");

        Cookie forged = new Cookie("SHOP_JOIN", join.getValue().substring(0, join.getValue().length() - 2) + "AA");
        assertThat(code(signup(forged, "x@example.com"))).isEqualTo("IDENTITY_VERIFICATION_INVALID");
    }

    @Test
    @DisplayName("가입: 같은 CI 회원, 같은 이메일, 만 14세 미만, 필수 동의 없음은 거부")
    void signupRules() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        String email = "dup" + UUID.randomUUID().toString().substring(0, 6) + "@example.com";
        assertThat(signup(verify(person(ci, LocalDate.of(1990, 1, 1))), email).getResponse().getStatus()).isEqualTo(201);

        MvcResult sameCi = signup(verify(person(ci, LocalDate.of(1990, 1, 1))), "other" + UUID.randomUUID().toString().substring(0, 6) + "@example.com");
        assertThat(sameCi.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(sameCi)).isEqualTo("ALREADY_MEMBER");

        MvcResult sameEmail = signup(verify(person("CI-" + UUID.randomUUID(), LocalDate.of(1990, 1, 1))), email.toUpperCase());
        assertThat(code(sameEmail)).isEqualTo("EMAIL_IN_USE");

        MvcResult child = signup(verify(person("CI-" + UUID.randomUUID(), LocalDate.now().minusYears(13))), "kid@example.com");
        assertThat(code(child)).isEqualTo("UNDER_14");

        MvcResult noConsent = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify(person("CI-" + UUID.randomUUID(), LocalDate.of(1990, 1, 1))))
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"nc@example.com\",\"password\":\"Shop!2026pw\","
                        + "\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true,\"termsVer\":\"2026.12\"}]}")).andReturn();
        assertThat(code(noConsent)).isEqualTo("REQUIRED_CONSENT_MISSING");
    }

    @Test
    @DisplayName("가입 전 본인인증 결과: 가린 이름·휴대폰, 같은 CI 회원이면 가린 이메일, 결과는 소비하지 않음 (구현 IM-463 A)")
    void signupIdentityPreview() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        Cookie first = verify(person(ci, LocalDate.of(1990, 1, 1)));
        MvcResult p = mvc.perform(get("/api/members/signup/identity").cookie(first)).andExpect(status().isOk()).andReturn();
        String json = p.getResponse().getContentAsString();
        assertThat((String) JsonPath.read(json, "$.maskedName")).isEqualTo("김*지");
        assertThat((String) JsonPath.read(json, "$.birthDate")).isEqualTo("1990-01-01");
        assertThat((String) JsonPath.read(json, "$.maskedMobilePhone")).startsWith("010-****-");
        assertThat((Boolean) JsonPath.read(json, "$.alreadyMember")).isFalse();
        String email = "pv" + UUID.randomUUID().toString().substring(0, 6) + "@example.com";
        assertThat(signup(first, email).getResponse().getStatus()).isEqualTo(201);   // 미리보기가 소비하지 않음

        MvcResult again = mvc.perform(get("/api/members/signup/identity").cookie(verify(person(ci, LocalDate.of(1990, 1, 1))))).andReturn();
        assertThat((Boolean) JsonPath.read(again.getResponse().getContentAsString(), "$.alreadyMember")).isTrue();
        assertThat((String) JsonPath.read(again.getResponse().getContentAsString(), "$.maskedEmail")).isEqualTo("pv" + "*".repeat(6) + "@example.com");
        assertThat(code(mvc.perform(get("/api/members/signup/identity").cookie(first)).andReturn())).isEqualTo("IDENTITY_VERIFICATION_INVALID");
        assertThat(code(mvc.perform(get("/api/members/signup/identity")).andReturn())).isEqualTo("IDENTITY_VERIFICATION_INVALID");
    }

    // ---- 로그인·내 정보 ----

    @Test
    @DisplayName("웹 로그인: 리프레시 토큰은 쿠키, 액세스 토큰으로 내 정보 조회")
    void webLoginAndMe() throws Exception {
        String email = newMember();
        MvcResult r = login(email.toLowerCase(), "Shop!2026pw", "PC");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        Cookie rt = r.getResponse().getCookie("SHOP_RT");
        assertThat(rt.isHttpOnly()).isTrue();
        assertThat(rt.getPath()).isEqualTo("/api/members/token");
        assertThat((String) JsonPath.read(r.getResponse().getContentAsString(), "$.refreshToken")).isNull();
        String access = JsonPath.read(r.getResponse().getContentAsString(), "$.accessToken");

        mvc.perform(get("/api/members/me").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("김민지"))
                .andExpect(jsonPath("$.maskedEmail").value(org.hamcrest.Matchers.matchesPattern("m[0-9a-f]\\*{7}@example\\.com")))
                .andExpect(jsonPath("$.gradeCd").value("WELCOME")); // 시드 등급 중 순서가 가장 낮은 행 (V11, IM-27 B)

        mvc.perform(get("/api/members/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        // 회원 토큰으로는 관리자 경로에 들어갈 수 없다 (관리자는 DB 세션 쿠키, IM-115 A)
        mvc.perform(get("/api/admin/members").header("Authorization", "Bearer " + access)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("로그인 5번 틀리면 잠기고, 맞는 비밀번호도 거부")
    void lockAfterFailures() throws Exception {
        String email = newMember();
        for (int i = 1; i <= 4; i++) assertThat(code(login(email, "wrong-pass", "PC"))).isEqualTo("LOGIN_FAILED");
        assertThat(code(login(email, "wrong-pass", "PC"))).isEqualTo("LOGIN_LOCKED");
        MvcResult ok = login(email, "Shop!2026pw", "PC");
        assertThat(ok.getResponse().getStatus()).isEqualTo(423);
        assertThat(jdbc.queryForObject("SELECT CONSECUTIVE_LOGIN_FAILURE_CNT FROM MBR_LOGIN_ACCOUNT a JOIN MBR_MEMBER_DETAIL d ON d.MEMBER_ID = a.MEMBER_ID "
                + "JOIN MBR_MEMBER m ON m.MEMBER_ID = a.MEMBER_ID ORDER BY a.LOGIN_LOCKED_AT IS NULL, a.UPDATED_AT DESC LIMIT 1", Integer.class)).isEqualTo(5);
        assertThat(code(login("nobody-" + UUID.randomUUID() + "@example.com", "x", "PC"))).isEqualTo("LOGIN_FAILED");
    }

    @Test
    @DisplayName("실패 횟수는 성공하면 0으로")
    void successResetsFailures() throws Exception {
        String email = newMember();
        login(email, "wrong-pass", "PC");
        login(email, "wrong-pass", "PC");
        assertThat(login(email, "Shop!2026pw", "PC").getResponse().getStatus()).isEqualTo(200);
        assertThat(code(login(email, "wrong-pass", "PC"))).isEqualTo("LOGIN_FAILED"); // 3번째가 아니라 1번째 실패
    }

    @Test
    @DisplayName("판매 채널 헤더가 없거나 잘못되면 400")
    void channelHeaderRequired() throws Exception {
        MvcResult none = mvc.perform(post("/api/members/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"a@example.com\",\"password\":\"x\",\"deviceIdentifier\":\"d\"}")).andReturn();
        assertThat(none.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(none)).isEqualTo("SALES_CHANNEL_REQUIRED");
        assertThat(code(login("a@example.com", "x", "WATCH"))).isEqualTo("SALES_CHANNEL_REQUIRED");
    }

    // ---- 토큰 ----

    @Test
    @DisplayName("앱 재발급: 새 토큰으로 바뀌고, 허용 간격 안의 재사용은 재시도 오류, 넘으면 계열 폐기")
    void rotationAndReuse() throws Exception {
        String email = newMember();
        MvcResult l = login(email, "Shop!2026pw", "APP");
        String t1 = JsonPath.read(l.getResponse().getContentAsString(), "$.refreshToken");
        assertThat(l.getResponse().getCookie("SHOP_RT")).isNull();

        MvcResult r2 = refreshApp(t1);
        assertThat(r2.getResponse().getStatus()).isEqualTo(200);
        String t2 = JsonPath.read(r2.getResponse().getContentAsString(), "$.refreshToken");
        assertThat(t2).isNotEqualTo(t1);

        String access = JsonPath.read(r2.getResponse().getContentAsString(), "$.accessToken");
        mvc.perform(get("/api/members/me").header("Authorization", "Bearer " + access).header(CH, "APP"))
                .andExpect(status().isOk());
        assertThat(code(refreshApp(t1))).isEqualTo("REFRESH_RETRY"); // 10초 안 (C-111 B)

        jdbc.update("UPDATE MBR_DEVICE_SESSION SET REFRESH_TOKEN_ROTATED_AT = REFRESH_TOKEN_ROTATED_AT - INTERVAL 1 MINUTE, REFRESH_TOKEN_ISSUED_AT = REFRESH_TOKEN_ISSUED_AT - INTERVAL 1 MINUTE "
                + "WHERE REFRESH_TOKEN_ROTATED_AT IS NOT NULL AND REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL = (SELECT f FROM (SELECT REFRESH_TOKEN_FAMILY_IDENTIFIER_VAL f FROM MBR_DEVICE_SESSION "
                + "WHERE REFRESH_TOKEN_HASH = UNHEX(SHA2(?, 256))) x)", t1);
        assertThat(code(refreshApp(t1))).isEqualTo("REFRESH_TOKEN_INVALID"); // 재사용 → 계열 폐기 (7-3)
        assertThat(code(refreshApp(t2))).isEqualTo("REFRESH_TOKEN_INVALID");
        mvc.perform(get("/api/members/me").header("Authorization", "Bearer " + access).header(CH, "APP"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT REFRESH_TOKEN_REVOCATION_REASON_CD FROM MBR_DEVICE_SESSION WHERE REFRESH_TOKEN_HASH = UNHEX(SHA2(?, 256))", String.class, t2))
                .isEqualTo("REUSE_DETECTED");
    }

    @Test
    @DisplayName("웹 재발급은 쿠키로, 로그아웃하면 그 토큰은 못 쓴다")
    void webRefreshAndLogout() throws Exception {
        String email = newMember();
        Cookie rt = login(email, "Shop!2026pw", "MOBILE_WEB").getResponse().getCookie("SHOP_RT");
        MvcResult r = mvc.perform(post("/api/members/token/refresh").header(CH, "MOBILE_WEB").cookie(rt)).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        Cookie rt2 = r.getResponse().getCookie("SHOP_RT");
        assertThat(rt2.getValue()).isNotEqualTo(rt.getValue());

        mvc.perform(post("/api/members/token/logout").header(CH, "MOBILE_WEB").cookie(rt2)).andExpect(status().isNoContent());
        MvcResult after = mvc.perform(post("/api/members/token/refresh").header(CH, "MOBILE_WEB").cookie(rt2)).andReturn();
        assertThat(code(after)).isEqualTo("REFRESH_TOKEN_INVALID");
        assertThat(jdbc.queryForObject("SELECT REFRESH_TOKEN_REVOCATION_REASON_CD FROM MBR_DEVICE_SESSION WHERE REFRESH_TOKEN_HASH = UNHEX(SHA2(?, 256))", String.class,
                rt2.getValue())).isEqualTo("LOGOUT");
    }
}
