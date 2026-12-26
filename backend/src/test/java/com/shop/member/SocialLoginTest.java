package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.member.social.DemoSocialProviderClient;
import com.shop.member.social.SocialLoginService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 소셜 로그인 1차 (회원 C-309, 구현 IM-925 A~IM-930 A): 가입·로그인·기존 회원 연결·연결·해제·탈퇴 재확인·폐기 재시도 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, com.shop.MapperPause.class})
class SocialLoginTest {

    static final String CH = "X-Sales-Channel";
    static final String CONSENTS = "[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true},"
            + "{\"item\":\"MARKETING_PRIVACY_COLLECTION\",\"agreed\":false}]";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired DemoSocialProviderClient demo;
    @Autowired SocialLoginService social;
    @Autowired MemberWithdrawalBatchService withdrawal;

    record Callback(MvcResult result, String outcome) {}

    private static String json(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }

    /** 시작 → 데모 동의 쪽에서 subject를 고름 → 돌아옴 */
    private Callback socialFlow(String provider, String subject, String startUrl, String body, String access) throws Exception {
        MockHttpServletRequestBuilder s = post(startUrl).header(CH, "PC").contentType(MediaType.APPLICATION_JSON).content(body);
        if (access != null) s.header("Authorization", "Bearer " + access);
        MvcResult st = mvc.perform(s).andReturn();
        assertThat(st.getResponse().getStatus()).as(st.getResponse().getContentAsString()).isEqualTo(200);
        Cookie nonce = st.getResponse().getCookie("SHOP_SOCIAL");
        assertThat(nonce.isHttpOnly()).isTrue();
        String url = json(st, "$.authorizeUrl");
        assertThat(url).startsWith("/api/members/social/demo/authorize?provider=" + provider);
        String state = URLDecoder.decode(url.replaceAll(".*[?&]state=([^&]+).*", "$1"), StandardCharsets.UTF_8);
        String code = demo.issueCode(provider, subject);
        MvcResult cb = mvc.perform(post("/api/members/social/" + provider.toLowerCase() + "/callback").header(CH, "PC").cookie(nonce)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"state\":\"" + state + "\",\"deviceIdentifier\":\"dev-" + UUID.randomUUID() + "\"}")).andReturn();
        String outcome = cb.getResponse().getStatus() == 200 ? json(cb, "$.result") : json(cb, "$.code");
        return new Callback(cb, outcome);
    }

    private Callback login(String provider, String subject) throws Exception {
        return socialFlow(provider, subject, "/api/members/social/" + provider + "/start", "{\"next\":\"/bag\"}", null);
    }

    private Cookie joinIdentity(String ci) throws Exception {
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"MOBILE_PHONE\",\"purpose\":\"JOIN\"}")).andReturn();
        String txn = json(s, "$.transactionNo");
        String phone = "0108" + String.format("%07d", Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 10_000_000L));
        idv.prepare(txn, new IdentityResult(true, null, "한소셜", LocalDate.of(1992, 3, 4), "MALE", false, phone, "KT", ci));
        MvcResult c = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn();
        return c.getResponse().getCookie("SHOP_JOIN");
    }

    private MvcResult socialSignup(Cookie socialJoin, Cookie join, String email) throws Exception {
        MockHttpServletRequestBuilder b = post("/api/members/signup/social").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{" + (email == null ? "" : "\"email\":\"" + email + "\",") + "\"consents\":" + CONSENTS
                        + ",\"deviceIdentifier\":\"dev-" + UUID.randomUUID() + "\"}");
        if (socialJoin != null) b.cookie(socialJoin);
        if (join != null) b.cookie(join);
        return mvc.perform(b).andReturn();
    }

    /** 새 소셜 회원: 로그인 → 가입 필요 → 본인인증 → 약관 → 로그인 상태 */
    private long newSocialMember(String provider, String subject) throws Exception {
        Callback c = login(provider, subject);
        assertThat(c.outcome()).isEqualTo("SIGNUP_REQUIRED");
        Cookie sj = c.result().getResponse().getCookie("SHOP_SOCIAL_JOIN");
        assertThat(sj.getPath()).isEqualTo("/api/members/signup");
        MvcResult r = socialSignup(sj, joinIdentity("CI-" + UUID.randomUUID()), null);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(r.getResponse().getCookie("SHOP_RT")).isNotNull();
        return memberOf(provider, subject);
    }

    private long memberOf(String provider, String subject) {
        return jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_LOGIN_ACCOUNT WHERE LOGIN_TYPE_CD = ? AND EXTERNAL_ACCOUNT_IDENTIFIER_VAL = ?",
                Long.class, provider, provider.toLowerCase() + "-" + subject);
    }

    private String access(String provider, String subject) throws Exception {
        Callback c = login(provider, subject);
        assertThat(c.outcome()).isEqualTo("SIGNED_IN");
        return json(c.result(), "$.accessToken");
    }

    @Test
    @DisplayName("새 소셜 회원 가입: 비밀번호 없는 소셜 행, 제공자 이메일 인증 Y, 가입 수단 기록, 다시 로그인하면 바로 로그인")
    void signupAndLogin() throws Exception {
        String sub = "u" + UUID.randomUUID();
        Callback first = login("KAKAO", sub);
        assertThat(first.outcome()).isEqualTo("SIGNUP_REQUIRED");
        MvcResult preview = mvc.perform(get("/api/members/signup/social").cookie(first.result().getResponse().getCookie("SHOP_SOCIAL_JOIN"))).andReturn();
        assertThat(json(preview, "$.provider")).isEqualTo("KAKAO");
        assertThat(json(preview, "$.maskedEmail")).contains("***");

        long id = newSocialMember("NAVER", sub);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ?", id);
        assertThat(row.get("LOGIN_TYPE_CD")).isEqualTo("NAVER");
        assertThat(row.get("PASSWORD_HASH")).isNull();
        assertThat(row.get("PROVIDER_REFRESH_TOKEN_ENC")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT EMAIL_VERIFIED_YN FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", String.class, id)).isEqualTo("Y");
        assertThat(jdbc.queryForObject("SELECT JOIN_LOGIN_TYPE_CD FROM MBR_JOIN_ATTRIBUTION WHERE MEMBER_ID = ?", String.class, id)).isEqualTo("NAVER");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_EXTERNAL_IDENTITY_LOG WHERE MEMBER_ID = ? AND SOCIAL_ACCOUNT_EVENT_TYPE_CD = 'LINK'",
                Integer.class, id)).isEqualTo(1);

        Callback again = login("NAVER", sub);
        assertThat(again.outcome()).isEqualTo("SIGNED_IN");
        assertThat(json(again.result(), "$.next")).isEqualTo("/bag");
        assertThat(again.result().getResponse().getCookie("SHOP_RT")).isNotNull();
    }

    @Test
    @DisplayName("이미 가입한 사람(같은 CI)이 소셜로 시작하면 새 회원을 만들지 않고 그 회원에 연결해 로그인 (IM-927 B)")
    void existingCiLinks() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        String email = "s" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        MvcResult j = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(joinIdentity(ci)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"Shop!2026pw\",\"consents\":" + CONSENTS + "}")).andReturn();
        assertThat(j.getResponse().getStatus()).isEqualTo(201);
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class, json(j, "$.memberNo"));

        String sub = "e" + UUID.randomUUID();
        Callback c = login("GOOGLE", sub);
        MvcResult r = socialSignup(c.result().getResponse().getCookie("SHOP_SOCIAL_JOIN"), joinIdentity(ci), null);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(memberOf("GOOGLE", sub)).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ?", Integer.class, id)).isEqualTo(2);
    }

    @Test
    @DisplayName("탈퇴 유예 회원은 같은 CI의 소셜 가입으로도 새 로그인 수단을 연결하지 못한다")
    void pendingWithdrawalCannotLinkByIdentity() throws Exception {
        String ci = "CI-" + UUID.randomUUID(), original = "pending-" + UUID.randomUUID();
        Callback first = login("GOOGLE", original);
        MvcResult joined = socialSignup(first.result().getResponse().getCookie("SHOP_SOCIAL_JOIN"), joinIdentity(ci), null);
        assertThat(joined.getResponse().getStatus()).isEqualTo(200);
        long id = memberOf("GOOGLE", original);
        String token = json(joined, "$.accessToken");
        Callback reauth = socialFlow("GOOGLE", original, "/api/members/me/social/google/start", "{\"intent\":\"REAUTH\"}", token);
        MvcResult withdrawn = mvc.perform(post("/api/members/me/withdrawal").header(CH, "PC").header("Authorization", "Bearer " + token)
                .cookie(reauth.result().getResponse().getCookie("SHOP_REAUTH")).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
        assertThat(withdrawn.getResponse().getStatus()).isEqualTo(200);
        String another = "pending-new-" + UUID.randomUUID();
        Callback next = login("KAKAO", another);
        MvcResult denied = socialSignup(next.result().getResponse().getCookie("SHOP_SOCIAL_JOIN"), joinIdentity(ci), null);
        assertThat(denied.getResponse().getStatus()).isEqualTo(403);
        assertThat(json(denied, "$.code")).isEqualTo("MEMBER_WITHDRAWAL_PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID=?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID=?", String.class, id)).isEqualTo("WITHDRAWAL_PENDING");
        assertThat(login("GOOGLE", original).outcome()).isEqualTo("SIGNED_IN");
    }

    @Test
    @DisplayName("state·nonce가 맞지 않거나 가입 정보 쿠키가 없으면 거부")
    void stateChecks() throws Exception {
        MvcResult bad = mvc.perform(post("/api/members/social/kakao/callback").header(CH, "PC").cookie(new Cookie("SHOP_SOCIAL", "x"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"c\",\"state\":\"s\",\"deviceIdentifier\":\"d\"}")).andReturn();
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(bad, "$.code")).isEqualTo("SOCIAL_STATE_INVALID");
        MvcResult noJoin = socialSignup(null, joinIdentity("CI-" + UUID.randomUUID()), null);
        assertThat(json(noJoin, "$.code")).isEqualTo("SOCIAL_SIGNUP_INVALID");
        MvcResult unknown = mvc.perform(post("/api/members/social/facebook/start").header(CH, "PC").contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
        assertThat(unknown.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("내 계정 연결·해제: 다른 회원의 소셜 계정 409, 마지막 수단 해제 409, 폐기 실패면 대기 → 재시도 배치가 지움")
    void linkUnlinkAndRetry() throws Exception {
        String a = "a" + UUID.randomUUID();
        long id = newSocialMember("KAKAO", a);
        String token = access("KAKAO", a);

        MvcResult last = mvc.perform(delete("/api/members/me/login-methods/kakao").header("Authorization", "Bearer " + token)).andReturn();
        assertThat(json(last, "$.code")).isEqualTo("LOGIN_METHOD_LAST");

        String b = "b" + UUID.randomUUID();
        newSocialMember("APPLE", b);
        Callback taken = socialFlow("APPLE", b, "/api/members/me/social/apple/start", "{\"intent\":\"LINK\"}", token);
        assertThat(taken.outcome()).isEqualTo("SOCIAL_ACCOUNT_IN_USE");

        String c = "c" + UUID.randomUUID();
        assertThat(socialFlow("APPLE", c, "/api/members/me/social/apple/start", "{\"intent\":\"LINK\"}", token).outcome()).isEqualTo("LINKED");
        MvcResult methods = mvc.perform(get("/api/members/me/login-methods").header("Authorization", "Bearer " + token)).andReturn();
        List<Map<String, Object>> list = JsonPath.read(methods.getResponse().getContentAsString(), "$");
        assertThat(list).hasSize(5);
        assertThat(list.stream().filter(m -> Boolean.TRUE.equals(m.get("connected"))).map(m -> m.get("loginTypeCd"))).containsExactly("KAKAO", "APPLE");

        demo.failNextRevoke("apple-" + c);
        MvcResult un = mvc.perform(delete("/api/members/me/login-methods/apple").header("Authorization", "Bearer " + token)).andReturn();
        assertThat(un.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> pending = jdbc.queryForMap("SELECT * FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'APPLE'", id);
        assertThat(pending.get("PROVIDER_TOKEN_REVOCATION_ATTEMPT_CNT")).isEqualTo(1);
        assertThat(pending.get("PROVIDER_PROFILE_JSON_ENC")).isNull();

        social.retryRevokes();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'APPLE'", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_EXTERNAL_IDENTITY_LOG WHERE MEMBER_ID = ? AND SOCIAL_ACCOUNT_EVENT_TYPE_CD = 'TOKEN_REVOKE'",
                Integer.class, id)).isEqualTo(2);
    }

    @Test
    @DisplayName("소셜만 쓰는 회원의 탈퇴는 비밀번호 대신 그 제공자로 다시 로그인한 뒤에만, 확정 때 소셜 연결 폐기")
    void withdrawalReauth() throws Exception {
        String s = "w" + UUID.randomUUID();
        long id = newSocialMember("GOOGLE", s);
        String token = access("GOOGLE", s);
        String body = "{\"reasonCd\":\"OTHER\",\"reasonDesc\":\"테스트\"}";
        MvcResult no = mvc.perform(post("/api/members/me/withdrawal").header(CH, "PC").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertThat(json(no, "$.code")).isEqualTo("SOCIAL_REAUTH_REQUIRED");

        Callback re = socialFlow("GOOGLE", s, "/api/members/me/social/google/start", "{\"intent\":\"REAUTH\"}", token);
        assertThat(re.outcome()).isEqualTo("REAUTHED");
        Cookie reauth = re.result().getResponse().getCookie("SHOP_REAUTH");
        MvcResult ok = mvc.perform(post("/api/members/me/withdrawal").header(CH, "PC").header("Authorization", "Bearer " + token).cookie(reauth)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertThat(ok.getResponse().getStatus()).as(ok.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, id)).isEqualTo("WITHDRAWAL_PENDING");
    }

    @org.junit.jupiter.api.RepeatedTest(20)
    @DisplayName("동시성: 같은 소셜 계정으로 두 회원이 동시에 연결하면 하나만 성공하고, 진 쪽은 다른 회원에 연결돼 있다는 안내를 받음 (20번)")
    void concurrentLink() throws Exception {
        String a = "x" + UUID.randomUUID(), b = "y" + UUID.randomUUID();
        newSocialMember("KAKAO", a);
        newSocialMember("KAKAO", b);
        String ta = access("KAKAO", a), tb = access("KAKAO", b);
        String target = "z" + UUID.randomUUID();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> fs = new ArrayList<>();
        for (String t : List.of(ta, tb)) fs.add(ex.submit(() -> {
            go.await();
            return socialFlow("NAVER", target, "/api/members/me/social/naver/start", "{\"intent\":\"LINK\"}", t).outcome();
        }));
        go.countDown();
        List<String> out = new ArrayList<>();
        for (Future<String> f : fs) out.add(f.get());
        ex.shutdown();
        assertThat(out).containsExactlyInAnyOrder("LINKED", "SOCIAL_ACCOUNT_IN_USE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_LOGIN_ACCOUNT WHERE LOGIN_TYPE_CD = 'NAVER' AND EXTERNAL_ACCOUNT_IDENTIFIER_VAL = ?",
                Integer.class, "naver-" + target)).isEqualTo(1);
    }

    @Test
    @DisplayName("잠금 순서 (STB-49): 소셜 로그인이 회원 행을 고치기 직전에 같은 회원이 그 연결을 해제해도 교착 없이 둘 다 성공")
    void loginWhileUnlink() throws Exception {
        String a = "l" + UUID.randomUUID();
        long id = newSocialMember("KAKAO", a);
        assertThat(socialFlow("APPLE", "l" + UUID.randomUUID(), "/api/members/me/social/apple/start", "{\"intent\":\"LINK\"}", access("KAKAO", a)).outcome()).isEqualTo("LINKED");
        com.shop.MapperPause.Race r = com.shop.MapperPause.race("touchActivity", () -> login("KAKAO", a).outcome(), () -> social.unlink(id, "KAKAO", "127.0.0.1"));
        assertThat(r.holder()).isEqualTo(new com.shop.MapperPause.Outcome("SIGNED_IN", null));
        assertThat(r.intruder().error()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'KAKAO'", Integer.class, id)).isZero();
    }

    @Test
    @DisplayName("데모 동의 쪽: 고르는 화면, 사이트 밖 돌아갈 주소 거부")
    void demoPage() throws Exception {
        MvcResult page = mvc.perform(get("/api/members/social/demo/authorize").param("provider", "KAKAO").param("state", "s")
                .param("redirect_uri", "/auth/callback")).andReturn();
        assertThat(page.getResponse().getContentAsString()).contains("Continue with Kakao");
        MvcResult pick = mvc.perform(get("/api/members/social/demo/authorize").param("provider", "KAKAO").param("state", "s")
                .param("redirect_uri", "/auth/callback").param("subject", "new")).andReturn();
        assertThat(pick.getResponse().getStatus()).isEqualTo(302);
        assertThat(pick.getResponse().getHeader("Location")).startsWith("/auth/callback?provider=KAKAO&state=s&code=");
        Cookie remembered = pick.getResponse().getCookie("SHOP_DEMO_SOCIAL");
        assertThat(remembered.getValue()).startsWith("KAKAO=");
        MvcResult again = mvc.perform(get("/api/members/social/demo/authorize").param("provider", "KAKAO").param("state", "s")
                .param("redirect_uri", "/auth/callback").cookie(remembered)).andReturn();
        assertThat(again.getResponse().getContentAsString()).contains("you used last time");
        MvcResult last = mvc.perform(get("/api/members/social/demo/authorize").param("provider", "KAKAO").param("state", "s")
                .param("redirect_uri", "/auth/callback").param("subject", "last").cookie(remembered)).andReturn();
        assertThat(last.getResponse().getStatus()).isEqualTo(302);
        assertThat(mvc.perform(get("/api/members/social/demo/authorize").param("provider", "KAKAO").param("state", "s")
                .param("redirect_uri", "https://evil.example/")).andReturn().getResponse().getStatus()).isEqualTo(400);
    }
}
