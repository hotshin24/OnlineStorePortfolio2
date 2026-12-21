package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.mapper.AdminMapper;
import com.shop.admin.query.AdminAuditService;
import com.shop.admin.query.AdminExcelExporter;
import com.shop.admin.query.AdminPiiDownloadService;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.system.service.SystemDailyCheckService;
import org.apache.poi.poifs.crypt.Decryptor;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.mockito.Mockito;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import jakarta.servlet.http.Cookie;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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

import java.io.ByteArrayInputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 회원·주문 개인정보 다운로드 (구현 IM-690 A~IM-696 A). 시각 고정 2026-12-06 12:00(일).
 * 테스트 데이터의 암호문은 표시용 값이라 회원·주문 전부를 실제 암호문으로 바꾸고 끝나면 되돌린다. 관리자 1 admin.root(최고 관리자), 21 wh.ich(권한 없음).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdminPiiDownloadTest.Clocks.class})
class AdminPiiDownloadTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026";

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW.atZone(KST).toInstant(), KST);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;

    @Autowired AdminAuditService audit;
    @Autowired SystemDailyCheckService dailyCheck;
    @MockitoSpyBean AdminMapper adminMapper;

    List<Map<String, Object>> savedMembers, savedOrders;
    long maxSession, maxCode, maxPii, maxSend, maxLog;
    List<Map<String, Object>> savedAdmins;

    @BeforeEach
    void save() {
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxPii = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxLog = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 21, 22)");
        String hash = passwords.encode(PW);
        for (long id : new long[]{1, 21, 22})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
        savedMembers = jdbc.queryForList("SELECT MEMBER_ID, MOBILE_PHONE_NUMBER_ENC, EMAIL_ENC FROM MBR_MEMBER_DETAIL");
        savedOrders = jdbc.queryForList("SELECT ORDER_ID, RECIPIENT_MOBILE_PHONE_NUMBER_ENC, DETAIL_ADDRESS_ENC FROM ORD_ORDER_DETAIL");
        for (Map<String, Object> m : savedMembers)
            jdbc.update("UPDATE MBR_MEMBER_DETAIL SET MOBILE_PHONE_NUMBER_ENC = ?, EMAIL_ENC = ? WHERE MEMBER_ID = ?",
                    cipher.encrypt(memberPhone(m.get("MEMBER_ID"))), cipher.encrypt(memberEmail(m.get("MEMBER_ID"))), m.get("MEMBER_ID"));
        for (Map<String, Object> o : savedOrders)
            jdbc.update("UPDATE ORD_ORDER_DETAIL SET RECIPIENT_MOBILE_PHONE_NUMBER_ENC = ?, DETAIL_ADDRESS_ENC = ? WHERE ORDER_ID = ?",
                    cipher.encrypt("0105555" + String.format("%04d", ((Number) o.get("ORDER_ID")).intValue())), cipher.encrypt("101동 " + o.get("ORDER_ID") + "호"), o.get("ORDER_ID"));
    }

    static String memberPhone(Object id) { return "0107777" + String.format("%04d", ((Number) id).intValue()); }
    static String memberEmail(Object id) { return "member" + id + "@shop.test"; }

    @AfterEach
    void restore() {
        Mockito.reset(adminMapper);
        jdbc.update("UPDATE MBR_CONSENT SET AGREED_YN = 'N' WHERE CONSENT_ID = 41");
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG_SUBJECT WHERE PII_ACCESS_LOG_ID > ?", maxPii);
        restoreRows("MBR_MEMBER_DETAIL", "MEMBER_ID", savedMembers);
        restoreRows("ORD_ORDER_DETAIL", "ORDER_ID", savedOrders);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxPii);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    @Test
    @DisplayName("회원: 고른 항목만 원문·나머지 가림, 암호로만 열림, 접속 기록 1행과 대상 회원 상세, 감사 조회(대상 목록·회원별 이력), 매일 검증")
    void members() throws Exception {
        Login root = login("admin.root", 1);
        MvcResult r = mvc.perform(dl(root, "members", "ORDER_DELIVERY", WHY, MEMBER_RANGE + "\"groups\": [\"MOBILE_PHONE\"]")).andExpect(status().isOk()).andReturn();
        assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
        byte[] body = r.getResponse().getContentAsByteArray();
        assertThatThrownBy(() -> new XSSFWorkbook(new ByteArrayInputStream(body)).close()).isInstanceOf(Exception.class);   // 암호 없이는 열리지 않음
        assertThat(opens(body, "Wrong!Pass99")).isFalse();
        List<List<String>> x = open(body);
        List<Map<String, Object>> want = jdbc.queryForList("SELECT MEMBER_ID, MEMBER_NO, MEMBER_NM FROM MBR_MEMBER WHERE JOINED_AT >= '2025-01-01' AND JOINED_AT < '2026-01-01'");
        assertThat(want.size()).isGreaterThan(1);
        assertThat(x).hasSize(want.size() + 1);
        List<String> h = x.get(0);
        assertThat(h).noneMatch(c -> c.contains("생년월일") || c.contains("계좌") || c.contains("공동현관"));
        for (Map<String, Object> m : want) {
            List<String> row = x.stream().filter(l -> l.get(0).equals(m.get("MEMBER_NO"))).findFirst().orElseThrow();
            if (hasDetail(m.get("MEMBER_ID"))) {
                assertThat(row.get(h.indexOf("휴대폰"))).isEqualTo(memberPhone(m.get("MEMBER_ID")));
                assertThat(row.get(h.indexOf("이메일"))).contains("*").isNotEqualTo(memberEmail(m.get("MEMBER_ID")));
            }
            if (m.get("MEMBER_NM") != null) assertThat(row.get(h.indexOf("이름"))).contains("*");
        }
        Map<String, Object> log = lastLog();
        assertThat(log).containsEntry("ACCESS_TYPE_CD", "DOWNLOAD").containsEntry("SCREEN_FUNCTION_CD", "MBR_MEMBER").containsEntry("ACCESS_REASON_CN", WHY)
                .containsEntry("SUBJECT_TYPE_CD", "NONE").containsEntry("RESULT_CD", "SUCCESS").containsEntry("SUBJECT_CNT", want.size());
        assertThat(log.get("QUERY_CONDITION_CN").toString()).contains("[MOBILE_PHONE]", "행=" + want.size(), "2025-01-01~2025-12-31").doesNotContain(FILE_PW);
        long id = ((Number) log.get("PII_ACCESS_LOG_ID")).longValue();
        assertThat(subjects(id)).containsExactlyInAnyOrderElementsOf(want.stream().map(m -> ((Number) m.get("MEMBER_ID")).longValue()).toList());

        // 감사 조회
        AdminAuditService.Page sp = audit.accessSubjects(id, new AdminAuditService.Paging(1, 1));
        assertThat(sp.totalCnt()).isEqualTo(want.size());
        assertThat(sp.items()).hasSize(1).allSatisfy(m -> assertThat(m).containsOnlyKeys("subjectTypeCd", "subjectRefVal", "memberId", "memberNo", "memberStatusCd"));
        String one = want.get(0).get("MEMBER_ID").toString();
        assertThat(audit.accessLogs(null, null, null, null, "MEMBER", one, null, null).typeCounts()).containsEntry("DOWNLOAD", 1L);
        assertThat(audit.accessLogs(null, null, null, null, "MEMBER", "999999", null, null).page().totalCnt()).isZero();
        mvc.perform(root.with(get("/api/admin/pii-access-logs/" + id + "/subjects"))).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(want.size()));

        // 매일 검증: 상세 1행이 없어지면 어긋남, 기록 없는 상세도 어긋남
        String rule = SystemDailyCheckService.DOWNLOAD_SUBJECT_CNT;
        assertThat(dailyCheck.count(rule)).isZero();
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG_SUBJECT WHERE PII_ACCESS_LOG_ID = ? AND SUBJECT_TYPE_CD = 'MEMBER' AND SUBJECT_REF_VAL = ?", id, one);
        assertThat(dailyCheck.sample(rule, 5)).containsExactly(String.valueOf(id));
        jdbc.update("INSERT INTO SYS_PII_ACCESS_LOG_SUBJECT (PII_ACCESS_LOG_ID, SUBJECT_TYPE_CD, SUBJECT_REF_VAL, ACCESSED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'MEMBER', '1', '2026-12-06 12:00:00', 'ADMIN', '1')", id + 100000);
        assertThat(dailyCheck.count(rule)).isEqualTo(2);
    }

    @Test
    @DisplayName("회원: 이름·등급·테스트 계정 제외 조건이 목록과 같은 회원만 파일에 담음(IM-678 A), 이름 값은 접속 기록에 남기지 않음")
    void memberFilters() throws Exception {
        Login root = login("admin.root", 1);
        String from = " FROM MBR_MEMBER m JOIN MBR_GRADE g ON g.GRADE_ID = m.GRADE_ID WHERE m.JOINED_AT >= '2025-01-01' AND m.JOINED_AT < '2026-01-01'";
        long all = count("SELECT COUNT(*)" + from);
        Map<String, Object> one = jdbc.queryForList("SELECT m.MEMBER_ID, m.MEMBER_NM, g.GRADE_CD" + from + " AND m.MEMBER_NM IS NOT NULL ORDER BY m.MEMBER_ID").get(0);
        String name = one.get("MEMBER_NM").toString(), grade = one.get("GRADE_CD").toString();
        String saved = jdbc.queryForObject("SELECT TEST_ACCOUNT_YN FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, one.get("MEMBER_ID"));
        jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = 'Y' WHERE MEMBER_ID = ?", one.get("MEMBER_ID"));
        try {
            for (String[] c : new String[][]{
                    {"\"name\": \"" + name + "\"", " AND m.MEMBER_NM LIKE '%" + name + "%'", "name", name},
                    {"\"grade\": \"" + grade + "\"", " AND g.GRADE_CD = '" + grade + "'", "grade", grade},
                    {"\"excludeTest\": true", " AND m.TEST_ACCOUNT_YN = 'N'", "excludeTest", "true"}}) {
                List<String> want = jdbc.queryForList("SELECT m.MEMBER_NO" + from + c[1], String.class);
                assertThat((long) want.size()).as(c[2]).isLessThan(all);   // 조건이 실제로 거르는 사례인지
                List<List<String>> x = open(mvc.perform(dl(root, "members", "ORDER_DELIVERY", WHY, MEMBER_RANGE + c[0] + ", \"groups\": [\"NAME\"]"))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
                assertThat(x.subList(1, x.size())).extracting(l -> l.get(0)).as(c[2]).containsExactlyInAnyOrderElementsOf(want);
                assertThat(lastLog()).containsEntry("SUBJECT_CNT", want.size());
                assertThat(lastLog().get("QUERY_CONDITION_CN").toString()).doesNotContain(name);
                mvc.perform(root.with(get("/api/admin/members")).param("from", "2025-01-01").param("to", "2025-12-31").param(c[2], c[3])
                        .header("X-Access-Reason", "ORDER_DELIVERY")).andExpect(status().isOk()).andExpect(jsonPath("$.totalCnt").value(want.size()));
            }
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET TEST_ACCOUNT_YN = ? WHERE MEMBER_ID = ?", saved, one.get("MEMBER_ID"));
        }
    }

    @Test
    @DisplayName("주문: 수령인만 원문·배송지는 (가림), 배송지를 고르면 상세 주소까지, 같은 회원 주문 여러 건은 대상 1명")
    void orders() throws Exception {
        Login root = login("admin.root", 1);
        List<List<String>> x = open(mvc.perform(dl(root, "orders", "ORDER_DELIVERY", WHY, ORDER_RANGE + "\"groups\": [\"RECIPIENT_CONTACT\"]")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        List<Map<String, Object>> want = jdbc.queryForList("SELECT o.ORDER_ID, o.ORDER_NO, o.MEMBER_ID, d.RECIPIENT_NM FROM ORD_ORDER o JOIN ORD_ORDER_DETAIL d USING (ORDER_ID)"
                + " WHERE o.ORDERED_AT >= '2026-11-01' AND o.ORDERED_AT < '2026-12-01'");
        assertThat(x).hasSize(want.size() + 1);
        List<String> h = x.get(0);
        for (Map<String, Object> o : want) {
            List<String> row = x.stream().filter(l -> l.get(0).equals(o.get("ORDER_NO"))).findFirst().orElseThrow();
            assertThat(row.get(h.indexOf("수령인 휴대폰"))).isEqualTo("0105555" + String.format("%04d", ((Number) o.get("ORDER_ID")).intValue()));
            assertThat(row.get(h.indexOf("수령인 이름"))).isEqualTo(o.get("RECIPIENT_NM"));
            assertThat(row.get(h.indexOf("상세 주소"))).isEqualTo("(가림)");
            assertThat(row.get(h.indexOf("주소"))).isEqualTo("(가림)");
            assertThat(row.get(h.indexOf("우편번호"))).isEqualTo("(가림)");
            if (o.get("MEMBER_ID") != null) assertThat(row.get(h.indexOf("주문자 휴대폰"))).contains("****");
            assertThat(row.get(h.indexOf("주문 상태"))).doesNotMatch("[A-Z_]+");
        }
        List<Long> members = want.stream().map(o -> o.get("MEMBER_ID")).filter(java.util.Objects::nonNull).map(v -> ((Number) v).longValue()).distinct().toList();
        assertThat(members.size()).isLessThan(want.size());
        Map<String, Object> log = lastLog();
        assertThat(log).containsEntry("SUBJECT_CNT", members.size()).containsEntry("SCREEN_FUNCTION_CD", "ORD_ORDER");
        assertThat(subjects(((Number) log.get("PII_ACCESS_LOG_ID")).longValue())).containsExactlyInAnyOrderElementsOf(members);

        List<List<String>> y = open(mvc.perform(dl(root, "orders", "ORDER_DELIVERY", WHY, ORDER_RANGE + "\"groups\": [\"DELIVERY_ADDRESS\", \"ORDERER\"]")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(y.subList(1, y.size())).allSatisfy(l -> assertThat(l.get(h.indexOf("상세 주소"))).matches("101동 [0-9]+호"))
                .allSatisfy(l -> assertThat(l.get(h.indexOf("수령인 휴대폰"))).contains("****"));
        // 조건에 맞는 주문이 없으면 머리줄만, 대상 0명으로 기록
        assertThat(open(mvc.perform(dl(root, "orders", "CLAIM", WHY, "\"orderNo\": \"NONE\", \"groups\": [\"ORDERER\"]")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray())).hasSize(1);
        assertThat(lastLog()).containsEntry("SUBJECT_CNT", 0);
        assertThat(dailyCheck.count(SystemDailyCheckService.DOWNLOAD_SUBJECT_CNT)).isZero();
    }

    @Test
    @DisplayName("마케팅 사유: 문자·이메일 동의를 따로 봐 동의하지 않은 연락처는 비움, 인원은 그대로 / 주문은 400")
    void marketing() throws Exception {
        jdbc.update("UPDATE MBR_CONSENT SET AGREED_YN = 'Y' WHERE CONSENT_ID = 41");   // 회원 4 문자만 동의
        Login root = login("admin.root", 1);
        List<List<String>> x = open(mvc.perform(dl(root, "members", "MARKETING", WHY, MEMBER_RANGE + "\"groups\": [\"MOBILE_PHONE\", \"EMAIL\"]")).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(x).hasSize((int) count("SELECT COUNT(*) FROM MBR_MEMBER WHERE JOINED_AT >= '2025-01-01' AND JOINED_AT < '2026-01-01'") + 1);
        List<String> h = x.get(0);
        int blank = 0, filled = 0;
        for (List<String> l : x.subList(1, x.size())) {
            long id = count("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = '" + l.get(0) + "'");
            boolean sms = agreed(id, "ADVERTISING_SMS") && hasDetail(id), mail = agreed(id, "ADVERTISING_EMAIL") && hasDetail(id);
            assertThat(l.get(h.indexOf("휴대폰"))).isEqualTo(sms ? memberPhone(id) : "");
            assertThat(l.get(h.indexOf("이메일"))).isEqualTo(mail ? memberEmail(id) : "");
            assertThat(l.get(h.indexOf("문자 광고 동의"))).isEqualTo(agreed(id, "ADVERTISING_SMS") ? "Y" : "N");
            if (sms) filled++; else blank++;
        }
        assertThat(blank).isPositive();
        assertThat(filled).isPositive();
        bad(dl(root, "orders", "MARKETING", WHY, ORDER_RANGE + "\"groups\": [\"ORDERER\"]"), "ADMIN_QUERY_INVALID");
    }

    @Test
    @DisplayName("막아야 할 때: 사유 설명 짧음, 항목 없음·틀림, 약한 암호, 기간 상한 → 400이고 기록 없음 / 권한 없으면 403과 실패 기록")
    void refused() throws Exception {
        Login root = login("admin.root", 1);
        String g = "\"groups\": [\"NAME\"]";
        bad(dl(root, "members", "ORDER_DELIVERY", "짧은 사유", MEMBER_RANGE + g), "ACCESS_REASON_REQUIRED");
        bad(dl(root, "members", "ORDER_DELIVERY", null, MEMBER_RANGE + g), "ACCESS_REASON_REQUIRED");
        bad(dl(root, "members", "ORDER_DELIVERY", WHY, MEMBER_RANGE + "\"groups\": []"), "ADMIN_QUERY_INVALID");
        bad(dl(root, "members", "ORDER_DELIVERY", WHY, MEMBER_RANGE + "\"groups\": [\"ORDERER\"]"), "ADMIN_QUERY_INVALID");
        bad(dl(root, "members", "ORDER_DELIVERY", WHY, "\"from\": \"2025-01-01\", \"to\": \"2026-12-06\", " + g), "ADMIN_QUERY_INVALID");
        for (String pw : List.of("", "short1!A", "alllowercase1", "With Space 1!", "한글암호Abcd123!"))
            bad(dl(root, "members", "ORDER_DELIVERY", WHY, MEMBER_RANGE + g, pw), "ADMIN_QUERY_INVALID");
        assertThat(downloadLogs()).isZero();

        Login ich = login("wh.ich", 21);
        for (String t : List.of("members", "orders"))
            mvc.perform(dl(ich, t, "ORDER_DELIVERY", WHY, MEMBER_RANGE + g)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        assertThat(jdbc.queryForList("SELECT * FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ? AND ACCESS_TYPE_CD = 'DOWNLOAD'", maxPii)).hasSize(2)
                .allSatisfy(l -> assertThat(l).containsEntry("RESULT_CD", "FAILED").containsEntry("FAILURE_REASON_CD", "NO_PERMISSION").containsEntry("SUBJECT_CNT", 0));
        assertThat(dailyCheck.count(SystemDailyCheckService.DOWNLOAD_SUBJECT_CNT)).isZero();
    }

    @Test
    @DisplayName("대상 상세를 남기다 실패하면 파일을 주지 않고 500, 접속 기록도 함께 되돌아감 / 10,000행을 넘으면 400")
    void logFailureAndLimit() throws Exception {
        Login root = login("admin.root", 1);
        Mockito.doThrow(new DataAccessResourceFailureException("x")).when(adminMapper).insertAccessSubjects(Mockito.any(), Mockito.any());
        MvcResult r = mvc.perform(dl(root, "members", "ORDER_DELIVERY", WHY, MEMBER_RANGE + "\"groups\": [\"NAME\"]")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ACCESS_LOG_FAILED")).andReturn();
        assertThat(r.getResponse().getHeader("Content-Disposition")).isNull();
        assertThat(downloadLogs()).isZero();
        assertThatThrownBy(() -> com.shop.admin.query.AdminPiiDownloadService.requireSize(AdminExcelExporter.MAX_ROWS + 1L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_EXPORT_TOO_LARGE));
    }

    // ---------------------------------------------------------------- 도우미

    static final String FILE_PW = "File!Pass2026";
    static final String WHY = "12-10 폭설 배송 지연 안내 문자";
    static final String MEMBER_RANGE = "\"from\": \"2025-01-01\", \"to\": \"2025-12-31\", ";
    static final String ORDER_RANGE = "\"from\": \"2026-11-01\", \"to\": \"2026-11-30\", ";

    private MockHttpServletRequestBuilder dl(Login l, String what, String reason, String desc, String fields) {
        return dl(l, what, reason, desc, fields, FILE_PW);
    }

    private MockHttpServletRequestBuilder dl(Login l, String what, String reason, String desc, String fields, String pw) {
        MockHttpServletRequestBuilder b = l.with(post("/api/admin/" + what + "/download")).contentType(MediaType.APPLICATION_JSON)
                .header("X-Access-Reason", reason).content("{" + fields + ", \"filePassword\": \"" + pw + "\"}");
        return desc == null ? b : b.header("X-Access-Reason-Desc", URLEncoder.encode(desc, StandardCharsets.UTF_8));
    }

    private void bad(MockHttpServletRequestBuilder b, String code) throws Exception {
        mvc.perform(b).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(code));
    }

    private static boolean opens(byte[] body, String pw) throws Exception {
        try (POIFSFileSystem fs = new POIFSFileSystem(new ByteArrayInputStream(body))) {
            return Decryptor.getInstance(new EncryptionInfo(fs)).verifyPassword(pw);
        }
    }

    private List<List<String>> open(byte[] body) throws Exception {
        try (POIFSFileSystem fs = new POIFSFileSystem(new ByteArrayInputStream(body))) {
            Decryptor d = Decryptor.getInstance(new EncryptionInfo(fs));
            assertThat(d.verifyPassword(FILE_PW)).isTrue();
            List<List<String>> out = new ArrayList<>();
            try (XSSFWorkbook wb = new XSSFWorkbook(d.getDataStream(fs))) {
                int cols = wb.getSheetAt(0).getRow(0).getLastCellNum();
                for (Row row : wb.getSheetAt(0)) {
                    List<String> l = new ArrayList<>();
                    for (int i = 0; i < cols; i++) {
                        Cell c = row.getCell(i);
                        l.add(c == null ? "" : c.getCellType() == CellType.NUMERIC ? String.valueOf(c.getNumericCellValue()) : c.getStringCellValue());
                    }
                    out.add(l);
                }
            }
            return out;
        }
    }

    private Map<String, Object> lastLog() {
        return jdbc.queryForMap("SELECT * FROM SYS_PII_ACCESS_LOG WHERE ACCESS_TYPE_CD = 'DOWNLOAD' ORDER BY PII_ACCESS_LOG_ID DESC LIMIT 1");
    }

    private long downloadLogs() {
        return count("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ACCESS_TYPE_CD = 'DOWNLOAD' AND PII_ACCESS_LOG_ID > " + maxPii);
    }

    private List<Long> subjects(long id) {
        return jdbc.queryForList("SELECT CAST(SUBJECT_REF_VAL AS UNSIGNED) FROM SYS_PII_ACCESS_LOG_SUBJECT WHERE SUBJECT_TYPE_CD = 'MEMBER' AND PII_ACCESS_LOG_ID = ?", Long.class, id);
    }

    private boolean agreed(long id, String item) {
        return count("SELECT COUNT(*) FROM MBR_CONSENT WHERE MEMBER_ID = " + id + " AND CONSENT_ITEM_CD = '" + item + "' AND CURRENT_YN = 'Y' AND AGREED_YN = 'Y'") > 0;
    }

    private boolean hasDetail(Object id) {
        return count("SELECT COUNT(*) FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = " + id) > 0;
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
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

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>();
            cols.forEach(c -> args.add(r.get(c)));
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + cols.stream().map(c -> c + " = ?").collect(Collectors.joining(", ")) + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
