package com.shop.admin;

import com.shop.TestcontainersConfiguration;
import com.shop.admin.query.AdminExcelExporter;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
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
 * 결제·환불 요청·출고 목록 엑셀 (구현 IM-650 A~IM-653 A). 시각 고정 2026-12-06 12:00.
 * 관리자 1 admin.root(최고 관리자), 21 wh.ich(이천 물류, 결제 권한 없음), 22 wh.bsn(부산 물류, 테스트 데이터 출고 요청은 모두 이천).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdminExportTest.Clocks.class})
class AdminExportTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026";
    static final String RANGE = "from=2026-11-01&to=2026-11-30";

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
    @Autowired AdminExcelExporter exporter;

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
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxPii);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
    }

    @Test
    @DisplayName("결제·환불 엑셀: 사유 없으면 400·로그 없음, 기간 상한은 목록과 같음, 줄 수 = 목록 건수, 코드는 이름으로, 회원 칸 없음, 작업 로그에 사유")
    void payments() throws Exception {
        Login root = login("admin.root", 1);
        for (String bad : List.of("/api/admin/payments/export?" + RANGE, "/api/admin/payments/export?" + RANGE + "&excelReason= ",
                "/api/admin/refund-requests/export?" + RANGE + "&excelReason=" + "a".repeat(201),
                "/api/admin/payments/export?from=2026-08-01&to=2026-11-30&excelReason=ok"))
            mvc.perform(root.with(get(bad))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_QUERY_INVALID"));
        assertThat(actionLogs()).isEmpty();

        List<List<String>> pay = sheet(mvc.perform(root.with(get("/api/admin/payments/export?" + RANGE)).param("excelReason", " 11월 정산 확인 ")).andExpect(status().isOk()).andReturn());
        long n = count("SELECT COUNT(*) FROM PAY_PAYMENT WHERE CREATED_AT >= '2026-11-01' AND CREATED_AT < '2026-12-01'");
        assertThat(n).isPositive();
        assertThat(pay).hasSize((int) n + 1);
        assertThat(pay.get(0)).startsWith("결제번호", "주문번호").noneMatch(h -> h.contains("회원") || h.contains("이름"));
        int method = pay.get(0).indexOf("결제 수단"), amt = pay.get(0).indexOf("승인 금액");
        assertThat(pay.subList(1, pay.size())).allSatisfy(r -> assertThat(r.get(method)).doesNotMatch("[A-Z_]+"));   // 코드 값이 아니라 이름
        long sum = count("SELECT SUM(APPROVED_AMT) FROM PAY_PAYMENT WHERE CREATED_AT >= '2026-11-01' AND CREATED_AT < '2026-12-01'");
        assertThat(pay.subList(1, pay.size()).stream().mapToDouble(r -> r.get(amt).isEmpty() ? 0 : Double.parseDouble(r.get(amt))).sum()).isEqualTo((double) sum);

        List<List<String>> ref = sheet(mvc.perform(root.with(get("/api/admin/refund-requests/export?" + RANGE)).param("excelReason", "환불 확인")).andExpect(status().isOk()).andReturn());
        assertThat(ref).hasSize((int) count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE REQUESTED_AT >= '2026-11-01' AND REQUESTED_AT < '2026-12-01'") + 1);
        assertThat(ref.size()).isGreaterThan(1);
        int status = ref.get(0).indexOf("처리 상태");
        assertThat(ref.get(1).get(status)).doesNotMatch("[A-Z_]+");

        List<Map<String, Object>> logs = actionLogs();
        assertThat(logs).hasSize(2).allSatisfy(l -> assertThat(l).containsEntry("ACTION_TYPE_CD", "DATA_EXPORT").containsEntry("SCREEN_FUNCTION_CD", "PAY_PAYMENT"));
        assertThat(logs.get(0)).containsEntry("ACTION_REASON_CN", "11월 정산 확인");
        assertThat(logs.get(0).get("REFERENCE_JSON").toString()).contains("\"rows\": " + n).contains("2026-11-01~2026-11-30");
        assertThat(count("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > " + maxPii + " AND ACCESS_TYPE_CD = 'BULK_VIEW'")).isZero();
        mvc.perform(login("wh.ich", 21).with(get("/api/admin/payments/export?" + RANGE)).param("excelReason", "x"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
    }

    @Test
    @DisplayName("출고 엑셀: 출고 요청 1건 = 1줄, 수량 합계·송장번호, 이름 없음, 담당 창고만(부산은 0줄), 담당 밖 창고 지정 403")
    void shipments() throws Exception {
        String url = "/api/admin/shipments/export?" + RANGE;
        List<List<String>> x = sheet(mvc.perform(login("wh.ich", 21).with(get(url)).param("excelReason", "기한 확인")).andExpect(status().isOk()).andReturn());
        assertThat(x).hasSize((int) count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE REQUESTED_AT >= '2026-11-01' AND REQUESTED_AT < '2026-12-01'") + 1);
        List<String> h = x.get(0);
        assertThat(h).noneMatch(c -> c.contains("받는") || c.contains("이름") || c.contains("회원"));
        for (List<String> r : x.subList(1, x.size())) {
            long id = (long) Double.parseDouble(r.get(h.indexOf("출고 요청 번호")));
            Map<String, Object> q = jdbc.queryForMap("SELECT SUM(REQUEST_QTY) Q, SUM(SHIPPED_QTY) S, SUM(OUT_OF_STOCK_QTY) O FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", id);
            assertThat(Double.parseDouble(r.get(h.indexOf("요청 수량")))).isEqualTo(((Number) q.get("Q")).doubleValue());
            assertThat(Double.parseDouble(r.get(h.indexOf("출고 수량")))).isEqualTo(((Number) q.get("S")).doubleValue());
            assertThat(Double.parseDouble(r.get(h.indexOf("결품 수량")))).isEqualTo(((Number) q.get("O")).doubleValue());
            List<String> nos = jdbc.queryForList("SELECT DISTINCT w.TRACKING_NO FROM DLV_SHIPMENT_WAYBILL w JOIN DLV_SHIPMENT_WAYBILL_ITEM i ON i.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID"
                    + " JOIN DLV_SHIPMENT_REQUEST_ITEM s ON s.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID"
                    + " WHERE s.SHIPMENT_REQUEST_ID = ? AND w.SHIPMENT_WAYBILL_STATUS_CD <> 'WAYBILL_CANCELED' ORDER BY 1", String.class, id);
            assertThat(r.get(h.indexOf("송장번호"))).isEqualTo(String.join(", ", nos));
        }
        assertThat(x.subList(1, x.size())).anySatisfy(r -> assertThat(r.get(h.indexOf("송장번호"))).isNotEmpty());
        Login bsn = login("wh.bsn", 22);
        assertThat(sheet(mvc.perform(bsn.with(get(url)).param("excelReason", "확인")).andExpect(status().isOk()).andReturn())).hasSize(1);
        mvc.perform(bsn.with(get(url + "&warehouseId=1")).param("excelReason", "확인")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        assertThat(actionLogs()).hasSize(2);
    }

    @Test
    @DisplayName("10,000행을 넘으면 400, 읽지도 않고 로그도 없음")
    void tooLarge() {
        AdminExcelExporter.Sheet s = new AdminExcelExporter.Sheet("PAY_PAYMENT", "t", List.of(new AdminExcelExporter.Col("A", "가")));
        assertThatThrownBy(() -> exporter.export(s, "확인", "조건", 10_001, n -> { throw new AssertionError(); }, 1, "-"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_EXPORT_TOO_LARGE));
        assertThat(actionLogs()).isEmpty();
    }

    // ---------------------------------------------------------------- 도우미

    private List<List<String>> sheet(MvcResult r) throws Exception {
        assertThat(r.getResponse().getHeader("Content-Disposition")).contains(".xlsx");
        List<List<String>> out = new ArrayList<>();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(r.getResponse().getContentAsByteArray()))) {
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

    private List<Map<String, Object>> actionLogs() {
        return jdbc.queryForList("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", maxLog);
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
