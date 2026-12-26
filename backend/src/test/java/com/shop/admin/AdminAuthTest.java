package com.shop.admin;

import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.admin.tool.AdminSecrets;
import com.shop.common.crypto.CryptoProperties;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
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
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 인증·권한·담당 창고 (구현 결정 IM-114 A~IM-125 A). 보안 필터 체인을 거치는 MockMvc 요청으로 시험한다.
 * 테스트 데이터 관리자: 21 wh.ich(물류, 이천 창고), 22 wh.bsn(물류, 부산 창고, 이천 범위는 12-05에 끝남), 7 md.kim(출고 처리 권한 없음),
 * 15 cs.jang(잠금), 16 cs.han(대기). 테스트 데이터의 비밀번호 해시·휴대폰 암호문은 자리 표시라 테스트가 실제 값으로 바꾼다.
 * 시각은 2026-12-06(일) 12:00 KST에서 테스트가 옮긴다. 모두 커밋되므로 끝나면 이번 행을 지우고 관리자 행을 되돌린다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AdminAuthTest.Clocks.class})
class AdminAuthTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final String PW = "Shop!Pass2026";
    static final long[] ADMINS = {1, 7, 15, 16, 21, 22};
    static final long MEMBER = 1;
    static final long AMOUNT = 351_820;

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        void plusSeconds(long s) { at.updateAndGet(i -> i.plusSeconds(s)); }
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

    /** 로그인한 관리자의 쿠키 (세션, CSRF) */
    record Login(Cookie session, Cookie csrf) {
        MockHttpServletRequestBuilder with(MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired NotificationSender ntfSender;
    @Autowired FieldCipher ntfCipher;
    @Autowired MovableClock clock;
    @Autowired FakeNotificationVendorClient sms;
    @Autowired PasswordEncoder passwords;
    @Autowired FieldCipher cipher;
    @Autowired CryptoProperties cryptoProps;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;

    long maxSession, maxCode, maxLog, maxHist, maxOrderId, maxShipmentId, maxActionLog;
    List<Map<String, Object>> savedAdmins, savedStock;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxSession = max("ADMIN_SESSION_ID", "SYS_ADMIN_SESSION");
        maxCode = max("VERIFICATION_CODE_ID", "SYS_VERIFICATION_CODE");
        maxLog = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        maxHist = max("ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID", "SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST");
        maxActionLog = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        maxOrderId = max("ORDER_ID", "ORD_ORDER");
        maxShipmentId = max("SHIPMENT_ID", "DLV_SHIPMENT");
        savedAdmins = jdbc.queryForList("SELECT * FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 7, 15, 16, 21, 22)");
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
        String hash = passwords.encode(PW);
        for (long id : ADMINS)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, cipher.encrypt(phone(id)), id);
    }

    @AfterEach
    void restore() {
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxActionLog);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID > ?", maxHist);
        for (Map<String, Object> r : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET ADMIN_USER_STATUS_CD = ?, LOCK_REASON_CD = ?, STATUS_CHANGED_AT = ?, MOBILE_PHONE_NUMBER_ENC = ?, PASSWORD_HASH = ?,"
                            + " PASSWORD_CHANGED_AT = ?, PREVIOUS_PASSWORD_HASH_JSON = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_AUTHENTICATION_FAILED_AT = ?, LAST_LOGIN_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE ADMIN_USER_ID = ?",
                    r.get("ADMIN_USER_STATUS_CD"), r.get("LOCK_REASON_CD"), r.get("STATUS_CHANGED_AT"), r.get("MOBILE_PHONE_NUMBER_ENC"), r.get("PASSWORD_HASH"),
                    r.get("PASSWORD_CHANGED_AT"), r.get("PREVIOUS_PASSWORD_HASH_JSON"), r.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), r.get("LAST_AUTHENTICATION_FAILED_AT"), r.get("LAST_LOGIN_AT"),
                    r.get("UPDATED_BY_TYPE_CD"), r.get("UPDATED_BY"), r.get("UPDATED_AT"), r.get("ADMIN_USER_ID"));
        cleanOrders();
    }

    // ---------------------------------------------------------------- 도우미

    /** 이 시험이 남긴 관리자 21의 작업 로그: 작업:대상 테이블:대상 행 */
    private List<String> works() {
        return jdbc.queryForList("SELECT CONCAT(REFERENCE_JSON ->> '$.\"작업\"', ':', TARGET_TABLE_NM, ':', TARGET_ROW_ID) FROM SYS_ADMIN_ACTION_LOG"
                + " WHERE ADMIN_ACTION_LOG_ID > ? AND ADMIN_USER_ID = 21 ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxActionLog);
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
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

    private MvcResult loginRaw(String loginId, String pw) throws Exception {
        return mvc.perform(post("/api/admin/auth/login").contentType(MediaType.APPLICATION_JSON).content(json("loginId", loginId, "password", pw)))
                .andReturn();
    }

    /** 비밀번호 단계까지: 세션·CSRF 쿠키 */
    private Login login(String loginId) throws Exception {
        MvcResult r = loginRaw(loginId, PW);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Cookie s = r.getResponse().getCookie("SHOP_ADMIN_SESSION");
        Cookie c = r.getResponse().getCookie("SHOP_ADMIN_CSRF");
        assertThat(s).isNotNull();
        assertThat(c).isNotNull();
        assertThat(s.isHttpOnly()).isTrue();
        assertThat(s.getPath()).isEqualTo("/api/admin");
        return new Login(s, c);
    }

    /** 로그인 + 2차 인증 */
    private Login fullLogin(String loginId, long adminId) throws Exception {
        Login l = login(loginId);
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", sms.lastCode(phone(adminId)))))
                .andExpect(status().isNoContent());
        return l;
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private List<String> accessLog(long adminId) {
        return jdbc.queryForList("SELECT CONCAT(ACCESS_TYPE_CD, ':', RESULT_CD, ':', COALESCE(FAILURE_REASON_CD, '-')) FROM SYS_PII_ACCESS_LOG"
                + " WHERE PII_ACCESS_LOG_ID > ? AND ADMIN_USER_ID = ? ORDER BY PII_ACCESS_LOG_ID", String.class, maxLog, adminId);
    }

    /** 회원 1이 코트 블랙 M 1벌을 결제하고 계약 서면 교부까지 (DeliveryTest와 같은 준비). 출고 요청 ID */
    private long paidRequest() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        OrderCreateRequest req = new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), AMOUNT, ad, "TERMS-2026-11");
        String orderNo = orders.create(MEMBER, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", req).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + UUID.randomUUID(), AMOUNT));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);   // 알림 발송·결과 조회로 교부 (IM-235 A)
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
    }

    private void cleanOrders() {
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String reship = "SELECT * FROM (SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_REASON_CD = 'MISSING_ITEM_RESHIPMENT'"
                + " AND SHIPMENT_REQUEST_ID IN (" + reqs + ")) x";
        // 미수령 재확정 근거·재발송 줄이 원래 운송장 상품을 가리키므로 먼저 지운다
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?)", maxOrderId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ") AND RELEASED_SHIPMENT_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ? AND CORRECTED_SHIPMENT_STATUS_HIST_ID IS NOT NULL", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID"
                + " WHERE c.SHIPMENT_REQUEST_ITEM_ID IN (" + reship + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE SHIPMENT_REQUEST_ITEM_ID IN (" + reship + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID IN (" + reship + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_REASON_CD = 'MISSING_ITEM_RESHIPMENT' AND ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE wi FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ? ORDER BY SHIPMENT_WAYBILL_ID DESC", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        // 반품 확인 환불 요청과 PG 취소 (IM-390 A)
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        // 반품 확인이 만든 반품 신청 (클레임 CL-114 A·CL-115 A, 2026-12-20)
        jdbc.update("DELETE h FROM CLM_CLAIM_STATUS_HIST h JOIN CLM_CLAIM c ON c.CLAIM_ID = h.CLAIM_ID WHERE c.ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE i FROM CLM_CLAIM_ITEM i JOIN CLM_CLAIM c ON c.CLAIM_ID = i.CLAIM_ID WHERE c.ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM CLM_CLAIM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ? ORDER BY ORDER_RECORD_ID DESC", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?,"
                            + " STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_OUTBOUND_AT"), r.get("STOCK_ID"));
    }

    // ---------------------------------------------------------------- 흐름

    @Test
    @DisplayName("데모 2차 인증번호 (IM-542 B): 2차 인증 단계 세션이면 방금 보낸 번호, 그 번호로 2차 인증, 인증을 마친 세션은 403")
    void demoMfaCode() throws Exception {
        Login l = login("wh.ich");
        MvcResult r = mvc.perform(get("/api/admin/auth/mfa/demo-code").cookie(l.session())).andExpect(status().isOk()).andReturn();
        String code = com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.code");
        assertThat(code).isEqualTo(sms.lastCode(phone(21))).hasSize(6);
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", code))).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/auth/mfa/demo-code").cookie(l.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/auth/mfa/demo-code")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("로그인 → 2차 인증 → 작업 지시·출고 생성·발번·포장 확인·출발을 HTTP로, 행위자는 세션 관리자, 접속 기록 2행")
    void loginMfaDispatch() throws Exception {
        long req = paidRequest();
        Login l = login("wh.ich");
        // 2차 인증 전에는 작업 API를 쓸 수 없다
        mvc.perform(l.with(post("/api/admin/shipment-requests/" + req + "/release"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_MFA_REQUIRED"));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", sms.lastCode(phone(21)))))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/admin/me").cookie(l.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.loginId").value("wh.ich")).andExpect(jsonPath("$.stage").value("ACTIVE"))
                .andExpect(jsonPath("$.permissions").value(org.hamcrest.Matchers.hasItem("DLV_SHIPMENT:WRITE"))).andExpect(jsonPath("$.warehouseScopes[0]").value(1));

        mvc.perform(l.with(post("/api/admin/shipment-requests/" + req + "/release"))).andExpect(status().isOk()).andExpect(jsonPath("$.done").value(true));
        MvcResult s = mvc.perform(l.with(post("/api/admin/shipments")).contentType(MediaType.APPLICATION_JSON).content("{\"shipmentRequestIds\": [" + req + "]}"))
                .andExpect(status().isCreated()).andReturn();
        long shipmentId = ((Number) JsonPath.read(s.getResponse().getContentAsString(), "$.shipmentId")).longValue();
        long item = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        MvcResult w = mvc.perform(l.with(post("/api/admin/shipments/" + shipmentId + "/waybills")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\": [{\"shipmentRequestItemId\": " + item + ", \"qty\": 1, \"rowVer\": " + itemVer(item) + "}], \"boxSizeCd\": \"MEDIUM\"}")).andExpect(status().isCreated()).andReturn();
        long waybillId = ((Number) JsonPath.read(w.getResponse().getContentAsString(), "$.waybillId")).longValue();
        mvc.perform(l.with(post("/api/admin/waybills/" + waybillId + "/pack-verification")).contentType(MediaType.APPLICATION_JSON)
                .content(json("methodCd", "BARCODE_SCAN"))).andExpect(status().isNoContent());
        mvc.perform(l.with(post("/api/admin/shipments/" + shipmentId + "/dispatch"))).andExpect(status().isOk()).andExpect(jsonPath("$.done").value(true));

        assertThat(jdbc.queryForObject("SELECT CONCAT(SHIPMENT_STATUS_CD, ':', UPDATED_BY_TYPE_CD, ':', UPDATED_BY) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?",
                String.class, shipmentId)).isEqualTo("SHIPPED:ADMIN:21");
        // 작업마다 작업 로그 1행, 2차 인증 전에 거절된 요청은 남지 않는다 (SY-7 A, STB-85)
        assertThat(works()).containsExactly("작업 지시:DLV_SHIPMENT_REQUEST:" + req, "출고 생성:DLV_SHIPMENT:" + shipmentId, "송장 발번:DLV_SHIPMENT_WAYBILL:" + waybillId,
                "포장 확인:DLV_SHIPMENT_WAYBILL:" + waybillId, "출발 확정:DLV_SHIPMENT:" + shipmentId);
        // 배송 완료 입력과 되돌림도 (AD-42 A). 사유가 빈 요청은 400이고 로그가 없다
        clock.set(NOW.plusMinutes(10));
        mvc.perform(l.with(post("/api/admin/waybills/" + waybillId + "/delivery")).contentType(MediaType.APPLICATION_JSON)
                .content(json("deliveredAt", NOW.plusMinutes(5).toString(), "basisDesc", "택배사 조회 화면"))).andExpect(status().isOk());
        mvc.perform(l.with(post("/api/admin/waybills/" + waybillId + "/delivery-revert")).contentType(MediaType.APPLICATION_JSON)
                .content(json("reasonDesc", " "))).andExpect(status().isBadRequest());
        mvc.perform(l.with(post("/api/admin/waybills/" + waybillId + "/delivery-revert")).contentType(MediaType.APPLICATION_JSON)
                .content(json("reasonDesc", "다른 송장을 입력함"))).andExpect(status().isOk());
        assertThat(works()).hasSize(7).endsWith("배송 완료 입력:DLV_SHIPMENT_WAYBILL:" + waybillId, "배송 완료 되돌림:DLV_SHIPMENT_WAYBILL:" + waybillId);
        assertThat(jdbc.queryForObject("SELECT REFERENCE_JSON ->> '$.\"사유\"' FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID DESC LIMIT 1",
                String.class, maxActionLog)).isEqualTo("다른 송장을 입력함");
        clock.set(NOW);
        assertThat(accessLog(21)).containsExactly("LOGIN_SUCCESS:SUCCESS:-", "MFA_SUCCESS:SUCCESS:-");
        assertThat(jdbc.queryForObject("SELECT LAST_LOGIN_AT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 21", LocalDateTime.class)).isEqualTo(NOW);
        // 인증번호 행: 확인 완료, 원문은 저장하지 않음 (해시만)
        assertThat(count("SELECT COUNT(*) FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ? AND TARGET_ID = 21 AND VERIFIED_AT IS NOT NULL", maxCode)).isEqualTo(1);
    }

    @Test
    @DisplayName("고객 철회 반품 확인 HTTP: 권한 없음 403, 담당 창고 밖 403, 출고 창고 담당은 주문 조회 권한 없이 출고 상세에서 읽은 값으로 200·환불 요청 WITHDRAW, 같은 행 버전 재전송 409 (AD-51 A, IM-390 A, IM-728 A)")
    void withdrawalReturnHttp() throws Exception {
        long req = paidRequest();
        long item = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long orderItem = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, item);
        ActorContext.callAs(Actor.admin(21), () -> {
            work.release(req);
            ShipmentRow sh = work.createShipment(List.of(req));
            IssuedWaybill w = work.issueWaybill(sh.shipmentId, List.of(new PackLine(item, 1)), "MEDIUM");
            work.verifyPack(w.waybillId(), "BARCODE_SCAN");
            work.dispatch(sh.shipmentId);
            completion.markDelivered(w.waybillId(), NOW, "택배사 조회 화면");
            return null;
        });
        long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Long.class, orderItem);
        String body = "{\"qty\": 1, \"normalQty\": 1, \"defectiveQty\": 0, \"receiptChannelCd\": \"PHONE\", \"receivedAt\": \"" + NOW
                + "\", \"arrivedDt\": \"" + NOW.toLocalDate() + "\", \"memo\": \"단순 변심\", \"rowVersion\": " + ver + "}";
        String url = "/api/admin/order-items/" + orderItem + "/withdrawal-returns";
        Login md = fullLogin("md.kim", 7);
        mvc.perform(md.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login bsn = fullLogin("wh.bsn", 22);
        mvc.perform(bsn.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login ich = fullLogin("wh.ich", 21);
        String orderNo = jdbc.queryForObject("SELECT o.ORDER_NO FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID WHERE i.ORDER_ITEM_ID = ?", String.class, orderItem);
        mvc.perform(ich.with(get("/api/admin/orders/" + orderNo)).header("X-Access-Reason", "CLAIM"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(ich.with(get("/api/admin/shipments/" + req)).header("X-Access-Reason", "CLAIM")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].ORDER_ITEM_ID").value(orderItem)).andExpect(jsonPath("$.items[0].ORDER_ITEM_STATUS_CD").value("DELIVERED"))
                .andExpect(jsonPath("$.items[0].ORDER_QTY").value(1)).andExpect(jsonPath("$.items[0].ORDER_RETURNED_QTY").value(0))
                .andExpect(jsonPath("$.items[0].ORDER_DELIVERED_AT").exists()).andExpect(jsonPath("$.items[0].ORDER_ITEM_ROW_VERSION_NO").value(ver));
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));   // 금액을 확인하지 않은 저장 (IM-980)
        String seen = mvc.perform(ich.with(post(url + "/preview")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remainAfterQty").value(0)).andReturn().getResponse().getContentAsString();
        body = body.replace("}", ", \"expectedRefundAmt\": " + ((Number) com.jayway.jsonpath.JsonPath.read(seen, "$.refundAmt")).longValue() + "}");
        String key = com.jayway.jsonpath.JsonPath.read(seen, "$.requestKey");
        assertThat(key).isEqualTo("WITHDRAW:" + orderItem + ":1");
        String statusUrl = "/api/admin/shipments/refund-status";
        mvc.perform(ich.with(get(statusUrl)).param("requestKey", key)).andExpect(status().isOk()).andExpect(jsonPath("$.stateCd").value("NONE")).andExpect(jsonPath("$.saved").value(false));
        mvc.perform(ich.with(get(statusUrl)).param("requestKey", "WITHDRAW:1")).andExpect(status().isBadRequest());
        mvc.perform(bsn.with(get(statusUrl)).param("requestKey", key)).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body.replace("단순 변심", " ")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));   // 고객의 신청도 근거도 없음
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderItemStatusCd").value("RETURNED")).andExpect(jsonPath("$.seq").value(1));
        mvc.perform(ich.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROW_VERSION_CONFLICT"));
        mvc.perform(ich.with(get(statusUrl)).param("requestKey", key)).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.refundRequestId").exists());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_KEY_VAL = ?", Integer.class, "WITHDRAW:" + orderItem + ":1"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("알림 템플릿·발송 조회 HTTP: 운영 관리자 작성·검수 요청 201·200, 승인 403, 최고 관리자 승인 200, 발송 목록은 조회 사유 없으면 400·있으면 200과 접속 기록 (구현 IM-479 A·IM-480 A)")
    void notificationTemplateHttp() throws Exception {
        long maxTemplate = max("NOTIFICATION_TEMPLATE_ID", "SYS_NOTIFICATION_TEMPLATE");
        long maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        try {
            Login md = fullLogin("md.kim", 7);
            mvc.perform(md.with(get("/api/admin/notification-templates")).param("typeCd", "PAY_REFUND_COMPLETED")).andExpect(status().isOk());
            String created = mvc.perform(md.with(post("/api/admin/notification-templates")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sourceTemplateId\": 29, \"changeReasonCn\": \"문구 다듬기\"}"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.templateApprovalStatusCd").value("DRAFT")).andReturn().getResponse().getContentAsString();
            long id = ((Number) com.jayway.jsonpath.JsonPath.read(created, "$.notificationTemplateId")).longValue();
            Object upd = com.jayway.jsonpath.JsonPath.read(created, "$.updatedAt");   // 새 초안은 수정 일시가 비어 있다
            String reviewed = mvc.perform(md.with(post("/api/admin/notification-templates/" + id + "/review-request")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"expectStatusCd\": \"DRAFT\", \"expectUpdatedAt\": " + (upd == null ? "null" : "\"" + upd + "\"") + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.templateApprovalStatusCd").value("IN_REVIEW")).andReturn().getResponse().getContentAsString();
            String approve = "{\"expectStatusCd\": \"IN_REVIEW\", \"expectUpdatedAt\": \"" + com.jayway.jsonpath.JsonPath.read(reviewed, "$.updatedAt")
                    + "\", \"vendorTemplateCd\": \"pay_refund_v2\"}";   // 원본 29는 알림톡이라 카카오 검수 업체 템플릿 코드 필수 (IM-473 A)
            mvc.perform(md.with(post("/api/admin/notification-templates/" + id + "/approve")).contentType(MediaType.APPLICATION_JSON).content(approve))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
            Login root = fullLogin("admin.root", 1);
            mvc.perform(root.with(post("/api/admin/notification-templates/" + id + "/approve")).contentType(MediaType.APPLICATION_JSON).content(approve))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.templateApprovalStatusCd").value("APPROVED"));
            assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM = 'SYS_NOTIFICATION_TEMPLATE' AND TARGET_ROW_ID = ?",
                    maxAction, id)).isEqualTo(1);
            // 발송 조회: 조회 사유 머리글 필수, 주문번호로 목록 → BULK_VIEW 1행
            String orderNo = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = 1", String.class);
            mvc.perform(md.with(get("/api/admin/notification-sends")).param("orderNo", orderNo)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("ACCESS_REASON_REQUIRED"));
            mvc.perform(md.with(get("/api/admin/notification-sends")).param("orderNo", orderNo).header("X-Access-Reason", "CUSTOMER_INQUIRY"))
                    .andExpect(status().isOk());
            assertThat(accessLog(7)).contains("BULK_VIEW:SUCCESS:-");
        } finally {
            jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
            jdbc.update("DELETE FROM SYS_NOTIFICATION_TEMPLATE WHERE NOTIFICATION_TEMPLATE_ID > ?", maxTemplate);
        }
    }

    @Test
    @DisplayName("상품 마스터 HTTP: MD 컬러 초안 201·승인 403, 최고 관리자 자기 초안 승인 409·MD 초안 승인 200, 읽을 수 없는 본문 400 (구현 IM-489 A)")
    void productMasterHttp() throws Exception {
        long maxColor = max("COLOR_ID", "PRD_COLOR");
        long maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        long maxChange = max("DATA_CHANGE_LOG_ID", "SYS_DATA_CHANGE_LOG");
        try {
            Login md = fullLogin("md.kim", 7);
            String created = mvc.perform(md.with(post("/api/admin/product-masters/colors")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"colorCd\": \"WI\", \"colorNm\": \"와인\", \"colorEnglishNm\": \"Wine\", \"colorFamilyCd\": \"RED\"}"))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.useYn").value("N")).andExpect(jsonPath("$.colorStopReasonCd").value("PREPARING"))
                    .andReturn().getResponse().getContentAsString();
            long id = ((Number) com.jayway.jsonpath.JsonPath.read(created, "$.colorId")).longValue();
            String expect = "{\"expectUpdatedAt\": null}";
            mvc.perform(md.with(post("/api/admin/product-masters/colors/" + id + "/approve")).contentType(MediaType.APPLICATION_JSON).content(expect))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
            Login root = fullLogin("admin.root", 1);
            String own = mvc.perform(root.with(post("/api/admin/product-masters/colors")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"colorCd\": \"OL\", \"colorNm\": \"올리브\", \"colorEnglishNm\": \"Olive\", \"colorFamilyCd\": \"KHAKI\"}"))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            long ownId = ((Number) com.jayway.jsonpath.JsonPath.read(own, "$.colorId")).longValue();
            mvc.perform(root.with(post("/api/admin/product-masters/colors/" + ownId + "/approve")).contentType(MediaType.APPLICATION_JSON).content(expect))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MASTER_SELF_APPROVAL"));
            mvc.perform(root.with(post("/api/admin/product-masters/colors/" + id + "/approve")).contentType(MediaType.APPLICATION_JSON).content(expect))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.useYn").value("Y")).andExpect(jsonPath("$.colorApprovedByAdminUserId").value(1));
            mvc.perform(md.with(post("/api/admin/product-masters/colors")).contentType(MediaType.APPLICATION_JSON).content("{\"colorCd\": "))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
            assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM = 'PRD_COLOR' AND ACTION_TYPE_CD = 'APPROVE'",
                    maxAction)).isEqualTo(1);
        } finally {
            jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
            jdbc.update("DELETE FROM SYS_DATA_CHANGE_LOG WHERE DATA_CHANGE_LOG_ID > ?", maxChange);
            jdbc.update("DELETE FROM PRD_COLOR WHERE COLOR_ID > ?", maxColor);
        }
    }

    @Test
    @DisplayName("주문 보류·해제 HTTP: 주문 쓰기 권한 없음(물류) 403, 고객 응대는 보류 200·옛 행 버전 409·해제 200, 작업 로그 2행 (관리자 AD-50 A, 구현 IM-409 A)")
    void orderHoldHttp() throws Exception {
        long req = paidRequest();
        String orderNo = jdbc.queryForObject("SELECT o.ORDER_NO FROM ORD_ORDER o JOIN DLV_SHIPMENT_REQUEST r ON r.ORDER_ID = o.ORDER_ID WHERE r.SHIPMENT_REQUEST_ID = ?",
                String.class, req);
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
        String url = "/api/admin/orders/" + orderNo + "/hold";
        String body = "{\"holdReasonCd\": \"RESALE_SUSPECTED\", \"memo\": \"같은 주소 대량 주문\", \"rowVersion\": " + ver + "}";
        long maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        Login wh = fullLogin("wh.ich", 21);
        mvc.perform(wh.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login cs = fullLogin("md.kim", 7);
        mvc.perform(cs.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.HOLD_YN").value("Y")).andExpect(jsonPath("$.shipmentRequests[0].ACTIVE_HOLD_CNT").value(1));
        mvc.perform(cs.with(post(url)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROW_VERSION_CONFLICT"));
        String release = "{\"releaseReasonCd\": \"REVIEW_CLEARED\", \"rowVersion\": " + (ver + 1) + "}";
        mvc.perform(cs.with(post(url + "/release")).contentType(MediaType.APPLICATION_JSON).content(release))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.HOLD_YN").value("N")).andExpect(jsonPath("$.order.HOLD_RELEASED_BY_ADMIN_USER_ID").value(7));
        assertThat(jdbc.queryForList("SELECT ACTION_TYPE_CD FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? AND TARGET_TABLE_NM = 'ORD_ORDER' AND TARGET_ROW_ID = ?"
                + " ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxAction, orderId)).containsExactly("STATUS_CHANGE", "STATUS_CHANGE");
        // 처리 기록 2행: 요청자·접수 경로를 생략하면 ADMIN·INTERNAL (구현 IM-455 A·IM-456 A)
        assertThat(jdbc.queryForList("SELECT CONCAT(ORDER_CHANGE_TYPE_CD, '/', REQUESTER_TYPE_CD, '/', REQUEST_CHANNEL_CD) FROM ORD_ORDER_RECORD WHERE ORDER_ID = ?"
                + " ORDER BY ORDER_RECORD_ID", String.class, orderId)).containsExactly("HOLD/ADMIN/INTERNAL", "HOLD_RELEASE/ADMIN/INTERNAL");
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
    }

    @Test
    @DisplayName("배송지 변경 HTTP: 요청자·접수 경로·본인 확인 방법이 없거나 고객 화면 경로면 400, 모두 맞으면 200과 처리 기록 1행 (구현 IM-455 A)")
    void addressChangeHttp() throws Exception {
        long req = paidRequest();
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        String orderNo = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId);
        long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
        String url = "/api/admin/orders/" + orderNo + "/delivery-address";
        String addr = "\"address\": {\"recipientNm\": \"이수령\", \"recipientPhone\": \"010-9876-5432\", \"postalCode\": \"03925\","
                + " \"roadAddr\": \"서울특별시 마포구 월드컵로 240\", \"detailAddress\": \"2층\", \"legalDongCd\": \"1144012700\"}";
        long maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        long maxAccess = max("PII_ACCESS_LOG_ID", "SYS_PII_ACCESS_LOG");
        Login cs = fullLogin("md.kim", 7);
        mvc.perform(cs.with(put(url)).contentType(MediaType.APPLICATION_JSON).content("{" + addr + ", \"rowVersion\": " + ver + "}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(cs.with(put(url)).contentType(MediaType.APPLICATION_JSON).content("{" + addr + ", \"requesterTypeCd\": \"ORDERER\", \"requestChannelCd\": \"CUSTOMER_SCREEN\","
                        + " \"requesterVerificationMethodCd\": \"ORDER_INFO_MATCH\", \"rowVersion\": " + ver + "}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(cs.with(put(url)).contentType(MediaType.APPLICATION_JSON).content("{" + addr + ", \"requesterTypeCd\": \"ORDERER\", \"requestChannelCd\": \"PHONE\","
                        + " \"requesterVerificationMethodCd\": \"ORDER_INFO_MATCH\", \"memo\": \"고객 전화\", \"rowVersion\": " + ver + "}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForMap("SELECT ORDER_CHANGE_TYPE_CD, REQUESTER_TYPE_CD, REQUEST_CHANNEL_CD, REQUESTER_VERIFICATION_METHOD_CD, CHANGE_REASON_CD, CHANGE_REASON_CN,"
                + " ADDRESS_CHANGE_ORDER_RECORD_ID = ORDER_RECORD_ID AS SELF_ID, BEFORE_PERSONAL_VALUE_ENC IS NOT NULL AS HAS_ENC FROM ORD_ORDER_RECORD WHERE ORDER_ID = ?", orderId))
                .containsEntry("ORDER_CHANGE_TYPE_CD", "DELIVERY_ADDRESS").containsEntry("REQUESTER_TYPE_CD", "ORDERER").containsEntry("REQUEST_CHANNEL_CD", "PHONE")
                .containsEntry("REQUESTER_VERIFICATION_METHOD_CD", "ORDER_INFO_MATCH").containsEntry("CHANGE_REASON_CD", "CUSTOMER_REQUEST")
                .containsEntry("CHANGE_REASON_CN", "고객 전화").containsEntry("SELF_ID", 1L).containsEntry("HAS_ENC", 1L);
        // 개인정보 수정도 접속 기록 1행: 사유는 일에 맞게 ORDER_DELIVERY, 조건 칸에 주문번호 (시스템 SY-9 A, 구현 IM-900 A)
        assertThat(jdbc.queryForList("SELECT CONCAT(ACCESS_TYPE_CD, ':', SCREEN_FUNCTION_CD, ':', ACCESS_REASON_CD, ':', QUERY_CONDITION_CN) FROM SYS_PII_ACCESS_LOG"
                + " WHERE PII_ACCESS_LOG_ID > ? AND ACCESS_TYPE_CD = 'UPDATE'", String.class, maxAccess)).containsExactly("UPDATE:ORD_ORDER:ORDER_DELIVERY:order=" + orderNo);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
    }

    @Test
    @DisplayName("공급 기한 목록 HTTP: 주문 조회 권한이 있으면 200(주문번호 경로와 겹치지 않음), 없으면 403, 없는 사유 400 (구현 IM-606 A)")
    void supplyDeadlinesHttp() throws Exception {
        String url = "/api/admin/orders/supply-deadlines";
        mvc.perform(fullLogin("wh.ich", 21).with(get(url))).andExpect(status().isForbidden());
        Login root = fullLogin("admin.root", 1);
        mvc.perform(root.with(get(url))).andExpect(status().isOk()).andExpect(jsonPath("$.baseDt").exists()).andExpect(jsonPath("$.items").isArray());
        mvc.perform(root.with(get(url).param("reason", "NO_SUCH"))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("미수령 확정·출고 누락 재발송 HTTP: 권한 없음 403, 담당 창고 밖 403, 출고 창고 담당은 확정 200·재발송 201 (IM-137 A)")
    void shortageAndReshipHttp() throws Exception {
        long req = paidRequest();
        long item = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long waybillId = ActorContext.callAs(Actor.admin(21), () -> {
            work.release(req);
            ShipmentRow sh = work.createShipment(List.of(req));
            IssuedWaybill w = work.issueWaybill(sh.shipmentId, List.of(new PackLine(item, 1)), "MEDIUM");
            work.verifyPack(w.waybillId(), "BARCODE_SCAN");
            work.dispatch(sh.shipmentId);
            completion.markDelivered(w.waybillId(), NOW, "택배사 조회 화면");
            return w.waybillId();
        });
        String confirmBody = "{\"lines\": [{\"shipmentRequestItemId\": " + item + ", \"shortageQty\": 1, \"shortageCauseCd\": \"WAREHOUSE_OMISSION\","
                + " \"confirmedDamagedQty\": 0}], \"basisDesc\": \"고객 전화: 박스 비어 있음\"}";

        Login md = fullLogin("md.kim", 7);
        mvc.perform(md.with(post("/api/admin/waybills/" + waybillId + "/shortage-confirmation")).contentType(MediaType.APPLICATION_JSON).content(confirmBody))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login bsn = fullLogin("wh.bsn", 22);
        mvc.perform(bsn.with(post("/api/admin/waybills/" + waybillId + "/shortage-confirmation")).contentType(MediaType.APPLICATION_JSON).content(confirmBody))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login ich = fullLogin("wh.ich", 21);
        mvc.perform(ich.with(post("/api/admin/waybills/" + waybillId + "/shortage-confirmation")).contentType(MediaType.APPLICATION_JSON).content(confirmBody))
                .andExpect(status().isOk()).andExpect(jsonPath("$.orderItems[0].outcomeCd").value("REVERTED"))
                .andExpect(jsonPath("$.lines[0].confirmedShortageQty").value(1));
        long seen = jdbc.queryForObject("SELECT ROW_VER FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ?", Long.class, waybillId);
        String line = "{\"lines\": [{\"shipmentRequestItemId\": " + item + ", \"qty\": 1";
        String reshipBody = line + ", \"rowVer\": " + seen + "}]}";
        mvc.perform(ich.with(post("/api/admin/waybills/" + waybillId + "/missing-reshipments")).contentType(MediaType.APPLICATION_JSON).content(line + "}]}"))
                .andExpect(status().isBadRequest());   // 화면에서 본 행 버전은 필수 (STB-94)
        mvc.perform(bsn.with(post("/api/admin/waybills/" + waybillId + "/missing-reshipments")).contentType(MediaType.APPLICATION_JSON).content(reshipBody))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(ich.with(post("/api/admin/waybills/" + waybillId + "/missing-reshipments")).contentType(MediaType.APPLICATION_JSON).content(reshipBody))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.shipmentRequestKeyVal").value("MISSING:" + waybillId + ":1"))
                .andExpect(jsonPath("$.shipmentRequestStatusCd").value("READY"));
        mvc.perform(ich.with(post("/api/admin/waybills/" + waybillId + "/missing-reshipments")).contentType(MediaType.APPLICATION_JSON).content(reshipBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROW_VERSION_CONFLICT"));   // 같은 요청이 다시 옴 (STB-94)
        assertThat(jdbc.queryForObject("SELECT CONCAT(UPDATED_BY_TYPE_CD, ':', UPDATED_BY) FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ?", String.class, waybillId))
                .isEqualTo("ADMIN:21");
    }

    @Test
    @DisplayName("출발 전 되돌리기 HTTP: 권한 403, 담당 창고 밖 403, 사유 없음 400, 취소 요청·확정·재발번·작업 취소와 작업 로그 (IM-801 A)")
    void warehouseUndoHttp() throws Exception {
        long req = paidRequest();
        long item = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long[] ids = ActorContext.callAs(Actor.admin(21), () -> {
            work.release(req);
            ShipmentRow sh = work.createShipment(List.of(req));
            return new long[]{sh.shipmentId, work.issueWaybill(sh.shipmentId, List.of(new PackLine(item, 1)), "MEDIUM").waybillId()};
        });
        long maxAction = max("ADMIN_ACTION_LOG_ID", "SYS_ADMIN_ACTION_LOG");
        String reissue = "/api/admin/waybills/" + ids[1] + "/reissue", ship = "/api/admin/shipments/" + ids[0];
        String why = "{\"reasonDesc\": \"송장 훼손\"}";
        Login md = fullLogin("md.kim", 7), bsn = fullLogin("wh.bsn", 22);
        mvc.perform(md.with(post(reissue)).contentType(MediaType.APPLICATION_JSON).content(why))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        mvc.perform(bsn.with(post(reissue)).contentType(MediaType.APPLICATION_JSON).content(why))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login ich = fullLogin("wh.ich", 21);
        mvc.perform(ich.with(post(reissue)).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(ich.with(post(reissue)).contentType(MediaType.APPLICATION_JSON).content(why)).andExpect(status().isCreated()).andExpect(jsonPath("$.trackingNo").exists());
        mvc.perform(ich.with(post(ship + "/cancel-confirm")).contentType(MediaType.APPLICATION_JSON).content(why)).andExpect(status().isBadRequest());
        mvc.perform(ich.with(post(ship + "/cancel-confirm")).contentType(MediaType.APPLICATION_JSON).content("{\"cancelWork\": true, \"reasonDesc\": \"요청 전\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHIPMENT_STATE_CONFLICT"));
        String ask = "{\"reasonCd\": \"OTHER\", \"reasonDesc\": \"다시 포장\"}";
        mvc.perform(ich.with(post(ship + "/cancel-request")).contentType(MediaType.APPLICATION_JSON).content(ask)).andExpect(status().isNoContent());
        mvc.perform(ich.with(post(ship + "/cancel-withdraw")).contentType(MediaType.APPLICATION_JSON).content(why)).andExpect(status().isNoContent());
        mvc.perform(ich.with(post(ship + "/cancel-request")).contentType(MediaType.APPLICATION_JSON).content(ask)).andExpect(status().isNoContent());
        mvc.perform(ich.with(post(ship + "/cancel-confirm")).contentType(MediaType.APPLICATION_JSON).content("{\"cancelWork\": false, \"reasonDesc\": \"해체\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.keptRequestIds[0]").value(req));
        mvc.perform(ich.with(post("/api/admin/shipment-requests/" + req + "/work-cancel")).contentType(MediaType.APPLICATION_JSON).content(why)).andExpect(status().isNoContent());
        // 출발 뒤 되돌리기 (IM-826 A): 같은 권한·창고 범위, 확인 표시가 없으면 400, 출발 전 출고는 409
        String voidBody = "{\"reasonCd\": \"NOT_LOADED\", \"reasonDesc\": \"상차 누락\", \"notPickedUpConfirmed\": true, \"cancelWork\": false}";
        String timeBody = "{\"shippedAt\": \"2026-12-06T12:00:00\", \"reasonDesc\": \"다음 집화\"}";
        for (String[] x : new String[][]{{"/dispatch-void", voidBody}, {"/shipped-at-correction", timeBody}}) {
            mvc.perform(md.with(post(ship + x[0])).contentType(MediaType.APPLICATION_JSON).content(x[1])).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
            mvc.perform(bsn.with(post(ship + x[0])).contentType(MediaType.APPLICATION_JSON).content(x[1])).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
            mvc.perform(ich.with(post(ship + x[0])).contentType(MediaType.APPLICATION_JSON).content(x[1])).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SHIPMENT_STATE_CONFLICT"));
        }
        mvc.perform(ich.with(post(ship + "/dispatch-void")).contentType(MediaType.APPLICATION_JSON).content("{\"reasonCd\": \"OTHER\", \"reasonDesc\": \"확인 없음\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForList("SELECT CONCAT(TARGET_TABLE_NM, ':', REFERENCE_JSON->>'$.\"작업\"') FROM SYS_ADMIN_ACTION_LOG"
                + " WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID", String.class, maxAction))
                .containsExactly("DLV_SHIPMENT_WAYBILL:송장 재발번", "DLV_SHIPMENT:출발 전 취소 요청", "DLV_SHIPMENT:출발 전 취소 철회", "DLV_SHIPMENT:출발 전 취소 요청",
                        "DLV_SHIPMENT:출발 전 취소 확정", "DLV_SHIPMENT_REQUEST:창고 작업 취소");
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxAction);
    }

    @Test
    @DisplayName("권한 없는 관리자 403 ADMIN_PERMISSION_DENIED, 담당 창고 밖 403 ADMIN_SCOPE_DENIED, CSRF 머리글 없으면 403")
    void permissionScopeCsrf() throws Exception {
        long req = paidRequest();  // 출고 센터 이천(창고 1)
        String before = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, req);
        Login md = fullLogin("md.kim", 7);
        mvc.perform(md.with(post("/api/admin/shipment-requests/" + req + "/release"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_PERMISSION_DENIED"));
        Login bsn = fullLogin("wh.bsn", 22);   // 부산만 (이천 범위는 12-05에 끝남)
        mvc.perform(bsn.with(post("/api/admin/shipment-requests/" + req + "/release"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        mvc.perform(bsn.with(post("/api/admin/shipments")).contentType(MediaType.APPLICATION_JSON).content("{\"shipmentRequestIds\": [" + req + "]}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_SCOPE_DENIED"));
        Login ich = fullLogin("wh.ich", 21);
        mvc.perform(post("/api/admin/shipment-requests/" + req + "/release").cookie(ich.session(), ich.csrf())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(post("/api/admin/shipment-requests/" + req + "/release").cookie(ich.session(), ich.csrf()).header("X-CSRF-Token", "wrong"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, req))
                .isEqualTo(before);   // 거절된 요청은 아무것도 바꾸지 않음
        // 세션 없이
        mvc.perform(get("/api/admin/me")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("잠긴 계정은 맞는 비밀번호도 423, 퇴사·없는 ID는 같은 401, 접속 기록 실패 사유")
    void lockedAndUnknown() throws Exception {
        assertThat(loginRaw("cs.jang", PW).getResponse().getStatus()).isEqualTo(423);
        MvcResult none = loginRaw("nobody.here", PW);
        assertThat(none.getResponse().getStatus()).isEqualTo(401);
        assertThat((String) JsonPath.read(none.getResponse().getContentAsString(), "$.code")).isEqualTo("ADMIN_LOGIN_FAILED");
        assertThat(accessLog(15)).containsExactly("LOGIN_FAILURE:FAILED:ACCOUNT_LOCKED");
        assertThat(jdbc.queryForObject("SELECT CONCAT(ACCESS_TYPE_CD, ':', FAILURE_REASON_CD) FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?"
                + " AND ATTEMPTED_LOGIN_ID_VAL = 'nobody.here'", String.class, maxLog)).isEqualTo("LOGIN_FAILURE:UNKNOWN_LOGIN_ID");
    }

    @Test
    @DisplayName("비밀번호 4번 실패 뒤 인증번호 1번 실패로 5번째 → 잠금, 열린 세션 종료, 권한 변경 이력, 그 뒤 맞는 비밀번호도 423")
    void failuresLock() throws Exception {
        for (int i = 0; i < 4; i++) assertThat(loginRaw("wh.ich", "Wrong!Pass99").getResponse().getStatus()).isEqualTo(401);
        assertThat(count("SELECT CONSECUTIVE_AUTHENTICATION_FAILURE_CNT FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 21")).isEqualTo(4);
        Login l = login("wh.ich");
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", "000000x")))
                .andExpect(status().isLocked());
        assertThat(jdbc.queryForObject("SELECT CONCAT(ADMIN_USER_STATUS_CD, ':', LOCK_REASON_CD, ':', CONSECUTIVE_AUTHENTICATION_FAILURE_CNT) FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 21",
                String.class)).isEqualTo("LOCKED:FAILED_ATTEMPT_LIMIT:5");
        assertThat(jdbc.queryForObject("SELECT SESSION_END_REASON_CD FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ? AND ADMIN_USER_ID = 21", String.class, maxSession))
                .isEqualTo("ACCOUNT_DEACTIVATED");
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID > ? AND TARGET_ADMIN_USER_ID = 21"
                + " AND ACCESS_RIGHT_CHANGE_TYPE_CD = 'ACCOUNT_LOCKED' AND PROCESSED_BY_ADMIN_USER_ID IS NULL", maxHist)).isEqualTo(1);
        // 끝난 세션으로는 아무것도 못 함
        mvc.perform(get("/api/admin/me").cookie(l.session())).andExpect(status().isUnauthorized());
        assertThat(loginRaw("wh.ich", PW).getResponse().getStatus()).isEqualTo(423);
        assertThat(accessLog(21)).containsExactly("LOGIN_FAILURE:FAILED:WRONG_PASSWORD", "LOGIN_FAILURE:FAILED:WRONG_PASSWORD",
                "LOGIN_FAILURE:FAILED:WRONG_PASSWORD", "LOGIN_FAILURE:FAILED:WRONG_PASSWORD", "LOGIN_SUCCESS:SUCCESS:-",
                "MFA_FAILURE:FAILED:MFA_CODE_MISMATCH", "LOGIN_FAILURE:FAILED:ACCOUNT_LOCKED");
    }

    @Test
    @DisplayName("같은 계정에 틀린 비밀번호 8건 동시: 실패 수는 5에서 멈추고 잠금 이력 1행, 접속 기록 8행")
    void concurrentFailures() throws Exception {
        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> fs = new ArrayList<>();
        for (int i = 0; i < n; i++)
            fs.add(pool.submit(() -> { start.await(); return loginRaw("wh.ich", "Wrong!Pass99").getResponse().getStatus(); }));
        start.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : fs) codes.add(f.get(60, TimeUnit.SECONDS));
        pool.shutdown();
        assertThat(codes).containsOnly(401, 423);
        assertThat(jdbc.queryForObject("SELECT CONCAT(ADMIN_USER_STATUS_CD, ':', CONSECUTIVE_AUTHENTICATION_FAILURE_CNT) FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 21", String.class))
                .isEqualTo("LOCKED:5");
        assertThat(count("SELECT COUNT(*) FROM SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST WHERE ADMIN_ACCESS_RIGHT_CHANGE_HIST_ID > ? AND TARGET_ADMIN_USER_ID = 21", maxHist)).isEqualTo(1);
        List<String> log = accessLog(21);
        assertThat(log).hasSize(n);
        assertThat(log.stream().filter(s -> s.endsWith("WRONG_PASSWORD")).count()).isEqualTo(5);
        assertThat(log.stream().filter(s -> s.endsWith("ACCOUNT_LOCKED")).count()).isEqualTo(3);
    }

    @Test
    @DisplayName("대기 계정: 2차 인증 뒤에도 비밀번호 변경 전에는 403, 규칙 위반 400, 바꾸면 사용 상태로·이력 JSON")
    void pendingFirstPassword() throws Exception {
        Login l = fullLogin("cs.han", 16);
        mvc.perform(get("/api/admin/me").cookie(l.session())).andExpect(status().isOk()).andExpect(jsonPath("$.stage").value("PASSWORD_CHANGE"));
        mvc.perform(l.with(post("/api/admin/shipments")).contentType(MediaType.APPLICATION_JSON).content("{\"shipmentRequestIds\": [1]}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PASSWORD_CHANGE_REQUIRED"));
        for (String bad : List.of("Short1!", "alllowercase123", "Cs.han!Pass2026", "Shop!Paaa2026", "Shop!Pabc2026", PW))
            mvc.perform(l.with(post("/api/admin/auth/password")).contentType(MediaType.APPLICATION_JSON).content(json("currentPassword", PW, "newPassword", bad)))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_PASSWORD_RULE"));
        mvc.perform(l.with(post("/api/admin/auth/password")).contentType(MediaType.APPLICATION_JSON).content(json("currentPassword", "Wrong!9x", "newPassword", "New#Secret2026")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_PASSWORD_MISMATCH"));
        MvcResult changed = mvc.perform(l.with(post("/api/admin/auth/password")).contentType(MediaType.APPLICATION_JSON).content(json("currentPassword", PW, "newPassword", "New#Secret2026")))
                .andExpect(status().isNoContent()).andReturn();
        mvc.perform(get("/api/admin/me").cookie(l.session())).andExpect(status().isUnauthorized());
        l = new Login(changed.getResponse().getCookie("SHOP_ADMIN_SESSION"), l.csrf());
        assertThat(jdbc.queryForObject("SELECT CONCAT(ADMIN_USER_STATUS_CD, ':', PASSWORD_CHANGED_AT = ?, ':', JSON_LENGTH(PREVIOUS_PASSWORD_HASH_JSON))"
                + " FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = 16", String.class, NOW)).isEqualTo("ACTIVE:1:1");
        mvc.perform(get("/api/admin/me").cookie(l.session())).andExpect(status().isOk()).andExpect(jsonPath("$.stage").value("ACTIVE"));
        // 방금 쓴 비밀번호로 되돌릴 수 없다
        mvc.perform(l.with(post("/api/admin/auth/password")).contentType(MediaType.APPLICATION_JSON).content(json("currentPassword", "New#Secret2026", "newPassword", PW)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ADMIN_PASSWORD_RULE"));
    }

    @Test
    void passwordSessionLifecycle() throws Exception {
        Login first = fullLogin("wh.ich", 21);
        clock.plusSeconds(61);
        Login second = fullLogin("wh.ich", 21);
        MvcResult changed = mvc.perform(first.with(post("/api/admin/auth/password"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("currentPassword", PW, "newPassword", "New#Secret2026")))
                .andExpect(status().isNoContent()).andReturn();
        Cookie renewed = changed.getResponse().getCookie("SHOP_ADMIN_SESSION");
        assertThat(renewed).isNotNull();
        assertThat(renewed.getValue()).isNotEqualTo(first.session().getValue());
        mvc.perform(get("/api/admin/me").cookie(first.session())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/me").cookie(second.session())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/me").cookie(renewed)).andExpect(status().isOk());
    }

    @Test
    @DisplayName("비활동 30분·절대 12시간이 지나면 세션 종료 사유를 채우고 401, 로그아웃은 LOGOUT과 접속 기록")
    void sessionExpiryAndLogout() throws Exception {
        Login a = fullLogin("wh.ich", 21);
        clock.plusSeconds(29 * 60);
        mvc.perform(get("/api/admin/me").cookie(a.session())).andExpect(status().isOk());      // 마지막 활동이 12:29로
        clock.plusSeconds(29 * 60);
        mvc.perform(get("/api/admin/me").cookie(a.session())).andExpect(status().isOk());      // 12:58
        clock.plusSeconds(31 * 60);
        mvc.perform(get("/api/admin/me").cookie(a.session())).andExpect(status().isUnauthorized());
        assertThat(endReason(a)).isEqualTo("IDLE_EXPIRED");

        Login b = fullLogin("wh.ich", 21);
        for (int i = 0; i < 28; i++) {   // 25분마다 활동하면 11시간 40분까지는 살아 있다
            clock.plusSeconds(25 * 60);
            mvc.perform(get("/api/admin/me").cookie(b.session())).andExpect(status().isOk());
        }
        clock.plusSeconds(25 * 60);      // 로그인 + 12시간 5분
        mvc.perform(get("/api/admin/me").cookie(b.session())).andExpect(status().isUnauthorized());
        assertThat(endReason(b)).isEqualTo("ABSOLUTE_EXPIRED");

        Login c = fullLogin("wh.ich", 21);
        mvc.perform(c.with(post("/api/admin/auth/logout"))).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/me").cookie(c.session())).andExpect(status().isUnauthorized());
        assertThat(endReason(c)).isEqualTo("LOGOUT");
        assertThat(accessLog(21)).last().isEqualTo("LOGOUT:SUCCESS:-");
    }

    private String endReason(Login l) {
        return jdbc.queryForObject("SELECT SESSION_END_REASON_CD FROM SYS_ADMIN_SESSION WHERE SESSION_TOKEN_HASH = UNHEX(SHA2(?, 256))", String.class, l.session().getValue());
    }

    @Test
    @DisplayName("인증번호: 틀리면 401, 다시 보내기는 60초 뒤부터, 새 번호를 받으면 옛 번호는 무효(RESENT), 만료되면 401 EXPIRED")
    void verificationCode() throws Exception {
        Login l = login("wh.ich");
        String first = sms.lastCode(phone(21));
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", "999999".equals(first) ? "111111" : "999999")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ADMIN_MFA_INVALID"));
        mvc.perform(l.with(post("/api/admin/auth/mfa/resend"))).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("VERIFICATION_TOO_SOON"));
        clock.plusSeconds(61);
        mvc.perform(l.with(post("/api/admin/auth/mfa/resend"))).andExpect(status().isNoContent());
        assertThat(count("SELECT COUNT(*) FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ? AND TARGET_ID = 21 AND INVALIDATION_REASON_CD = 'RESENT'", maxCode))
                .isEqualTo(1);
        clock.plusSeconds(181);
        mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", sms.lastCode(phone(21)))))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ADMIN_MFA_EXPIRED"));
        assertThat(count("SELECT COUNT(*) FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ? AND TARGET_ID = 21 AND INVALIDATION_REASON_CD = 'EXPIRED'", maxCode))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("로컬 첫 관리자 손 SQL(AdminSecrets 출력)로 만든 대기 계정이 로그인·2차 인증 뒤 비밀번호 변경 단계가 된다")
    void bootstrapSql() throws Exception {
        long before = max("ADMIN_USER_ID", "SYS_ADMIN_USER");
        try {
            jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) con -> {
                try (var st = con.createStatement()) {
                    for (String q : AdminSecrets.sql("first.admin", "010-9999-0001", PW, cryptoProps)) st.execute(q);
                }
                return null;
            });
            // 손 SQL의 유효 시작은 DB 시각 NOW(6)이고 테스트 시계(12-06)가 그보다 앞이라, 테스트에서만 앞당긴다
            jdbc.update("UPDATE SYS_ADMIN_USER_ROLE SET VALID_FROM_AT = '2026-10-01' WHERE ADMIN_USER_ID > ?", before);
            jdbc.update("UPDATE SYS_ADMIN_USER_SCOPE SET VALID_FROM_AT = '2026-10-01' WHERE ADMIN_USER_ID > ?", before);
            MvcResult r = loginRaw("first.admin", PW);
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
            mvc.perform(l.with(post("/api/admin/auth/mfa")).contentType(MediaType.APPLICATION_JSON).content(json("code", sms.lastCode("01099990001"))))
                    .andExpect(status().isNoContent());
            mvc.perform(get("/api/admin/me").cookie(l.session())).andExpect(status().isOk()).andExpect(jsonPath("$.stage").value("PASSWORD_CHANGE"))
                    .andExpect(jsonPath("$.permissions").value(org.hamcrest.Matchers.hasItem("DLV_SHIPMENT:WRITE"))).andExpect(jsonPath("$.warehouseScopes[0]").value(-1));
        } finally {
            String ids = "SELECT ADMIN_USER_ID FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID > " + before;
            jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxLog);
            jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
            jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
            jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ID IN (" + ids + ")");
            jdbc.update("DELETE FROM SYS_ADMIN_USER_SCOPE WHERE ADMIN_USER_ID IN (" + ids + ")");
            jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE ADMIN_USER_ID > ?", before);   // 인증번호 발송 행 (IM-233 A)
            jdbc.update("DELETE FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID > ?", before);
        }
    }

    private long itemVer(long shipmentRequestItemId) {
        return jdbc.queryForObject("SELECT ROW_VER FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, shipmentRequestItemId);
    }
}
