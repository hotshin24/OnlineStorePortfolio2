package com.shop.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminAuditService;
import com.shop.admin.query.AdminAuditService.AccessPage;
import com.shop.admin.query.AdminAuditService.Detail;
import com.shop.admin.query.AdminAuditService.Page;
import com.shop.admin.query.AdminAuditService.Paging;
import com.shop.admin.query.AdminAuditService.Review;
import com.shop.admin.query.AdminAuditService.ReviewCompleted;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 감사 기록 조회 (시스템 SY-33 A·SY-34 A·SY-70 A~SY-72 A, 구현 IM-522 A~IM-530 A). 시각 2026-12-06 12:00 KST 고정.
 * 테스트 데이터에는 세 로그의 행이 없어 2026년 10월 행을 넣고 끝나면 지운다. 관리자 1 admin.root, 9 qa.park(개인정보 보호 담당을 더 줌), 21 wh.ich(물류).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdminAuditTest.FixedClock.class})
class AdminAuditTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDate OCT1 = LocalDate.of(2026, 10, 1), OCT31 = LocalDate.of(2026, 10, 31);
    static final long ROOT = 1, QA = 9, ICH = 21;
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
    @Autowired AdminAuditService audit;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;

    long maxAccess, maxAction, maxChange, maxSession, maxCode, maxSend, maxUserRole;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxUserRole = max("ADMIN_USER_ROLE_ID", "SYS_ADMIN_USER_ROLE");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH, HASH_KEY_VER, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT,"
                + " LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 9, 21)");
        String hash = passwords.encode(PW), ver = hasher.currentVersion();
        for (long id : new long[]{ROOT, QA, ICH})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?, HASH_KEY_VER = ?,"
                    + " CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), hasher.hmac(ver, phone(id)), ver, id);
        seed();
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ROLE_ID > ?", maxUserRole);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        for (Map<String, Object> r : savedAdmins) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals("ADMIN_USER_ID")).toList();
            List<Object> args = new ArrayList<>(cols.stream().map(r::get).toList());
            args.add(r.get("ADMIN_USER_ID"));
            jdbc.update("UPDATE SYS_ADMIN_USER SET " + String.join(", ", cols.stream().map(c -> c + " = ?").toList()) + " WHERE ADMIN_USER_ID = ?", args.toArray());
        }
    }

    long actionId, changeMember, changeLogin, changePrd;
    long loginAccountId, loginAccountMember;

    /**
     * 10월 행: 10-05(월, 개천절 대체공휴일) 10:00 회원 1 조회(달력으로 밖, IM-544 A), 10-05 21:30 회원 1 가림 해제(업무 시간 밖), 10-10(토) 11:00 회원 1 조회(토요일이라 밖),
     * 10-06 다운로드 4,812명(다량)과 12명, 10-07 사유 기타 조회, 10-08 권한 거부.
     * 로그인: audit.a 실패 2 → 비밀번호 통과 → 2차 인증 실패 → 2차 인증 성공(실패 3 연속 = 1건), 그 뒤 실패 1(안 셈).
     * 없는 아이디 ghost 실패 3(관리자 없음, 1건). 작업 로그 1행(PAY_PAYMENT 3)과 그 작업의 변경 로그, 회원·로그인 수단·상품 변경 로그.
     */
    private void seed() {
        access("2026-10-05 10:00:00", ROOT, null, "VIEW", "MEMBER", "1", null, null, "SUCCESS", null);
        access("2026-10-05 21:30:00", ROOT, null, "UNMASK", "MEMBER", "1", null, null, "SUCCESS", null);
        access("2026-10-10 11:00:00", ROOT, null, "VIEW", "MEMBER", "1", null, null, "SUCCESS", null);
        access("2026-10-06 15:00:00", ROOT, null, "DOWNLOAD", "NONE", null, "grade=VIP", 4812, "SUCCESS", null);
        access("2026-10-06 16:00:00", ROOT, null, "DOWNLOAD", "NONE", null, "grade=GOLD", 12, "SUCCESS", null);
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ADMIN_USER_ID, ACCESS_IP, ACCESS_TYPE_CD, SCREEN_FUNCTION_CD, ACCESS_REASON_CD,"
                + " ACCESS_REASON_CN, SUBJECT_TYPE_CD, SUBJECT_REF_VAL, RESULT_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES ('2026-10-07 10:00:00', 1, '10.0.0.1', 'VIEW', 'MBR_MEMBER', 'OTHER', '감사 대응', 'MEMBER', '2', 'SUCCESS', 'ADMIN', '1', NOW(6))");
        access("2026-10-08 10:00:00", ICH, null, "BULK_VIEW", "NONE", null, "/api/admin/members", 0, "FAILED", "NO_PERMISSION");
        login("2026-10-12 09:00:00", ICH, "audit.a", "LOGIN_FAILURE", "WRONG_PASSWORD");
        login("2026-10-12 09:01:00", ICH, "audit.a", "LOGIN_FAILURE", "WRONG_PASSWORD");
        login("2026-10-12 09:02:00", ICH, "audit.a", "LOGIN_SUCCESS", null);
        login("2026-10-12 09:03:00", ICH, "audit.a", "MFA_FAILURE", "MFA_CODE_MISMATCH");
        login("2026-10-12 09:04:00", ICH, "audit.a", "MFA_SUCCESS", null);
        login("2026-10-12 13:00:00", ICH, "audit.a", "LOGIN_FAILURE", "WRONG_PASSWORD");
        for (int i = 0; i < 3; i++) login("2026-10-13 03:0" + i + ":00", null, "ghost", "LOGIN_FAILURE", "UNKNOWN_LOGIN_ID");

        jdbc.update("INSERT INTO SYS_ADMIN_ACTION_LOG (LOGGED_AT, ADMIN_USER_ID, ACTION_TYPE_CD, SCREEN_FUNCTION_CD, TARGET_TABLE_NM, TARGET_ROW_ID, ACTION_REASON_CN,"
                + " REQUEST_IP, RESULT_CD, REFERENCE_JSON, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES ('2026-10-20 11:20:00', 12, 'STATUS_CHANGE', 'PAY_PAYMENT',"
                + " 'PAY_PAYMENT', 3, 'PG 대사 확인 완료', '10.20.3.12', 'SUCCESS', '{\"incidentNo\": \"INC-1020-01\"}', 'ADMIN', '12', NOW(6))");
        actionId = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        change("2026-10-20 11:20:00", "PAY_PAYMENT_PROCESSING", 3, "[\"MANUAL_CHECK_RESOLVED_AT\"]", actionId);
        changeMember = change("2026-10-21 09:41:00", "MBR_MEMBER_DETAIL", 1, "[\"NICKNAME_NM\"]", null);
        Map<String, Object> la = jdbc.queryForMap("SELECT LOGIN_ACCOUNT_ID, MEMBER_ID FROM MBR_LOGIN_ACCOUNT ORDER BY LOGIN_ACCOUNT_ID LIMIT 1");
        loginAccountId = ((Number) la.get("LOGIN_ACCOUNT_ID")).longValue();
        loginAccountMember = ((Number) la.get("MEMBER_ID")).longValue();
        changeLogin = change("2026-10-22 09:00:00", "MBR_LOGIN_ACCOUNT", loginAccountId, "[\"PASSWORD_HASH\"]", null);
        changePrd = change("2026-10-23 09:00:00", "PRD_PRICE_HIST", 7, "[\"APPLY_END_AT\"]", null);
    }

    // ---------------------------------------------------------------- 접속 기록·점검 요약 (IM-525 A~IM-529 A)

    @Test
    @DisplayName("접속 기록: 목록·쪽·회원별 열람 이력, 기간 3개월 넘으면 400·정보주체 지정이면 3년, 점검 요약 건수·업무 시간 밖·연속 실패, 점검 완료 두 번 → 두 행")
    void accessAndReview() {
        AccessPage all = audit.accessLogs(OCT1, OCT31, null, null, null, null, null, new Paging(1, 5));
        assertThat(all.page().totalCnt()).isEqualTo(16);
        assertThat(all.page().items()).hasSize(5);
        assertThat(all.typeCounts()).isNull();
        AccessPage m1 = audit.accessLogs(OCT1, OCT31, null, null, "MEMBER", "1", null, null);
        assertThat(m1.page().totalCnt()).isEqualTo(3);
        assertThat(m1.typeCounts()).containsEntry("VIEW", 2L).containsEntry("UNMASK", 1L);
        assertThat(audit.accessLogs(OCT1, OCT31, List.of("DOWNLOAD"), null, null, null, null, null).page().totalCnt()).isEqualTo(2);

        assertError(() -> audit.accessLogs(OCT1, LocalDate.of(2027, 1, 1), null, null, null, null, null, null), ErrorCode.AUDIT_PERIOD_INVALID);
        assertThat(audit.accessLogs(LocalDate.of(2025, 1, 1), NOW.toLocalDate(), null, null, "MEMBER", "1", null, null).page().totalCnt()).isEqualTo(3);
        assertError(() -> audit.accessLogs(OCT31, OCT1, null, null, null, null, null, null), ErrorCode.AUDIT_PERIOD_INVALID);
        assertError(() -> audit.accessLogs(OCT1, OCT31, List.of("READ"), null, null, null, null, null), ErrorCode.AUDIT_INPUT_INVALID);
        assertError(() -> audit.accessLogs(OCT1, OCT31, null, null, null, null, null, new Paging(1, 101)), ErrorCode.AUDIT_INPUT_INVALID);

        Review r = audit.review(OCT1, OCT31);
        assertThat(r.downloadCnt()).isEqualTo(2);
        assertThat(r.bulkDownloadCnt()).isEqualTo(1);
        assertThat(r.otherReasonCnt()).isEqualTo(1);
        assertThat(r.loginFailureCnt()).isEqualTo(7);
        assertThat(r.noPermissionCnt()).isEqualTo(1);
        assertThat(r.piiAccessCnt()).isEqualTo(6);
        // 10-05(월)은 개천절 대체공휴일이라 영업일 달력으로는 10:00 조회도 업무 시간 밖 (구현 IM-544 A)
        assertThat(r.offHoursCnt()).isEqualTo(3);
        assertThat(r.basis().get("nonBusinessDayRule")).isEqualTo("영업일 달력 SYS_BUSINESS_CALENDAR의 비영업일 (주말·공휴일 포함)");
        assertThat(r.offHours()).extracting(x -> x.get("accessTypeCd")).containsExactlyInAnyOrder("VIEW", "UNMASK", "VIEW");
        assertThat(r.loginFailureStreakCnt()).isEqualTo(2);
        assertThat(r.loginFailureStreaks()).extracting(x -> x.get("loginId")).containsExactly("ghost", "audit.a");
        assertThat(r.loginFailureStreaks().get(1).get("failureCnt")).isEqualTo(3);
        assertThat(r.loginFailureStreaks().get(0).get("adminUserId")).isNull();

        ReviewCompleted c = audit.completeReview(QA, OCT1, OCT31, "다량 다운로드 1건 사유 확인, ghost 시도 IP 차단 요청", "10.0.0.9");
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID = ?", c.adminActionLogId());
        assertThat(row.get("ACTION_TYPE_CD")).isEqualTo("PII_ACCESS_REVIEW");
        assertThat(row.get("TARGET_TABLE_NM")).isNull();
        assertThat(row.get("ACTION_REASON_CN").toString()).contains("2026-10-01~2026-10-31").contains("다운로드 2건(다량 1건)");
        assertThat(row.get("REFERENCE_JSON").toString()).contains("\"offHoursCnt\": 3").contains("ghost 시도");
        assertThat(c.nextReviewDueDt()).isEqualTo(LocalDate.of(2027, 1, 6));
        audit.completeReview(QA, OCT1, OCT31, "추가 조치: 물류 21 권한 재교육", "10.0.0.9");
        assertThat(reviews()).isEqualTo(2);
        assertThat(audit.review(OCT1, OCT31).lastReview().get("periodFrom")).isEqualTo("2026-10-01");
        assertError(() -> audit.completeReview(QA, OCT1, OCT31, " ", null), ErrorCode.AUDIT_INPUT_INVALID);
    }

    // ---------------------------------------------------------------- 작업 로그·변경 로그 (IM-522 A, IM-524 A)

    @Test
    @DisplayName("작업·변경 로그: 대상 행으로 찾기, 작업 상세에 바뀐 값 목록, 바뀐 컬럼으로 찾기, 목록은 값 없음, 상세 정보주체 회원·로그인 수단의 회원·상품은 없음")
    void actionAndChange() {
        Page a = audit.actionLogs(OCT1, OCT31, null, null, null, "PAY_PAYMENT", 3L, null, null);
        assertThat(a.totalCnt()).isEqualTo(1);
        assertThat(a.items().get(0).get("actionReasonCn")).isEqualTo("PG 대사 확인 완료");
        Detail ad = audit.actionLog(actionId);
        assertThat((List<?>) ad.row().get("dataChanges")).hasSize(1);
        assertThat(ad.subject().typeCd()).isEqualTo("ADMIN_SELF");
        assertThat(ad.row().get("referenceJson").toString()).contains("INC-1020-01");
        assertError(() -> audit.actionLogs(OCT1, OCT31, null, null, null, null, 3L, null, null), ErrorCode.AUDIT_INPUT_INVALID);

        Page n = audit.dataChanges(OCT1, OCT31, null, null, "NICKNAME_NM", null, null, null);
        assertThat(n.totalCnt()).isEqualTo(1);
        assertThat(n.items().get(0)).doesNotContainKey("beforeValueJson");
        assertThat(audit.dataChanges(LocalDate.of(2024, 1, 1), NOW.toLocalDate(), null, null, null, actionId, null, null).totalCnt()).isEqualTo(1);
        assertError(() -> audit.dataChanges(LocalDate.of(2024, 1, 1), NOW.toLocalDate(), null, null, "NICKNAME_NM", null, null, null),
                ErrorCode.AUDIT_PERIOD_INVALID);

        Detail dm = audit.dataChange(changeMember);
        assertThat(dm.row().get("beforeValueJson").toString()).contains("봄바람");
        assertThat(dm.subject().typeCd()).isEqualTo("MEMBER");
        assertThat(dm.subject().refVal()).isEqualTo("1");
        assertThat(audit.dataChange(changeLogin).subject().refVal()).isEqualTo(String.valueOf(loginAccountMember));
        assertThat(audit.dataChange(changePrd).subject().typeCd()).isEqualTo("NONE");
        assertError(() -> audit.dataChange(999_999_999L), ErrorCode.AUDIT_LOG_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 동시성 (IM-530 A)

    @Test
    @DisplayName("동시성: 같은 기간 점검 완료 두 건 동시 → 둘 다 성공, 작업 로그 두 행")
    void concurrentComplete() throws Exception {
        List<String> r = race(() -> audit.completeReview(ROOT, OCT1, OCT31, "점검 A", null), () -> audit.completeReview(QA, OCT1, OCT31, "점검 B", null));
        assertThat(r).containsExactly("OK", "OK");
        assertThat(reviews()).isEqualTo(2);
    }

    // ---------------------------------------------------------------- HTTP (IM-523 A, IM-530 A)

    @Test
    @DisplayName("HTTP: 목록 BULK_VIEW·사유 SYSTEM_OPERATION·건수, 변경 로그 상세 VIEW 정보주체 회원, 기간 400, 물류 403·실패 행, 보호 담당 점검 완료 201")
    void http() throws Exception {
        Login root = login("admin.root", ROOT);
        mvc.perform(root.with(get("/api/admin/pii-access-logs").param("from", "2026-10-01").param("to", "2026-10-31").param("subjectTypeCd", "MEMBER")
                .param("subjectRefVal", "1"))).andExpect(status().isOk()).andExpect(jsonPath("$.page.totalCnt").value(3))
                .andExpect(jsonPath("$.typeCounts.VIEW").value(2));
        Map<String, Object> bulk = lastAccess();
        assertThat(bulk.get("ACCESS_TYPE_CD")).isEqualTo("BULK_VIEW");
        assertThat(bulk.get("ACCESS_REASON_CD")).isEqualTo("SYSTEM_OPERATION");
        assertThat(bulk.get("SCREEN_FUNCTION_CD")).isEqualTo("SYS_PII_ACCESS_LOG");
        assertThat(((Number) bulk.get("SUBJECT_CNT")).intValue()).isEqualTo(3);
        assertThat(bulk.get("QUERY_CONDITION_CN").toString()).contains("참조 값=1");

        mvc.perform(root.with(get("/api/admin/data-change-logs/" + changeMember))).andExpect(status().isOk())
                .andExpect(jsonPath("$.targetTableNm").value("MBR_MEMBER_DETAIL"));
        Map<String, Object> view = lastAccess();
        assertThat(view.get("ACCESS_TYPE_CD")).isEqualTo("VIEW");
        assertThat(view.get("SUBJECT_TYPE_CD")).isEqualTo("MEMBER");
        assertThat(view.get("SUBJECT_REF_VAL")).isEqualTo("1");
        mvc.perform(root.with(get("/api/admin/pii-access-review").param("from", "2026-10-01").param("to", "2026-10-31")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.loginFailureStreakCnt").value(2));
        mvc.perform(root.with(get("/api/admin/admin-action-logs").param("from", "2026-01-01").param("to", "2026-10-31")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("AUDIT_PERIOD_INVALID"));

        mvc.perform(root.with(get("/api/admin/audit-options"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.admins[?(@.loginId == 'admin.root')].adminNm").exists());   // 고를 값 (구현 IM-733 A)

        Login ich = login("wh.ich", ICH);
        mvc.perform(ich.with(get("/api/admin/audit-options"))).andExpect(status().isForbidden());
        mvc.perform(ich.with(get("/api/admin/admin-action-logs"))).andExpect(status().isForbidden());
        assertThat(lastAccess().get("FAILURE_REASON_CD")).isEqualTo("NO_PERMISSION");

        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, (SELECT ADMIN_ROLE_ID FROM SYS_ADMIN_ROLE WHERE ROLE_CD = 'PRIVACY_OFFICER'), '2026-12-01 00:00:00', 1, 'SYSTEM', 'TEST', NOW(6))", QA);
        Login qa = login("qa.park", QA);
        mvc.perform(qa.with(post("/api/admin/pii-access-review/complete")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"from\": \"2026-10-01\", \"to\": \"2026-10-31\", \"actionCn\": \"이상 없음\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.review.downloadCnt").value(2));
        assertThat(reviews()).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 도우미

    private void access(String at, Long admin, String loginId, String type, String subjectType, String subjectRef, String cond, Integer cnt,
                        String result, String failure) {
        boolean bulk = type.equals("BULK_VIEW") || type.equals("DOWNLOAD");
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ADMIN_USER_ID, ATTEMPTED_LOGIN_ID_VAL, ACCESS_IP, ACCESS_TYPE_CD, SCREEN_FUNCTION_CD,"
                        + " ACCESS_REASON_CD, SUBJECT_TYPE_CD, SUBJECT_REF_VAL, QUERY_CONDITION_CN, QUERY_BASE_AT, SUBJECT_CNT, RESULT_CD, FAILURE_REASON_CD,"
                        + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, ?, '10.0.0.1', ?, 'MBR_MEMBER', 'CUSTOMER_INQUIRY', ?, ?, ?, ?, ?, ?, ?, 'ADMIN', ?, NOW(6))",
                at, admin, loginId, type, subjectType, subjectRef, cond, bulk ? at : null, cnt, result, failure, String.valueOf(admin));
    }

    private void login(String at, Long admin, String loginId, String type, String failure) {
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG (ACCESSED_AT, ADMIN_USER_ID, ATTEMPTED_LOGIN_ID_VAL, ACCESS_IP, ACCESS_TYPE_CD, SUBJECT_TYPE_CD, RESULT_CD,"
                        + " FAILURE_REASON_CD, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, ?, '203.0.113.7', ?, 'NONE', ?, ?, 'SYSTEM', 'TEST', NOW(6))",
                at, admin, loginId, type, failure == null ? "SUCCESS" : "FAILED", failure);
    }

    private long change(String at, String table, long id, String cols, Long action) {
        String before = cols.contains("NICKNAME_NM") ? "{\"NICKNAME_NM\": \"봄바람\"}" : null;
        String after = cols.contains("NICKNAME_NM") ? "{\"NICKNAME_NM\": \"여름비\"}" : null;
        jdbc.update("INSERT INTO SYS_DATA_CHANGE_LOG (LOGGED_AT, TARGET_TABLE_NM, TARGET_ROW_ID, CHANGED_COLUMN_JSON, BEFORE_VALUE_JSON, AFTER_VALUE_JSON,"
                + " CHANGE_CHANNEL_CD, ADMIN_ACTION_LOG_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, ?, ?, ?, ?, 'SCREEN', ?, 'ADMIN', '12', NOW(6))",
                at, table, id, cols, before, after, action);
        return max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
    }

    private int reviews() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND ACTION_TYPE_CD = 'PII_ACCESS_REVIEW'",
                Integer.class, maxAction);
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
