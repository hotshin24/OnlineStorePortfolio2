package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.MemberAccountService;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.notification.vendor.NotificationVendorClient.Request;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 계정 찾기·비밀번호 재설정·잠금 해제·탈퇴 비밀번호 확인·확정 미루기·본인 정보 갱신·가입 약관 버전 (구현 결정 IM-366 A~IM-380 A).
 * 탈퇴 확정 미루기는 테스트 데이터 회원 1(출고 요청 상태 주문 5)을 쓰므로 프로필 testdata. 나머지는 테스트마다 새 회원을 가입시킨다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AccountRecoveryTest.Clocks.class})
class AccountRecoveryTest {

    static final String CH = "X-Sales-Channel";
    static final String PW = "Shop!2026pw";
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    static class TestClock extends Clock {
        volatile Duration offset = Duration.ZERO;
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.now().plus(offset); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired FakeNotificationVendorClient vendor;
    @Autowired MemberWithdrawalBatchService batch;
    @Autowired MemberAccountService accounts;
    @Autowired TestClock clock;
    @Autowired com.shop.common.crypto.Hasher hasher;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    @BeforeEach
    void reset() {
        clock.offset = Duration.ZERO;
    }

    // ---- 도움 함수 ----

    record Member(long id, String email, String ci, String phone, String access) {}

    private static String newPhone() {
        return "0107" + String.format("%07d", Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 10_000_000L));
    }

    private static IdentityResult person(String ci, String phone, String name) {
        return new IdentityResult(true, null, name, LocalDate.of(1994, 5, 20), "FEMALE", false, phone, "SKT", ci);
    }

    /** 본인인증 시작·완료. 목적이 가입이면 SHOP_JOIN, 아니면 SHOP_IDV 쿠키를 돌려준다. */
    private Cookie verify(String purpose, IdentityResult r, String access) throws Exception {
        MockHttpServletRequestBuilder b = post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"MOBILE_PHONE\",\"purpose\":\"" + purpose + "\"}");
        if (access != null) b.header("Authorization", "Bearer " + access);
        MvcResult s = mvc.perform(b).andReturn();
        assertThat(s.getResponse().getStatus()).as(s.getResponse().getContentAsString()).isEqualTo(200);
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, r);
        MvcResult c = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn();
        assertThat(c.getResponse().getStatus()).isEqualTo(204);
        return c.getResponse().getCookie("JOIN".equals(purpose) ? "SHOP_JOIN" : "SHOP_IDV");
    }

    private Member newMember() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        String phone = newPhone();
        String email = "r" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        String consents = "[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true,\"termsVer\":\"v-화면\"},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true},"
                + "{\"item\":\"MARKETING_PRIVACY_COLLECTION\",\"agreed\":true},{\"item\":\"ADVERTISING_EMAIL\",\"agreed\":false}]";
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify("JOIN", person(ci, phone, "박지민"), null))
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"consents\":" + consents + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class,
                (String) JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo"));
        return new Member(id, email, ci, phone, JsonPath.read(login(email, PW).getResponse().getContentAsString(), "$.accessToken"));
    }

    private MvcResult login(String email, String password) throws Exception {
        return mvc.perform(post("/api/members/login").header(CH, "APP").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"deviceIdentifier\":\"dev-" + UUID.randomUUID() + "\"}")).andReturn();
    }

    private MvcResult postJson(String url, String json, Cookie cookie) throws Exception {
        MockHttpServletRequestBuilder b = post(url).header(CH, "PC").contentType(MediaType.APPLICATION_JSON).content(json == null ? "{}" : json);
        if (cookie != null) b.cookie(cookie);
        return mvc.perform(b).andReturn();
    }

    private MvcResult call(MockHttpServletRequestBuilder b, String access, String json) throws Exception {
        b.header(CH, "PC").header("Authorization", "Bearer " + access);
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(b).andReturn();
    }

    private static String code(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$.code");
    }

    private Map<String, Object> emailAccount(long id) {
        return jdbc.queryForMap("SELECT * FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'EMAIL'", id);
    }

    private int liveTokens(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN' AND REFRESH_TOKEN_REVOKED_AT IS NULL",
                Integer.class, id);
    }

    private void lock(Member m) {
        jdbc.update("UPDATE MBR_LOGIN_ACCOUNT SET CONSECUTIVE_LOGIN_FAILURE_CNT = 5, LOGIN_LOCKED_AT = NOW(6) WHERE MEMBER_ID = ? AND LOGIN_TYPE_CD = 'EMAIL'", m.id());
    }

    /** 재설정 메일을 보내고 링크의 토큰을 가짜 업체 호출에서 꺼낸다 */
    private String requestLinkToken(String email) throws Exception {
        int before = vendor.calls().size();
        assertThat(postJson("/api/members/account/password-reset/link", "{\"email\":\"" + email + "\"}", null).getResponse().getStatus()).isEqualTo(202);
        List<Request> calls = vendor.calls();
        assertThat(calls.size()).isEqualTo(before + 1);
        Request r = calls.getLast();
        assertThat(r.channelCd()).isEqualTo("EMAIL");
        String link = r.variables().get("링크");
        assertThat(link).contains("#token=");
        return link.substring(link.indexOf("#token=") + 7);
    }

    // ---- 아이디 찾기 ----

    @Test
    @DisplayName("아이디 찾기: 찾으면 가린 이메일·가입일, 없는 사람은 found=false, 같은 결과는 한 번만, 다른 목적 결과는 거부")
    void findEmail() throws Exception {
        Member m = newMember();
        Cookie c = verify("FIND_EMAIL", person(m.ci(), m.phone(), "박지민"), null);
        assertThat(c.getPath()).isEqualTo("/api/members");
        assertThat(c.isHttpOnly()).isTrue();
        assertThat(c.getMaxAge()).isEqualTo(1800);
        MvcResult r = postJson("/api/members/account/find-email", null, c);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(r.getResponse().getContentAsString(), "$.found")).isTrue();
        assertThat((String) JsonPath.read(r.getResponse().getContentAsString(), "$.maskedEmail")).startsWith(m.email().substring(0, 2)).contains("***");
        assertThat(r.getResponse().getCookie("SHOP_IDV").getMaxAge()).isZero();
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM MBR_EXTERNAL_IDENTITY_LOG WHERE VERIFICATION_PURPOSE_CD = 'FIND_EMAIL' AND MEMBER_ID = ?", m.id());
        assertThat(log.get("VERIFICATION_RESULT_USED_AT")).isNotNull();
        assertThat(code(postJson("/api/members/account/find-email", null, c))).isEqualTo("IDENTITY_VERIFICATION_INVALID");   // 한 번만

        MvcResult none = postJson("/api/members/account/find-email", null, verify("FIND_EMAIL", person("CI-" + UUID.randomUUID(), newPhone(), "없음"), null));
        assertThat((Boolean) JsonPath.read(none.getResponse().getContentAsString(), "$.found")).isFalse();

        Cookie unlockCookie = verify("UNLOCK_LOGIN", person(m.ci(), m.phone(), "박지민"), null);
        assertThat(code(postJson("/api/members/account/find-email", null, unlockCookie))).isEqualTo("IDENTITY_VERIFICATION_INVALID");   // 목적이 다름
    }

    // ---- 재설정 ----

    @Test
    @DisplayName("링크 재설정: 메일 발송 행(토큰은 변수에 없음), 60초 안 재요청은 무시, 규칙·직전 금지, 성공하면 모든 기기 로그아웃, 잠금은 그대로, 링크는 한 번만")
    void resetByLink() throws Exception {
        Member m = newMember();
        String token = requestLinkToken(m.email());
        Map<String, Object> send = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'MBR_PASSWORD_RESET_LINK' AND MEMBER_ID = ?", m.id());
        assertThat(send.get("NOTIFICATION_SEND_STATUS_CD")).isEqualTo("ACCEPTED");
        assertThat(send.get("TEMPLATE_VARIABLE_JSON").toString()).contains("만료시각").doesNotContain(token);
        Map<String, Object> acc = emailAccount(m.id());
        assertThat(Duration.between(((java.time.LocalDateTime) acc.get("PASSWORD_RESET_TOKEN_EXPIRES_AT")).minusMinutes(30), java.time.LocalDateTime.now(clock)).abs())
                .isLessThan(Duration.ofSeconds(30));

        int calls = vendor.calls().size();
        postJson("/api/members/account/password-reset/link", "{\"email\":\"" + m.email() + "\"}", null);
        assertThat(vendor.calls().size()).isEqualTo(calls);   // 60초 안: 보내지 않음
        assertThat(postJson("/api/members/account/password-reset/link", "{\"email\":\"nobody-" + UUID.randomUUID() + "@example.com\"}", null)
                .getResponse().getStatus()).isEqualTo(202);   // 가입 여부를 알리지 않음

        lock(m);
        assertThat(code(postJson("/api/members/account/password-reset/link/confirm", "{\"token\":\"" + token + "\",\"newPassword\":\"abcdefgh\"}", null)))
                .isEqualTo("PASSWORD_RULE_VIOLATION");
        assertThat(code(postJson("/api/members/account/password-reset/link/confirm", "{\"token\":\"" + token + "\",\"newPassword\":\"" + m.email() + "\"}", null)))
                .isEqualTo("PASSWORD_RULE_VIOLATION");
        assertThat(code(postJson("/api/members/account/password-reset/link/confirm", "{\"token\":\"" + token + "\",\"newPassword\":\"" + PW + "\"}", null)))
                .isEqualTo("PASSWORD_REUSED");
        assertThat(postJson("/api/members/account/password-reset/link/confirm", "{\"token\":\"" + token + "\",\"newPassword\":\"knit2026\"}", null)
                .getResponse().getStatus()).isEqualTo(204);
        acc = emailAccount(m.id());
        assertThat(acc.get("PASSWORD_RESET_TOKEN_HASH")).isNull();
        assertThat(acc.get("LOGIN_LOCKED_AT")).isNotNull();   // 링크로는 잠금이 풀리지 않음 (C-296 B)
        assertThat(acc.get("CONSECUTIVE_LOGIN_FAILURE_CNT")).isEqualTo(0);
        assertThat(call(get("/api/members/me"), m.access(), null).getResponse().getStatus()).as("이미 나간 액세스 토큰도 바로 막힘").isEqualTo(401);
        assertThat(liveTokens(m.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND REFRESH_TOKEN_REVOCATION_REASON_CD = 'PASSWORD_RESET'", Integer.class, m.id()))
                .isEqualTo(1);
        assertThat(code(login(m.email(), "knit2026"))).isEqualTo("LOGIN_LOCKED");
        assertThat(code(postJson("/api/members/account/password-reset/link/confirm", "{\"token\":\"" + token + "\",\"newPassword\":\"knit2027\"}", null)))
                .isEqualTo("PASSWORD_RESET_TOKEN_INVALID");   // 한 번만
    }

    @Test
    @DisplayName("링크 재설정: 30분이 지나면 만료")
    void resetLinkExpires() throws Exception {
        Member m = newMember();
        String token = requestLinkToken(m.email());
        clock.offset = Duration.ofMinutes(31);
        assertThat(code(postJson("/api/members/account/password-reset/link/confirm", "{\"token\":\"" + token + "\",\"newPassword\":\"knit2026\"}", null)))
                .isEqualTo("PASSWORD_RESET_TOKEN_INVALID");
    }

    @Test
    // 근거: 회원 정책 content.py 30-3·C-296·IM-984 A — 재설정은 이전 세션을 폐기하고 새 비밀번호로 같은 회원을 연다.
    @DisplayName("본인인증 재설정: 잠금도 풀리고 새 비밀번호로 로그인. 잠금 해제만 하는 API는 비밀번호를 그대로 둔다")
    void resetByIdentityAndUnlock() throws Exception {
        Member m = newMember();
        lock(m);
        assertThat(postJson("/api/members/account/password-reset/identity", "{\"newPassword\":\"Wool#2026\"}",
                verify("RESET_PASSWORD", person(m.ci(), m.phone(), "박지민"), null)).getResponse().getStatus()).isEqualTo(204);
        assertThat(emailAccount(m.id()).get("LOGIN_LOCKED_AT")).isNull();
        assertThat(call(get("/api/members/me"), m.access(), null).getResponse().getStatus()).isEqualTo(401);
        assertThat(login(m.email(), PW).getResponse().getStatus()).isEqualTo(401);
        MvcResult signedIn = login(m.email(), "Wool#2026");
        assertThat(signedIn.getResponse().getStatus()).isEqualTo(200);
        String access = JsonPath.read(signedIn.getResponse().getContentAsString(), "$.accessToken");
        MvcResult reread = call(get("/api/members/me"), access, null);
        assertThat(reread.getResponse().getStatus()).isEqualTo(200);
        String memberNo = jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m.id());
        assertThat((String) JsonPath.read(reread.getResponse().getContentAsString(), "$.memberNo")).isEqualTo(memberNo);

        lock(m);
        assertThat(postJson("/api/members/account/unlock", null, verify("UNLOCK_LOGIN", person(m.ci(), m.phone(), "박지민"), null))
                .getResponse().getStatus()).isEqualTo(204);
        assertThat(login(m.email(), "Wool#2026").getResponse().getStatus()).isEqualTo(200);   // 비밀번호 그대로

        assertThat(code(postJson("/api/members/account/unlock", null, verify("UNLOCK_LOGIN", person("CI-" + UUID.randomUUID(), newPhone(), "없음"), null))))
                .isEqualTo("MEMBER_NOT_FOUND");
    }

    // ---- 동시성 ----

    private List<Integer> twice(Callable<Integer> task) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> fs = new ArrayList<>();
        for (int i = 0; i < 2; i++) fs.add(ex.submit(() -> { go.await(); return task.call(); }));
        go.countDown();
        List<Integer> out = new ArrayList<>();
        for (Future<Integer> f : fs) out.add(f.get());
        ex.shutdown();
        return out;
    }

    @Test
    @DisplayName("동시성: 같은 재설정 링크 두 번 → 하나만 성공")
    void sameLinkConcurrently() throws Exception {
        Member m = newMember();
        String token = requestLinkToken(m.email());
        List<Integer> s = twice(() -> postJson("/api/members/account/password-reset/link/confirm",
                "{\"token\":\"" + token + "\",\"newPassword\":\"knit2026\"}", null).getResponse().getStatus());
        assertThat(s).containsExactlyInAnyOrder(204, 400);
    }

    @Test
    @DisplayName("동시성: 같은 SHOP_IDV 쿠키 두 번 → 한 번만 소비")
    void sameIdentityConcurrently() throws Exception {
        Member m = newMember();
        Cookie c = verify("RESET_PASSWORD", person(m.ci(), m.phone(), "박지민"), null);
        List<Integer> s = twice(() -> postJson("/api/members/account/password-reset/identity", "{\"newPassword\":\"Wool#2026\"}", c).getResponse().getStatus());
        assertThat(s).containsExactlyInAnyOrder(204, 400);
    }

    // ---- 탈퇴 ----

    @Test
    @DisplayName("탈퇴 신청 비밀번호: 틀리면 400과 실패 횟수, 5번째에 잠금 423, 맞으면 신청")
    void withdrawalPassword() throws Exception {
        Member m = newMember();
        assertThat(call(post("/api/members/me/withdrawal"), m.access(), "{}").getResponse().getStatus()).isEqualTo(400);   // 비밀번호 필수
        assertThat(code(call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"wrong-pass1\"}"))).isEqualTo("PASSWORD_MISMATCH");
        assertThat(emailAccount(m.id()).get("CONSECUTIVE_LOGIN_FAILURE_CNT")).isEqualTo(1);
        MvcResult ok = call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\"}");
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat((Integer) JsonPath.read(ok.getResponse().getContentAsString(), "$.pendingTransactionCnt")).isZero();
        assertThat(emailAccount(m.id()).get("CONSECUTIVE_LOGIN_FAILURE_CNT")).isEqualTo(0);

        Member n = newMember();
        for (int i = 0; i < 4; i++) call(post("/api/members/me/withdrawal"), n.access(), "{\"password\":\"wrong-pass1\"}");
        assertThat(code(call(post("/api/members/me/withdrawal"), n.access(), "{\"password\":\"wrong-pass1\"}"))).isEqualTo("LOGIN_LOCKED");
        assertThat(emailAccount(n.id()).get("LOGIN_LOCKED_AT")).isNotNull();
        assertThat(code(call(post("/api/members/me/withdrawal"), n.access(), "{\"password\":\"" + PW + "\"}"))).isEqualTo("LOGIN_LOCKED");
        assertThat(code(login(n.email(), PW))).isEqualTo("LOGIN_LOCKED");
    }

    @Test
    @DisplayName("탈퇴 확정 미루기: 진행 중 주문이 있으면 예정 시각이 지나도 확정하지 않고, 그동안 철회할 수 있다 (테스트 데이터 회원 1, 주문 5)")
    void withdrawalDeferredWhileOrderOpen() {
        assertThat(accounts.pendingTransactions(1)).isPositive();
        Map<String, Object> m1 = jdbc.queryForMap("SELECT MEMBER_STATUS_CD, MEMBER_STATUS_CHANGED_AT FROM MBR_MEMBER WHERE MEMBER_ID = 1");
        Map<String, Object> m4 = jdbc.queryForMap("SELECT WITHDRAWAL_SCHEDULED_AT FROM MBR_MEMBER WHERE MEMBER_ID = 4");
        long histMax = jdbc.queryForObject("SELECT COALESCE(MAX(STATUS_HIST_ID), 0) FROM SYS_STATUS_HIST", Long.class);
        try {
            jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = NOW(6) + INTERVAL 7 DAY WHERE MEMBER_ID = 4");   // 다른 유예 회원은 비켜 둠
            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_TYPE_CD = 'SELF',"
                    + " WITHDRAWAL_REQUESTED_AT = NOW(6) - INTERVAL 8 DAY, WITHDRAWAL_SCHEDULED_AT = NOW(6) - INTERVAL 1 DAY WHERE MEMBER_ID = 1");
            batch.confirmWithdrawals();
            assertThat(jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = 1", String.class)).isEqualTo("WITHDRAWAL_PENDING");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = 1", Integer.class)).isEqualTo(1);
            String summary = jdbc.queryForObject("SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                    + " WHERE j.JOB_CD = 'MBR_WITHDRAWAL_BATCH' ORDER BY r.BATCH_RUN_ID DESC LIMIT 1", String.class);
            assertThat(summary).contains("\"deferred\": 1");
            // 미뤄진 동안에는 예정 시각이 지났어도 철회할 수 있다 (C-297 A, STB-66). 자동 안내는 예정 시각 전에만 (C-146)
            var v = accounts.withdrawal(1);
            assertThat(v.revocable()).isTrue();
            assertThat(v.prompt()).isFalse();
            accounts.revokeWithdrawal(1);
            Map<String, Object> after = jdbc.queryForMap("SELECT MEMBER_STATUS_CD, WITHDRAWAL_SCHEDULED_AT, WITHDRAWAL_REQUESTED_AT FROM MBR_MEMBER WHERE MEMBER_ID = 1");
            assertThat(after.get("MEMBER_STATUS_CD")).isEqualTo("ACTIVE");
            assertThat(after.get("WITHDRAWAL_SCHEDULED_AT")).isNull();
            assertThat(after.get("WITHDRAWAL_REQUESTED_AT")).isNull();
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = ?, MEMBER_STATUS_CHANGED_AT = ?, WITHDRAWAL_TYPE_CD = NULL, WITHDRAWAL_REQUESTED_AT = NULL,"
                    + " WITHDRAWAL_SCHEDULED_AT = NULL, WITHDRAWAL_REVOKED_AT = NULL WHERE MEMBER_ID = 1", m1.get("MEMBER_STATUS_CD"), m1.get("MEMBER_STATUS_CHANGED_AT"));
            jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = 4", m4.get("WITHDRAWAL_SCHEDULED_AT"));
            jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = 1 AND AFTER_STATUS_CD = 'ACTIVE' AND STATUS_HIST_ID > ?", histMax);
        }
    }

    @Test
    @DisplayName("탈퇴 철회: 거래가 없으면 예정 시각이 지난 뒤에는 받지 않는다 (C-138, C-146)")
    void revokeAfterScheduleWithoutTransactions() throws Exception {
        Member m = newMember();
        assertThat(call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\"}").getResponse().getStatus()).isEqualTo(200);
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT = NOW(6) - INTERVAL 8 DAY, WITHDRAWAL_SCHEDULED_AT = NOW(6) - INTERVAL 1 DAY WHERE MEMBER_ID = ?", m.id());
        assertThat(accounts.withdrawal(m.id()).revocable()).isFalse();
        assertThatThrownBy(() -> accounts.revokeWithdrawal(m.id())).isInstanceOfSatisfying(com.shop.common.web.BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.WITHDRAWAL_NOT_REVOCABLE));
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = NOW(6) + INTERVAL 7 DAY WHERE MEMBER_ID = ?", m.id());   // 다른 시험의 확정 배치에 걸리지 않게
    }

    // ---- 본인 정보 갱신·재할당 ----

    @Test
    @DisplayName("휴대폰 변경: CI가 다르면 409, 같으면 결과 값으로 갱신. 번호를 가진 다른 회원은 비워지고 재인증 전까지 막힌다")
    void identityUpdateAndReassignment() throws Exception {
        Member a = newMember();
        Member b = newMember();
        // 로그인 없이 본인 정보 변경 인증은 시작할 수 없음
        assertThat(mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"purpose\":\"UPDATE_IDENTITY_INFO\"}")).andReturn().getResponse().getStatus()).isEqualTo(401);

        Cookie wrong = verify("UPDATE_IDENTITY_INFO", person("CI-" + UUID.randomUUID(), a.phone(), "박지민"), b.access());
        assertThat(code(mvc.perform(post("/api/members/me/identity-update").header(CH, "PC").header("Authorization", "Bearer " + b.access()).cookie(wrong))
                .andReturn())).isEqualTo("IDENTITY_MISMATCH");

        // b가 a의 번호를 받음 (재할당)
        Cookie ok = verify("UPDATE_IDENTITY_INFO", person(b.ci(), a.phone(), "박지은"), b.access());
        assertThat(mvc.perform(post("/api/members/me/identity-update").header(CH, "PC").header("Authorization", "Bearer " + b.access()).cookie(ok))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT MEMBER_NM FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, b.id())).isEqualTo("박지은");
        Map<String, Object> bd = jdbc.queryForMap("SELECT * FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", b.id());
        assertThat(bd.get("MOBILE_PHONE_NUMBER_HASH")).isNotNull();
        assertThat(bd.get("IDENTITY_REVERIFICATION_REQUIRED_YN")).isEqualTo("N");
        Map<String, Object> ad = jdbc.queryForMap("SELECT * FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", a.id());
        assertThat(ad.get("MOBILE_PHONE_NUMBER_HASH")).isNull();
        assertThat(ad.get("MOBILE_CARRIER_CD")).isNull();
        assertThat(ad.get("IDENTITY_REVERIFICATION_REQUIRED_YN")).isEqualTo("Y");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER_DETAIL' AND TARGET_ROW_ID = ?"
                + " AND CREATED_BY_TYPE_CD = 'SYSTEM'", Integer.class, a.id())).isEqualTo(1);

        // a: 로그인 응답에 재인증 표시, 다른 기능은 403, 내 정보는 열림, 재인증하면 풀림
        MvcResult la = login(a.email(), PW);
        assertThat((Boolean) JsonPath.read(la.getResponse().getContentAsString(), "$.identityReverificationRequired")).isTrue();
        String access = JsonPath.read(la.getResponse().getContentAsString(), "$.accessToken");
        assertThat(code(call(get("/api/members/me/withdrawal"), access, null))).isEqualTo("IDENTITY_REVERIFICATION_REQUIRED");
        assertThat(call(get("/api/members/me"), access, null).getResponse().getStatus()).isEqualTo(200);
        Cookie re = verify("UPDATE_IDENTITY_INFO", person(a.ci(), newPhone(), "박지민"), access);
        assertThat(mvc.perform(post("/api/members/me/identity-update").header(CH, "PC").header("Authorization", "Bearer " + access).cookie(re))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(call(get("/api/members/me/withdrawal"), access, null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("이름과 생년월일이 바뀌면 회원 행(MBR_MEMBER)의 변경 로그 한 줄에 바뀐 사실만 남는다 (STB-84)")
    void identityChangeLogOnMemberRow() throws Exception {
        Member m = newMember();
        IdentityResult changed = new IdentityResult(true, null, "박지은", LocalDate.of(1994, 5, 19), "FEMALE", false, m.phone(), "SKT", m.ci());
        Cookie c = verify("UPDATE_IDENTITY_INFO", changed, m.access());
        assertThat(mvc.perform(post("/api/members/me/identity-update").header(CH, "PC").header("Authorization", "Bearer " + m.access()).cookie(c))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = ?", m.id());
        assertThat(log.get("CHANGED_COLUMN_JSON").toString()).contains("MEMBER_NM", "BIRTH_DT");
        assertThat(log.get("AFTER_VALUE_JSON").toString()).doesNotContain("박지은", "1994");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER_DETAIL' AND TARGET_ROW_ID = ?", Integer.class, m.id())).isZero();
    }

    @Test
    @DisplayName("데모 본인 정보 다시 인증 (IM-513 A): 가짜 업체는 결과를 정하지 않으면 그 회원의 지금 값과 CI DEMO-CI-{회원 ID}를 돌려줘 데모 회원은 통과한다")
    void demoIdentityReverification() throws Exception {
        Member m = newMember();
        // 데모 데이터 규칙대로 CI 해시를 맞춘다 (DemoSeed)
        jdbc.update("UPDATE MBR_MEMBER SET CI_HASH = ? WHERE MEMBER_ID = ?", hasher.ci("DEMO-CI-" + m.id()), m.id());
        String before = jdbc.queryForObject("SELECT MEMBER_NM FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m.id());
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON)
                .header("Authorization", "Bearer " + m.access()).content("{\"method\":\"MOBILE_PHONE\",\"purpose\":\"UPDATE_IDENTITY_INFO\"}")).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        Cookie c = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_IDV");
        assertThat(mvc.perform(post("/api/members/me/identity-update").header(CH, "PC").header("Authorization", "Bearer " + m.access()).cookie(c))
                .andReturn().getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT MEMBER_NM FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m.id())).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT MOBILE_PHONE_NUMBER_HASH FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", byte[].class, m.id())).isNotNull();
        // 내 정보의 비밀번호 변경 안내 표시 (IM-513 A): 안내 일자가 오늘 이후면 false, 지났으면 true
        assertThat((Boolean) JsonPath.read(call(get("/api/members/me"), m.access(), null).getResponse().getContentAsString(), "$.passwordChangeNoticeDue")).isFalse();
        jdbc.update("UPDATE MBR_LOGIN_ACCOUNT SET NEXT_PASSWORD_CHANGE_NOTICE_DT = '2000-01-01' WHERE MEMBER_ID = ?", m.id());
        assertThat((Boolean) JsonPath.read(call(get("/api/members/me"), m.access(), null).getResponse().getContentAsString(), "$.passwordChangeNoticeDue")).isTrue();
    }

    @Test
    @DisplayName("데모 창 누구로 인증할지 (IM-521 A): Demo member면 설정 회원(1)의 CI DEMO-CI-1로 아이디 찾기가 찾고, New person이면 found=false")
    void demoSubject() throws Exception {
        // 테스트 데이터 회원 1의 암호문은 표시용 값이라, 이 테스트 동안만 실제 암호문·데모 CI로 바꾸고 되돌린다
        byte[] ci = jdbc.queryForObject("SELECT CI_HASH FROM MBR_MEMBER WHERE MEMBER_ID = 1", byte[].class);
        Map<String, Object> d = jdbc.queryForMap("SELECT EMAIL_ENC, MOBILE_PHONE_NUMBER_ENC FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = 1");
        jdbc.update("UPDATE MBR_MEMBER SET CI_HASH = ? WHERE MEMBER_ID = 1", hasher.ci("DEMO-CI-1"));
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE MEMBER_ID = 1",
                cipher.encrypt("demo@monowave.test"), cipher.encrypt("01012340001"));
        try {
            assertThat(postJson("/api/members/account/find-email", null, demoVerify("DEMO_MEMBER")).getResponse().getContentAsString()).contains("\"found\":true");
            assertThat(postJson("/api/members/account/find-email", null, demoVerify("NEW_PERSON")).getResponse().getContentAsString()).contains("\"found\":false");
            assertThat(mvc.perform(post("/api/members/identity-verifications/x/demo-subject").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"subject\":\"OTHER\"}")).andReturn().getResponse().getStatus()).isEqualTo(400);
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET CI_HASH = ? WHERE MEMBER_ID = 1", ci);
            jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE MEMBER_ID = 1",
                    d.get("EMAIL_ENC"), d.get("MOBILE_PHONE_NUMBER_ENC"));
        }
    }

    private Cookie demoVerify(String subject) throws Exception {
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON)
                .content("{\"method\":\"MOBILE_PHONE\",\"purpose\":\"FIND_EMAIL\"}")).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        assertThat(mvc.perform(post("/api/members/identity-verifications/" + txn + "/demo-subject").contentType(MediaType.APPLICATION_JSON)
                .content("{\"subject\":\"" + subject + "\"}")).andReturn().getResponse().getStatus()).isEqualTo(204);
        return mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_IDV");
    }

    // ---- 가입 약관 버전 ----

    @Test
    @DisplayName("가입: 동의 행 문서 버전은 서버 설정값(본문 값은 쓰지 않음), 동의하지 않은 선택 항목은 NULL, 약한 비밀번호는 400")
    void signupTermsVersion() throws Exception {
        Member m = newMember();
        Map<String, String> v = new java.util.HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT CONSENT_ITEM_CD, TERMS_VER FROM MBR_CONSENT WHERE MEMBER_ID = ?", m.id()))
            v.put((String) r.get("CONSENT_ITEM_CD"), (String) r.get("TERMS_VER"));
        assertThat(v.get("TERMS_OF_SERVICE")).isEqualTo("2026-12-25");
        assertThat(v.get("PRIVACY_NOTICE")).isEqualTo("2026-12-25");
        assertThat(v.get("MARKETING_PRIVACY_COLLECTION")).isEqualTo("2026-12-01");
        assertThat(v.get("ADVERTISING_EMAIL")).isNull();

        MvcResult weak = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify("JOIN", person("CI-" + UUID.randomUUID(), newPhone(), "최하늘"), null))
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"weak" + UUID.randomUUID().toString().substring(0, 6) + "@example.com\","
                        + "\"password\":\"abcdefgh\",\"consents\":[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true},{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true}]}")).andReturn();
        assertThat(code(weak)).isEqualTo("PASSWORD_RULE_VIOLATION");
    }
}
