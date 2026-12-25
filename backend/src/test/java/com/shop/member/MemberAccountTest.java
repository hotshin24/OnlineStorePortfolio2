package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.member.service.MemberAccountService;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 회원 탈퇴·내 정보 변경 (구현 결정 IM-237 A~IM-247 A). 회원은 테스트마다 새로 가입시킨다(이메일·CI 무작위).
 * 시계는 실제 시각에서 시작하고(토큰 검증기가 실제 시각으로 만료를 본다), 탈퇴 확정은 스레드별로 앞당긴 시각을 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, MemberAccountTest.Clocks.class, com.shop.MapperPause.class})
class MemberAccountTest {

    static final String CH = "X-Sales-Channel";
    static final String PW = "Shop!2026pw";
    /** CI마다 다른 전화번호. 해시로 만들면 가끔 겹쳐 가입이 409가 된다. 같은 CI로 다시 가입하면 같은 번호다 */
    private static final Map<String, Integer> PHONES = new java.util.LinkedHashMap<>();
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /** 기본은 실제 시각 + 오프셋, 스레드마다 따로 덮어쓸 수 있다 (철회 vs 확정 동시성) */
    static class TestClock extends Clock {
        volatile Duration offset = Duration.ZERO;
        final ThreadLocal<Duration> local = new ThreadLocal<>();
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() {
            Duration d = local.get();
            return Instant.now().plus(d != null ? d : offset);
        }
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
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;
    @Autowired TestClock clock;
    @Autowired MemberWithdrawalBatchService batch;
    @Autowired MemberAccountService accounts;
    @Autowired NotificationService notifications;
    @Autowired PlatformTransactionManager tm;
    @Autowired com.shop.member.service.AuthService auth;
    @Autowired com.shop.notification.service.NotificationSender sender;

    @BeforeEach
    void reset() {
        clock.offset = Duration.ZERO;
    }

    // ---- 도움 함수 ----

    record Member(long id, String email, String ci, String access) {}

    private Cookie verify(String ci) throws Exception {
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}")).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, "이서연", LocalDate.of(1993, 7, 2), "FEMALE", false,
                "010-5555-" + PHONES.computeIfAbsent(ci, k -> 1000 + PHONES.size()), "KT", ci));
        MvcResult c = mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn();
        return c.getResponse().getCookie("SHOP_JOIN");
    }

    private long signup(String ci, String email, boolean analyticsConsent) throws Exception {
        long id = signup(ci, email, "");
        // 해외 분석 동의는 이제 받지 않으므로(결정 48번 B) 전에 동의한 회원을 행으로 만든다
        if (analyticsConsent) jdbc.update("INSERT INTO MBR_CONSENT (MEMBER_ID, CONSENT_ITEM_CD, CURRENT_YN, AGREED_YN, TERMS_VER, CONSENT_CHANGED_AT, CONSENT_PATH_CD, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES (?, 'ANALYTICS_OVERSEAS_TRANSFER', 'Y', 'Y', '2026-12-01', NOW(6), 'JOIN', 'SYSTEM', 'test')", id);
        return id;
    }

    private long signup(String ci, String email, String extraConsent) throws Exception {
        String consents = "[{\"item\":\"TERMS_OF_SERVICE\",\"agreed\":true,\"termsVer\":\"2026.12\"},"
                + "{\"item\":\"PRIVACY_NOTICE\",\"agreed\":true,\"termsVer\":\"2026.12\"}"
                + extraConsent + "]";
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify(ci)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"consents\":" + consents + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        String no = JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo");
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class, no);
        return id;
    }

    private String login(String email, String password, String device) throws Exception {
        MvcResult r = mvc.perform(post("/api/members/login").header(CH, "APP").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"deviceIdentifier\":\"" + device + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return JsonPath.read(r.getResponse().getContentAsString(), "$.accessToken");
    }

    private Member newMember(boolean analyticsConsent) throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        String email = "w" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        long id = signup(ci, email, analyticsConsent);
        return new Member(id, email, ci, login(email, PW, "dev-a"));
    }

    private MvcResult call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, String access, String json) throws Exception {
        b.header(CH, "PC").header("Authorization", "Bearer " + access);
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(json);
        return mvc.perform(b).andReturn();
    }

    private static String code(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$.code");
    }

    private String status(long id) {
        return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, id);
    }

    private List<String> statusHist(long id) {
        return jdbc.queryForList("SELECT CONCAT(COALESCE(BEFORE_STATUS_CD, '-'), '>', AFTER_STATUS_CD) FROM SYS_STATUS_HIST"
                + " WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID", String.class, id);
    }

    private int liveTokens(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN' AND REFRESH_TOKEN_REVOKED_AT IS NULL",
                Integer.class, id);
    }

    // ---- 탈퇴 신청·유예·철회 ----

    @Test
    @DisplayName("탈퇴 신청: 7일 유예, 다른 기기 토큰 폐기, 유예 중 허용 목록 밖 403, 철회 안내는 한 번, 철회하면 정상")
    void withdrawalRequestAndRevoke() throws Exception {
        Member m = newMember(false);
        login(m.email(), PW, "dev-b");
        assertThat(liveTokens(m.id())).isEqualTo(2);

        MvcResult bad = call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\",\"reasonCd\":\"OTHER\"}");
        assertThat(bad.getResponse().getStatus()).isEqualTo(400);
        assertThat(code(bad)).isEqualTo("WITHDRAWAL_REASON_INVALID");
        for (String no : List.of("ADMIN_FRAUD", "NO_SUCH_REASON"))   // 직권 탈퇴 전용 사유와 없는 값은 고객이 고를 수 없다 (C-131 A, STB-87)
            assertThat(code(call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\",\"reasonCd\":\"" + no + "\"}")))
                    .isEqualTo("WITHDRAWAL_REASON_INVALID");

        MvcResult r = call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\",\"reasonCd\":\"OTHER\",\"reasonDesc\":\"사이즈가 늘 안 맞아요\"}");
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM MBR_MEMBER WHERE MEMBER_ID = ?", m.id());
        assertThat(row.get("MEMBER_STATUS_CD")).isEqualTo("WITHDRAWAL_PENDING");
        assertThat(row.get("WITHDRAWAL_TYPE_CD")).isEqualTo("SELF");
        LocalDateTime req = (LocalDateTime) row.get("WITHDRAWAL_REQUESTED_AT");
        assertThat((LocalDateTime) row.get("WITHDRAWAL_SCHEDULED_AT")).isEqualTo(req.plusDays(7));   // 7×24시간 (C-127)
        // 신청한 기기(dev-a)만 남고 dev-b 계열은 탈퇴 신청으로 폐기 (C-184, IM-240 A)
        assertThat(liveTokens(m.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND REFRESH_TOKEN_REVOCATION_REASON_CD = 'WITHDRAWAL_REQUESTED'",
                Integer.class, m.id())).isEqualTo(1);

        // 유예 중: 허용 목록 밖은 403, 내 정보·탈퇴 상태는 통과
        MvcResult blocked = call(patch("/api/members/me"), m.access(), "{\"nickname\":\"유예중\"}");
        assertThat(blocked.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(blocked)).isEqualTo("MEMBER_WITHDRAWAL_PENDING");
        assertThat(code(call(get("/api/members/orders"), m.access(), null))).isEqualTo("MEMBER_WITHDRAWAL_PENDING");
        assertThat(call(get("/api/members/me"), m.access(), null).getResponse().getStatus()).isEqualTo(200);
        MvcResult s1 = call(get("/api/members/me/withdrawal"), m.access(), null);
        assertThat((Boolean) JsonPath.read(s1.getResponse().getContentAsString(), "$.prompt")).isTrue();
        assertThat((Boolean) JsonPath.read(s1.getResponse().getContentAsString(), "$.revocable")).isTrue();
        MvcResult s2 = call(get("/api/members/me/withdrawal"), m.access(), null);
        assertThat((Boolean) JsonPath.read(s2.getResponse().getContentAsString(), "$.prompt")).isFalse();   // 한 번만 (C-129)

        assertThat(call(post("/api/members/me/withdrawal/revoke"), m.access(), null).getResponse().getStatus()).isEqualTo(204);
        row = jdbc.queryForMap("SELECT * FROM MBR_MEMBER WHERE MEMBER_ID = ?", m.id());
        assertThat(row.get("MEMBER_STATUS_CD")).isEqualTo("ACTIVE");
        assertThat(row.get("WITHDRAWAL_REQUESTED_AT")).isNull();
        assertThat(row.get("WITHDRAWAL_REASON_CN")).isNull();
        assertThat(row.get("WITHDRAWAL_REVOCATION_PROMPTED_AT")).isNull();
        assertThat(row.get("WITHDRAWAL_REVOKED_AT")).isNotNull();
        assertThat(statusHist(m.id())).containsExactly("->ACTIVE", "ACTIVE>WITHDRAWAL_PENDING", "WITHDRAWAL_PENDING>ACTIVE");   // IM-238 A
        // 철회 뒤 다시 철회는 409, 기능은 다시 열림
        assertThat(code(call(post("/api/members/me/withdrawal/revoke"), m.access(), null))).isEqualTo("WITHDRAWAL_NOT_REVOCABLE");
        assertThat(call(patch("/api/members/me"), m.access(), "{\"nickname\":\"돌아옴" + m.id() % 1000 + "\"}").getResponse().getStatus()).isEqualTo(204);
        // 판매 채널 헤더는 필수
        assertThat(mvc.perform(get("/api/members/me/withdrawal").header("Authorization", "Bearer " + m.access())).andReturn()
                .getResponse().getStatus()).isEqualTo(400);
    }

    // ---- 탈퇴 확정·재가입 ----

    @Test
    @DisplayName("탈퇴 확정 배치: 비식별화, 상세·로그인 계정·기기 삭제, 알림 정리, 외부 분석 판정, 같은 CI 재가입에 제한 만료일 복사")
    void withdrawalConfirmAndRejoin() throws Exception {
        Member a = newMember(false);
        Member b = newMember(true);   // 국외 이전 동의 이력 있음 → 요청 대기 (IM-242 A)
        // a의 알림: 끝난 행(이메일 변경 인증번호 이메일, 수신처 해시 있음)과 대기 행
        assertThat(call(post("/api/members/me/email-change"), a.access(), "{\"email\":\"n" + a.id() + "@example.org\"}").getResponse().getStatus()).isEqualTo(204);
        new TransactionTemplate(tm).executeWithoutResult(s -> notifications.request(NotificationType.ORD_ORDER_RECEIPT, Recipient.member(a.id()),
                "TEST_WD:" + a.id(), "ORD_ORDER", 1L, Map.of()));
        byte[] ciA = jdbc.queryForObject("SELECT CI_HASH FROM MBR_MEMBER WHERE MEMBER_ID = ?", byte[].class, a.id());

        for (Member m : List.of(a, b))
            assertThat(call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\",\"reasonCd\":\"LOW_USAGE\"}").getResponse().getStatus()).isEqualTo(200);

        // 동의 행의 요청 IP: a는 확정 때 비우고, 이미 탈퇴한 회원의 남은 값은 배치가 정리한다 (STB-70)
        jdbc.update("UPDATE MBR_CONSENT SET REQUEST_IP = '203.0.113.7' WHERE MEMBER_ID = ?", a.id());
        String evidence = "SELECT CONSENT_ITEM_CD, AGREED_YN, TERMS_VER, CONSENT_CHANGED_AT, CONSENT_PATH_CD FROM MBR_CONSENT WHERE MEMBER_ID = ? ORDER BY CONSENT_ID";
        List<Map<String, Object>> evidenceBefore = jdbc.queryForList(evidence, a.id());
        jdbc.update("UPDATE MBR_MEMBER SET MANUAL_GRADE_YN = 'Y', MANUAL_GRADE_END_DT = '2099-01-01', MANUAL_GRADE_REASON_CN = '보상' WHERE MEMBER_ID = ?", a.id());
        clock.offset = Duration.ofDays(6);   // 예정 전: 대상 아님
        batch.confirmWithdrawals();
        assertThat(status(a.id())).isEqualTo("WITHDRAWAL_PENDING");

        clock.offset = Duration.ofDays(7).plusMinutes(1);
        batch.confirmWithdrawals();
        LocalDate today = LocalDateTime.now(clock).toLocalDate();
        Map<String, Object> ra = jdbc.queryForMap("SELECT * FROM MBR_MEMBER WHERE MEMBER_ID = ?", a.id());
        assertThat(ra.get("MEMBER_STATUS_CD")).isEqualTo("WITHDRAWN");
        assertThat(ra.get("CI_HASH")).isNull();
        assertThat((byte[]) ra.get("REJOIN_CHECK_CI_HASH")).isEqualTo(ciA);
        assertThat(ra.get("MEMBER_NM")).isNull();
        assertThat(ra.get("BIRTH_DT")).isNull();
        assertThat(ra.get("LAST_ACTIVITY_AT")).isNull();
        assertThat(ra.get("WITHDRAWAL_REASON_CD")).isEqualTo("LOW_USAGE");   // 통계용으로 남김 (C-133)
        assertThat(jdbc.queryForObject("SELECT REJOIN_BENEFIT_RESTRICTION_END_DT FROM MBR_MEMBER WHERE MEMBER_ID = ?", LocalDate.class, a.id()))
                .isEqualTo(today.plusMonths(6));
        assertThat(ra.get("ANALYTICS_DATA_DELETION_STATUS_CD")).isEqualTo("NOT_TRANSFERRED");
        assertThat(ra.get("ANALYTICS_IDENTIFIER_VAL")).isNull();
        Map<String, Object> rb = jdbc.queryForMap("SELECT * FROM MBR_MEMBER WHERE MEMBER_ID = ?", b.id());
        assertThat(rb.get("ANALYTICS_DATA_DELETION_STATUS_CD")).isEqualTo("PENDING");
        assertThat(rb.get("ANALYTICS_IDENTIFIER_VAL")).isNotNull();   // 삭제 확인 때 지운다 (C-135)
        assertThat(ra.get("MANUAL_GRADE_YN")).isEqualTo("N");        // 수동 등급 사유(자유 글)도 비움 (구현 IM-671 A)
        assertThat(ra.get("MANUAL_GRADE_REASON_CN")).isNull();
        for (String t : List.of("MBR_MEMBER_DETAIL", "MBR_LOGIN_ACCOUNT", "MBR_DEVICE_SESSION", "MBR_MEMBER_GRADE_CHANGE_HIST"))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + t + " WHERE MEMBER_ID = ?", Integer.class, a.id())).as(t).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ?", Integer.class, a.id())).isEqualTo(2);   // 동의 행은 남김
        String open = "SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = ? AND (CURRENT_YN = 'Y' OR REQUEST_IP IS NOT NULL OR LAST_NOTICE_SENT_AT IS NOT NULL)";
        assertThat(jdbc.queryForObject(open, Integer.class, a.id())).isZero();
        assertThat(jdbc.queryForList(evidence, a.id())).isEqualTo(evidenceBefore);
        jdbc.update("UPDATE MBR_CONSENT SET REQUEST_IP = '203.0.113.7' WHERE MEMBER_ID = ?", a.id());   // 예전에 확정된 회원처럼
        clock.offset = Duration.ofDays(8).plusMinutes(1);   // 하루 한 번 작업이라 같은 날 두 번째 실행은 건너뛴다 (BT-14 A)
        assertThat(batch.confirmWithdrawals().batchRunStatusCd).isEqualTo("SUCCEEDED");
        clock.offset = Duration.ofDays(7).plusMinutes(1);
        assertThat(jdbc.queryForObject(open, Integer.class, a.id())).isZero();
        assertThat(jdbc.queryForList(evidence, a.id())).isEqualTo(evidenceBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_JOIN_ATTRIBUTION WHERE MEMBER_ID = ?", Integer.class, a.id())).isEqualTo(1);
        assertThat(statusHist(a.id())).containsExactly("->ACTIVE", "ACTIVE>WITHDRAWAL_PENDING", "WITHDRAWAL_PENDING>WITHDRAWN");
        // 알림: 대기 행 취소, 모든 행 수신처 해시 NULL (C-262)
        assertThat(jdbc.queryForObject("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", String.class,
                "TEST_WD:" + a.id())).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID = ?", Integer.class, a.id())).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID = ? AND RECIPIENT_HASH IS NOT NULL", Integer.class, a.id())).isZero();
        // 남은 액세스 토큰은 403 (탈퇴 회원)
        clock.offset = Duration.ZERO;
        assertThat(code(call(get("/api/members/me"), a.access(), null))).isEqualTo("MEMBER_NOT_ACTIVE");

        // 같은 CI로 재가입: 새 회원 ID, 제한 만료일 복사 (39-2, C-134), 이메일도 다시 쓸 수 있음
        long again = signup(a.ci(), a.email(), false);
        assertThat(again).isNotEqualTo(a.id());
        assertThat(jdbc.queryForObject("SELECT NEW_MEMBER_BENEFIT_RESTRICTION_END_DT FROM MBR_MEMBER WHERE MEMBER_ID = ?", LocalDate.class, again))
                .isEqualTo(today.plusMonths(6));

        // 재가입 판별 해시 정리 (MBR_PII_PURGE, IM-243 A): 만료 다음 날부터. DB 이벤트 프로시저라 DB 날짜 기준으로 맞춘다
        String back = "UPDATE MBR_MEMBER SET WITHDRAWN_AT = NOW(6) - INTERVAL 200 DAY, REJOIN_BENEFIT_RESTRICTION_END_DT = CURDATE() - INTERVAL ? DAY,"
                + " WITHDRAWAL_REQUESTED_AT = NOW(6) - INTERVAL 207 DAY, WITHDRAWAL_SCHEDULED_AT = NOW(6) - INTERVAL 200 DAY WHERE MEMBER_ID = ?";
        jdbc.update(back, 1, b.id());   // 어제 만료 → 지움
        jdbc.update(back, 0, a.id());   // 오늘 만료 → 당일까지 남김 (C-140 A)
        long maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        jdbc.execute("CALL MBR_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(jdbc.queryForObject("SELECT REJOIN_CHECK_CI_HASH FROM MBR_MEMBER WHERE MEMBER_ID = ?", byte[].class, b.id())).isNull();
        assertThat(jdbc.queryForObject("SELECT REJOIN_CHECK_CI_HASH FROM MBR_MEMBER WHERE MEMBER_ID = ?", byte[].class, a.id())).isNotNull();
        assertThat(jdbc.queryForObject("SELECT BATCH_RUN_STATUS_CD FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID"
                + " WHERE j.JOB_CD = 'MBR_PII_PURGE' AND r.BATCH_RUN_ID > ?", String.class, maxRun)).isEqualTo("SUCCEEDED");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? AND BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'MBR_PII_PURGE')", maxRun);
    }

    // ---- 비밀번호·닉네임·이메일 ----

    @Test
    @DisplayName("비밀번호 변경: 지금 비밀번호 확인, 지금·직전 재사용 금지, 모든 기기 폐기와 이 기기의 새 토큰, 변경 사실만 로그, 다음에 하기")
    void changePassword() throws Exception {
        Member m = newMember(false);
        login(m.email(), PW, "dev-b");
        String next = "Winter#Coat27";
        assertThat(code(call(post("/api/members/me/password"), m.access(), "{\"currentPassword\":\"wrong-pass\",\"newPassword\":\"" + next + "\"}")))
                .isEqualTo("PASSWORD_MISMATCH");
        assertThat(code(call(post("/api/members/me/password"), m.access(), "{\"currentPassword\":\"" + PW + "\",\"newPassword\":\"" + PW + "\"}")))
                .isEqualTo("PASSWORD_REUSED");
        MvcResult changed = call(post("/api/members/me/password"), m.access(), "{\"currentPassword\":\"" + PW + "\",\"newPassword\":\"" + next + "\"}");
        assertThat(changed.getResponse().getStatus()).isEqualTo(200);
        String fresh = JsonPath.read(changed.getResponse().getContentAsString(), "$.accessToken");   // 이 기기도 앞 토큰은 막히고 새 토큰을 받는다 (비밀번호-토큰 수정 A)
        Map<String, Object> acc = jdbc.queryForMap("SELECT * FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ?", m.id());
        assertThat(acc.get("PREVIOUS_PASSWORD_HASH")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT NEXT_PASSWORD_CHANGE_NOTICE_DT FROM MBR_LOGIN_ACCOUNT WHERE MEMBER_ID = ?", LocalDate.class, m.id()))
                .isEqualTo(LocalDate.now(clock).plusDays(90));
        assertThat(liveTokens(m.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND REFRESH_TOKEN_REVOCATION_REASON_CD = 'PASSWORD_CHANGED'", Integer.class, m.id()))
                .isEqualTo(2);
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_LOGIN_ACCOUNT' AND TARGET_ROW_ID = ?",
                ((Number) acc.get("LOGIN_ACCOUNT_ID")).longValue());
        assertThat(log.get("CHANGED_COLUMN_JSON").toString()).contains("PASSWORD_HASH");
        assertThat(log.get("AFTER_VALUE_JSON").toString()).contains("null");   // 변경 사실만 (26-1)
        assertThat(log.get("CREATED_BY_TYPE_CD")).isEqualTo("MEMBER");
        // 직전 비밀번호로 되돌리기도 금지 (6-2)
        assertThat(code(call(post("/api/members/me/password"), fresh, "{\"currentPassword\":\"" + next + "\",\"newPassword\":\"" + PW + "\"}")))
                .isEqualTo("PASSWORD_REUSED");
        login(m.email(), next, "dev-c");
        MvcResult later = call(post("/api/members/me/password/notice-later"), fresh, null);
        assertThat(later.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("닉네임 변경: 다른 회원이 쓰면 409, 이전·이후 값을 데이터 변경 로그에")
    void changeNickname() throws Exception {
        Member a = newMember(false);
        Member b = newMember(false);
        String nick = "니트" + (a.id() % 100000);
        assertThat(call(patch("/api/members/me"), a.access(), "{\"nickname\":\"" + nick + "\"}").getResponse().getStatus()).isEqualTo(204);
        assertThat(code(call(patch("/api/members/me"), b.access(), "{\"nickname\":\"" + nick + "\"}"))).isEqualTo("NICKNAME_IN_USE");
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER_DETAIL' AND TARGET_ROW_ID = ?", a.id());
        assertThat(log.get("AFTER_VALUE_JSON").toString()).contains(nick);
        assertThat(log.get("CHANGE_CHANNEL_CD")).isEqualTo("SCREEN");
    }

    @Test
    @DisplayName("이메일 변경: 새 주소로 인증번호, 틀리면 400, 맞으면 바뀌고 새 이메일로 로그인")
    void changeEmail() throws Exception {
        Member m = newMember(false);
        Member other = newMember(false);
        assertThat(code(call(post("/api/members/me/email-change"), m.access(), "{\"email\":\"" + other.email() + "\"}"))).isEqualTo("EMAIL_IN_USE");
        String next = "new" + m.id() + "@example.org";
        assertThat(call(post("/api/members/me/email-change"), m.access(), "{\"email\":\"" + next + "\"}").getResponse().getStatus()).isEqualTo(204);
        assertThat(code(call(post("/api/members/me/email-change"), m.access(), "{\"email\":\"" + next + "\"}"))).isEqualTo("VERIFICATION_TOO_SOON");
        String sent = vendor.lastCode(next);
        String wrong = sent.equals("000000") ? "111111" : "000000";
        assertThat(code(call(post("/api/members/me/email-change/confirm"), m.access(), "{\"code\":\"" + wrong + "\"}"))).isEqualTo("EMAIL_CHANGE_CODE_INVALID");
        assertThat(call(post("/api/members/me/email-change/confirm"), m.access(), "{\"code\":\"" + sent + "\"}").getResponse().getStatus()).isEqualTo(204);
        Map<String, Object> d = jdbc.queryForMap("SELECT * FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", m.id());
        assertThat(cipher.decryptToString((byte[]) d.get("EMAIL_ENC"))).isEqualTo(next);
        assertThat(d.get("EMAIL_VERIFIED_YN")).isEqualTo("Y");
        assertThat(jdbc.queryForObject("SELECT FAILED_ATTEMPT_CNT FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_PURPOSE_CD = 'EMAIL_CHANGE' AND TARGET_ID = ?"
                + " AND VERIFIED_AT IS NOT NULL", Integer.class, m.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER_DETAIL' AND TARGET_ROW_ID = ?"
                + " AND JSON_CONTAINS(CHANGED_COLUMN_JSON, '\"EMAIL_ENC\"')", Integer.class, m.id())).isEqualTo(1);
        login(next, PW, "dev-x");
    }

    // ---- 동시성 ----

    @Test
    @DisplayName("동시성: 확정 예정 시각 무렵 철회와 확정 배치가 함께 와도 한쪽만 성공한다")
    void revokeVersusConfirm() throws Exception {
        Member m = newMember(false);
        call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\"}");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<Boolean> revoke = pool.submit(() -> {
                clock.local.set(Duration.ofDays(7).minusSeconds(5));   // 철회는 예정 5초 전 시각
                go.await();
                try {
                    accounts.revokeWithdrawal(m.id());
                    return true;
                } catch (com.shop.common.web.BusinessException e) {
                    return false;
                } finally {
                    clock.local.remove();
                }
            });
            Future<?> confirm = pool.submit(() -> {
                clock.local.set(Duration.ofDays(7).plusSeconds(5));    // 배치는 예정 5초 뒤 시각
                go.await();
                try {
                    return batch.confirmWithdrawals();
                } finally {
                    clock.local.remove();
                }
            });
            go.countDown();
            boolean revoked = revoke.get();
            confirm.get();
            String st = status(m.id());
            assertThat(st).isEqualTo(revoked ? "ACTIVE" : "WITHDRAWN");
            List<String> hist = statusHist(m.id());
            assertThat(hist).hasSize(3);
            assertThat(hist.get(2)).isIn("WITHDRAWAL_PENDING>ACTIVE", "WITHDRAWAL_PENDING>WITHDRAWN");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시성: 두 회원이 같은 새 이메일로 동시에 확인하면 하나만 바뀌고 다른 쪽은 409")
    void sameEmailConcurrently() throws Exception {
        Member a = newMember(false);
        Member b = newMember(false);
        String shared = "shared" + UUID.randomUUID().toString().substring(0, 6) + "@example.org";
        assertThat(call(post("/api/members/me/email-change"), a.access(), "{\"email\":\"" + shared + "\"}").getResponse().getStatus()).isEqualTo(204);
        String codeA = vendor.lastCode(shared);
        assertThat(call(post("/api/members/me/email-change"), b.access(), "{\"email\":\"" + shared + "\"}").getResponse().getStatus()).isEqualTo(204);
        String codeB = vendor.lastCode(shared);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> fs = new ArrayList<>();
            for (Member[] pair : List.of(new Member[]{a}, new Member[]{b})) {
                Member m = pair[0];
                String c = m == a ? codeA : codeB;
                fs.add(pool.submit(() -> {
                    go.await();
                    return call(post("/api/members/me/email-change/confirm"), m.access(), "{\"code\":\"" + c + "\"}").getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> f : fs) codes.add(f.get());
            assertThat(codes).containsExactlyInAnyOrder(204, 409);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_MEMBER_DETAIL WHERE EMAIL_HASH = ?", Integer.class,
                    hasher.hmac(hasher.currentVersion(), shared))).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- 잠금 순서: 언제나 회원 행 먼저 (STB-49, STB-51) ----

    @Test
    @DisplayName("잠금 순서: 로그인이 회원 행을 고치기 직전에 같은 회원이 비밀번호를 바꿔도 교착 없이 둘 다 성공")
    void loginWhilePasswordChange() throws Exception {
        Member m = newMember(false);
        com.shop.MapperPause.Race r = com.shop.MapperPause.race("touchActivity",
                () -> auth.login(m.email(), PW, "APP", "dev-race", "127.0.0.1"),
                () -> { accounts.changePassword(m.id(), null, null, PW, "Next!2026pw", "127.0.0.1"); return true; });
        assertThat(r.holder().error()).isNull();
        assertThat(r.intruder().error()).isNull();
        assertThat(liveTokens(m.id())).isZero();   // 먼저 끝난 로그인의 토큰도 비밀번호 변경이 폐기한다
        login(m.email(), "Next!2026pw", "dev-after");
    }

    @Test
    @DisplayName("잠금 순서: 토큰 재발급이 회원 행을 고치기 직전에 같은 회원이 비밀번호를 바꿔도 교착 없이 둘 다 성공")
    void refreshWhilePasswordChange() throws Exception {
        Member m = newMember(false);
        String token = auth.login(m.email(), PW, "APP", "dev-race", "127.0.0.1").refreshToken();
        com.shop.MapperPause.Race r = com.shop.MapperPause.race("touchActivity",
                () -> auth.refresh(token, "127.0.0.1"),
                () -> { accounts.changePassword(m.id(), null, null, PW, "Next!2026pw", "127.0.0.1"); return true; });
        assertThat(r.holder().error()).isNull();
        assertThat(r.intruder().error()).isNull();
        assertThat(liveTokens(m.id())).isZero();
    }

    @Test
    @DisplayName("잠금 순서: 알림톡 실패로 문자를 새로 넣기 직전에 그 회원의 탈퇴가 확정돼도 교착 없이 둘 다 끝나고, 새 문자는 보내지 않는다")
    void fallbackWhileWithdrawal() throws Exception {
        Member m = newMember(false);
        long id = accepted(m, new TransactionTemplate(tm).execute(s -> notifications.request(NotificationType.DLV_DELIVERED, Recipient.member(m.id()),
                "DLV_DELIVERED:race" + m.id(), "DLV_SHIPMENT_WAYBILL", 900_000 + m.id(), Map.of("주문번호", "20261207-RACE01", "배송완료일", "2026-12-07"))));
        vendor.prepareResultFailure(phoneOf(m), "ALIMTALK", "CHANNEL_UNAVAILABLE");
        com.shop.MapperPause.Race r = com.shop.MapperPause.race("insertSend", () -> sender.inquire(id), () -> confirmLater(30));
        assertBothDone(m, r);
        assertThat(jdbc.queryForList("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE FALLBACK_OF_NOTIFICATION_SEND_ID = ?", String.class, id))
                .containsExactly("CANCELED");
    }

    @Test
    @DisplayName("잠금 순서: 광고 수신 결과 통지의 도달을 동의 행에 적기 직전에 그 회원의 탈퇴가 확정돼도 교착 없이 둘 다 끝난다")
    void consentResultWhileWithdrawal() throws Exception {
        String ci = "CI-" + UUID.randomUUID(), email = "w" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        long memberId = signup(ci, email, ",{\"item\":\"ADVERTISING_EMAIL\",\"agreed\":true,\"termsVer\":\"2026.12\"}");
        Member m = new Member(memberId, email, ci, login(email, PW, "dev-a"));
        long id = accepted(m, jdbc.queryForObject("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID = ? AND NOTIFICATION_TYPE_CD = 'MBR_AD_CONSENT_RESULT'",
                Long.class, memberId));
        assertBothDone(m, com.shop.MapperPause.race("markResultNotified", () -> sender.inquire(id), () -> confirmLater(31)));
        assertThat(jdbc.queryForMap("SELECT NOTIFICATION_SEND_STATUS_CD, BUSINESS_APPLIED_AT IS NOT NULL AS APPLIED FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = ?", id))
                .containsEntry("NOTIFICATION_SEND_STATUS_CD", "DELIVERED").containsEntry("APPLIED", 1L);
    }

    /** 그 발송 행을 업체 접수까지 보내고 탈퇴를 신청한다 */
    private long accepted(Member m, long sendId) throws Exception {
        String key = jdbc.queryForObject("SELECT SEND_KEY_VAL FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = ?", String.class, sendId);
        for (var c : sender.claim(5, key)) assertThat(sender.send(c)).isTrue();
        assertThat(jdbc.queryForObject("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID = ?", String.class, sendId)).isEqualTo("ACCEPTED");
        assertThat(call(post("/api/members/me/withdrawal"), m.access(), "{\"password\":\"" + PW + "\"}").getResponse().getStatus()).isEqualTo(200);
        return sendId;
    }

    private String phoneOf(Member m) {
        return cipher.decryptToString(jdbc.queryForObject("SELECT MOBILE_PHONE_NUMBER_ENC FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = ?", byte[].class, m.id())).replaceAll("[^0-9]", "");
    }

    /** 확정 작업은 하루에 한 번만 돌아서 시험마다 다른 날을 준다 */
    private Object confirmLater(int days) {
        clock.local.set(Duration.ofDays(days));
        try {
            return batch.confirmWithdrawals();
        } finally {
            clock.local.remove();
        }
    }

    private void assertBothDone(Member m, com.shop.MapperPause.Race r) {
        assertThat(r.holder().error()).isNull();
        assertThat(r.holder().value()).isEqualTo(true);
        assertThat(r.intruder().error()).isNull();
        assertThat(((com.shop.batch.BatchRunRow) r.intruder().value()).failureCnt).isZero();
        assertThat(status(m.id())).isEqualTo("WITHDRAWN");
    }

    @SuppressWarnings("unused")
    private static boolean same(byte[] a, byte[] b) {
        return Arrays.equals(a, b);
    }
}
