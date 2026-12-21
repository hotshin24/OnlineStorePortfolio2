package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.domain.AdminRoleRows.PermissionRow;
import com.shop.admin.domain.AdminRoleRows.RoleRow;
import com.shop.admin.service.AdminAccountService;
import com.shop.admin.service.AdminAccountService.ContactChanged;
import com.shop.admin.service.AdminAccountService.Reason;
import com.shop.admin.service.AdminAccountService.RoleGrant;
import com.shop.admin.service.AdminRoleService;
import com.shop.admin.service.AdminRoleService.PermissionsSaved;
import com.shop.admin.service.AdminRoleService.Review;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 계정 관리 마무리 (관리자 AD-12 A·AD-19 A·AD-25 A·AD-48 A·AD-49 A, 구현 IM-442 A~IM-449 A). 시각 2026-12-06 12:00 KST 고정.
 * 관리자 1 admin.root(최고 관리자), 9 qa.park(가격 결재, HTTP 테스트에서 개인정보 보호 담당 역할을 더 줌), 21 wh.ich·22 wh.bsn(물류).
 * 테스트 데이터 연락처 암호문은 표시용 값이라 쓰는 관리자는 실제 암호문·해시로 바꾸고 끝나면 되돌린다. 모두 커밋되므로 이번 행을 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdminRoleTest.FixedClock.class})
class AdminRoleTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long ROOT = 1, QA = 9, ICH = 21, BSN = 22;
    static final String PW = "Shop!Pass2026";

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(ZonedDateTime.of(NOW, KST).toInstant(), KST);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired AdminRoleService roles;
    @Autowired AdminAccountService accounts;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;

    long maxRole, maxHist, maxUserRole, maxSession, maxCode, maxSend, maxAccess, maxAction, maxKey;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        maxRole = max("ADMIN_ROLE_ID", "SYS_ADMIN_ROLE");
        maxHist = max("ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID", "SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST");
        maxUserRole = max("ADMIN_USER_ROLE_ID", "SYS_ADMIN_USER_ROLE");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxKey = max("RETIRED_KEY_ID", "SYS_RETIRED_KEY");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH, EMAIL_ENC, EMAIL_HASH,"
                + " HASH_KEY_VER, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER"
                + " WHERE ADMIN_USER_ID IN (1, 9, 21, 22)");
        String hash = passwords.encode(PW), ver = hasher.currentVersion();
        for (long id : new long[]{ROOT, QA, ICH, BSN})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?, EMAIL_ENC = ?,"
                            + " EMAIL_HASH = ?, HASH_KEY_VER = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), hasher.hmac(ver, phone(id)), cipher.encrypt(email(id)), hasher.hmac(ver, email(id)), ver, id);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ROLE_ID > ?", maxUserRole);
        jdbc.update("DELETE FROM SYS_ADMIN_ROLE_PERMISSION WHERE ADMIN_ROLE_ID > ?", maxRole);
        jdbc.update("DELETE FROM SYS_ADMIN_ROLE WHERE ADMIN_ROLE_ID > ?", maxRole);
        jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_ID > ?", maxKey);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        for (Map<String, Object> r : savedAdmins) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals("ADMIN_USER_ID")).toList();
            List<Object> args = new ArrayList<>(cols.stream().map(r::get).toList());
            args.add(r.get("ADMIN_USER_ID"));
            jdbc.update("UPDATE SYS_ADMIN_USER SET " + String.join(", ", cols.stream().map(c -> c + " = ?").toList()) + " WHERE ADMIN_USER_ID = ?", args.toArray());
        }
    }

    // ---------------------------------------------------------------- 연락처 (IM-443 A)

    @Test
    @DisplayName("연락처 변경: 휴대폰만 바꾸면 그 항목만·세션 종료, 본인 409, 다른 계정과 같은 휴대폰 409, 바뀐 것 없음 400, 이메일 지움")
    void contact() {
        long session = openSession(ICH);
        ContactChanged c = accounts.changeContact(ROOT, ICH, "010-1234-5678", null);
        assertThat(c.changedItems()).containsExactly("MOBILE_PHONE_NUMBER");
        assertThat(c.endedSessionCnt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT SESSION_END_REASON_CD FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID = ?", String.class, session)).isEqualTo("FORCED_TERMINATION");
        byte[] enc = jdbc.queryForObject("SELECT MOBILE_PHONE_NUMBER_ENC FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = ?", byte[].class, ICH);
        assertThat(cipher.decryptToString(enc)).isEqualTo("01012345678");
        assertError(() -> accounts.changeContact(ICH, ICH, "01099990000", null), ErrorCode.ADMIN_SELF_CHANGE);
        assertError(() -> accounts.changeContact(ROOT, ICH, phone(BSN), null), ErrorCode.ADMIN_ACCOUNT_DUPLICATE);
        assertError(() -> accounts.changeContact(ROOT, ICH, "01012345678", null), ErrorCode.ADMIN_INPUT_INVALID);
        assertThat(accounts.changeContact(ROOT, ICH, null, "").changedItems()).containsExactly("EMAIL");
        assertThat(jdbc.queryForObject("SELECT EMAIL_ENC IS NULL AND EMAIL_HASH IS NULL FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = ?", Boolean.class, ICH)).isTrue();
    }

    // ---------------------------------------------------------------- 역할 (IM-445 A, IM-446 A)

    @Test
    @DisplayName("역할: 만들기·이력, 코드 중복·재사용 금지 409, 이름 수정, 권한 표 저장(차이·이력, 조회 없는 동작 400), 사용 중지·재개, 보유자 있는 역할 중지 409, 자기 역할 409")
    void roleLifecycle() {
        RoleRow r = roles.create(ROOT, "WAREHOUSE_ASSIST", "창고 보조", "출고 조회만", null, null);
        assertThat(hist("ROLE_CREATED", r.adminRoleId)).isEqualTo(1);
        assertError(() -> roles.create(ROOT, "WAREHOUSE_ASSIST", "다시", null, null, null), ErrorCode.ADMIN_ROLE_DUPLICATE);
        jdbc.update("INSERT INTO SYS_RETIRED_KEY (RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL, SOURCE_TABLE_NM, SOURCE_ROW_ID, RETIREMENT_REASON_CD, SOURCE_CREATED_AT,"
                + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES ('ADMIN_ROLE_CD', 'OLD_ROLE', 'SYS_ADMIN_ROLE', 999, 'MASTER_PHYSICAL_DELETE', NOW(6), 'SYSTEM', 'TEST', NOW(6))");
        assertError(() -> roles.create(ROOT, "OLD_ROLE", "옛 역할", null, null, null), ErrorCode.ADMIN_ROLE_DUPLICATE);
        assertError(() -> roles.create(ROOT, "lower", "형식", null, null, null), ErrorCode.ADMIN_INPUT_INVALID);
        assertThat(roles.updateInfo(r.adminRoleId, "창고 보조 담당", null)).containsExactly("ROLE_NM");
        assertError(() -> roles.updateInfo(r.adminRoleId, "창고 보조 담당", "출고 조회만"), ErrorCode.ADMIN_INPUT_INVALID);

        long read = perm("DLV_SHIPMENT", "READ"), write = perm("DLV_SHIPMENT", "WRITE"), stat = perm("SYS_STAT_SALES", "EXPORT");
        PermissionsSaved s = roles.savePermissions(ROOT, r.adminRoleId, List.of(read, write), null, null);
        assertThat(s.added()).containsExactlyInAnyOrder(read, write);
        assertThat(hist("ROLE_PERMISSION_ADDED", r.adminRoleId)).isEqualTo(2);
        assertError(() -> roles.savePermissions(ROOT, r.adminRoleId, List.of(read, stat), null, null), ErrorCode.ADMIN_INPUT_INVALID);
        PermissionsSaved s2 = roles.savePermissions(ROOT, r.adminRoleId, List.of(read), null, null);
        assertThat(s2.removed()).containsExactly(write);
        assertThat(roles.role(r.adminRoleId).permissionIds()).containsExactly(read);

        RoleRow stopped = roles.stop(ROOT, r.adminRoleId, "PERMISSION_STRUCTURE_CHANGED", null);
        assertThat(stopped.useYn).isEqualTo("N");
        assertThat(hist("ROLE_STOPPED", r.adminRoleId)).isEqualTo(1);
        assertError(() -> roles.stop(ROOT, r.adminRoleId, "PERMISSION_STRUCTURE_CHANGED", null), ErrorCode.ADMIN_ACCOUNT_STATE);
        assertError(() -> roles.savePermissions(ROOT, r.adminRoleId, List.of(), null, null), ErrorCode.ADMIN_ACCOUNT_STATE);
        assertThat(roles.resume(ROOT, r.adminRoleId, null, null).useYn).isEqualTo("Y");
        assertThat(hist("ROLE_RESUMED", r.adminRoleId)).isEqualTo(1);
        assertError(() -> roles.resume(ROOT, r.adminRoleId, null, null), ErrorCode.ADMIN_ACCOUNT_STATE);

        long logistics = adminRoleId("LOGISTICS");
        assertError(() -> roles.stop(ROOT, logistics, "PERMISSION_STRUCTURE_CHANGED", null), ErrorCode.ADMIN_ROLE_IN_USE);
        assertError(() -> roles.savePermissions(ROOT, adminRoleId("SUPER_ADMIN"), List.of(read), null, null), ErrorCode.ADMIN_SELF_CHANGE);
        List<PermissionRow> perms = roles.permissions();
        assertThat(perms).isNotEmpty();
        assertThat(perms.stream().filter(p -> "DOWNLOAD".equals(p.permissionActionCd)).allMatch(p -> "Y".equals(p.piiYn))).isTrue();
    }

    @Test
    @DisplayName("정기 점검 대상: 회수되지 않은 역할 보유 줄 전부, 개인정보 권한 보유자에 최고 관리자, 처음이면 다음 예정일 오늘")
    void review() {
        Review r = roles.review();
        assertThat(r.targets()).hasSize(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_USER_ROLE WHERE REVOKED_AT IS NULL", Integer.class));
        assertThat(r.targets().stream().filter(t -> t.adminUserId == ROOT).allMatch(t -> t.piiPermission && t.isolationPermission)).isTrue();
        assertThat(r.piiHolderCnt()).isGreaterThanOrEqualTo(1);
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성: 같은 역할 권한 표 동시 저장 두 건 → 차례로 반영, 남은 행과 이력(추가 − 삭제)이 맞음")
    void concurrentSave() throws Exception {
        RoleRow r = roles.create(ROOT, "CONCURRENT_ROLE", "동시 저장", null, null, null);
        long read = perm("DLV_SHIPMENT", "READ"), write = perm("DLV_SHIPMENT", "WRITE"), inv = perm("INV_STOCK", "READ");
        List<String> outs = race(() -> roles.savePermissions(ROOT, r.adminRoleId, List.of(read, write), null, null),
                () -> roles.savePermissions(ROOT, r.adminRoleId, List.of(read, inv), null, null));
        assertThat(outs).containsOnly("OK");
        List<Long> left = roles.role(r.adminRoleId).permissionIds();
        assertThat(java.util.Set.copyOf(left)).isIn(java.util.Set.of(read, write), java.util.Set.of(read, inv));
        for (long p : new long[]{read, write, inv}) {
            int added = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_ROLE_ID = ? AND ADMIN_PERMISSION_ID = ? AND ACCESS_RIGHT_CHANGE_TYPE_CD = 'ROLE_PERMISSION_ADDED'", Integer.class, r.adminRoleId, p);
            int removed = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_ROLE_ID = ? AND ADMIN_PERMISSION_ID = ? AND ACCESS_RIGHT_CHANGE_TYPE_CD = 'ROLE_PERMISSION_REMOVED'", Integer.class, r.adminRoleId, p);
            assertThat(added - removed).isEqualTo(left.contains(p) ? 1 : 0);
        }
    }

    @Test
    @DisplayName("동시성: 역할 사용 중지와 그 역할 부여가 동시에 → 하나만 성공, 사용 중지됐는데 보유자가 있는 상태는 없음")
    void stopVersusGrant() throws Exception {
        RoleRow r = roles.create(ROOT, "RACE_ROLE", "경쟁", null, null, null);
        List<String> outs = race(() -> roles.stop(ROOT, r.adminRoleId, "PERMISSION_STRUCTURE_CHANGED", null),
                () -> accounts.grantRole(ROOT, ICH, new RoleGrant(r.adminRoleId, null, null), new Reason("DUTY_CHANGED", null)));
        assertThat(outs).containsExactlyInAnyOrder("OK", outs.contains("ADMIN_ROLE_IN_USE") ? "ADMIN_ROLE_IN_USE" : "ADMIN_INPUT_INVALID");
        String use = jdbc.queryForObject("SELECT USE_YN FROM SYS_ADMIN_ROLE WHERE ADMIN_ROLE_ID = ?", String.class, r.adminRoleId);
        int holders = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_ROLE_ID = ? AND REVOKED_AT IS NULL", Integer.class, r.adminRoleId);
        assertThat("N".equals(use) && holders > 0).isFalse();
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 계정 목록·상세 접속 기록(사유 SYSTEM_OPERATION, 상세 ADMIN_SELF), 권한 없는 물류 403·실패 행, 연락처 변경 작업 로그, 보호 담당 점검 완료 201·역할 저장 403")
    void http() throws Exception {
        Login root = login("admin.root", ROOT);
        mvc.perform(root.with(get("/api/admin/admin-users").param("status", "ACTIVE"))).andExpect(status().isOk());
        Map<String, Object> bulk = lastAccess();
        assertThat(bulk.get("ACCESS_TYPE_CD")).isEqualTo("BULK_VIEW");
        assertThat(bulk.get("ACCESS_REASON_CD")).isEqualTo("SYSTEM_OPERATION");
        assertThat(bulk.get("QUERY_CONDITION_CN").toString()).contains("상태=ACTIVE");
        mvc.perform(root.with(get("/api/admin/admin-users/" + ICH))).andExpect(status().isOk());
        Map<String, Object> view = lastAccess();
        assertThat(view.get("SUBJECT_TYPE_CD")).isEqualTo("ADMIN_SELF");
        assertThat(view.get("SUBJECT_REF_VAL")).isEqualTo(String.valueOf(ICH));
        mvc.perform(root.with(put("/api/admin/admin-users/" + BSN + "/contact")).contentType(MediaType.APPLICATION_JSON).content("{\"email\": \"bsn.new@shop.test\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.changedItems[0]").value("EMAIL"));
        Map<String, Object> act = jdbc.queryForMap("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID DESC LIMIT 1", maxAction);
        assertThat(act.get("ACTION_TYPE_CD")).isEqualTo("UPDATE");
        assertThat(act.get("REFERENCE_JSON").toString()).contains("EMAIL").doesNotContain("bsn.new");

        Login ich = login("wh.ich", ICH);
        mvc.perform(ich.with(get("/api/admin/admin-users"))).andExpect(status().isForbidden());
        assertThat(lastAccess().get("FAILURE_REASON_CD")).isEqualTo("NO_PERMISSION");

        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, ?, '2026-12-01 00:00:00', 1, 'SYSTEM', 'TEST', NOW(6))", QA, adminRoleId("PRIVACY_OFFICER"));
        Login qa = login("qa.park", QA);
        mvc.perform(qa.with(get("/api/admin/permission-review"))).andExpect(status().isOk());
        mvc.perform(qa.with(post("/api/admin/permission-review/complete")).contentType(MediaType.APPLICATION_JSON).content("{\"memoCn\": \"정기 점검\\n이상 없음\"}"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND ACTION_TYPE_CD = 'PERMISSION_REVIEW' AND ADMIN_USER_ID = ?",
                Integer.class, maxAction, QA)).isEqualTo(1);
        mvc.perform(qa.with(put("/api/admin/admin-roles/" + adminRoleId("LOGISTICS") + "/permissions")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"permissionIds\": []}")).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- 도우미

    private long openSession(long adminId) {
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, LOGIN_IP,"
                + " USER_AGENT_VAL, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, RANDOM_BYTES(32), ?, ?, ?, '127.0.0.1', 'test', 'SYSTEM', 'TEST', NOW(6))",
                adminId, NOW.minusMinutes(5), NOW.plusHours(10), NOW.minusMinutes(1));
        return max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
    }

    private int hist(String type, long adminRoleId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ACCESS_RIGHT_CHANGE_TYPE_CD = ? AND ADMIN_ROLE_ID = ?", Integer.class, type, adminRoleId);
    }

    private long perm(String menu, String action) {
        return jdbc.queryForObject("SELECT ADMIN_PERMISSION_ID FROM SYS_ADMIN_PERMISSION WHERE MENU_CD = ? AND PERMISSION_ACTION_CD = ?", Long.class, menu, action);
    }

    private long adminRoleId(String cd) {
        return jdbc.queryForObject("SELECT ADMIN_ROLE_ID FROM SYS_ADMIN_ROLE WHERE ROLE_CD = ?", Long.class, cd);
    }

    private Map<String, Object> lastAccess() {
        return jdbc.queryForMap("SELECT * FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ? ORDER BY PII_ACCESS_LOG_ID DESC LIMIT 1", maxAccess);
    }

    private static List<String> race(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> fs = new ArrayList<>();
        for (Callable<?> c : List.of(a, b))
            fs.add(ex.submit(() -> {
                go.await();
                try {
                    c.call();
                    return "OK";
                } catch (BusinessException e) {
                    return e.code().name();
                }
            }));
        go.countDown();
        List<String> out = new ArrayList<>();
        for (Future<String> f : fs) out.add(f.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        return out;
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}")).andExpect(status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    private static String email(long id) {
        return "admin" + id + "@shop.test";
    }

    private static void assertError(Runnable r, ErrorCode code) {
        try {
            r.run();
        } catch (BusinessException e) {
            assertThat(e.code()).as(e.getMessage()).isEqualTo(code);
            return;
        }
        throw new AssertionError("오류가 나지 않음: " + code);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
