package com.shop.admin;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.member.idv.FakeIdentityVerificationClient;
import com.shop.member.idv.IdentityResult;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 고객 요청을 관리자가 대신 처리 (구현 IM-882 A~IM-885 B). 회원은 테스트마다 새로 가입시킨다.
 * 관리자 1 최고 관리자, 7 고객 응대 겸 MD, 21 물류.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AdminMemberRequestTest {

    static final String CH = "X-Sales-Channel";
    static final String PW = "Shop!2026pw";
    static final String ADMIN_PW = "Shop!Pass2026";
    static final String VERIFIED = "\"verification\": {\"method\": \"SIGNUP_INFO\", \"note\": \"가입일과 최근 주문일 일치\"}";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeIdentityVerificationClient idv;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    List<Map<String, Object>> savedAdmins;

    record Member(long id, String no, String email, String access, Cookie refresh) {}

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()).contentType(MediaType.APPLICATION_JSON);
        }
    }

    private long maxCodeId;

    @BeforeEach
    void admins() {
        maxCodeId = jdbc.queryForObject("SELECT COALESCE(MAX(VERIFICATION_CODE_ID), 0) FROM SYS_VERIFICATION_CODE", Long.class);
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 7, 21)");
        for (long id : List.of(1L, 7L, 21L))
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    passwords.encode(ADMIN_PW), cipher.encrypt(phone(id)), id);
        jdbc.update("UPDATE SYS_VERIFICATION_CODE SET CREATED_AT = CREATED_AT - INTERVAL 2 MINUTE");   // 다시 보내기 60초 간격을 기다리지 않게
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCodeId);   // 남기면 1분 안에 같은 관리자로 로그인하는 다음 시험이 429가 됨
        for (Map<String, Object> a : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ? WHERE ADMIN_USER_ID = ?",
                    a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"), a.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), a.get("ADMIN_USER_ID"));
    }

    @Test
    @DisplayName("모두 로그아웃: 열려 있던 토큰도 바로 401, 재발급 401, 사유 ADMIN·작업 로그에 확인 방법. 다시 로그인하면 쓸 수 있음. 확인 방법이나 메모가 없으면 400")
    void logoutAll() throws Exception {
        Member m = join();
        me(m.access()).andExpect(status().isOk());
        Login cs = login("md.kim", 7);
        String url = "/api/admin/members/" + m.no() + "/logout-all";
        mvc.perform(cs.with(post(url)).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(cs.with(post(url)).content("{\"verification\": {\"method\": \"CALLBACK\", \"note\": \" \"}}")).andExpect(status().isBadRequest());
        me(m.access()).andExpect(status().isOk());
        mvc.perform(cs.with(post(url)).content("{" + VERIFIED + "}")).andExpect(status().isOk()).andExpect(jsonPath("$.loggedOut").value(true));
        me(m.access()).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(post("/api/members/token/refresh").header(CH, "PC").cookie(m.refresh())).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForList("SELECT DISTINCT REFRESH_TOKEN_REVOCATION_REASON_CD FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN'", String.class, m.id())).containsExactly("ADMIN");
        assertThat(log(m.id())).contains("PROXY_REQUEST:7:", "모든 기기 로그아웃", "가입 정보 대조", "가입일과 최근 주문일 일치");
        mvc.perform(cs.with(post(url)).content("{" + VERIFIED + "}")).andExpect(status().isOk()).andExpect(jsonPath("$.loggedOut").value(false));
        me(again(m.email())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("탈퇴 대신 접수: 7일 유예·개시 구분 SELF, 상태 이력 행위자는 상담원, 모든 기기 로그아웃. 회원이 로그인해 철회. 두 번째 접수는 409")
    void withdrawal() throws Exception {
        Member m = join();
        Login cs = login("md.kim", 7);
        String url = "/api/admin/members/" + m.no() + "/withdrawal-requests";
        mvc.perform(cs.with(post(url)).content("{" + VERIFIED + ", \"reasonCd\": \"LOW_USAGE\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.memberStatusCd").value("WITHDRAWAL_PENDING")).andExpect(jsonPath("$.revocable").value(true));
        Map<String, Object> r = jdbc.queryForMap("SELECT WITHDRAWAL_TYPE_CD, WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID, TIMESTAMPDIFF(HOUR, WITHDRAWAL_REQUESTED_AT, WITHDRAWAL_SCHEDULED_AT) AS H FROM MBR_MEMBER WHERE MEMBER_ID = ?", m.id());
        assertThat(r.get("WITHDRAWAL_TYPE_CD")).isEqualTo("SELF");
        assertThat(r.get("WITHDRAWAL_PROCESSED_BY_ADMIN_USER_ID")).isNull();
        assertThat(((Number) r.get("H")).intValue()).isEqualTo(168);
        assertThat(jdbc.queryForObject("SELECT CONCAT(CREATED_BY_TYPE_CD, ':', CREATED_BY) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = ? ORDER BY STATUS_HIST_ID DESC LIMIT 1", String.class, m.id())).isEqualTo("ADMIN:7");
        assertThat(log(m.id())).contains("PROXY_REQUEST:7:", "탈퇴 대리 접수");
        mvc.perform(post("/api/members/token/refresh").header(CH, "PC").cookie(m.refresh())).andExpect(status().isUnauthorized());
        mvc.perform(cs.with(post(url)).content("{" + VERIFIED + "}")).andExpect(status().isConflict());
        String access = again(m.email());
        mvc.perform(post("/api/members/me/withdrawal/revoke").header("Authorization", "Bearer " + access).header(CH, "PC")).andExpect(status().is2xxSuccessful());
        assertThat(jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m.id())).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("광고 대신 거부: 이메일 동의가 거부로, 경로 ADMIN_PROXY·IP 없음, 처리 결과 통지 1건. 이미 거부면 바뀐 것 없음. 광고가 아닌 항목은 400")
    void refuseAds() throws Exception {
        Member m = join();
        Login cs = login("md.kim", 7);
        String url = "/api/admin/members/" + m.no() + "/ad-refusals";
        int before = notices(m.id());
        mvc.perform(cs.with(post(url)).content("{" + VERIFIED + ", \"items\": [\"BODY_INFORMATION\"]}")).andExpect(status().isBadRequest());
        mvc.perform(cs.with(post(url)).content("{" + VERIFIED + ", \"items\": [\"ADVERTISING_EMAIL\", \"ADVERTISING_SMS\"]}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.changedItems.length()").value(1)).andExpect(jsonPath("$.changedItems[0]").value("ADVERTISING_EMAIL"));
        Map<String, Object> c = jdbc.queryForMap("SELECT AGREED_YN, CONSENT_PATH_CD, SALES_CHANNEL_CD, REQUEST_IP, CREATED_BY_TYPE_CD, CREATED_BY FROM MBR_CONSENT WHERE MEMBER_ID = ? AND CONSENT_ITEM_CD = 'ADVERTISING_EMAIL' AND CURRENT_YN = 'Y'", m.id());
        assertThat(c).containsEntry("AGREED_YN", "N").containsEntry("CONSENT_PATH_CD", "ADMIN_PROXY").containsEntry("SALES_CHANNEL_CD", null)
                .containsEntry("REQUEST_IP", null).containsEntry("CREATED_BY_TYPE_CD", "ADMIN").containsEntry("CREATED_BY", "7");
        assertThat(notices(m.id())).isEqualTo(before + 1);
        mvc.perform(cs.with(post(url)).content("{" + VERIFIED + ", \"items\": [\"ADVERTISING_EMAIL\"]}")).andExpect(status().isOk()).andExpect(jsonPath("$.changedItems.length()").value(0));
        assertThat(notices(m.id())).isEqualTo(before + 1);
    }

    @Test
    @DisplayName("권한: 물류는 403, 고객 응대는 테스트 계정을 지정할 수 없고 최고 관리자만. 없는 회원번호 404")
    void permissions() throws Exception {
        Member m = join();
        String base = "/api/admin/members/" + m.no();
        Login wh = login("wh.ich", 21);
        mvc.perform(wh.with(post(base + "/logout-all")).content("{" + VERIFIED + "}")).andExpect(status().isForbidden());
        Login cs = login("md.kim", 7);
        mvc.perform(cs.with(get("/api/admin/members/request-options"))).andExpect(status().isOk()).andExpect(jsonPath("$.verificationMethods.CALLBACK").exists());
        mvc.perform(cs.with(post("/api/admin/members/M0000000000/logout-all")).content("{" + VERIFIED + "}")).andExpect(status().isNotFound());
        mvc.perform(cs.with(put(base + "/test-account")).content("{\"testAccount\": true, \"reason\": \"앱 심사\"}")).andExpect(status().isForbidden());
        Login root = login("admin.root", 1);
        mvc.perform(root.with(put(base + "/test-account")).content("{\"testAccount\": true}")).andExpect(status().isBadRequest());
        mvc.perform(root.with(put(base + "/test-account")).content("{\"testAccount\": true, \"reason\": \"앱 심사\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(true));
        assertThat(jdbc.queryForObject("SELECT TEST_ACCOUNT_YN FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m.id())).isEqualTo("Y");
        assertThat(log(m.id())).contains("UPDATE:1:", "테스트 계정 지정", "앱 심사");
        mvc.perform(root.with(put(base + "/test-account")).content("{\"testAccount\": true, \"reason\": \"앱 심사\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.changed").value(false));
    }

    @Test
    @DisplayName("동시성: 로그인 연장과 모두 로그아웃이 겹쳐도 살아남는 토큰이 없음 (10번)")
    void concurrentRefresh() throws Exception {
        Login cs = login("md.kim", 7);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < 10; i++) {
                Member m = join();
                CountDownLatch go = new CountDownLatch(1);
                Future<Integer> r = ex.submit(() -> {
                    go.await();
                    return mvc.perform(post("/api/members/token/refresh").header(CH, "PC").cookie(m.refresh())).andReturn().getResponse().getStatus();
                });
                Future<Integer> o = ex.submit(() -> {
                    go.await();
                    return mvc.perform(cs.with(post("/api/admin/members/" + m.no() + "/logout-all")).content("{" + VERIFIED + "}")).andReturn().getResponse().getStatus();
                });
                go.countDown();
                assertThat(r.get(60, TimeUnit.SECONDS)).isIn(200, 401);
                assertThat(o.get(60, TimeUnit.SECONDS)).isEqualTo(200);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_DEVICE_SESSION WHERE MEMBER_ID = ? AND DEVICE_SESSION_TYPE_CD = 'REFRESH_TOKEN' AND REFRESH_TOKEN_REVOKED_AT IS NULL", Integer.class, m.id())).isZero();
                me(m.access()).andExpect(status().isUnauthorized());
            }
        } finally {
            ex.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ 도우미

    @Test
    @DisplayName("계정 병합: 상담원이 신청하고 최고 관리자가 서류를 연 뒤 승인한다. 상담원은 승인할 수 없고 남의 신청 서류도 못 연다. 최고 관리자도 자기 신청은 승인하지 못한다. 연 것과 못 연 것이 접속 기록에 남는다")
    void accountMerge() throws Exception {
        Login cs = login("md.kim", 7), root = login("admin.root", 1);
        Member a = join(), b = join(), c = join(), d = join();
        mvc.perform(login("wh.ich", 21).with(get("/api/admin/account-merges"))).andExpect(status().isForbidden());

        int byRoot = askMerge(root, c, d);
        mvc.perform(cs.with(get("/api/admin/account-merges/" + byRoot + "/evidence"))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCESS_REASON_REQUIRED"));
        mvc.perform(cs.with(get("/api/admin/account-merges/" + byRoot + "/evidence")).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isForbidden());
        assertThat(access(7)).contains("FAILURE", "NO_PERMISSION");
        mvc.perform(cs.with(post("/api/admin/account-merges/" + byRoot + "/cancel")).content("{\"reason\": \"남의 신청\"}")).andExpect(status().isForbidden());
        mvc.perform(root.with(post("/api/admin/account-merges/" + byRoot + "/approve")).content(approval(root, byRoot))).andExpect(status().isConflict()).andExpect(jsonPath("$.reason").value("SAME_ADMIN"));
        mvc.perform(root.with(post("/api/admin/account-merges/" + byRoot + "/cancel")).content("{\"reason\": \"잘못 신청\"}")).andExpect(status().isOk()).andExpect(jsonPath("$.mergeStatusCd").value("CANCELED"));

        int id = askMerge(cs, a, b);
        String detail = mvc.perform(cs.with(get("/api/admin/account-merges/" + id))).andExpect(status().isOk()).andExpect(jsonPath("$.canOpenEvidence").value(true)).andExpect(jsonPath("$.canApprove").value(false))
                .andExpect(jsonPath("$.merge.sourceMemberNo").value(a.no())).andReturn().getResponse().getContentAsString();
        assertThat(detail).doesNotContain("evidenceFileUrl", "evidenceFileHash", "한소율", a.email());
        String body = approval(root, id);
        assertThat(access(1)).contains("SUCCESS", "accountMerge=" + id, String.valueOf(a.id()));
        mvc.perform(cs.with(post("/api/admin/account-merges/" + id + "/approve")).content(body)).andExpect(status().isForbidden());
        mvc.perform(root.with(post("/api/admin/account-merges/" + id + "/approve")).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.mergeStatusCd").value("COMPLETED"));
        mvc.perform(root.with(get("/api/admin/account-merges/" + id + "/evidence")).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isConflict());
        mvc.perform(root.with(get("/api/admin/account-merges?status=COMPLETED"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].accountMergeHistId").value(id));
        me(a.access()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("MEMBER_NOT_ACTIVE"));   // 남은 접속 표로도 쓰지 못한다
    }

    @Test
    @DisplayName("임직원 자격 끝내기의 권한: 물류는 목록도 못 본다. 상담원은 올리기만 하고 퇴사 처리와 결정은 못 한다. 최고 관리자도 임직원이 아닌 회원은 끝낼 수 없다")
    void employeeTerminationPermissions() throws Exception {
        Login cs = login("md.kim", 7), root = login("admin.root", 1);
        String no = join().no(), base = "/api/admin/members/" + no + "/employee";
        mvc.perform(login("wh.ich", 21).with(get("/api/admin/employee-terminations"))).andExpect(status().isForbidden());
        mvc.perform(cs.with(get("/api/admin/employee-terminations?status=REVIEWING"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").isNumber());
        mvc.perform(cs.with(post(base + "/resign")).content("{\"reason\": \"퇴사\"}")).andExpect(status().isForbidden());
        mvc.perform(cs.with(post("/api/admin/employee-terminations/1/decision")).content("{\"accept\": true, \"rowVersion\": 0}")).andExpect(status().isForbidden());
        String review = "{\"reasonCd\": \"FALSE_VERIFICATION\", \"reason\": \"신고\", \"evidence\": \"신고 기록\"}";
        mvc.perform(cs.with(post(base + "/review")).content(review)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMPLOYEE_STATE_CONFLICT"));
        mvc.perform(root.with(post(base + "/resign")).content("{\"reason\": \"퇴사\"}")).andExpect(status().isConflict());
        mvc.perform(root.with(post("/api/admin/employee-terminations/999999/decision")).content("{\"accept\": true, \"rowVersion\": 0}")).andExpect(status().isNotFound());
    }

    private int askMerge(Login l, Member source, Member target) throws Exception {
        String at = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).minusMinutes(1).withNano(0).toString();
        var json = new org.springframework.mock.web.MockMultipartFile("merge", "", "application/json", ("{\"sourceMemberNo\": \"" + source.no() + "\", \"targetMemberNo\": \"" + target.no()
                + "\", \"verificationMethodCd\": \"CUSTOMER_SERVICE_DOCUMENT\", \"identityVerifiedAt\": \"" + at + "\", \"sourceVerifiedAt\": \"" + at
                + "\", \"reasonCd\": \"DUPLICATE_SIGNUP\", \"reason\": \"같은 사람\", \"evidenceTypeCd\": \"BASIC_CERTIFICATE\", \"residentNoMasked\": true}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        // 근거: C34-050 — 정상 증빙 준비는 머리글뿐인 가짜 대신 쪽·본문·교차 참조가 있는 공용 PDF를 쓴다.
        var paper = new org.springframework.mock.web.MockMultipartFile("evidence", "a.pdf", "application/pdf", com.shop.EvidencePdfTestConfiguration.document());
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/admin/account-merges").file(json).file(paper)
                .cookie(l.session(), l.csrf()).header("X-CSRF-Token", l.csrf().getValue()).header("Idempotency-Key", UUID.randomUUID().toString())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return JsonPath.read(r.getResponse().getContentAsString(), "$.accountMergeHistId");
    }

    private String approval(Login l, int id) throws Exception {
        String seen = JsonPath.read(mvc.perform(l.with(get("/api/admin/account-merges/" + id))).andReturn().getResponse().getContentAsString(), "$.preview.fingerprint");
        var paper = mvc.perform(l.with(get("/api/admin/account-merges/" + id + "/evidence")).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(paper.getHeader("Cache-Control")).contains("no-store");
        return "{\"fingerprint\": \"" + seen + "\", \"evidenceHash\": \"" + paper.getHeader("X-Evidence-Hash") + "\"}";
    }

    private String access(long adminId) {
        return jdbc.queryForList("SELECT * FROM SYS_PII_ACCESS_LOG WHERE ADMIN_USER_ID = ? ORDER BY PII_ACCESS_LOG_ID DESC LIMIT 1", adminId).toString();
    }

    private org.springframework.test.web.servlet.ResultActions me(String access) throws Exception {
        return mvc.perform(get("/api/members/me").header("Authorization", "Bearer " + access));
    }

    private int notices(long memberId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'MBR_AD_CONSENT_RESULT' AND MEMBER_ID = ?", Integer.class, memberId);
    }

    private String log(long memberId) {
        return jdbc.queryForObject("SELECT CONCAT(ACTION_TYPE_CD, ':', ADMIN_USER_ID, ':', REFERENCE_JSON) FROM SYS_ADMIN_ACTION_LOG WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = ? ORDER BY ADMIN_ACTION_LOG_ID DESC LIMIT 1", String.class, memberId);
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + ADMIN_PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private String again(String email) throws Exception {
        MvcResult l = memberLogin(email);
        return JsonPath.read(l.getResponse().getContentAsString(), "$.accessToken");
    }

    private MvcResult memberLogin(String email) throws Exception {
        MvcResult l = mvc.perform(post("/api/members/login").header(CH, "PC").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"deviceIdentifier\":\"dev-request\"}")).andReturn();
        assertThat(l.getResponse().getStatus()).as(l.getResponse().getContentAsString()).isEqualTo(200);
        return l;
    }

    private Cookie verify(String ci) throws Exception {
        MvcResult s = mvc.perform(post("/api/members/identity-verifications").contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOBILE_PHONE\"}")).andReturn();
        String txn = JsonPath.read(s.getResponse().getContentAsString(), "$.transactionNo");
        idv.prepare(txn, new IdentityResult(true, null, "한소율", LocalDate.of(1995, 3, 9), "FEMALE", false,
                "010-6666-" + (1000 + Math.floorMod(ci.hashCode(), 9000)), "SKT", ci));
        return mvc.perform(post("/api/members/identity-verifications/" + txn + "/complete")).andReturn().getResponse().getCookie("SHOP_JOIN");
    }

    private Member join() throws Exception {
        String ci = "CI-" + UUID.randomUUID();
        String email = "c" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        StringBuilder c = new StringBuilder("[");
        Map<String, Boolean> items = new LinkedHashMap<>();
        items.put("TERMS_OF_SERVICE", true);
        items.put("PRIVACY_NOTICE", true);
        items.put("PRIVACY_USAGE_NOTICE", true);
        items.put("MARKETING_PRIVACY_COLLECTION", false);
        items.put("ADVERTISING_SMS", false);
        items.put("ADVERTISING_EMAIL", true);
        items.put("ADVERTISING_PUSH", false);
        items.put("NIGHT_ADVERTISING", false);
        items.put("BODY_INFORMATION", false);
        items.put("ADVERTISING_PLATFORM_SHARE", false);
        items.put("ANALYTICS_OVERSEAS_TRANSFER", false);
        items.put("REFUND_ACCOUNT_STORAGE", false);
        items.forEach((k, v) -> c.append(c.length() > 1 ? "," : "").append("{\"item\":\"").append(k).append("\",\"agreed\":").append(v).append("}"));
        c.append("]");
        MvcResult r = mvc.perform(post("/api/members/signup").header(CH, "PC").cookie(verify(ci)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + PW + "\",\"consents\":" + c + "}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        long id = jdbc.queryForObject("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?", Long.class,
                (String) JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo"));
        MvcResult l = memberLogin(email);
        return new Member(id, JsonPath.read(r.getResponse().getContentAsString(), "$.memberNo"), email,
                JsonPath.read(l.getResponse().getContentAsString(), "$.accessToken"), l.getResponse().getCookie("SHOP_RT"));
    }
}
