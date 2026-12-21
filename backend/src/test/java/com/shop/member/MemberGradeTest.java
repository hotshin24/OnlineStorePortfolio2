package com.shop.member;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.security.JwtProperties;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberGradeService.Result;
import com.shop.member.service.MemberGradeService.Seen;
import com.shop.member.service.MemberGradeService;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.order.service.OrderCreateRequest;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 회원 수동 등급 (구현 IM-670 A~IM-676 A). 시각은 2026-12-06(일) 12:00 KST에서 시작해 옮긴다.
 * 테스트 데이터: 회원 1 PLATINUM(이력 있음), 3 SILVER(이력 없음, 할인 0), 4 탈퇴 유예. SKU 6 파자마 세트 69,000원.
 * 커밋된 주문·이력·로그를 지우고 회원 행을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MemberGradeTest.Clocks.class})
class MemberGradeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDate TODAY = NOW.toLocalDate();
    static final String PW = "Shop!Pass2026";

    static class MovableClock extends Clock {
        final java.util.concurrent.atomic.AtomicReference<java.time.Instant> at = new java.util.concurrent.atomic.AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public java.time.Instant instant() { return at.get(); }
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

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired MockMvc mvc;
    @Autowired MemberGradeService service;
    @Autowired JwtProperties jwtProps;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    final JsonMapper json = JsonMapper.builder().build();

    long maxOrderId, maxHist, maxRun, maxLog, maxChange, maxSession, maxCode, maxSend, maxPii;
    List<Map<String, Object>> savedMembers, savedStock, savedJobs, savedAdmins, savedDetail;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxOrderId = max("ORDER_ID", "ORD_ORDER");
        maxHist = max("MEMBER_GRADE_CHANGE_HIST_ID", "MBR_MEMBER_GRADE_CHANGE_HIST");
        maxRun = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        maxLog = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxPii = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        savedMembers = jdbc.queryForList("SELECT MEMBER_ID, GRADE_ID, GRADE_APPLIED_AT, MANUAL_GRADE_YN, MANUAL_GRADE_END_DT, MANUAL_GRADE_REASON_CN, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM MBR_MEMBER");
        savedDetail = jdbc.queryForList("SELECT MEMBER_ID, EMAIL_ENC, MOBILE_PHONE_NUMBER_ENC FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID = 3");
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT BATCH_JOB_ID, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_BATCH_JOB");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT,"
                + " UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 7)");
    }

    @AfterEach
    void restore() {
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        restoreRows("INV_STOCK", "STOCK_ID", savedStock);
        jdbc.update("DELETE FROM MBR_MEMBER_GRADE_CHANGE_HIST WHERE MEMBER_GRADE_CHANGE_HIST_ID > ?", maxHist);
        restoreRows("MBR_MEMBER", "MEMBER_ID", savedMembers);
        restoreRows("MBR_MEMBER_DETAIL", "MEMBER_ID", savedDetail);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRun);
        restoreRows("SYS_BATCH_JOB", "BATCH_JOB_ID", savedJobs);
        jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxPii);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ?", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        restoreRows("SYS_ADMIN_USER", "ADMIN_USER_ID", savedAdmins);
    }

    @Test
    @DisplayName("지정: 실버 → 플래티넘, 주문 금액에 바로 2% 할인, 이력·변경 로그. 연장은 적용 일시 그대로 이력 1행, 끝내면 바로 실버와 원래 금액")
    void assignExtendEnd() throws Exception {
        assertThat(quote(3)).isEqualTo(69_000);
        Result r = service.assign(no(3), "PLATINUM", TODAY.plusMonths(3), " 배송 사고 보상 ", seen(3));
        assertThat(r.gradeCd()).isEqualTo("PLATINUM");
        assertThat(r.baseGradeCd()).isEqualTo("SILVER");
        assertThat(r.gradeAppliedAt()).isEqualTo(NOW);
        assertThat(quote(3)).isEqualTo(67_620);
        clock.set(NOW.plusHours(1));
        assertError(() -> service.assign(no(3), "PLATINUM", TODAY.plusMonths(3), "배송 사고 보상", seen(3)), ErrorCode.MEMBER_GRADE_INVALID);   // 바뀐 값 없음
        Result ext = service.assign(no(3), "PLATINUM", TODAY.plusMonths(6), "연장", seen(3));
        assertThat(ext.gradeAppliedAt()).isEqualTo(NOW);   // 등급은 그대로라 적용 일시도 그대로
        assertThat(service.assign(no(3), "GOLD", TODAY.plusMonths(1), "낮춤", seen(3)).baseGradeCd()).isEqualTo("SILVER");   // 원래 등급보다만 높으면 됨
        Result end = service.end(no(3), "잘못 지정", seen(3));
        assertThat(end.gradeCd()).isEqualTo("SILVER");
        assertThat(end.manualGradeYn()).isEqualTo("N");
        assertThat(quote(3)).isEqualTo(69_000);
        assertThat(hists(3)).containsExactly("MANUAL:SILVER>PLATINUM:배송 사고 보상 (만료 2027-03-06)", "MANUAL:PLATINUM>PLATINUM:연장 (만료 2027-06-06)",
                "MANUAL:PLATINUM>GOLD:낮춤 (만료 2027-01-06)", "MANUAL_EXPIRED:GOLD>SILVER:조기 종료: 잘못 지정");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ? AND TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = 3", Long.class, maxChange)).isEqualTo(4);
        assertError(() -> service.end(no(3), "또", seen(3)), ErrorCode.MEMBER_GRADE_CHANGED);
        // 다시 지정하면 이번에는 만료 복귀 행에서 원래 등급을 찾는다
        assertThat(service.assign(no(3), "BLACK", TODAY.plusDays(1), "다시", seen(3)).baseGradeCd()).isEqualTo("SILVER");
    }

    @Test
    @DisplayName("거부: 원래 등급 이하, 오늘·1년 초과 만료일, 빈 사유·141자, 없는 등급, 탈퇴 유예 회원, 없는 회원, 옛 화면")
    void rejected() {
        LocalDate end = TODAY.plusMonths(1);
        for (String g : List.of("WELCOME", "GOLD", "PLATINUM", "DIAMOND"))
            assertError(() -> service.assign(no(1), g, end, "x", seen(1)), ErrorCode.MEMBER_GRADE_INVALID);
        for (LocalDate d : List.of(TODAY, TODAY.plusYears(1).plusDays(1)))
            assertError(() -> service.assign(no(1), "BLACK", d, "x", seen(1)), ErrorCode.MEMBER_GRADE_INVALID);
        for (String w : List.of(" ", "가".repeat(141)))
            assertError(() -> service.assign(no(1), "BLACK", end, w, seen(1)), ErrorCode.MEMBER_GRADE_INVALID);
        assertError(() -> service.assign(no(4), "BLACK", end, "x", seen(4)), ErrorCode.MEMBER_NOT_ACTIVE);
        assertError(() -> service.assign("M0000000000", "BLACK", end, "x", null), ErrorCode.MEMBER_NOT_FOUND);
        Seen old = seen(1);
        assertThat(service.assign(no(1), "BLACK", TODAY.plusYears(1), "가".repeat(140), old).gradeCd()).isEqualTo("BLACK");
        assertError(() -> service.assign(no(1), "BLACK", end, "x", old), ErrorCode.MEMBER_GRADE_CHANGED);
    }

    @Test
    @DisplayName("만료: 만료일까지는 그대로, 다음 날 배치가 이력의 원래 등급으로 되돌리고 이력 1행. 두 번 돌려도 한 번")
    void expire() {
        service.assign(no(1), "BLACK", TODAY.plusDays(2), "보상", seen(1));
        clock.set(TODAY.plusDays(2).atTime(0, 10));
        assertThat(service.expire().successCnt).isZero();
        assertThat(grade(1)).isEqualTo("BLACK:Y");
        LocalDateTime at = TODAY.plusDays(3).atTime(0, 10);
        clock.set(at);
        BatchRunRow r = service.expire();
        assertThat(r.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(r.successCnt).isEqualTo(1);
        assertThat(grade(1)).isEqualTo("PLATINUM:N");
        assertThat(jdbc.queryForObject("SELECT GRADE_APPLIED_AT FROM MBR_MEMBER WHERE MEMBER_ID = 1", LocalDateTime.class)).isEqualTo(at);
        assertThat(hists(1).getLast()).isEqualTo("MANUAL_EXPIRED:BLACK>PLATINUM:만료일 2026-12-08 지남");
        clock.set(at.plusDays(1));
        assertThat(service.expire().targetCnt).isZero();
    }

    @Test
    @DisplayName("동시성: 지정과 주문이 겹쳐도 주문은 실버 금액이거나(409로 다시 확인) 한 등급으로만 계산됨")
    void assignVersusOrder() throws Exception {
        for (int i = 0; i < 6; i++) {
            Seen seen = seen(3);
            ExecutorService ex = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<MvcResult> order = ex.submit(() -> { go.await(); return order(3, 69_000); });
            Future<Result> grade = ex.submit(() -> { go.await(); return service.assign(no(3), "PLATINUM", TODAY.plusDays(10), "보상", seen); });
            go.countDown();
            MvcResult o = order.get(30, TimeUnit.SECONDS);
            assertThat(grade.get(30, TimeUnit.SECONDS).gradeCd()).isEqualTo("PLATINUM");
            ex.shutdown();
            String b = o.getResponse().getContentAsString();
            if (o.getResponse().getStatus() == 201) {
                String no = JsonPath.read(b, "$.orderNo");
                Map<String, Object> d = jdbc.queryForMap("SELECT d.ORDER_GRADE_CD G, d.ORDER_MANUAL_GRADE_YN M, o.PAYMENT_AMT A FROM ORD_ORDER o JOIN ORD_MEMBER_ORDER_DETAIL d ON d.ORDER_ID = o.ORDER_ID WHERE o.ORDER_NO = ?", no);
                assertThat(d.get("G") + ":" + d.get("M") + ":" + ((Number) d.get("A")).longValue()).isEqualTo("SILVER:N:69000");
            } else {
                assertThat((String) JsonPath.read(b, "$.code")).isEqualTo("ORDER_AMOUNT_CHANGED");
                assertThat((Integer) JsonPath.read(b, "$.paymentAmt")).isEqualTo(67_620);
            }
            clock.set(NOW.plusMinutes(i + 1));
            service.end(no(3), "되돌림", seen(3));
        }
    }

    @Test
    @DisplayName("동시성: 만료 배치와 연장이 겹치면 연장이 먼저면 그대로 남고, 배치가 먼저면 연장은 409")
    void expireVersusExtend() throws Exception {
        for (int i = 0; i < 6; i++) {
            LocalDate d = TODAY.plusDays(i * 3L);
            clock.set(d.atTime(12, 0));
            service.assign(no(1), "BLACK", d.plusDays(1), "보상", seen(1));
            clock.set(d.plusDays(2).atTime(0, 10));
            Seen seen = seen(1);
            ExecutorService ex = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<BatchRunRow> batch = ex.submit(() -> { go.await(); return service.expire(); });
            Future<String> extend = ex.submit(() -> { go.await(); return outcome(() -> service.assign(no(1), "BLACK", d.plusDays(30), "연장", seen)); });
            go.countDown();
            assertThat(batch.get(30, TimeUnit.SECONDS).batchRunStatusCd).isEqualTo("SUCCEEDED");
            String out = extend.get(30, TimeUnit.SECONDS);
            ex.shutdown();
            assertThat(grade(1)).isEqualTo("OK".equals(out) ? "BLACK:Y" : "PLATINUM:N");
            assertThat(out).isIn("OK", "MEMBER_GRADE_CHANGED");
            if ("OK".equals(out)) service.end(no(1), "되돌림", seen(1));
        }
    }

    @Test
    @DisplayName("HTTP: 고객 응대는 등급 목록 200·지정 403, 최고 관리자 지정·끝내기 200, 회원 상세에 원래 등급과 이력, 작업 로그 2행")
    void http() throws Exception {
        String hash = passwords.encode(PW);
        for (long id : new long[]{1, 7})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), id);
        jdbc.update("UPDATE MBR_MEMBER_DETAIL SET EMAIL_ENC = ?, MOBILE_PHONE_NUMBER_ENC = ? WHERE MEMBER_ID = 3", cipher.encrypt("grade3@example.com"), cipher.encrypt("01055556666"));
        String url = "/api/admin/members/" + no(3);
        String body = "{\"gradeCd\": \"GOLD\", \"endDt\": \"2027-01-31\", \"reason\": \"보상\", \"seen\": {\"gradeAppliedAt\": \"" + seen(3).gradeAppliedAt() + "\", \"manualGradeEndDt\": null}}";
        Login kim = login("md.kim", 7);
        mvc.perform(kim.with(get("/api/admin/members/grades"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(5)).andExpect(jsonPath("$[0].gradeCd").value("WELCOME"));
        mvc.perform(kim.with(put(url + "/manual-grade")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login root = login("admin.root", 1);
        mvc.perform(root.with(put(url + "/manual-grade")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.gradeCd").value("GOLD"));
        MvcResult d = mvc.perform(root.with(get(url)).header("X-Access-Reason", "CUSTOMER_INQUIRY")).andExpect(status().isOk()).andExpect(jsonPath("$.member.BASE_GRADE_CD").value("SILVER"))
                .andExpect(jsonPath("$.member.MANUAL_GRADE_END_DT").value("2027-01-31")).andExpect(jsonPath("$.gradeHists[0].CHANGE_REASON_CD").value("MANUAL")).andReturn();
        String at = JsonPath.read(d.getResponse().getContentAsString(), "$.member.GRADE_APPLIED_AT");
        mvc.perform(root.with(post(url + "/manual-grade/end")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"잘못 지정\", \"seen\": {\"gradeAppliedAt\": \"" + at + "\", \"manualGradeEndDt\": \"2027-01-31\"}}")).andExpect(status().isOk()).andExpect(jsonPath("$.gradeCd").value("SILVER"));
        List<Map<String, Object>> logs = jdbc.queryForList("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID = 3", maxLog);
        assertThat(logs).hasSize(2).allSatisfy(l -> assertThat(l).containsEntry("ACTION_TYPE_CD", "UPDATE").containsEntry("SCREEN_FUNCTION_CD", "MBR_MEMBER"));
    }

    // ---------------------------------------------------------------- 도우미

    private String no(long id) {
        return jdbc.queryForObject("SELECT MEMBER_NO FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, id);
    }

    private Seen seen(long id) {
        return jdbc.queryForObject("SELECT GRADE_APPLIED_AT, MANUAL_GRADE_END_DT FROM MBR_MEMBER WHERE MEMBER_ID = ?",
                (rs, n) -> new Seen(rs.getObject(1, LocalDateTime.class), rs.getObject(2, LocalDate.class)), id);
    }

    private String grade(long id) {
        return jdbc.queryForObject("SELECT CONCAT(g.GRADE_CD, ':', m.MANUAL_GRADE_YN) FROM MBR_MEMBER m JOIN MBR_GRADE g ON g.GRADE_ID = m.GRADE_ID WHERE m.MEMBER_ID = ?", String.class, id);
    }

    private List<String> hists(long id) {
        return jdbc.queryForList("SELECT CONCAT(h.CHANGE_REASON_CD, ':', p.GRADE_CD, '>', n.GRADE_CD, ':', h.CHANGE_MEMO_CN) FROM MBR_MEMBER_GRADE_CHANGE_HIST h JOIN MBR_GRADE n ON n.GRADE_ID = h.AFTER_GRADE_ID"
                + " JOIN MBR_GRADE p ON p.GRADE_ID = h.BEFORE_GRADE_ID WHERE h.MEMBER_ID = ? AND h.MEMBER_GRADE_CHANGE_HIST_ID > ? ORDER BY h.MEMBER_GRADE_CHANGE_HIST_ID", String.class, id, maxHist);
    }

    private int quote(long memberId) throws Exception {
        MvcResult q = mvc.perform(post("/api/members/orders/quote").header("Authorization", token(memberId)).header("X-Sales-Channel", "APP")
                .contentType(MediaType.APPLICATION_JSON).content("{\"orderEntryPath\":\"CART\",\"items\":[{\"skuId\":6,\"qty\":1}]}")).andReturn();
        assertThat(q.getResponse().getStatus()).as(q.getResponse().getContentAsString()).isEqualTo(200);
        return JsonPath.read(q.getResponse().getContentAsString(), "$.paymentAmt");
    }

    private MvcResult order(long memberId, long expected) throws Exception {
        OrderCreateRequest body = new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(6L, 1)), expected,
                new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", "PASSWORD", "#1234", "부재 시 문 앞", "1168010100"), "TERMS-2026-11");
        return mvc.perform(post("/api/members/orders").header("Authorization", token(memberId)).header("X-Sales-Channel", "APP").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andReturn();
    }

    private String token(long memberId) {
        return "Bearer " + new JwtService(jwtProps, Clock.systemUTC()).issue(TokenAudience.MEMBER, memberId).value();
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

    private static String outcome(Runnable r) {
        try {
            r.run();
            return "OK";
        } catch (BusinessException e) {
            return e.code().name();
        }
    }

    private void restoreRows(String table, String pk, List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            List<String> cols = r.keySet().stream().filter(c -> !c.equals(pk)).toList();
            List<Object> args = new ArrayList<>(cols.stream().map(r::get).toList());
            args.add(r.get(pk));
            jdbc.update("UPDATE " + table + " SET " + String.join(", ", cols.stream().map(c -> c + " = ?").toList()) + " WHERE " + pk + " = ?", args.toArray());
        }
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }
}
