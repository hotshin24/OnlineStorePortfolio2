package com.shop.admin;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.admin.service.AdminAccountService;
import com.shop.admin.service.AdminAccountService.*;
import com.shop.admin.service.AdminInactiveLockService;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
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

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 계정 관리 (구현 결정 IM-201 A~IM-211 A). 테스트 데이터 관리자 1 = 최고 관리자(역할 1, 권한 1~15), 7 = MD(계정 권한 없음).
 * 시각은 2026-12-06 12:00 KST. 모두 커밋되므로 끝나면 이번에 만든 계정·부여 행·이력·세션·실행 행을 지우고 관리자 행을 되돌린다.
 * DB 이벤트 프로시저(V14)는 DB 시각 NOW()를 쓰므로 그 시험 행은 DB 시각 기준으로 넣는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdminAccountTest.Clocks.class})
class AdminAccountTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026";
    static final String NEW_PW = "Fresh#Wind2027";

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource ds;
    @Autowired MovableClock clock;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired AdminAccountService accounts;
    @Autowired AdminInactiveLockService inactive;

    long maxUser, maxRole, maxScope, maxHist, maxSession, maxCode, maxLog, maxRun;
    List<Map<String, Object>> savedAdmins;
    int seq = 0;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxUser = max("ADMIN_USER_ID", "SYS_ADMIN_USER");
        maxRole = max("ADMIN_USER_ROLE_ID", "SYS_ADMIN_USER_ROLE");
        maxScope = max("ADMIN_USER_SCOPE_ID", "SYS_ADMIN_USER_SCOPE");
        maxHist = max("ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID", "SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        savedAdmins = jdbc.queryForList("SELECT * FROM SYS_ADMIN_USER");
        String hash = passwords.encode(PW);
        for (long id : new long[]{1, 7})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(String.format("0109000%04d", id)), id);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID > ?", maxHist);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ROLE_ID > ?", maxRole);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_SCOPE_ID > ?", maxScope);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE ADMIN_USER_ID > ?", maxUser);   // 인증번호·임시 비밀번호 발송 행 (IM-233 A)
        jdbc.update("DELETE FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID > ?", maxUser);
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_USER_STATUS_CD = ?, LOCK_REASON_CD = ?, STATUS_CHANGED_AT = ?, MOBILE_PHONE_NUMBER_ENC = ?, PASSWORD_HASH = ?,"
                            + " PASSWORD_CHANGED_AT = ?, PREVIOUS_PASSWORD_HASH_JSON = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_AUTHENTICATION_FAILED_AT = ?, LAST_LOGIN_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("ADMIN_USER_STATUS_CD"), r.get("LOCK_REASON_CD"), r.get("STATUS_CHANGED_AT"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("PASSWORD_HASH"),
                    r.get("PASSWORD_CHANGED_AT"), r.get("PREVIOUS_PASSWORD_HASH_JSON"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_AUTHENTICATION_FAILED_AT"), r.get("LAST_LOGIN_AT"),
                    r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private <T> T as1(Supplier<T> work) {
        return ActorContext.callAs(Actor.admin(1), work);
    }

    private static Reason r(String cd) {
        return new Reason(cd, null);
    }

    /** 새 관리자 발급 (관리자 1이 발급, 역할·범위 없이) */
    private Created issue(String loginId) {
        seq++;
        String phone = String.format("0107%03d%04d", seq, (int) (System.nanoTime() % 10000));
        return as1(() -> accounts.create(1, new CreateInput(loginId, "T" + System.nanoTime() % 100000000, "시험 관리자", phone, null,
                List.of(), List.of(), null, null)));
    }

    private static ErrorCode code(Runnable r) {
        try {
            r.run();
        } catch (BusinessException e) {
            return e.code();
        }
        return null;
    }

    private Map<String, Object> user(long id) {
        return jdbc.queryForMap("SELECT * FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = ?", id);
    }

    private List<String> hists(long id) {
        return jdbc.queryForList("SELECT CONCAT(ACCESS_RIGHT_CHANGE_TYPE_CD, ':', ACCESS_RIGHT_CHANGE_REASON_CD) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST"
                + " WHERE TARGET_ADMIN_USER_ID = ? ORDER BY ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID", String.class, id);
    }

    private static String json(Object... kv) {
        StringBuilder b = new StringBuilder("{");
        for (int i = 0; i < kv.length; i += 2) {
            if (i > 0) b.append(", ");
            Object v = kv[i + 1];
            b.append('"').append(kv[i]).append("\": ").append(v instanceof String ? "\"" + v + "\"" : String.valueOf(v));
        }
        return b.append('}').toString();
    }

    private Login fullLogin(String loginId, String pw, String phone) throws Exception {
        MvcResult r = mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content(json("loginId", loginId, "password", pw)))
                .andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", sms.lastCode(phone))))
                .andExpect(status().isNoContent());
        return l;
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("고를 값(사용 중 역할·창고·브랜드)과 목록·상세의 이름: 목록 효력 역할 이름, 범위 대상 이름, 부여자·처리자 이름 (구현 IM-724 A)")
    @SuppressWarnings("unchecked")
    void optionsAndNames() {
        Options o = accounts.options();
        assertThat(o.roles()).anySatisfy(r -> assertThat(r.get("roleCd")).isEqualTo("SUPER_ADMIN"));
        assertThat(o.warehouses()).extracting(w -> w.get("warehouseCd")).contains("ICH01", "BSN01");
        assertThat(o.brands()).anySatisfy(b -> assertThat(b.get("brandNm")).isNotNull());
        String phone = String.format("0107%03d%04d", ++seq, (int) (System.nanoTime() % 10000));
        Created c = as1(() -> accounts.create(1, new CreateInput("names.t" + seq, "T" + System.nanoTime() % 100000000, "이름 시험", phone, null,
                List.of(new RoleGrant(3L, null, null)), List.of(new ScopeGrant("BRAND", "N", null, 1L, null, null), new ScopeGrant("WAREHOUSE", "N", 1L, null, null, null)),
                "HIRED", null)));
        Map<String, Object> row = accounts.list(null, "names.t" + seq, 10).getFirst();
        assertThat((String) row.get("roleNms")).contains("MD");
        Map<String, Object> d = accounts.detail(c.adminUserId());
        assertThat((List<Map<String, Object>>) d.get("scopes")).extracting(x -> x.get("warehouseNm")).contains("ICH01 이천 출고 센터");
        assertThat((List<Map<String, Object>>) d.get("scopes")).anySatisfy(x -> assertThat(x.get("brandNm")).isNotNull());
        assertThat((List<Map<String, Object>>) d.get("roles")).allSatisfy(x -> assertThat(x.get("grantedByAdminNm")).isNotNull());
        assertThat((List<Map<String, Object>>) d.get("hists")).allSatisfy(x -> assertThat(x.get("processedByAdminNm")).isNotNull());
    }

    @Test
    @DisplayName("발급 → 첫 로그인 비밀번호 변경 → 역할·범위 부여·기간 변경·회수 → 정지·해제 → 재설정 → 퇴사, 이력과 세션")
    void lifecycle() throws Exception {
        String phone = "01077770001";
        Created c = as1(() -> accounts.create(1, new CreateInput("md.lee", "E20261206", "이엠디", "010-7777-0001", "MD.Lee@Example.com",
                List.of(new RoleGrant(3L, null, null)), List.of(new ScopeGrant("BRAND", "N", null, 1L, null, null)), null, null)));
        long id = c.adminUserId();
        assertThat(c.adminUserStatusCd()).isEqualTo("PENDING");
        assertThat(c.adminUserRoleIds()).hasSize(1);
        assertThat(hists(id)).containsExactly("ACCOUNT_CREATED:HIRED", "ROLE_GRANTED:HIRED", "SCOPE_GRANTED:HIRED");
        String temp = sms.lastPassword(phone);
        assertThat(temp).isNotNull().hasSize(12);
        assertThat(user(id).get("PASSWORD_HASH").toString()).startsWith("$argon2id$").doesNotContain(temp);
        // 같은 로그인 ID·사번·휴대폰은 다시 쓸 수 없음
        assertThat(code(() -> as1(() -> accounts.create(1, new CreateInput("md.lee", "E1", "x", "01000000000", null, null, null, null, null)))))
                .isEqualTo(ErrorCode.ADMIN_ACCOUNT_DUPLICATE);
        assertThat(code(() -> as1(() -> accounts.create(1, new CreateInput("md.lee2", "E9", "x", "01077770001", null, null, null, null, null)))))
                .isEqualTo(ErrorCode.ADMIN_ACCOUNT_DUPLICATE);

        // 첫 로그인: 임시 비밀번호 → 2차 인증 → 비밀번호 변경 → 사용
        Login l = fullLogin("md.lee", temp, phone);
        MvcResult changedPassword = mvc.perform(l.with(post("/api/admin/auth/password")).contentType(MediaType.APPLICATION_JSON)
                .content(json("currentPassword", temp, "newPassword", NEW_PW))).andExpect(status().isNoContent()).andReturn();
        // 비밀번호 변경은 이전 세션을 종료하고 새 쿠키를 발급한다. 이후 역할 회수는 새 세션으로 확인한다.
        mvc.perform(l.with(get("/api/admin/me"))).andExpect(status().isUnauthorized());
        l = new Login(changedPassword.getResponse().getCookie("SHOP_ADMIN_SESSION"), l.csrf());
        assertThat(l.session()).isNotNull();
        mvc.perform(l.with(get("/api/admin/me"))).andExpect(status().isOk());
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ? AND ENDED_AT IS NULL", id)).isEqualTo(1);
        long endedAfterPassword = count("SELECT COUNT(*) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ? AND SESSION_END_REASON_CD = 'FORCED_TERMINATION'", id);
        assertThat(endedAfterPassword).isEqualTo(1);
        assertThat(user(id).get("ADMIN_USER_STATUS_CD")).isEqualTo("ACTIVE");

        // 본인 대상 금지 (IM-204 A)
        assertThat(code(() -> as1(() -> accounts.grantRole(1, 1, new RoleGrant(5L, null, null), r("TEMPORARY_DUTY")))))
                .isEqualTo(ErrorCode.ADMIN_SELF_CHANGE);
        // 임시 역할 부여 → 기간 연장 (IM-207 A)
        LocalDateTime to1 = NOW.plusDays(3);
        Granted g = as1(() -> accounts.grantRole(1, id, new RoleGrant(5L, null, to1), new Reason("TEMPORARY_DUTY", "12월 마감 지원")));
        assertThat(code(() -> as1(() -> accounts.grantRole(1, id, new RoleGrant(5L, null, null), r("TEMPORARY_DUTY")))))
                .isEqualTo(ErrorCode.ADMIN_GRANT_CONFLICT);
        assertThat(code(() -> as1(() -> accounts.changeRolePeriod(1, id, g.id(), null, NOW.minusMinutes(1), r("TEMPORARY_DUTY")))))
                .isEqualTo(ErrorCode.ADMIN_INPUT_INVALID);
        Granted ext = as1(() -> accounts.changeRolePeriod(1, id, g.id(), null, NOW.plusDays(10), r("TEMPORARY_DUTY")));
        assertThat(ext.validToAt()).isEqualTo(NOW.plusDays(10));
        assertThat(jdbc.queryForObject("SELECT AFTER_VALUE_JSON FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_USER_ROLE_ID = ?"
                + " AND ACCESS_RIGHT_CHANGE_TYPE_CD = 'ROLE_PERIOD_CHANGED'", String.class, g.id())).contains("2026-12-16 12:00:00");
        // 창고 범위: 전체 여부와 대상 모순은 400, 이천 창고 부여
        assertThat(code(() -> as1(() -> accounts.grantScope(1, id, new ScopeGrant("WAREHOUSE", "Y", 1L, null, null, null), r("DUTY_CHANGED")))))
                .isEqualTo(ErrorCode.ADMIN_INPUT_INVALID);
        Granted sg = as1(() -> accounts.grantScope(1, id, new ScopeGrant("WAREHOUSE", "N", 1L, null, null, null), r("DUTY_CHANGED")));

        // 역할 회수: 세션이 끊긴다 (IM-208 A)
        Changed rv = as1(() -> accounts.revokeRole(1, id, g.id(), "DUTY_CHANGED", r("DUTY_CHANGED")));
        assertThat(rv.endedSessionCnt()).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ? AND SESSION_END_REASON_CD = 'FORCED_TERMINATION'", id))
                .isEqualTo(endedAfterPassword + rv.endedSessionCnt());
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = ? AND ENDED_AT IS NULL", id)).isZero();
        mvc.perform(l.with(get("/api/admin/me"))).andExpect(status().isUnauthorized());
        assertThat(code(() -> as1(() -> accounts.revokeRole(1, id, g.id(), "DUTY_CHANGED", r("DUTY_CHANGED"))))).isEqualTo(ErrorCode.ADMIN_GRANT_CONFLICT);
        as1(() -> accounts.revokeScope(1, id, sg.id(), "OTHER", new Reason("OTHER", "마감 지원 끝")));

        // 관리자 정지 → 최고 관리자 아닌 계정 관리자는 해제 못함 → 최고 관리자 해제
        as1(() -> accounts.suspend(1, id, r("SECURITY_ACTION")));
        assertThat(user(id).get("LOCK_REASON_CD")).isEqualTo("ADMIN_SUSPENDED");
        as1(() -> accounts.grantRole(1, 7, new RoleGrant(2L, null, null), r("DUTY_CHANGED")));   // 관리자 7 = 계정·권한 관리
        assertThat(code(() -> ActorContext.callAs(Actor.admin(7), () -> accounts.unlock(7, id, r("SECURITY_ACTION")))))
                .isEqualTo(ErrorCode.ADMIN_PERMISSION_DENIED);
        assertThat(as1(() -> accounts.unlock(1, id, r("SECURITY_ACTION"))).adminUserStatusCd()).isEqualTo("ACTIVE");

        // 인증 실패 초과 잠금은 해제가 아니라 재설정으로 (AD-4 A)
        jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_USER_STATUS_CD = 'LOCKED', LOCK_REASON_CD = 'FAILED_ATTEMPT_LIMIT', CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 5 WHERE ADMIN_USER_ID = ?", id);
        assertThat(code(() -> as1(() -> accounts.unlock(1, id, r("SECURITY_ACTION"))))).isEqualTo(ErrorCode.ADMIN_ACCOUNT_STATE);
        Changed reset = as1(() -> accounts.resetPassword(1, id, r("SECURITY_ACTION")));
        assertThat(reset.adminUserStatusCd()).isEqualTo("PENDING");
        Map<String, Object> u = user(id);
        assertThat(u.get("LOCK_REASON_CD")).isNull();
        assertThat(u.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT")).isEqualTo(0);
        assertThat(u.get("PREVIOUS_PASSWORD_HASH_JSON").toString()).startsWith("[\"$argon2id$");
        assertThat(sms.lastPassword(phone)).isNotEqualTo(temp);

        // 퇴사: 남은 역할(MD)·범위(브랜드 1) 회수, 보유 기간, 되돌리지 않음
        Retired ret = as1(() -> accounts.retire(1, id, new Reason("RETIRED", "11월 퇴사")));
        assertThat(ret.revokedRoleCnt()).isEqualTo(1);
        assertThat(ret.revokedScopeCnt()).isEqualTo(1);
        assertThat(ret.piiRetentionEndDt()).isEqualTo(LocalDate.of(2026, 12, 6));
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ID = ? AND REVOKED_AT IS NULL", id)).isZero();
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ID = ? AND REVOCATION_REASON_CD = 'RETIRED'", id)).isEqualTo(1);
        assertThat(user(id).get("PII_RETENTION_REASON_CD")).isEqualTo("ADMIN_RETIRED");
        assertThat(code(() -> as1(() -> accounts.retire(1, id, new Reason("RETIRED", null))))).isEqualTo(ErrorCode.ADMIN_ACCOUNT_STATE);
        assertThat(code(() -> as1(() -> accounts.grantRole(1, id, new RoleGrant(3L, null, null), r("HIRED"))))).isEqualTo(ErrorCode.ADMIN_ACCOUNT_STATE);
        assertThat(hists(id)).containsExactly("ACCOUNT_CREATED:HIRED", "ROLE_GRANTED:HIRED", "SCOPE_GRANTED:HIRED", "ROLE_GRANTED:TEMPORARY_DUTY",
                "ROLE_PERIOD_CHANGED:TEMPORARY_DUTY", "SCOPE_GRANTED:DUTY_CHANGED", "ROLE_REVOKED:DUTY_CHANGED", "SCOPE_REVOKED:OTHER",
                "ACCOUNT_LOCKED:SECURITY_ACTION", "ACCOUNT_UNLOCKED:SECURITY_ACTION", "ACCOUNT_UNLOCKED:SECURITY_ACTION",
                "ACCOUNT_RETIRED:RETIRED", "ROLE_REVOKED:RETIRED", "SCOPE_REVOKED:RETIRED");
        // 상세: 연락처는 가림
        Map<String, Object> d = accounts.detail(id);
        assertThat(d.get("mobilePhoneMasked")).isEqualTo("010-****-0001");
        assertThat(d.get("emailMasked")).isEqualTo("m****@example.com");
        assertThat(d).doesNotContainKeys("mobilePhoneNumberEnc", "emailEnc");
    }

    @Test
    @DisplayName("장기 미사용 잠금 배치: 오래된 사용 계정 잠금·이력(처리 관리자 NULL) → 확인 내용과 해제 → 다음 날 다시 잠그지 않음")
    void inactiveLock() {
        long id = issue("cs.old").adminUserId();
        jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_USER_STATUS_CD = 'ACTIVE', STATUS_CHANGED_AT = '2026-08-01 10:00:00',"
                + " LAST_LOGIN_AT = '2026-08-01 10:00:00' WHERE ADMIN_USER_ID = ?", id);
        // 다른 사용 계정은 이번 판정에서 빼려고 지금 로그인으로 둔다 (끝나면 되돌림)
        jdbc.update("UPDATE SYS_ADMIN_USER SET LAST_LOGIN_AT = ? WHERE ADMIN_USER_ID <> ? AND ADMIN_USER_STATUS_CD = 'ACTIVE'", NOW, id);
        BatchRunRow run = inactive.lockInactive();
        assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
        Map<String, Object> u = user(id);
        assertThat(u.get("ADMIN_USER_STATUS_CD")).isEqualTo("LOCKED");
        assertThat(u.get("LOCK_REASON_CD")).isEqualTo("LONG_INACTIVE");
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE TARGET_ADMIN_USER_ID = ? AND ACCESS_RIGHT_CHANGE_TYPE_CD = 'ACCOUNT_LOCKED'"
                + " AND ACCESS_RIGHT_CHANGE_REASON_CD = 'LONG_INACTIVE' AND PROCESSED_BY_ADMIN_USER_ID IS NULL AND CREATED_BY_TYPE_CD = 'BATCH'", id)).isEqualTo(1);
        // 장기 미사용 해제는 확인 내용 필수
        assertThat(code(() -> as1(() -> accounts.unlock(1, id, r("SECURITY_ACTION"))))).isEqualTo(ErrorCode.ADMIN_INPUT_INVALID);
        as1(() -> accounts.unlock(1, id, new Reason("SECURITY_ACTION", "부서장 확인 12-06")));
        clock.set(NOW.plusDays(1));
        inactive.lockInactive();
        assertThat(user(id).get("ADMIN_USER_STATUS_CD")).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("동시성 ①: 같은 관리자에게 같은 역할을 동시에 두 번 → 하나만 부여, 나머지 409")
    void concurrentGrant() throws Exception {
        long id = issue("md.twin").adminUserId();
        List<Object> out = run2(() -> as1(() -> accounts.grantRole(1, id, new RoleGrant(3L, null, null), r("DUTY_CHANGED")).id()),
                () -> as1(() -> accounts.grantRole(1, id, new RoleGrant(3L, null, null), r("DUTY_CHANGED")).id()));
        assertThat(out).filteredOn(o -> o instanceof Long).hasSize(1);
        assertThat(out).filteredOn(o -> o == ErrorCode.ADMIN_GRANT_CONFLICT).hasSize(1);
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ID = ? AND ADMIN_ROLE_ID = 3 AND REVOKED_AT IS NULL", id)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE TARGET_ADMIN_USER_ID = ? AND ACCESS_RIGHT_CHANGE_TYPE_CD = 'ROLE_GRANTED'", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성 ②: 퇴사 vs 역할 부여 → 어느 쪽이 먼저든 퇴사 뒤 회수되지 않은 역할이 없음")
    void concurrentRetireAndGrant() throws Exception {
        long id = issue("md.leave").adminUserId();
        List<Object> out = run2(() -> as1(() -> accounts.retire(1, id, new Reason("RETIRED", null)).adminUserId()),
                () -> as1(() -> accounts.grantRole(1, id, new RoleGrant(4L, null, null), r("DUTY_CHANGED")).id()));
        assertThat(out.get(0)).isEqualTo(id);
        assertThat(out.get(1)).satisfiesAnyOf(o -> assertThat(o).isInstanceOf(Long.class), o -> assertThat(o).isEqualTo(ErrorCode.ADMIN_ACCOUNT_STATE));
        assertThat(user(id).get("ADMIN_USER_STATUS_CD")).isEqualTo("RETIRED");
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ID = ? AND REVOKED_AT IS NULL", id)).isZero();
    }

    @Test
    @DisplayName("HTTP: 권한 없는 관리자 403, 최고 관리자 목록·발급·상세")
    void http() throws Exception {
        Login md = fullLogin("md.kim", PW, "01090000007");
        mvc.perform(md.with(get("/api/admin/admin-users"))).andExpect(status().isForbidden());
        Login root = fullLogin("admin.root", PW, "01090000001");
        mvc.perform(root.with(get("/api/admin/admin-users").param("status", "RETIRED"))).andExpect(status().isOk());
        MvcResult c = mvc.perform(root.with(post("/api/admin/admin-users")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\": \"wh.new\", \"employeeNo\": \"E20261207\", \"adminNm\": \"물류 신입\", \"mobilePhone\": \"010-7777-0002\","
                                + " \"scopes\": [{\"scopeTypeCd\": \"WAREHOUSE\", \"allTargetYn\": \"N\", \"warehouseId\": 2}], \"roles\": [{\"adminRoleId\": 5}]}"))
                .andExpect(status().isCreated()).andReturn();
        long id = ((Number) JsonPath.read(c.getResponse().getContentAsString(), "$.adminUserId")).longValue();
        assertThat(c.getResponse().getContentAsString()).doesNotContain(sms.lastPassword("01077770002"));
        MvcResult d = mvc.perform(root.with(get("/api/admin/admin-users/" + id))).andExpect(status().isOk()).andReturn();
        assertThat((List<?>) JsonPath.read(d.getResponse().getContentAsString(), "$.roles")).hasSize(1);
        mvc.perform(root.with(post("/api/admin/admin-users/" + id + "/suspend")).contentType(MediaType.APPLICATION_JSON)
                .content(json("reasonCd", "SECURITY_ACTION"))).andExpect(status().isOk());
        mvc.perform(root.with(post("/api/admin/admin-users/1/suspend")).contentType(MediaType.APPLICATION_JSON)
                .content(json("reasonCd", "SECURITY_ACTION"))).andExpect(status().isConflict());
    }

    @Test
    @DisplayName("DB 이벤트 프로시저: 관리자 정리·퇴사자 연락처 파기·인증번호 정리, GET_LOCK 건너뜀, 월 파티션 추가·제거")
    void dbEvents() throws Exception {
        long id = issue("md.gone").adminUserId();
        // 90일 지난 종료 세션, 1년 지난 회수 역할, 3년 지난 이력, 파기 예정 지난 퇴사 계정, 7일 지난 인증번호 (DB 시각 기준)
        jdbc.update("INSERT INTO SYS_ADMIN_SESSION (ADMIN_USER_ID, SESSION_TOKEN_HASH, ISSUED_AT, ABSOLUTE_EXPIRES_AT, LAST_ACTIVITY_AT, LOGIN_IP,"
                + " ENDED_AT, SESSION_END_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, UNHEX(SHA2(UUID(), 256)), NOW(6) - INTERVAL 100 DAY,"
                + " NOW(6) - INTERVAL 99 DAY, NOW(6) - INTERVAL 100 DAY, '127.0.0.1', NOW(6) - INTERVAL 100 DAY, 'LOGOUT', 'ADMIN', '1')", id);
        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, REVOKED_AT, REVOKED_BY_ADMIN_USER_ID,"
                + " REVOCATION_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 7, NOW(6) - INTERVAL 500 DAY, 1, NOW(6) - INTERVAL 400 DAY, 1, 'DUTY_CHANGED', 'ADMIN', '1')", id);
        jdbc.update("INSERT INTO SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST (ACCESS_RIGHT_CHANGE_TYPE_CD, PROCESSED_AT, TARGET_ADMIN_USER_ID, ACCESS_RIGHT_CHANGE_REASON_CD,"
                + " PROCESSED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES ('ACCOUNT_UNLOCKED', NOW(6) - INTERVAL 4 YEAR, ?, 'SECURITY_ACTION', 1, 'ADMIN', '1')", id);
        jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_USER_STATUS_CD = 'RETIRED', PII_RETENTION_REASON_CD = 'ADMIN_RETIRED', PII_RETENTION_BASE_DT = CURDATE() - INTERVAL 1 DAY,"
                + " PII_RETENTION_END_DT = CURDATE() - INTERVAL 1 DAY WHERE ADMIN_USER_ID = ?", id);
        jdbc.update("INSERT INTO SYS_VERIFICATION_CODE (VERIFICATION_PURPOSE_CD, VERIFICATION_CHANNEL_CD, VERIFICATION_TARGET_TYPE_CD, TARGET_ID, RECIPIENT_HASH,"
                + " RECIPIENT_ENC, HASH_KEY_VER, VERIFICATION_CODE_HASH, EXPIRES_AT, ATTEMPT_LIMIT_CNT, FAILED_ATTEMPT_CNT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " VALUES ('ADMIN_LOGIN', 'SMS', 'ADMIN', ?, UNHEX(SHA2('x', 256)), X'01', 'v1', UNHEX(SHA2('1', 256)), NOW(6) - INTERVAL 10 DAY, 5, 0, 'ADMIN', '1')", id);

        jdbc.execute("CALL SYS_ADMIN_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> r1 = lastRun("SYS_ADMIN_RETENTION_PURGE");
        assertThat(r1.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(r1.get("RESULT_SUMMARY_JSON").toString()).contains("\"sessions\": 1").contains("\"userRoles\": 1").contains("\"permissionChangeHists\": 1");
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ID = ?", id)).isZero();

        jdbc.execute("CALL SYS_ADMIN_RETIRED_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> u = user(id);
        assertThat(u.get("MOBILE_PHONE_NUMBER_ENC")).isNull();
        assertThat(u.get("MOBILE_PHONE_NUMBER_HASH")).isNull();
        assertThat(u.get("PII_PURGED_AT")).isNotNull();
        assertThat(u.get("UPDATED_BY")).isEqualTo("SYS_ADMIN_RETIRED_PII_PURGE");
        assertThat(u.get("ADMIN_NM")).isEqualTo("시험 관리자");

        // 근거: BT-4 A·V346 — 현재 DB와 작업 코드로 만든 잠금을 다른 연결이 쥐면 건너뜀 행만 남긴다.
        try (Connection other = ds.getConnection(); Statement st = other.createStatement()) {
            try (var locked = st.executeQuery("SELECT GET_LOCK(CONCAT('BAT:', LEFT(SHA2(CONCAT(DATABASE(), ':', 'SYS_RETENTION_PURGE'), 256), 60)), 0)")) {
                assertThat(locked.next()).isTrue();
                assertThat(locked.getInt(1)).as("다른 연결이 현재 DB 작업 잠금을 획득").isEqualTo(1);
            }
            try {
                jdbc.execute("CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
                Map<String, Object> skipped = lastRun("SYS_RETENTION_PURGE");
                assertThat(skipped.get("BATCH_RUN_STATUS_CD")).isEqualTo("SKIPPED");
                assertThat(skipped.get("ERROR_SUMMARY_CN").toString()).contains("GET_LOCK");
            } finally {
                st.execute("SELECT RELEASE_LOCK(CONCAT('BAT:', LEFT(SHA2(CONCAT(DATABASE(), ':', 'SYS_RETENTION_PURGE'), 256), 60)))");
            }
        }
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);   // 같은 기준 일자 건너뜀을 피함
        // 지울 행 수: 이 테스트의 행 1 + 실제 DB 시각으로 7일이 지난 테스트 데이터 인증번호 행 (인증번호 행 1, 알림 IM-233 A 테스트 데이터)
        int due = count("SELECT COUNT(*) FROM SYS_VERIFICATION_CODE WHERE COALESCE(VERIFIED_AT, INVALIDATED_AT, EXPIRES_AT) < NOW(6) - INTERVAL 7 DAY");
        jdbc.execute("CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        Map<String, Object> r3 = lastRun("SYS_RETENTION_PURGE");
        assertThat(r3.get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
        assertThat(r3.get("RESULT_SUMMARY_JSON").toString()).contains("\"verificationCodes\": " + due).contains("\"memberStatusHists\": 0");
        assertThat(count("SELECT COUNT(*) FROM SYS_VERIFICATION_CODE WHERE TARGET_ID = ? AND VERIFICATION_TARGET_TYPE_CD = 'ADMIN'", id)).isZero();

        // 월 파티션: 시험 테이블에 40개월 전·이번 달 파티션 → 3개월 앞까지 3개 추가, 36개월 지난 1개 제거
        LocalDate first = jdbc.queryForObject("SELECT CAST(DATE_FORMAT(CURDATE(), '%Y-%m-01') AS DATE)", LocalDate.class);
        DateTimeFormatter ym = DateTimeFormatter.ofPattern("yyyyMM");
        LocalDate old = first.minusMonths(40);
        jdbc.execute("DROP TABLE IF EXISTS T_PARTITION_TEST");
        jdbc.execute("CREATE TABLE T_PARTITION_TEST (ID BIGINT NOT NULL, LOGGED_AT DATETIME(6) NOT NULL, PRIMARY KEY (ID, LOGGED_AT))"
                + " PARTITION BY RANGE COLUMNS (LOGGED_AT) (PARTITION p" + old.format(ym) + " VALUES LESS THAN ('" + old.plusMonths(1) + "'),"
                + " PARTITION p" + first.format(ym) + " VALUES LESS THAN ('" + first.plusMonths(1) + "'), PARTITION pmax VALUES LESS THAN (MAXVALUE))");
        try {
            List<Integer> res = jdbc.execute((Connection con) -> {
                try (var cs = con.prepareCall("{CALL SYS_PARTITION_MAINTAIN('T_PARTITION_TEST', 36, ?, ?)}")) {
                    cs.registerOutParameter(1, java.sql.Types.INTEGER);
                    cs.registerOutParameter(2, java.sql.Types.INTEGER);
                    cs.execute();
                    return List.of(cs.getInt(1), cs.getInt(2));
                }
            });
            assertThat(res).containsExactly(3, 1);
            assertThat(jdbc.queryForList("SELECT PARTITION_NAME FROM information_schema.PARTITIONS WHERE TABLE_SCHEMA = DATABASE()"
                    + " AND TABLE_NAME = 'T_PARTITION_TEST' ORDER BY PARTITION_ORDINAL_POSITION", String.class))
                    .containsExactly("p" + first.format(ym), "p" + first.plusMonths(1).format(ym), "p" + first.plusMonths(2).format(ym),
                            "p" + first.plusMonths(3).format(ym), "pmax");
        } finally {
            jdbc.execute("DROP TABLE IF EXISTS T_PARTITION_TEST");
        }
        // 실제 작업: 접속 기록·외부 인증 연동 로그는 이미 앞서 있으므로 지우거나 더할 것이 없을 수 있다
        jdbc.execute("CALL PARTITION_MAINTENANCE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(lastRun("PARTITION_MAINTENANCE").get("BATCH_RUN_STATUS_CD")).isEqualTo("SUCCEEDED");
    }

    @Test
    @DisplayName("정리 작업은 한 테이블이 실패해도 나머지를 계속하고 일부 실패로 끝난다 (STB-86, 배치 BT-19 A·BT-32 A)")
    void purgeContinuesOnTableFailure() {
        long maxRun = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        String keep = jdbc.queryForObject("SELECT ATTR1_VAL FROM SYS_CODE WHERE CODE_GROUP_CD = 'SYSTEM_POLICY' AND CODE_CD = 'VERIFICATION_CODE_RETENTION_PERIOD'", String.class);
        try {
            // 첫 단계(인증번호)의 정책값을 읽을 수 없게 하고, 뒤 단계가 지울 스타일 상태 이력을 하나 둔다
            jdbc.update("INSERT INTO SYS_RETIRED_KEY (RETIRED_KEY_TYPE_CD, RETIRED_KEY_VAL, SOURCE_TABLE_NM, SOURCE_ROW_ID, RETIREMENT_REASON_CD, SOURCE_CREATED_AT, CREATED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " VALUES ('STYLE_NO', 'STB86TEST', 'PRD_STYLE', 990086, 'PRE_APPROVAL_DELETE', NOW(6) - INTERVAL 2 YEAR, NOW(6) - INTERVAL 2 YEAR, 'ADMIN', '1')");
            jdbc.update("INSERT INTO SYS_STATUS_HIST (TARGET_TABLE_NM, TARGET_ROW_ID, STATUS_COLUMN_NM, AFTER_STATUS_CD, CHANGED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " VALUES ('PRD_STYLE', 990086, 'STYLE_STAGE_CD', 'READY', NOW(6) - INTERVAL 2 YEAR, 'ADMIN', '1')");
            jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = 'x' WHERE CODE_GROUP_CD = 'SYSTEM_POLICY' AND CODE_CD = 'VERIFICATION_CODE_RETENTION_PERIOD'");
            jdbc.execute("CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            Map<String, Object> r = lastRun("SYS_RETENTION_PURGE");
            assertThat(r.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
            assertThat(r.get("FAILURE_CNT")).isEqualTo(1);
            assertThat(r.get("FAILED_ITEM_JSON").toString()).contains("TABLE:SYS_VERIFICATION_CODE").contains("1644");
            assertThat(count("SELECT COUNT(*) FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = ?", 990086L)).isZero();

            // 두 번째 테이블의 보관 기간을 읽을 수 없어도 나머지 네 테이블은 처리한다
            jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = CONCAT('x', ATTR1_VAL) WHERE CODE_GROUP_CD = 'PII_RETENTION_REASON' AND CODE_CD = 'EXTERNAL_INTERFACE_LOG'");
            jdbc.execute("CALL PARTITION_MAINTENANCE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            Map<String, Object> p = lastRun("PARTITION_MAINTENANCE");
            assertThat(p.get("BATCH_RUN_STATUS_CD")).isEqualTo("PARTIALLY_FAILED");
            assertThat(p.get("FAILED_ITEM_JSON").toString()).contains("TABLE:MBR_EXTERNAL_IDENTITY_LOG");
            assertThat(p.get("RESULT_SUMMARY_JSON").toString()).contains("\"MBR_EXTERNAL_IDENTITY_LOG\": {\"added\": null")
                    .doesNotContain("\"SYS_DATA_CHANGE_LOG\": {\"added\": null").doesNotContain("\"SYS_PII_ACCESS_LOG_SUBJECT\": {\"added\": null");
        } finally {
            jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_GROUP_CD = 'SYSTEM_POLICY' AND CODE_CD = 'VERIFICATION_CODE_RETENTION_PERIOD'", keep);
            jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = TRIM(LEADING 'x' FROM ATTR1_VAL) WHERE CODE_GROUP_CD = 'PII_RETENTION_REASON' AND CODE_CD = 'EXTERNAL_INTERFACE_LOG'");
            jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'PRD_STYLE' AND TARGET_ROW_ID = 990086");
            jdbc.update("DELETE FROM SYS_RETIRED_KEY WHERE RETIRED_KEY_VAL = 'STB86TEST'");
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        }
    }

    private Map<String, Object> lastRun(String jobCd) {
        return jdbc.queryForMap("SELECT r.* FROM SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID WHERE j.JOB_CD = ?"
                + " ORDER BY r.BATCH_RUN_ID DESC LIMIT 1", jobCd);
    }

    /** 두 작업을 동시에 시작해 결과(값 또는 오류 코드)를 순서대로 */
    private List<Object> run2(Callable<Object> a, Callable<Object> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Object>> fs = new ArrayList<>();
            for (Callable<Object> c : List.of(a, b))
                fs.add(ex.submit(() -> {
                    go.await();
                    try {
                        return c.call();
                    } catch (BusinessException e) {
                        return e.code();
                    }
                }));
            go.countDown();
            List<Object> out = new ArrayList<>();
            for (Future<Object> f : fs) out.add(f.get(30, TimeUnit.SECONDS));
            return out;
        } finally {
            ex.shutdownNow();
        }
    }
}
