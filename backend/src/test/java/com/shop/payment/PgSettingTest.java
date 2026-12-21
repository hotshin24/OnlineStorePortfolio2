package com.shop.payment;

import com.shop.TestcontainersConfiguration;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.service.PgSettingService;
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
 * 관리자 PG 설정: 라우팅·카드사 계약·코드 대응 (관리자 AD-54 A, 구현 IM-839 A·IM-878 A~IM-880 A). 시각 2026-12-06 12:00 KST 고정.
 * 테스트 데이터 설정: 카드 1순위 TOSS_PAYMENTS·2순위 NICEPAY, 간편결제 KAKAO_PAY 하나, 신한 직가맹·현대 PG 정산, 토스 코드 대응 4V·61·REJECT_CARD_COMPANY.
 * 새로 만든 행은 지우고 고친 행은 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PgSettingTest.FixedClock.class})
class PgSettingTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long ROOT = 1, ICH = 21;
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
    @Autowired PgSettingService settings;
    @Autowired MockMvc mvc;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired Hasher hasher;

    long maxSetting, maxAction, maxSession, maxCode, maxSend, maxAccess;
    List<Map<String, Object>> savedSettings, savedAdmins, savedDetail, savedProcessing;

    @BeforeEach
    void save() {
        maxSetting = max("PG_SETTING_ID", "PAY_PG_SETTING");
        maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxSend = max("NOTIFICATION_SEND_ID", "SYS_NOTIFICATION_SEND");
        maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        savedSettings = withoutGenerated("PAY_PG_SETTING", "1 = 1");
        savedDetail = withoutGenerated("PAY_PAYMENT_METHOD_DETAIL", "1 = 1");
        savedProcessing = withoutGenerated("PAY_PAYMENT_PROCESSING", "1 = 1");
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, MOBILE_PHONE_NUMBER_HASH, EMAIL_ENC, EMAIL_HASH,"
                + " HASH_KEY_VER, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT, UPDATED_BY_TYPE_CD, UPDATED_BY, UPDATED_AT FROM SYS_ADMIN_USER"
                + " WHERE ADMIN_USER_ID IN (1, 21)");
        String hash = passwords.encode(PW), ver = hasher.currentVersion();
        for (long id : new long[]{ROOT, ICH})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, MOBILE_PHONE_NUMBER_HASH = ?, HASH_KEY_VER = ?,"
                    + " CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", hash, cipher.encrypt(phone(id)), hasher.hmac(ver, phone(id)), ver, id);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccess);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
        jdbc.update("DELETE FROM PAY_PG_SETTING WHERE PG_SETTING_ID > ?", maxSetting);
        for (Map<String, Object> r : savedSettings) restoreRow("PAY_PG_SETTING", "PG_SETTING_ID", r);
        for (Map<String, Object> r : savedDetail) restoreRow("PAY_PAYMENT_METHOD_DETAIL", "PAYMENT_ID", r);
        for (Map<String, Object> r : savedProcessing) restoreRow("PAY_PAYMENT_PROCESSING", "PAYMENT_ID", r);
        for (Map<String, Object> r : savedAdmins) restoreRow("SYS_ADMIN_USER", "ADMIN_USER_ID", r);
    }

    // ---------------------------------------------------------------- 라우팅

    @Test
    @DisplayName("라우팅 등록: 같은 수단·우선순위 기간이 겹치면 409, 끝난 뒤 기간이면 등록, 간편결제사·MID 용도·PG 업체·시작 일시 검사")
    void createRouting() {
        Map<String, Object> naver = Map.of("paymentMethodCd", "EASY_PAY", "easyPayProviderCd", "NAVER_PAY", "pgCd", "TOSS_PAYMENTS", "pgMidVal", "monowave01", "prioritySn", 1);
        long id = settings.create(ROOT, "ROUTING", naver).id();
        Map<String, Object> r = settings.get(id);
        assertThat(r).containsEntry("state", "ACTIVE").containsEntry("midPurposeCd", "GENERAL").containsEntry("routingScopeCd", "PAYMENT_METHOD").containsEntry("applyStartAt", NOW);
        assertError(() -> settings.create(ROOT, "ROUTING", naver), ErrorCode.PG_SETTING_OVERLAP);
        Map<String, Object> second = new HashMap<>(naver);
        second.put("prioritySn", 2);
        settings.create(ROOT, "ROUTING", second);
        long oneClick = settings.create(ROOT, "ROUTING", Map.of("paymentMethodCd", "ONE_CLICK", "pgCd", "NICEPAY", "pgMidVal", "bill2", "prioritySn", 2)).id();
        assertThat(settings.get(oneClick)).containsEntry("midPurposeCd", "BILLING");

        // 기간이 이어지기만 하면 겹침이 아니다
        settings.update(ROOT, id, body(Map.of("applyEndAt", "2026-12-20T00:00"), null));
        Map<String, Object> later = new HashMap<>(naver);
        later.put("pgCd", "NICEPAY");
        later.put("applyStartAt", "2026-12-20T00:00");
        assertThat(settings.get(settings.create(ROOT, "ROUTING", later).id())).containsEntry("state", "SCHEDULED");

        for (Map<String, Object> bad : List.<Map<String, Object>>of(
                Map.of("paymentMethodCd", "EASY_PAY", "pgCd", "TOSS_PAYMENTS", "pgMidVal", "m", "prioritySn", 3),                                // 간편결제사 없음
                Map.of("paymentMethodCd", "CARD", "easyPayProviderCd", "NAVER_PAY", "pgCd", "TOSS_PAYMENTS", "pgMidVal", "m", "prioritySn", 3),
                Map.of("paymentMethodCd", "CARD", "pgCd", "NO_SUCH_PG", "pgMidVal", "m", "prioritySn", 3),
                Map.of("paymentMethodCd", "CARD", "pgCd", "DEMO_COURIER", "pgMidVal", "m", "prioritySn", 3),                                       // PG 업체가 아님
                Map.of("paymentMethodCd", "CARD", "pgCd", "TOSS_PAYMENTS", "pgMidVal", "m", "prioritySn", 3, "applyStartAt", "2026-12-01T00:00"),  // 지난 시작
                Map.of("paymentMethodCd", "CARD", "pgCd", "TOSS_PAYMENTS", "pgMidVal", "m", "prioritySn", 0),
                Map.of("paymentMethodCd", "CARD", "pgCd", "TOSS_PAYMENTS", "pgMidVal", "m", "prioritySn", 3, "midPurposeCd", "BILLING")))         // 용도는 서버가 정함
            assertError(() -> settings.create(ROOT, "ROUTING", bad), ErrorCode.PG_SETTING_INPUT_INVALID);
    }

    @Test
    @DisplayName("수정: 시작한 행은 PG·MID를 바꿀 수 없고 우선순위·표시 이름은 됨, 시작 전 행은 모두 됨, 화면에서 본 수정 일시가 다르면 409")
    void updateStartedAndScheduled() {
        long card2 = settingId("PAYMENT_METHOD_CD = 'CARD' AND PRIORITY_SN = 2");
        Object seen = settings.get(card2).get("updatedAt");
        assertError(() -> settings.update(ROOT, card2, body(Map.of("pgMidVal", "other"), seen)), ErrorCode.PG_SETTING_INPUT_INVALID);
        assertError(() -> settings.update(ROOT, card2, body(Map.of("pgCd", "TOSS_PAYMENTS"), seen)), ErrorCode.PG_SETTING_INPUT_INVALID);
        assertError(() -> settings.update(ROOT, card2, body(Map.of("prioritySn", 1), seen)), ErrorCode.PG_SETTING_OVERLAP);
        assertThat(settings.update(ROOT, card2, body(Map.of("prioritySn", 3, "merchantDisplayNm", "MONOWAVE"), seen)).changed()).containsExactlyInAnyOrder("prioritySn", "merchantDisplayNm");
        assertError(() -> settings.update(ROOT, card2, body(Map.of("prioritySn", 4), seen)), ErrorCode.MASTER_CHANGED);

        long next = settings.create(ROOT, "ROUTING", Map.of("paymentMethodCd", "CARD", "pgCd", "NICEPAY", "pgMidVal", "m1", "prioritySn", 5, "applyStartAt", "2026-12-20T00:00")).id();
        settings.update(ROOT, next, body(Map.of("pgCd", "TOSS_PAYMENTS", "pgMidVal", "m2", "applyStartAt", "2026-12-25T00:00"), null));
        assertThat(settings.get(next)).containsEntry("pgCd", "TOSS_PAYMENTS").containsEntry("pgMidVal", "m2");
        assertError(() -> settings.update(ROOT, next, body(Map.of("applyStartAt", "2026-12-01T00:00"), settings.get(next).get("updatedAt"))), ErrorCode.PG_SETTING_INPUT_INVALID);
    }

    @Test
    @DisplayName("마지막 라우팅: 끄기·끝내기·삭제는 확인 표시가 없으면 409, 이어받을 행이 있으면 바로 저장")
    void lastRoute() {
        long kakao = settingId("EASY_PAY_PROVIDER_CD = 'KAKAO_PAY'");
        Object seen = settings.get(kakao).get("updatedAt");
        assertError(() -> settings.update(ROOT, kakao, body(Map.of("useYn", "N"), seen)), ErrorCode.PG_ROUTING_LAST);
        assertError(() -> settings.update(ROOT, kakao, body(Map.of("applyEndAt", "2026-12-20T00:00"), seen)), ErrorCode.PG_ROUTING_LAST);
        assertError(() -> settings.delete(ROOT, kakao, body(Map.of(), seen)), ErrorCode.PG_ROUTING_LAST);
        settings.create(ROOT, "ROUTING", Map.of("paymentMethodCd", "EASY_PAY", "easyPayProviderCd", "KAKAO_PAY", "pgCd", "NICEPAY", "pgMidVal", "k2", "prioritySn", 2, "applyStartAt", "2026-12-20T00:00"));
        settings.update(ROOT, kakao, body(Map.of("applyEndAt", "2026-12-20T00:00"), seen));   // 같은 시각부터 이어받음
        Object seen2 = settings.get(kakao).get("updatedAt");
        assertError(() -> settings.update(ROOT, kakao, body(Map.of("useYn", "N"), seen2)), ErrorCode.PG_ROUTING_LAST);   // 12-20까지 빈다
        settings.update(ROOT, kakao, body(Map.of("useYn", "N", "confirmLastRoute", true), seen2));
        assertThat(settings.get(kakao)).containsEntry("state", "ENDED");
        // 카드는 2순위가 남아 확인 없이 지워진다
        long card1 = settingId("PAYMENT_METHOD_CD = 'CARD' AND PRIORITY_SN = 1");
        settings.delete(ROOT, card1, body(Map.of(), settings.get(card1).get("updatedAt")));
        assertError(() -> settings.get(card1), ErrorCode.PG_SETTING_NOT_FOUND);
    }

    // ---------------------------------------------------------------- 카드사 계약·코드 대응

    @Test
    @DisplayName("카드사 계약: 같은 카드사 기간이 겹치면 409, 직가맹은 가맹점번호 필수, 코드 대응: 중복 409·표준 코드 검사")
    void contractAndMapping() {
        assertError(() -> settings.create(ROOT, "CARD_CONTRACT", Map.of("cardCompanyCd", "SHINHAN", "settlementMethodCd", "PG_SETTLEMENT")), ErrorCode.PG_SETTING_OVERLAP);
        assertError(() -> settings.create(ROOT, "CARD_CONTRACT", Map.of("cardCompanyCd", "SAMSUNG", "settlementMethodCd", "CARD_DIRECT")), ErrorCode.PG_SETTING_INPUT_INVALID);
        long id = settings.create(ROOT, "CARD_CONTRACT", Map.of("cardCompanyCd", "SAMSUNG", "settlementMethodCd", "CARD_DIRECT", "cardMerchantNo", "00998877", "applyStartAt", "2026-11-01T00:00")).id();
        assertError(() -> settings.update(ROOT, id, body(Map.of("cardMerchantNo", "1"), null)), ErrorCode.PG_SETTING_INPUT_INVALID);

        Map<String, Object> dup = Map.of("pgCd", "TOSS_PAYMENTS", "pgCodeGroupCd", "CARD_COMPANY", "pgCodeRawVal", "4V", "standardCodeVal", "HYUNDAI");
        assertError(() -> settings.create(ROOT, "CODE_MAPPING", dup), ErrorCode.PG_SETTING_OVERLAP);
        assertError(() -> settings.create(ROOT, "CODE_MAPPING", Map.of("pgCd", "TOSS_PAYMENTS", "pgCodeGroupCd", "PAYMENT_FAILURE_REASON", "pgCodeRawVal", "X", "standardCodeVal", "ORDER_EXPIRED")),
                ErrorCode.PG_SETTING_INPUT_INVALID);   // PG 실패 코드로 쓸 수 없는 사유
    }

    @Test
    @DisplayName("카드사 코드 대응을 등록하면 같은 원래 값의 지난 결제에 카드사가 채워지고 그 사유로 열린 예외가 완료됨 (IM-880 A)")
    void mappingFillsPayments() {
        long pay = jdbc.queryForObject("SELECT MIN(d.PAYMENT_ID) FROM PAY_PAYMENT_METHOD_DETAIL d JOIN PAY_PAYMENT p USING (PAYMENT_ID) WHERE p.PG_CD = 'TOSS_PAYMENTS' AND d.CARD_COMPANY_CD IS NOT NULL", Long.class);
        jdbc.update("UPDATE PAY_PAYMENT_METHOD_DETAIL SET CARD_COMPANY_CD = 'OTHER', PG_CARD_COMPANY_RAW_VAL = '9Z' WHERE PAYMENT_ID = ?", pay);
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET MANUAL_CHECK_REQUIRED_YN = 'Y', MANUAL_CHECK_REASON_CD = 'PG_CODE_UNMAPPED',"
                + " MANUAL_CHECK_RESOLVED_AT = NULL, MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID = NULL WHERE PAYMENT_ID = ?", pay);
        PgSettingService.Saved s = settings.create(ROOT, "CODE_MAPPING", Map.of("pgCd", "TOSS_PAYMENTS", "pgCodeGroupCd", "CARD_COMPANY", "pgCodeRawVal", "9Z", "standardCodeVal", "SAMSUNG"));
        assertThat(s.filledPaymentCnt()).isEqualTo(1);
        assertThat(s.resolvedExceptionCnt()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT CARD_COMPANY_CD FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID = ?", String.class, pay)).isEqualTo("SAMSUNG");
        Map<String, Object> pr = jdbc.queryForMap("SELECT * FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID = ?", pay);
        assertThat(pr.get("MANUAL_CHECK_RESOLVED_AT")).isEqualTo(NOW);
        assertThat(((Number) pr.get("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID")).longValue()).isEqualTo(ROOT);
    }

    // ---------------------------------------------------------------- 동시성·HTTP

    @Test
    @DisplayName("동시성: 같은 수단·우선순위 라우팅 두 건을 동시에 등록하면 하나만 저장")
    void concurrentCreate() throws Exception {
        Map<String, Object> b = Map.of("paymentMethodCd", "EASY_PAY", "easyPayProviderCd", "TOSS_PAY", "pgCd", "TOSS_PAYMENTS", "pgMidVal", "t1", "prioritySn", 1);
        assertThat(race(() -> settings.create(ROOT, "ROUTING", b), () -> settings.create(ROOT, "ROUTING", b))).containsExactlyInAnyOrder("OK", "PG_SETTING_OVERLAP");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_PG_SETTING WHERE EASY_PAY_PROVIDER_CD = 'TOSS_PAY'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("HTTP: 최고 관리자가 조회·고를 값·등록·수정·삭제, 작업 로그에 남음. 물류 관리자는 조회도 403")
    void http() throws Exception {
        Login root = login("admin.root", ROOT);
        mvc.perform(root.with(get("/api/admin/pg-settings").param("type", "ROUTING").param("method", "CARD"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(root.with(get("/api/admin/pg-settings/options"))).andExpect(status().isOk()).andExpect(jsonPath("$.pgs[0].code").exists())
                .andExpect(jsonPath("$.codes.PAYMENT_METHOD_CD").isNotEmpty()).andExpect(jsonPath("$.codes.ROUTING_SCOPE_CD.length()").value(2))
                .andExpect(jsonPath("$.standardCodes.CARD_COMPANY").isNotEmpty());
        mvc.perform(root.with(post("/api/admin/pg-settings/routings")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"paymentMethodCd\": \"CARD\", \"pgCd\": \"NICEPAY\", \"pgMidVal\": \"mwnice9\", \"prioritySn\": 9}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.setting.pgMidVal").value("mwnice9"));
        assertThat(lastAction().get("ACTION_TYPE_CD")).isEqualTo("CREATE");
        long id = max("PG_SETTING_ID", "PAY_PG_SETTING");
        mvc.perform(root.with(put("/api/admin/pg-settings/" + id)).contentType(MediaType.APPLICATION_JSON).content("{\"prioritySn\": 8, \"expectUpdatedAt\": null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.setting.prioritySn").value(8));
        assertThat(lastAction().get("REFERENCE_JSON").toString()).contains("바뀐 항목").contains("prioritySn");
        mvc.perform(root.with(post("/api/admin/pg-settings/" + id + "/delete")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectUpdatedAt\": \"" + settings.get(id).get("updatedAt") + "\"}")).andExpect(status().isNoContent());
        assertThat(lastAction().get("ACTION_TYPE_CD")).isEqualTo("DELETE");
        mvc.perform(root.with(get("/api/admin/pg-settings/" + id))).andExpect(status().isNotFound());

        Login ich = login("wh.ich", ICH);
        mvc.perform(ich.with(get("/api/admin/pg-settings"))).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- 도우미

    private long settingId(String where) {
        return jdbc.queryForObject("SELECT PG_SETTING_ID FROM PAY_PG_SETTING WHERE DELETED_AT IS NULL AND " + where, Long.class);
    }

    private static Map<String, Object> body(Map<String, Object> m, Object expectUpdatedAt) {
        Map<String, Object> b = new HashMap<>(m);
        b.put("expectUpdatedAt", expectUpdatedAt == null ? null : expectUpdatedAt.toString());
        return b;
    }

    /** 생성 컬럼을 뺀 행 (되돌릴 때 UPDATE할 수 있게) */
    private List<Map<String, Object>> withoutGenerated(String table, String where) {
        List<String> cols = jdbc.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION = ''", String.class, table);
        return jdbc.queryForList("SELECT " + String.join(", ", cols) + " FROM " + table + " WHERE " + where);
    }

    private Map<String, Object> lastAction() {
        return jdbc.queryForMap("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID DESC LIMIT 1", maxAction);
    }

    private long max(String col, String table) {
        Long v = jdbc.queryForObject("SELECT MAX(" + col + ") FROM " + table, Long.class);
        return v == null ? 0 : v;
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
