package com.shop.pickup;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.claim.service.ReturnRequestService;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.pickup.courier.FakeReturnCourierClient;
import com.shop.pickup.courier.FakeReturnCourierClient.Trouble;
import com.shop.pickup.courier.ReturnCourierClient;
import com.shop.pickup.service.PickupBookingService;
import com.shop.pickup.service.PickupBookingService.Booking;
import com.shop.pickup.service.PickupBookingService.Box;
import com.shop.pickup.service.PickupBookingService.BoxLine;
import com.shop.pickup.service.PickupCountService;
import com.shop.pickup.service.PickupCountService.CountLine;
import com.shop.pickup.service.PickupQueryService;
import com.shop.pickup.service.PickupRequestService;
import com.shop.pickup.service.PickupRequestService.Sender;
import com.shop.pickup.service.PickupTrackingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.TreeMap;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.boot.test.system.CapturedOutput;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 23번의 독립 시험 (실제 MySQL, 보안 필터를 거치는 요청): 회수 API 전부의 로그인, 권한, 담당 창고, 열람 사유, 개인정보.
 * 준비 부분은 16번의 PickupFlowTest에서 옮겼다. 주소 목록은 컨트롤러의 메서드 수와 맞춰, 새 API가 생기면 시험이 실패한다.
 */
@SpringBootTest
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PickupAccessTest.Clocks.class})
class PickupAccessTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime DAY8 = LocalDateTime.of(2026, 12, 8, 9, 0);
    static final long MEMBER = 1, ADMIN = 21;

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary
        MovableClock accessClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired CodeCache codes;
    @Autowired FieldCipher cipher;
    @Autowired NotificationSender sender;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired ReturnRequestService claims;
    @Autowired PickupRequestService requests;
    @Autowired PickupBookingService bookings;
    @Autowired PickupTrackingService tracking;
    @Autowired PickupCountService counts;
    @Autowired PickupQueryService queries;
    @Autowired FakeReturnCourierClient courier;

    @BeforeEach
    void open() {
        clock.set(NOW);
        // 시험마다 같은 상품을 다시 사므로 재고를 넉넉히 두고 재판매 의심 보류를 끈다
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 500, SOLD_OUT_AT = NULL WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1");
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET DAILY_LIMIT_QTY = NULL, PER_MEMBER_TOTAL_LIMIT_QTY = NULL, PER_ORDER_LIMIT_QTY = NULL");
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = '9999', ATTR5_VAL = '9999' WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = 'RESALE_DETECT_QTY'");
        codes.reload();
    }

    /** 어떤 시험이 끝나도 지켜져야 하는 것: 요청 상품 합계 = 박스 줄의 합계, 행 버전마다 이력 1개 이하, 접수마다 살아 있는 것은 하나 */
    @AfterEach
    void totalsAndHistoryAgree() {
        assertThat(jdbc.queryForList("""
                SELECT i.PICKUP_REQUEST_ITEM_ID FROM DLV_PICKUP_REQUEST_ITEM i
                  LEFT JOIN (SELECT l.PICKUP_REQUEST_ITEM_ID, SUM(l.BOOKED_QTY) b, SUM(COALESCE(l.COUNTED_QTY, 0)) c FROM DLV_PICKUP_WAYBILL_ITEM l JOIN DLV_PICKUP_WAYBILL w ON w.PICKUP_WAYBILL_ID = l.PICKUP_WAYBILL_ID
                              WHERE w.PICKUP_WAYBILL_STATUS_CD NOT IN ('PICKUP_FAILED', 'INVOICE_CANCELED') GROUP BY l.PICKUP_REQUEST_ITEM_ID) x ON x.PICKUP_REQUEST_ITEM_ID = i.PICKUP_REQUEST_ITEM_ID
                  JOIN DLV_PICKUP_REQUEST r ON r.PICKUP_REQUEST_ID = i.PICKUP_REQUEST_ID
                 WHERE r.PICKUP_REQUEST_KEY_VAL LIKE 'CLAIM:%' AND r.CREATED_BY = '21' AND (i.BOOKED_QTY <> COALESCE(x.b, 0) OR i.ARRIVED_QTY + i.EXCESS_ARRIVED_QTY <> COALESCE(x.c, 0))""")).isEmpty();
        // 접수 대기를 뺀 모든 요청의 지금 상태는 마지막 이력의 상태와 같다
        assertThat(jdbc.queryForList("""
                SELECT r.PICKUP_REQUEST_ID FROM DLV_PICKUP_REQUEST r WHERE r.CREATED_BY = '21' AND r.PICKUP_REQUEST_STATUS_CD <>
                   (SELECT h.AFTER_STATUS_CD FROM DLV_PICKUP_STATUS_HIST h WHERE h.PICKUP_REQUEST_ID = r.PICKUP_REQUEST_ID ORDER BY h.TARGET_ROW_VER DESC LIMIT 1)""")).isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT p.PICKUP_ID FROM DLV_PICKUP p WHERE p.CREATED_BY = '21' AND p.PICKUP_STATUS_CD <>
                   (SELECT h.AFTER_STATUS_CD FROM DLV_PICKUP_STATUS_HIST h WHERE h.PICKUP_ID = p.PICKUP_ID ORDER BY h.TARGET_ROW_VER DESC LIMIT 1)""")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_COURIER_INTERFACE_LOG WHERE CREATED_BY = '21' AND API_CALL_RESULT_CD = 'IN_PROGRESS'", Integer.class)).isZero();
    }

    // ---------------------------------------------------------------- 준비

    record Made(String claimNo, String orderNo, long requestId, long itemId) {}

    private static <T> T admin(Callable<T> c) {
        return ActorContext.callAs(Actor.admin(ADMIN), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** qty벌을 사서 받고 모두 반품을 신청한 뒤 회수 요청까지. 끝나면 12-08 09:00 */
    private Made made(int qty) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, qty));
        long amount = 0;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, 1L, ad, "TERMS-2026-11"));
        } catch (BusinessException e) {
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        long orderId = num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", orderNo);
        NotificationTestSupport.issueContract(sender, jdbc, cipher, orderId);
        long req = num("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", orderId);
        long reqItem = num("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", req);
        assertThat(admin(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = admin(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = admin(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, qty)), "MEDIUM"));
        admin(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(admin(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        admin(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        String itemNo = jdbc.queryForObject("SELECT ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", String.class, orderId);
        String claimNo = ActorContext.callAs(Actor.member(MEMBER), () -> claims.requestByMember(MEMBER, orderNo, List.of(new ReturnRequestService.Line(itemNo, qty, "SIMPLE_CHANGE_OF_MIND")), null));
        clock.set(DAY8);
        long id = admin(() -> requests.create(claimNo, null, "경비실에 맡겨 주세요"));
        return new Made(claimNo, orderNo, id, num("SELECT PICKUP_REQUEST_ITEM_ID FROM DLV_PICKUP_REQUEST_ITEM WHERE PICKUP_REQUEST_ID = ?", id));
    }

    /** 한 번에 신청한 것으로 만든다 */
    private void sameGroup(Made a, Made b) {
        jdbc.update("UPDATE CLM_CLAIM x JOIN CLM_CLAIM y ON y.CLAIM_NO = ? SET x.REQUEST_GROUP_NO = y.REQUEST_GROUP_NO WHERE x.CLAIM_NO = ?", a.claimNo(), b.claimNo());
    }

    private static String key() { return UUID.randomUUID().toString(); }
    private long num(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }
    private Map<String, Object> request(Made m) { return jdbc.queryForMap("SELECT * FROM DLV_PICKUP_REQUEST WHERE PICKUP_REQUEST_ID = ?", m.requestId()); }
    private Map<String, Object> item(Made m) { return jdbc.queryForMap("SELECT * FROM DLV_PICKUP_REQUEST_ITEM WHERE PICKUP_REQUEST_ITEM_ID = ?", m.itemId()); }
    private Map<String, Object> pickup(long id) { return jdbc.queryForMap("SELECT * FROM DLV_PICKUP WHERE PICKUP_ID = ?", id); }
    private Map<String, Object> box(long id) { return jdbc.queryForMap("SELECT * FROM DLV_PICKUP_WAYBILL WHERE PICKUP_WAYBILL_ID = ?", id); }
    private long ver(Map<String, Object> row) { return ((Number) row.get("ROW_VER")).longValue(); }
    private long lineVer(long box, long item) { return num("SELECT ROW_VER FROM DLV_PICKUP_WAYBILL_ITEM WHERE PICKUP_WAYBILL_ID = ? AND PICKUP_REQUEST_ITEM_ID = ?", box, item); }
    private long boxId(String trackingNo) { return num("SELECT PICKUP_WAYBILL_ID FROM DLV_PICKUP_WAYBILL WHERE TRACKING_NO = ?", trackingNo); }

    private Booking book(Made m, int... qtyByBox) {
        List<Box> boxes = new ArrayList<>();
        for (int q : qtyByBox) boxes.add(new Box("MEDIUM", List.of(new BoxLine(m.itemId(), q))));
        return admin(() -> bookings.book(List.of(m.requestId()), boxes));
    }

    private void event(String no, String code, LocalDateTime at) {
        courier.addEvent(no, new ReturnCourierClient.Event(code, code, at, null, code + "-" + at, "강남", code.equals("PICKUP_FAIL") ? "CUSTOMER_ABSENT" : null, null));
    }

    private void track(String no) { admin(() -> tracking.refresh(boxId(no))); }

    /** 집화 → 도착까지 */
    private void arrived(String no) {
        clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(no, "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
        track(no);
    }

    private void count(Made m, String no, int qty) {
        long b = boxId(no);
        admin(() -> counts.count(b, "BARCODE_SCAN", List.of(new CountLine(m.itemId(), qty, 0)), ver(box(b)), ADMIN));
    }

    private static void fails(ErrorCode code, Callable<?> c) {
        assertThatThrownBy(() -> admin(c)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(code));
    }

    static final String PW = "Shop!Pass2026", NAME = "박비밀", PHONE = "01098761234", ROAD = "서울특별시 강남구 숨김로 77", DETAIL = "909호", NOTE = "초인종 고장 뒷문으로";
    static final long ICHEON = 21, BUSAN = 22, SUPPORT = 7;

    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder passwords;
    @Autowired com.shop.notification.vendor.FakeNotificationVendorClient sms;

    record Call(String method, String path, String body, boolean write) {}

    // 2차 인증은 60초 안에 다시 받을 수 없다(429). 앞 시험의 로그인 상태를 이어 쓴다
    private static final java.util.Map<Long, Cookie[]> LOGGED_IN = new java.util.HashMap<>();

    private Cookie[] login(long id) throws Exception {
        if (LOGGED_IN.containsKey(id)) return LOGGED_IN.get(id);
        String phone = "0105555" + String.format("%04d", id);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?", passwords.encode(PW), cipher.encrypt(phone), id);
        String loginId = jdbc.queryForObject("SELECT LOGIN_ID FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID = ?", String.class, id);
        MockHttpServletResponse r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request("POST", java.net.URI.create("/api/admin/auth/login")).contentType(MediaType.APPLICATION_JSON).content("{\"loginId\":\"" + loginId + "\",\"password\":\"" + PW + "\"}")).andReturn().getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        Cookie[] c = {r.getCookie("SHOP_ADMIN_SESSION"), r.getCookie("SHOP_ADMIN_CSRF")};
        MockHttpServletResponse m = mvc.perform(with(c, "POST", "/api/admin/auth/mfa").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"" + sms.lastCode(phone) + "\"}")).andReturn().getResponse();
        assertThat(m.getStatus()).as(m.getContentAsString()).isEqualTo(204);
        LOGGED_IN.put(id, c);
        return c;
    }

    private static MockHttpServletRequestBuilder with(Cookie[] c, String method, String path) {
        MockHttpServletRequestBuilder b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(method, java.net.URI.create(path));
        return c == null ? b : b.cookie(c).header("X-CSRF-Token", c[1].getValue());
    }

    private MockHttpServletResponse call(Cookie[] c, Call x, boolean reason) throws Exception {
        MockHttpServletRequestBuilder b = with(c, x.method(), x.path());
        if (reason) b.header("X-Access-Reason", "CLAIM");
        if (x.body() != null) b.contentType(MediaType.APPLICATION_JSON).content(x.body());
        MockHttpServletResponse r = mvc.perform(b).andReturn().getResponse();
        r.setCharacterEncoding("UTF-8");
        return r;
    }

    /** 회수 API 전부. 이천 창고의 진짜 번호를 넣고, 본문은 모양이 맞다 */
    private List<Call> all(Made m, long pickup, long box, String no) {
        String why = "{\"reasonDesc\":\"시험\"}", v = "\"rowVersion\":0}";
        String boxes = "[{\"boxSizeCd\":\"MEDIUM\",\"lines\":[{\"pickupRequestItemId\":" + m.itemId() + ",\"qty\":1}]}]";
        String r = "/api/admin/pickup-requests/" + m.requestId(), p = "/api/admin/pickups/" + pickup, w = "/api/admin/pickup-waybills/" + box;
        return List.of(
                new Call("GET", "/api/admin/pickup-requests", null, false), new Call("GET", "/api/admin/pickup-requests/counts", null, false),
                new Call("GET", "/api/admin/pickup-waybills/by-tracking-no?trackingNo=" + no, null, false), new Call("GET", r, null, false),
                new Call("POST", r + "/unmask", "{\"groups\":[\"SENDER_CONTACT\"]}", true),
                new Call("POST", r + "/manual-check/resolve", "{\"seenReasonCd\":\"OTHER\",\"reasonDesc\":\"시험\"," + v, true),
                new Call("POST", w + "/manual-check/resolve", "{\"seenReasonCd\":\"OTHER\",\"reasonDesc\":\"시험\"," + v, true),
                new Call("POST", "/api/admin/pickup-requests", "{\"claimNo\":\"" + m.claimNo() + "\"}", true),
                new Call("PUT", r + "/sender", sender(0), true), new Call("POST", r + "/cancel", "{\"reasonDesc\":\"시험\"," + v, true),
                new Call("POST", "/api/admin/pickups", "{\"pickupRequestIds\":[" + m.requestId() + "],\"boxes\":" + boxes + "}", true),
                new Call("POST", p + "/result-check", "{\"boxes\":" + boxes + "}", true), new Call("POST", p + "/resend", "{\"boxes\":" + boxes + "}", true),
                new Call("POST", p + "/not-booked", why, true), new Call("POST", p + "/cancel", why, true),
                new Call("POST", w + "/tracking-refresh", null, true), new Call("POST", w + "/weight", "{\"weightGram\":900," + v, true),
                new Call("POST", w + "/arrival", "{\"arrivedAt\":\"2026-12-08T10:00:00\",\"basis\":\"시험\"," + v, true),
                new Call("POST", w + "/count", "{\"methodCd\":\"MANUAL_COUNT\",\"lines\":[{\"pickupRequestItemId\":" + m.itemId() + ",\"countedQty\":1,\"damagedQty\":0}]," + v, true),
                new Call("POST", w + "/items/" + m.itemId() + "/count-correction", "{\"countedQty\":1,\"reason\":\"시험\"," + v, true),
                new Call("POST", w + "/items/" + m.itemId() + "/difference", "{\"courierLostQty\":0,\"notPackedQty\":0,\"otherBoxQty\":0," + v, true),
                new Call("POST", w + "/loss-confirmation", "{" + v, true),
                new Call("POST", "/api/admin/pickup-request-items/" + m.itemId() + "/excess-handling", "{\"handlingCd\":\"RETURN_TO_CUSTOMER\"," + v, true));
    }

    private static String sender(long ver) {
        return "{\"name\":\"" + NAME + "\",\"mobilePhone\":\"" + PHONE + "\",\"postalCode\":\"06236\",\"roadAddress\":\"" + ROAD + "\",\"detailAddress\":\"" + DETAIL + "\",\"placeCd\":\"DOOR\",\"requestNote\":\"" + NOTE + "\",\"rowVersion\":" + ver + "}";
    }

    /** 회수 표 전부와 작업 로그의 내용 */
    private String photo() {
        StringBuilder b = new StringBuilder();
        for (String t : jdbc.queryForList("SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND (TABLE_NAME LIKE 'DLV\\_PICKUP%' OR TABLE_NAME IN ('DLV_COURIER_INTERFACE_LOG', 'SYS_ADMIN_ACTION_LOG')) ORDER BY 1", String.class))
            b.append(t).append(jdbc.queryForList("CHECKSUM TABLE " + t).get(0).get("Checksum")).append(' ');
        return b.toString();
    }

    @Test
    @DisplayName("로그인하지 않음 401, 다른 창고 담당 403, 조회 권한만 있는 관리자의 처리 403. 거절된 요청은 아무것도 바꾸지 않는다")
    void denied() throws Exception {
        Made m = made(1);
        Booking b = book(m, 1);
        List<Call> calls = all(m, b.pickupId(), boxId(b.trackingNos().get(0)), b.trackingNos().get(0));
        assertThat(calls).as("시험하지 않은 API가 있음").hasSize((int) java.util.Arrays.stream(com.shop.admin.api.AdminPickupController.class.getDeclaredMethods())
                .filter(x -> x.isAnnotationPresent(com.shop.admin.web.AdminPermission.class)).count());
        Cookie[] busan = login(BUSAN), support = login(SUPPORT);
        String before = photo();
        List<String> bad = new ArrayList<>();
        for (Call x : calls) {
            int none = call(null, x, true).getStatus();
            if (none != 401 && none != 403) bad.add("로그인 없음 " + none + " " + x.path());
            MockHttpServletResponse r = call(busan, x, true);
            boolean list = !x.write() && !x.path().endsWith("/" + m.requestId());
            if (!list && r.getStatus() != 403) bad.add("부산 담당 " + r.getStatus() + " " + x.method() + " " + x.path() + " " + r.getContentAsString());
            if (list && (r.getStatus() >= 500 || r.getContentAsString().contains(m.claimNo()) || r.getContentAsString().contains(m.orderNo()))) bad.add("부산 담당에게 이천의 회수가 보임 " + x.path() + " " + r.getContentAsString());
            if (x.write()) {
                MockHttpServletResponse s = call(support, x, true);
                if (s.getStatus() != 403) bad.add("출고 처리 권한 없음 " + s.getStatus() + " " + x.path() + " " + s.getContentAsString());
            }
        }
        assertThat(bad).as(String.join("\n", bad)).isEmpty();
        assertThat(photo()).isEqualTo(before);
    }

    @Test
    @DisplayName("CSRF 머리글 없이는 처리하지 못한다")
    void csrf() throws Exception {
        Made m = made(1);
        Cookie[] c = login(ICHEON);
        String before = photo();
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request("POST", java.net.URI.create("/api/admin/pickup-requests/" + m.requestId() + "/cancel")).cookie(c).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reasonDesc\":\"시험\",\"rowVersion\":" + ver(request(m)) + "}")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(photo()).isEqualTo(before);
    }

    @Test
    @DisplayName("개인정보: 목록·상세·처리 응답, 작업 로그, 이력, 택배사 기록, 서버 로그에 이름·전화·주소·요청 사항이 없다. 상세는 열람 사유가 있어야 하고 접속 기록이 남는다")
    void personalInformation(CapturedOutput out) throws Exception {
        Made m = made(1);
        Cookie[] c = login(ICHEON);
        String detail = "/api/admin/pickup-requests/" + m.requestId();
        List<String> texts = new ArrayList<>();
        MockHttpServletResponse s = call(c, new Call("PUT", detail + "/sender", sender(ver(request(m))), true), false);
        assertThat(s.getStatus()).as(s.getContentAsString()).isEqualTo(200);
        assertThat(request(m)).containsEntry("SENDER_NM", NAME);
        texts.add(s.getContentAsString());
        assertThat(call(c, new Call("GET", detail, null, false), false).getStatus()).as("열람 사유 없음").isEqualTo(400);
        long logs = num("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ADMIN_USER_ID = 21 AND ACCESS_TYPE_CD = 'VIEW'");
        MockHttpServletResponse d = call(c, new Call("GET", detail, null, false), true);
        assertThat(d.getStatus()).as(d.getContentAsString()).isEqualTo(200);
        texts.add(d.getContentAsString());
        assertThat(num("SELECT COUNT(*) FROM SYS_PII_ACCESS_LOG WHERE ADMIN_USER_ID = 21 AND ACCESS_TYPE_CD = 'VIEW'")).isEqualTo(logs + 1);
        Booking b = book(m, 1);
        texts.add(call(c, new Call("GET", "/api/admin/pickup-requests", null, false), false).getContentAsString());
        texts.add(call(c, new Call("GET", "/api/admin/pickup-waybills/by-tracking-no?trackingNo=" + b.trackingNos().get(0), null, false), false).getContentAsString());
        // 틀린 값의 오류 답에도 넣은 값이 돌아오지 않는다
        texts.add(call(c, new Call("PUT", detail + "/sender", sender(999), true), false).getContentAsString());
        texts.add(call(c, new Call("PUT", detail + "/sender", sender(0).replace("06236", "x"), true), false).getContentAsString());
        for (String t : List.of("SYS_ADMIN_ACTION_LOG", "SYS_PII_ACCESS_LOG", "SYS_DATA_CHANGE_LOG", "DLV_PICKUP_STATUS_HIST", "DLV_COURIER_INTERFACE_LOG", "DLV_PICKUP_TRACKING_EVENT")) texts.add(t + jdbc.queryForList("SELECT * FROM " + t));
        texts.add(out.getAll());
        List<String> bad = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) for (String secret : List.of(NAME, PHONE, "010-9876-1234", ROAD, "숨김로", DETAIL, NOTE)) {
            if (i == 1 && (secret.equals(ROAD) || secret.equals("숨김로"))) continue;   // 상세 조회는 1차 주문·출고 상세처럼 도로명까지 보이고 상세 주소만 가린다
            int at = texts.get(i).indexOf(secret);
            if (at >= 0) bad.add(i + "번째 글에 " + secret + ": …" + texts.get(i).substring(Math.max(0, at - 120), Math.min(texts.get(i).length(), at + 40)));
        }
        assertThat(bad).as(String.join("\n", bad)).isEmpty();
    }
}
