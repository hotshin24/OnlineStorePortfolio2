package com.shop.system;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.time.BusinessCalendar.Kind;
import com.shop.common.vendor.ExternalVendors;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.system.service.SystemDailyCheckService;
import com.shop.system.service.SystemMasterService;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 영업일 달력·외부 업체 (시스템 SY-20 A·SY-21 A, 구현 IM-544 A~IM-551 A). 시각 2026-12-06 12:00 KST 고정.
 * 달력은 V13 시드(2024~2027, IM-545 A), 업체는 시드 6개(IM-546 A). 고친 달력 행·업체 행은 끝나면 되돌리고, 새로 만든 행은 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, SystemMasterTest.FixedClock.class})
class SystemMasterTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long ROOT = 1, QA = 9, ICH = 21, COURIER = 41;
    static final String PW = "Shop!Pass2026";
    static final LocalDate JAN4 = LocalDate.of(2027, 1, 4);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(ZonedDateTime.of(NOW, KST).toInstant(), KST);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired BusinessCalendar calendar;
    @Autowired ExternalVendors vendors;
    @Autowired SystemMasterService masters;
    @Autowired SystemDailyCheckService dailyCheck;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;

    long maxVendor, maxAction, maxRun, maxSession, maxCode, maxSend, maxAccess;
    List<Map<String, Object>> savedCalendar, savedVendor, savedAdmins;

    @BeforeEach
    void save() {
        maxVendor = max("EXTERNAL_VENDOR_ID", "SYS_EXTERNAL_VENDOR");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        savedCalendar = jdbc.queryForList("SELECT * FROM SYS_BUSINESS_CALENDAR WHERE CALENDAR_DT BETWEEN '2026-12-01' AND '2027-02-28'");
        savedVendor = jdbc.queryForList("SELECT * FROM SYS_EXTERNAL_VENDOR WHERE EXTERNAL_VENDOR_ID <= ?", maxVendor);
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH, EMAIL_ENC, EMAIL_HASH,"
                + " HASH_KEY_VER, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER"
                + " WHERE ADMIN_USER_ID IN (1, 9, 21)");
        String hash = passwords.encode(PW), ver = hasher.currentVersion();
        for (long id : new long[]{ROOT, QA, ICH})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?, HASH_KEY_VER = ?,"
                    + " CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), hasher.hmac(ver, phone(id)), ver, id);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM SYS_EXTERNAL_VENDOR WHERE EXTERNAL_VENDOR_ID > ?", maxVendor);
        jdbc.update("DELETE FROM SYS_BUSINESS_CALENDAR WHERE CALENDAR_DT BETWEEN '2026-12-01' AND '2027-02-28'");
        for (Map<String, Object> r : savedCalendar) insert("SYS_BUSINESS_CALENDAR", r);
        for (Map<String, Object> r : savedVendor) restoreRow("SYS_EXTERNAL_VENDOR", "EXTERNAL_VENDOR_ID", r);
        for (Map<String, Object> r : savedAdmins) restoreRow("SYS_ADMIN_USER", "ADMIN_USER_ID", r);
    }

    // ---------------------------------------------------------------- 기한 계산 (IM-544 A, IM-547 A)

    @Test
    @DisplayName("영업일 달력: 성탄절·주말을 건너뛰고, 회사 휴무는 출고 작업일만, 택배 휴무는 집화일만 바꾸고, 달력 밖은 토·일만 뺀다")
    void businessDays() {
        // 12-24(목) + 3영업일: 12-25 성탄절, 26·27 주말 → 28·29·30
        assertThat(calendar.plusBusinessDays(LocalDate.of(2026, 12, 24), 3)).isEqualTo(LocalDate.of(2026, 12, 30));
        assertThat(calendar.isBusinessDay(LocalDate.of(2026, 10, 5))).isFalse();   // 개천절 대체공휴일
        assertThat(calendar.isBusinessDay(LocalDate.of(2026, 10, 6))).isTrue();

        // 2027-01-04(월)를 회사 휴무로: 출고 작업일만 N → 법정 기한은 그대로, 재발송 목표일은 하루 밀림
        masters.updateCalendarDay(ROOT, JAN4, body(Map.of("shipmentWorkYn", "N", "holidayNm", "창고 재고 조사", "holidayTypeCd", "COMPANY_HOLIDAY"), null));
        LocalDate dec31 = LocalDate.of(2026, 12, 31);
        assertThat(calendar.plusBusinessDays(dec31, 1)).isEqualTo(JAN4);
        assertThat(calendar.plus(dec31, 1, Kind.SHIPPING)).isEqualTo(JAN4.plusDays(1));
        assertThat(calendar.plus(dec31, 1, Kind.PICKUP)).isEqualTo(JAN4);

        // 택배 휴무는 집화일(도착 예정일)만
        LocalDate jan5 = JAN4.plusDays(1);
        masters.updateCalendarDay(ROOT, jan5, body(Map.of("courierPickupYn", "N", "holidayNm", "택배 없는 날", "holidayTypeCd", "COURIER_HOLIDAY"), null));
        assertThat(calendar.plus(JAN4, 1, Kind.PICKUP)).isEqualTo(jan5.plusDays(1));
        assertThat(calendar.plusBusinessDays(JAN4, 1)).isEqualTo(jan5);

        // 달력 밖(2028): 토·일만 뺀다 (IM-547 A)
        assertThat(calendar.plusBusinessDays(LocalDate.of(2027, 12, 30), 3)).isEqualTo(LocalDate.of(2028, 1, 4));
    }

    @Test
    @DisplayName("시스템 매일 검증: 60일 안에 달력 행이 빠지면 그 날짜를 위반으로 센다, 다 있으면 0")
    void calendarCoverage() {
        String rule = SystemDailyCheckService.CALENDAR_COVERAGE;
        assertThat(dailyCheck.count(rule)).isZero();
        jdbc.update("DELETE FROM SYS_BUSINESS_CALENDAR WHERE CALENDAR_DT IN ('2027-01-10', '2027-01-11')");
        assertThat(dailyCheck.count(rule)).isEqualTo(2);
        assertThat(dailyCheck.sample(rule, 5)).containsExactly("2027-01-10", "2027-01-11");
        assertThat(calendar.plusBusinessDays(LocalDate.of(2027, 1, 8), 1)).isEqualTo(LocalDate.of(2027, 1, 11));   // 없는 날은 토·일 규칙
    }

    // ---------------------------------------------------------------- 업체 코드 (IM-549 A)

    @Test
    @DisplayName("업체 코드: 설정 코드가 시드 업체 ID로 이어지고, 사용 중지면 503 VENDOR_NOT_AVAILABLE, 재개하면 다시 쓴다")
    void vendorCodes() {
        assertThat(vendors.id("DEMO_COURIER")).isEqualTo(COURIER);
        assertThat(vendors.id("DEMO_MESSAGE")).isEqualTo(5);
        assertThat(vendors.id("DEMO_EMAIL")).isEqualTo(6);
        assertThat(vendors.id("DEMO_MOBILE_AUTH")).isEqualTo(21);
        assertError(() -> vendors.id("NO_SUCH_VENDOR"), ErrorCode.VENDOR_NOT_AVAILABLE);

        masters.stopVendor(ROOT, COURIER, body(Map.of("stopReasonCn", "계약 종료 예정"), null));
        assertError(() -> vendors.id("DEMO_COURIER"), ErrorCode.VENDOR_NOT_AVAILABLE);
        Object at = masters.vendor(COURIER).get("updatedAt");
        assertError(() -> masters.resumeVendor(ROOT, COURIER, body(Map.of(), null)), ErrorCode.MASTER_CHANGED);   // 본 수정 일시가 다름
        masters.resumeVendor(ROOT, COURIER, body(Map.of(), at));
        assertThat(vendors.id("DEMO_COURIER")).isEqualTo(COURIER);
        assertThat(masters.vendor(COURIER).get("stopReasonCn")).isNull();
    }

    @Test
    @DisplayName("관리: 지난 날짜 409, 휴일 구분 없음 400, 모두 Y면 이름·구분 비움, 업체 코드 중복·형식·변경 거부, 계약 기간 역순 400")
    void validation() {
        assertError(() -> masters.updateCalendarDay(ROOT, NOW.toLocalDate(), body(Map.of("businessDayYn", "N"), null)), ErrorCode.CALENDAR_PAST_DATE);
        assertError(() -> masters.updateCalendarDay(ROOT, LocalDate.of(2030, 1, 2), body(Map.of(), null)), ErrorCode.CALENDAR_DATE_NOT_FOUND);
        assertError(() -> masters.updateCalendarDay(ROOT, JAN4, body(Map.of("businessDayYn", "N"), null)), ErrorCode.CALENDAR_INPUT_INVALID);
        LocalDate jan1 = LocalDate.of(2027, 1, 1);
        Object at = updatedAt(jan1);
        assertThat(masters.updateCalendarDay(ROOT, jan1, body(Map.of("businessDayYn", "Y", "shipmentWorkYn", "Y", "courierPickupYn", "Y"), at)))
                .containsExactly("businessDayYn", "shipmentWorkYn", "courierPickupYn", "holidayNm", "holidayTypeCd");
        assertThat(jdbc.queryForObject("SELECT HOLIDAY_NM FROM SYS_BUSINESS_CALENDAR WHERE CALENDAR_DT = '2027-01-01'", String.class)).isNull();

        assertError(() -> masters.createVendor(ROOT, Map.of("vendorCd", "DEMO_COURIER", "vendorTypeCd", "COURIER", "vendorNm", "x")), ErrorCode.VENDOR_CODE_DUPLICATE);
        assertError(() -> masters.createVendor(ROOT, Map.of("vendorCd", "bad-code", "vendorTypeCd", "COURIER", "vendorNm", "x")), ErrorCode.VENDOR_INPUT_INVALID);
        assertError(() -> masters.createVendor(ROOT, Map.of("vendorCd", "NEW_PG", "vendorTypeCd", "PG", "vendorNm", "새 PG",
                "contractStartDt", "2027-01-01", "contractEndDt", "2026-12-31")), ErrorCode.VENDOR_INPUT_INVALID);
        long id = masters.createVendor(ROOT, Map.of("vendorCd", "NEW_PG", "vendorTypeCd", "PG", "vendorNm", "새 PG", "contractStartDt", "2027-01-01"));
        assertThat(masters.vendor(id).get("useYn")).isEqualTo("Y");
        assertError(() -> masters.updateVendor(ROOT, id, body(Map.of("vendorCd", "OTHER_PG"), null)), ErrorCode.VENDOR_INPUT_INVALID);
        assertThat(masters.updateVendor(ROOT, id, body(Map.of("vendorNm", "새 PG 2", "memoCn", "계약서 v2"), null))).containsExactly("vendorNm", "memoCn");
    }

    // ---------------------------------------------------------------- 동시성 (IM-551 A)

    @Test
    @DisplayName("동시성: 같은 날짜를 같은 수정 일시로 두 관리자가 동시에 고치면 하나만 되고 하나는 409 MASTER_CHANGED")
    void concurrentCalendarEdit() throws Exception {
        LocalDate d = LocalDate.of(2027, 1, 6);
        List<String> out = race(
                () -> masters.updateCalendarDay(ROOT, d, body(Map.of("shipmentWorkYn", "N", "holidayNm", "재고 조사", "holidayTypeCd", "COMPANY_HOLIDAY"), null)),
                () -> masters.updateCalendarDay(QA, d, body(Map.of("courierPickupYn", "N", "holidayNm", "택배 휴무", "holidayTypeCd", "COURIER_HOLIDAY"), null)));
        assertThat(out).containsExactlyInAnyOrder("OK", "MASTER_CHANGED");
    }

    // ---------------------------------------------------------------- HTTP

    @Test
    @DisplayName("HTTP: 최고 관리자가 달력 월 조회·날짜 수정·업체 등록(201)·수정, 작업 로그에 바뀐 항목 이름, 물류는 403")
    void http() throws Exception {
        Login root = login("admin.root", ROOT);
        mvc.perform(root.with(get("/api/admin/business-calendar").param("month", "2026-12"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(31)).andExpect(jsonPath("$[24].holidayNm").value("기독탄신일"));
        mvc.perform(root.with(put("/api/admin/business-calendar/2027-01-04")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shipmentWorkYn\": \"N\", \"holidayNm\": \"창고 재고 조사\", \"holidayTypeCd\": \"COMPANY_HOLIDAY\", \"expectUpdatedAt\": null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.shipmentWorkYn").value("N"));
        Map<String, Object> act = lastAction();
        assertThat(act.get("ACTION_TYPE_CD")).isEqualTo("UPDATE");
        assertThat(act.get("REFERENCE_JSON").toString()).contains("shipmentWorkYn").contains("2027-01-04");

        mvc.perform(root.with(post("/api/admin/external-vendors")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"vendorCd\": \"HTTP_COURIER\", \"vendorTypeCd\": \"COURIER\", \"vendorNm\": \"HTTP 택배\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.vendorCd").value("HTTP_COURIER"));
        assertThat(lastAction().get("ACTION_TYPE_CD")).isEqualTo("CREATE");
        mvc.perform(root.with(put("/api/admin/external-vendors/" + COURIER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerServicePhoneNo\": \"1588-1234\", \"expectUpdatedAt\": " + json(masters.vendor(COURIER).get("updatedAt")) + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.customerServicePhoneNo").value("1588-1234"));
        assertThat(lastAction().get("REFERENCE_JSON").toString()).contains("customerServicePhoneNo").doesNotContain("1588-1234");

        // 고를 값과 담당 관리자 이름 (관리자 13, 구현 IM-702 A)
        mvc.perform(root.with(get("/api/admin/external-vendors/options"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.types.length()").value(SystemMasterService.VENDOR_TYPES.size()))
                .andExpect(jsonPath("$.admins[0].adminUserId").exists());
        mvc.perform(root.with(put("/api/admin/external-vendors/" + COURIER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"responsibleAdminUserId\": 21, \"expectUpdatedAt\": " + json(masters.vendor(COURIER).get("updatedAt")) + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.responsibleAdminNm").isNotEmpty());

        Login ich = login("wh.ich", ICH);
        mvc.perform(ich.with(get("/api/admin/external-vendors"))).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- 도우미

    private static Map<String, Object> body(Map<String, Object> m, Object expectUpdatedAt) {
        Map<String, Object> b = new HashMap<>(m);
        b.put("expectUpdatedAt", expectUpdatedAt == null ? null : expectUpdatedAt.toString());
        return b;
    }

    private static String json(Object v) {
        return v == null ? "null" : "\"" + v + "\"";
    }

    private Object updatedAt(LocalDate d) {
        return masters.calendar(d.toString().substring(0, 7)).stream().filter(r -> d.equals(r.get("calendarDt"))).findFirst().orElseThrow().get("updatedAt");
    }

    private Map<String, Object> lastAction() {
        return jdbc.queryForMap("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID DESC LIMIT 1", maxAction);
    }

    private long max(String col, String table) {
        Long v = jdbc.queryForObject("SELECT MAX(" + col + ") FROM " + table, Long.class);
        return v == null ? 0 : v;
    }

    private void insert(String table, Map<String, Object> r) {
        List<String> cols = new ArrayList<>(r.keySet());
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", cols) + ") VALUES (" + String.join(", ", cols.stream().map(c -> "?").toList()) + ")",
                cols.stream().map(r::get).toArray());
    }

    private void restoreRow(String table, String key, Map<String, Object> r) {
        List<String> cols = r.keySet().stream().filter(c -> !c.equals(key)).toList();
        List<Object> args = new ArrayList<>(cols.stream().map(r::get).toList());
        args.add(r.get(key));
        jdbc.update("UPDATE " + table + " SET " + String.join(", ", cols.stream().map(c -> c + " = ?").toList()) + " WHERE " + key + " = ?", args.toArray());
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
            fail("오류가 나야 합니다: " + code);
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(code);
        }
    }
}
