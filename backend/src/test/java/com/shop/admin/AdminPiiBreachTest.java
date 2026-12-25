package com.shop.admin;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.system.service.PiiBreachService;
import jakarta.servlet.http.Cookie;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 개인정보 유출 대응·통지 (구현 IM-898 A·IM-899 A), 파기 결과 확인 (배치 BT-31 A), 개인정보 수정 접속 기록 (구현 IM-900 A).
 * 관리자 1 최고 관리자, 3 기획(시험 동안 개인정보 보호 담당 역할을 더 붙임), 7 MD·고객 응대, 9 연락처를 바꿀 대상.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class AdminPiiBreachTest {

    static final String ADMIN_PW = "Shop!Pass2026";
    static final long ROLE_ROW = 9_001;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired PiiBreachService breaches;
    @Autowired TransactionTemplate tx;

    List<Map<String, Object>> savedAdmins;
    long maxLogId;

    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue()).contentType(MediaType.APPLICATION_JSON);
        }
    }

    private long maxCodeId;

    @BeforeEach
    void admins() {
        maxCodeId = jdbc.queryForObject("SELECT COALESCE(MAX(VERIFICATION_CODE_ID), 0) FROM SYS_VERIFICATION_CODE", Long.class);
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH, EMAIL_ENC, EMAIL_HASH, HASH_KEY_VER,"
                + " CONSECUTIVE_AUTHENTICATION_FAILURE_CNT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 3, 7, 9)");
        for (long id : List.of(1L, 3L, 7L, 9L))
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    passwords.encode(ADMIN_PW), cipher.encrypt(phone(id)), id);
        jdbc.update("UPDATE SYS_VERIFICATION_CODE SET CREATED_AT = CREATED_AT - INTERVAL 2 MINUTE");
        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ROLE_ID, ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, 3, 8, '2026-10-01 09:00:00', 'SYSTEM', 'TEST', '2026-10-01 09:00:00')", ROLE_ROW);
        maxLogId = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_ACTION_LOG_ID), 0) FROM SYS_ADMIN_ACTION_LOG", Long.class);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCodeId);   // 남기면 1분 안에 같은 관리자로 로그인하는 다음 시험이 429가 됨
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ROLE_ID = ?", ROLE_ROW);
        for (Map<String, Object> a : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?, EMAIL_ENC = ?, EMAIL_HASH = ?,"
                            + " HASH_KEY_VER = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ? WHERE ADMIN_USER_ID = ?",
                    a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"), a.get("MOBILE_PHONE_NUMBER_HASH"), a.get("EMAIL_ENC"), a.get("EMAIL_HASH"),
                    a.get("HASH_KEY_VER"), a.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), a.get("ADMIN_USER_ID"));
    }

    @Test
    @DisplayName("유출 통지: 담당이 등록·대상 올림(엑셀, 없는 회원번호는 따로), 대상을 올린 최고 관리자는 발송 409, 다른 사람이 올린 대상은 최고 관리자가 발송·회원마다 알림 1건, 두 번째 발송 409, MD는 403")
    void breachFlow() throws Exception {
        Login officer = login("plan.lee", 3);
        Login root = login("admin.root", 1);
        Login md = login("md.kim", 7);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        mvc.perform(md.with(get("/api/admin/pii-breaches"))).andExpect(status().isForbidden());
        String body = "{\"detectedAt\": \"" + today + "T00:00:00\", \"judgedAt\": \"" + today + "T00:00:00\", \"leakStatus\": \"CONFIRMED\", \"title\": \"회원 명단 파일 외부 유출\", \"content\": {\"leakedItems\": \"이름, 휴대폰 번호\","
                + " \"leakedAtDesc\": \"" + today + " 10시경\", \"causeDesc\": \"내려받은 명단 파일을 메일로 잘못 보냄\", \"measuresDesc\": \"받은 사람에게 삭제 요청·확인\","
                + " \"selfProtectionDesc\": \"사칭 문자의 링크를 누르지 않기\", \"rightsDesc\": \"손해배상 청구와 분쟁조정 신청\","
                + " \"remedyDesc\": \"고객센터로 피해 신고 접수\", \"contactDesc\": \"개인정보 보호 담당 02-0000-0000\"}}";
        MvcResult reg = mvc.perform(officer.with(post("/api/admin/pii-breaches")).content(body)).andExpect(status().isCreated()).andReturn();
        String no = JsonPath.read(reg.getResponse().getContentAsString(), "$.incidentNo");
        assertThat(no).matches("PIB" + today.toString().replace("-", "") + "-[0-9]{2}");

        String url = "/api/admin/pii-breaches/" + no;
        byte[] xlsx = excel("M4821097365", "M1093847562", "M0000000000");
        MvcResult rootUp = mvc.perform(upload(root, url + "/notice-requests", xlsx))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.targetCnt").value(2)).andExpect(jsonPath("$.unknownMemberNos[0]").value("M0000000000")).andReturn();
        int rootReq = ((Number) JsonPath.read(rootUp.getResponse().getContentAsString(), "$.adminActionLogId")).intValue();
        mvc.perform(root.with(post(url + "/send")).content(sendBody(rootReq, 2))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ADMIN_SELF_CHANGE"));
        MvcResult up = mvc.perform(upload(officer, url + "/notice-requests", xlsx)).andExpect(status().isCreated()).andExpect(jsonPath("$.kind").value("CONFIRMED")).andReturn();
        int req = ((Number) JsonPath.read(up.getResponse().getContentAsString(), "$.adminActionLogId")).intValue();
        mvc.perform(officer.with(post(url + "/send")).content(sendBody(req, 2))).andExpect(status().isForbidden());   // 담당은 발송(승인) 권한 없음
        mvc.perform(root.with(post(url + "/send")).content(sendBody(req, 3))).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PII_BREACH_STATE_CONFLICT"));
        // 발송이 커밋되지 못하면 알림도 "보냄" 기록도 남지 않아 다시 보낼 수 있다
        tx.executeWithoutResult(t -> {
            assertThat(breaches.send(1, no, req, 2, "127.0.0.1").requestedCnt()).isEqualTo(2);
            t.setRollbackOnly();
        });
        assertThat(breaches.detail(no).notices()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", Integer.class, "SYS_PII_BREACH_NOTICE:" + no + ":%")).isZero();
        mvc.perform(root.with(post(url + "/send")).content(sendBody(req, 2))).andExpect(status().isOk()).andExpect(jsonPath("$.requestedCnt").value(2));
        assertThat(jdbc.queryForList("SELECT CONCAT(NOTIFICATION_TYPE_CD, ':', RECIPIENT_TYPE_CD, ':', MEMBER_ID) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ? AND SEND_ATTEMPT_SN = 1 ORDER BY MEMBER_ID",
                String.class, "SYS_PII_BREACH_NOTICE:" + no + ":%")).containsExactly("SYS_PII_BREACH_NOTICE:MEMBER:1", "SYS_PII_BREACH_NOTICE:MEMBER:2");
        mvc.perform(root.with(post(url + "/send")).content(sendBody(req, 2))).andExpect(status().isConflict());
        mvc.perform(officer.with(post(url + "/steps")).content("{\"step\": \"POSTING_STARTED\", \"memo\": \"홈페이지 공지 게시\"}")).andExpect(status().isCreated());
        mvc.perform(officer.with(post(url + "/steps")).content("{\"step\": \"NOTICE_SENT\", \"memo\": \"x\"}")).andExpect(status().isBadRequest());
        mvc.perform(officer.with(get(url))).andExpect(status().isOk()).andExpect(jsonPath("$.notices[0].requestedCnt").value(2)).andExpect(jsonPath("$.notices[0].waitingCnt").value(2))
                .andExpect(jsonPath("$.steps.length()").value(5)).andExpect(jsonPath("$.steps[1].referenceJson").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("targetMemberIds"))));
        mvc.perform(officer.with(get("/api/admin/pii-breaches/options"))).andExpect(status().isOk()).andExpect(jsonPath("$.responsibleAdmins[*].adminUserId").value(org.hamcrest.Matchers.hasItems(1, 3)));
        mvc.perform(officer.with(get("/api/admin/pii-breaches"))).andExpect(status().isOk()).andExpect(jsonPath("$[0].leakStatus").value("CONFIRMED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND ACTION_TYPE_CD = 'PII_BREACH_RESPONSE'", Integer.class, maxLogId))
                .isEqualTo(5);
    }

    @Test
    @DisplayName("파기 결과 확인: 파기 작업마다 실행 수(실행 없는 작업도 0), 완료하면 작업 로그 PII_PURGE_REVIEW 1행(대상 없음), 조치 내용 없으면 400, 권한 없는 MD는 403")
    void purgeReview() throws Exception {
        Login root = login("admin.root", 1);
        Login md = login("md.kim", 7);
        int jobs = jdbc.queryForObject("SELECT COUNT(*) FROM SYS_BATCH_JOB WHERE PII_PURGE_YN = 'Y' AND DELETED_AT IS NULL", Integer.class);
        mvc.perform(md.with(get("/api/admin/pii-purge-review"))).andExpect(status().isForbidden());
        mvc.perform(root.with(get("/api/admin/pii-purge-review?from=2026-11-01&to=2026-11-30"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.jobs.length()").value(jobs)).andExpect(jsonPath("$.reviewCycleMonths").value(1));
        mvc.perform(root.with(post("/api/admin/pii-purge-review/complete")).content("{\"from\": \"2026-11-01\", \"to\": \"2026-11-30\"}")).andExpect(status().isBadRequest());
        mvc.perform(root.with(post("/api/admin/pii-purge-review/complete")).content("{\"from\": \"2026-11-01\", \"to\": \"2026-11-30\", \"actionCn\": \"실패 없음 확인\"}"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND ACTION_TYPE_CD = 'PII_PURGE_REVIEW' AND TARGET_TABLE_NM IS NULL",
                Integer.class, maxLogId)).isEqualTo(1);
        mvc.perform(root.with(get("/api/admin/pii-purge-review"))).andExpect(status().isOk()).andExpect(jsonPath("$.lastReview").isNotEmpty());
    }

    @Test
    @DisplayName("개인정보 수정 접속 기록: 관리자 연락처를 바꾸면 접속 기록 UPDATE 1행(정보주체 ADMIN_SELF, 사유 SYSTEM_OPERATION)")
    void contactUpdateLogged() throws Exception {
        Login root = login("admin.root", 1);
        jdbc.update("UPDATE SYS_ADMIN_USER SET EMAIL_ENC = ? WHERE ADMIN_USER_ID = 9", cipher.encrypt("qa9@example.com"));   // 테스트 데이터 암호문은 표시용 값
        long before = jdbc.queryForObject("SELECT COALESCE(MAX(PII_ACCESS_LOG_ID), 0) FROM SYS_PII_ACCESS_LOG", Long.class);
        mvc.perform(root.with(put("/api/admin/admin-users/9/contact")).content("{\"mobilePhone\": \"01077778888\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT CONCAT(ACCESS_TYPE_CD, ':', SCREEN_FUNCTION_CD, ':', SUBJECT_TYPE_CD, ':', SUBJECT_REF_VAL, ':', ACCESS_REASON_CD)"
                + " FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ? AND ACCESS_TYPE_CD = 'UPDATE'", String.class, before))
                .containsExactly("UPDATE:SYS_ADMIN_USER:ADMIN_SELF:9:SYSTEM_OPERATION");
    }

    private static String sendBody(long requestLogId, int cnt) {
        return "{\"noticeRequestLogId\": " + requestLogId + ", \"targetCnt\": " + cnt + "}";
    }

    private static byte[] excel(String... memberNos) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet s = wb.createSheet("통지 대상");
            s.createRow(0).createCell(0).setCellValue("회원번호");
            for (int i = 0; i < memberNos.length; i++) s.createRow(i + 1).createCell(0).setCellValue(memberNos[i]);
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static org.springframework.test.web.servlet.RequestBuilder upload(Login l, String url, byte[] xlsx) {
        var b = multipart(url + "?kind=CONFIRMED").file(new MockMultipartFile("file", "t.xlsx", "application/octet-stream", xlsx));
        b.cookie(l.session(), l.csrf()).header("X-CSRF-Token", l.csrf().getValue());
        return b;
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
}
