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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 배송 회수: 요청 → 택배 접수 → 추적 → 도착과 세기 → 완료, 취소, 응답 유실, 겹치는 처리 (배송 DC-244 A~DC-268 A).
 * 회원 1이 코트 블랙 M을 사서 받은 뒤 반품을 신청한다. 이 시험만의 DB라서 행을 지우지 않는다. 시험마다 끝에 모든 회수의 합계와 이력을 다시 검사한다.
 */
@SpringBootTest(properties = "shop.claim.loss-refund-enabled=true")
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PickupFlowTest.Clocks.class})
class PickupFlowTest {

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
        MovableClock pickupClock() {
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
    @Autowired com.shop.batch.SumCheckMapper sums;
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
                 WHERE r.PICKUP_REQUEST_KEY_VAL LIKE 'CLAIM:%' AND r.CREATED_BY = '21' AND (i.BOOKED_QTY <> IF(i.CANCELED_QTY = i.REQUEST_QTY, 0, COALESCE(x.b, 0)) OR i.ARRIVED_QTY + i.EXCESS_ARRIVED_QTY <> COALESCE(x.c, 0))""")).isEmpty();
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
    private Made made(int qty) { return made(qty, qty); }

    private Made made(int bought, int qty) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, bought));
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
        IssuedWaybill w = admin(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, bought)), "MEDIUM"));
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

    // ---------------------------------------------------------------- 흐름

    @Test
    @DisplayName("요청 → 접수 → 집화 → 도착 → 세기(1벌 부족) → 원인 확정 → 완료. 끝나면 요청 사항을 지우고 이름은 남긴다")
    void wholeFlow() {
        Made m = made(3);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_READY").containsEntry("SENDER_NM", "김주문");
        Booking b = book(m, 3);
        assertThat(b.resultPending()).isFalse();
        String no = b.trackingNos().get(0);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_BOOKED").containsEntry("CURRENT_PICKUP_ID", b.pickupId());
        assertThat(item(m)).containsEntry("PICKUP_REQUEST_ITEM_STATUS_CD", "IN_PROGRESS").containsEntry("BOOKED_QTY", 3).containsEntry("PICKED_UP_QTY", 0);
        assertThat(jdbc.queryForList("SELECT HISTORY_EVENT_TYPE_CD FROM DLV_PICKUP_STATUS_HIST WHERE PICKUP_REQUEST_ID = ? ORDER BY TARGET_ROW_VER", String.class, m.requestId()))
                .containsExactly("CREATED", "PICKUP_LINKED", "STATUS_CHANGED");

        clock.set(LocalDateTime.of(2026, 12, 9, 15, 0));
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        track(no);
        assertThat(box(boxId(no))).containsEntry("PICKUP_WAYBILL_STATUS_CD", "PICKED_UP").containsEntry("EXPECTED_DELIVERY_DT", java.sql.Date.valueOf("2026-12-11"));
        assertThat(pickup(b.pickupId())).containsEntry("PICKUP_STATUS_CD", "IN_TRANSIT");
        assertThat(item(m)).containsEntry("PICKED_UP_QTY", 3);
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> bookings.cancelBooking(b.pickupId(), "ADDRESS_CHANGED", "주소 변경"));
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> requests.cancel(m.requestId(), "OTHER", "고객 철회", ver(request(m))));

        arrived(no);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "ARRIVAL_CHECKING").containsEntry("FIRST_BOX_ARRIVED_AT", LocalDateTime.of(2026, 12, 11, 10, 0));
        assertThat(pickup(b.pickupId())).containsEntry("PICKUP_STATUS_CD", "DELIVERED").containsEntry("PICKUP_REQUEST_ENC", null);

        count(m, no, 2);
        assertThat(item(m)).containsEntry("PICKUP_REQUEST_ITEM_STATUS_CD", "EXCEPTION_CHECKING").containsEntry("ARRIVED_QTY", 2).containsEntry("NOT_ARRIVED_QTY", 0);
        long box = boxId(no);
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> counts.resolve(box, m.itemId(), 0, 2, 0, null, lineVer(box, m.itemId()), ADMIN));
        admin(() -> counts.resolve(box, m.itemId(), 0, 1, 0, null, lineVer(box, m.itemId()), ADMIN));
        assertThat(item(m)).containsEntry("PICKUP_REQUEST_ITEM_STATUS_CD", "COMPLETED").containsEntry("NOT_ARRIVED_QTY", 1).containsEntry("COURIER_LOST_QTY", 0);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED").containsEntry("PICKUP_REQUEST_ENC", null).containsEntry("SENDER_NM", "김주문");
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> counts.correct(box, m.itemId(), 3, "늦은 정정", lineVer(box, m.itemId()), ADMIN));
        // 회수가 끝나도 반품과 재고는 그대로다. 반품 확인이 따로 움직인다
        assertThat(jdbc.queryForObject("SELECT CLAIM_STATUS_CD FROM CLM_CLAIM WHERE CLAIM_NO = ?", String.class, m.claimNo())).isEqualTo("APPROVED");
    }

    @Test
    @DisplayName("반품 1건에 회수 요청은 하나이고, 목표일이 없거나 승인되지 않은 신청이면 만들지 않는다")
    void createOnce() {
        Made m = made(1);
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> requests.create(m.claimNo(), null, null));
        assertThat(jdbc.queryForObject("SELECT DATEDIFF(INTERNAL_PICKUP_TARGET_DT, DATE(REQUESTED_AT)) FROM DLV_PICKUP_REQUEST WHERE PICKUP_REQUEST_ID = ?", Integer.class, m.requestId())).as("다음 영업일").isEqualTo(1);
        fails(ErrorCode.PICKUP_NOT_FOUND, () -> requests.create("C20990101-000000", null, null));
        ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, m.orderNo(), m.claimNo()));
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> bookings.book(List.of(m.requestId()), List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 1))))));
    }

    @Test
    @DisplayName("택배사 답을 잃으면 결과 확인 중으로 남고 새 접수를 막는다. 조회로 되살리며 택배사에는 접수가 한 번만 생긴다")
    void lostResponse() {
        Made m = made(2);
        String key = "PICKUP:" + m.requestId() + ":1";
        courier.prepare("BOOK:" + key, Trouble.LOST_RESPONSE);
        Booking b = book(m, 1, 1);
        assertThat(b.resultPending()).isTrue();
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_READY");
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> bookings.book(List.of(m.requestId()), List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 1))))));
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> requests.cancel(m.requestId(), "OTHER", "철회", ver(request(m))));
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> bookings.notBooked(b.pickupId(), "없다고 들음"));   // 조회해 보니 접수돼 있다
        Booking again = admin(() -> bookings.checkResult(b.pickupId(), null));
        assertThat(again.resultPending()).isFalse();
        assertThat(again.trackingNos()).hasSize(2);
        assertThat(item(m)).containsEntry("BOOKED_QTY", 2);
        assertThat(courier.bookings("PICKUP:" + m.requestId() + ":")).isEqualTo(1);
    }

    @Test
    @DisplayName("택배사가 받지 못한 접수는 같은 키로 다시 보내거나, 접수되지 않음으로 닫고 다음 순번으로 다시 접수한다")
    void lostRequest() {
        Made a = made(1);
        courier.prepare("BOOK:PICKUP:" + a.requestId() + ":1", Trouble.LOST_REQUEST);
        Booking p = book(a, 1);
        assertThat(admin(() -> bookings.checkResult(p.pickupId(), null)).resultPending()).isTrue();
        Booking sent = admin(() -> bookings.resend(p.pickupId(), List.of(new Box("SMALL", List.of(new BoxLine(a.itemId(), 1))))));
        assertThat(sent.resultPending()).isFalse();
        assertThat(courier.bookings("PICKUP:" + a.requestId() + ":")).isEqualTo(1);

        Made b = made(1);
        courier.prepare("BOOK:PICKUP:" + b.requestId() + ":1", Trouble.LOST_REQUEST);
        Booking q = book(b, 1);
        admin(() -> bookings.notBooked(q.pickupId(), "전화로 확인"));
        assertThat(pickup(q.pickupId())).containsEntry("PICKUP_STATUS_CD", "CANCELED").containsEntry("PICKUP_CANCEL_REASON_CD", "NOT_BOOKED_AT_COURIER");
        Booking next = book(b, 1);
        assertThat(pickup(next.pickupId())).containsEntry("PICKUP_BOOKING_KEY_VAL", "PICKUP:" + b.requestId() + ":2");
    }

    @Test
    @DisplayName("택배사가 거절하면 접수를 닫고 502, 요청은 접수 대기라 바로 다시 접수할 수 있다")
    void rejected() {
        Made m = made(1);
        courier.prepare("BOOK:PICKUP:" + m.requestId() + ":1", Trouble.REJECT);
        fails(ErrorCode.CARRIER_ERROR, () -> bookings.book(List.of(m.requestId()), List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 1))))));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_READY");
        assertThat(book(m, 1).resultPending()).isFalse();
    }

    @Test
    @DisplayName("이벤트가 뒤바뀌고 두 번 와도 결과가 같다: 집화 소식 없는 도착은 도착으로 받고 집화 일시는 비워 두며, 늦게 온 집화는 시각만 채운다 (DC-269 A)")
    void outOfOrderEvents() {
        Made m = made(1);
        String no = book(m, 1).trackingNos().get(0);
        clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
        event(no, "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
        track(no);
        assertThat(box(boxId(no))).containsEntry("PICKUP_WAYBILL_STATUS_CD", "DELIVERED").containsEntry("PICKED_UP_AT", null).containsEntry("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD", null);
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        track(no);
        assertThat(box(boxId(no))).containsEntry("PICKUP_WAYBILL_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 11, 10, 0));
        assertThat(box(boxId(no))).containsEntry("PICKED_UP_AT", LocalDateTime.of(2026, 12, 9, 14, 0));
        assertThat(jdbc.queryForObject("SELECT DUPLICATE_RECEIVED_CNT FROM DLV_PICKUP_TRACKING_EVENT WHERE PICKUP_WAYBILL_ID = ? AND COURIER_EVENT_CD = 'ARRIVE'", Integer.class, boxId(no))).isEqualTo(1);
        long before = ver(request(m));
        track(no);
        assertThat(ver(request(m))).isEqualTo(before);   // 새 이벤트가 없으면 아무것도 바뀌지 않는다
    }

    @Test
    @DisplayName("모르는 택배사 코드는 저장하고 확인으로 올린다. 회수 실패는 사유를 남기고, 같은 기사가 다시 가서 가져오면 이어진다")
    void failureAndUnknownCode() {
        Made m = made(1);
        Booking b = book(m, 1);
        String no = b.trackingNos().get(0);
        clock.set(LocalDateTime.of(2026, 12, 9, 20, 0));
        event(no, "XX99", LocalDateTime.of(2026, 12, 9, 10, 0));
        event(no, "PICKUP_FAIL", LocalDateTime.of(2026, 12, 9, 18, 0));
        track(no);
        assertThat(box(boxId(no))).containsEntry("PICKUP_WAYBILL_STATUS_CD", "PICKUP_FAILED").containsEntry("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD", "COURIER_CODE_UNMAPPED");
        assertThat(pickup(b.pickupId())).containsEntry("PICKUP_FAILURE_REASON_CD", "CUSTOMER_ABSENT");
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_FAILED").containsEntry("LAST_PICKUP_FAILURE_REASON_CD", "CUSTOMER_ABSENT");
        // 기사가 다음 날 다시 가서 가져왔다
        clock.set(LocalDateTime.of(2026, 12, 10, 20, 0));
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 10, 18, 0));
        track(no);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_BOOKED");
        assertThat(item(m)).containsEntry("BOOKED_QTY", 1).containsEntry("PICKED_UP_QTY", 1);
    }

    @Test
    @DisplayName("회수 실패 뒤 다시 접수는 두 번까지. 세 번째도 실패하면 확인으로 올리고, 까닭을 적어야 더 접수한다. 회수지를 바꾼 재접수는 세지 않는다 (DC-267 A)")
    void retryLimit() {
        Made m = made(1);
        for (int n = 0; n < 3; n++) {
            String no = book(m, 1).trackingNos().get(0);
            assertThat(request(m)).containsEntry("PICKUP_RETRY_CNT", n);
            LocalDateTime at = LocalDateTime.of(2026, 12, 9 + n, 18, 0);
            clock.set(at.plusHours(2));
            event(no, "PICKUP_FAIL", at);
            track(no);
            assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_FAILED").containsEntry("PICKUP_MANUAL_CHECK_REASON_CD", n < 2 ? null : "PICKUP_RETRY_LIMIT_EXCEEDED");
        }
        List<Box> one = List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 1))));
        fails(ErrorCode.PICKUP_RETRY_LIMIT, () -> bookings.book(List.of(m.requestId()), one));
        Booking b = admin(() -> bookings.book(List.of(m.requestId()), one, "고객이 토요일에 꼭 집에 있겠다고 함"));
        assertThat(request(m)).containsEntry("PICKUP_RETRY_CNT", 3);
        assertThat(request(m).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        admin(() -> bookings.cancelBooking(b.pickupId(), "ADDRESS_CHANGED", "주소를 바꿈"));
        admin(() -> bookings.book(List.of(m.requestId()), one));
        assertThat(request(m)).containsEntry("PICKUP_RETRY_CNT", 3);
    }

    @Test
    @DisplayName("택배사 기록 없이 도착한 박스를 직접 넣고, 뒤늦은 집화 기록은 집화 일시만 채운다")
    void manualArrival() {
        Made m = made(1);
        String no = book(m, 1).trackingNos().get(0);
        long b = boxId(no);
        clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> counts.arrive(b, LocalDateTime.of(2026, 12, 7, 10, 0), "직접 받음", ver(box(b)), ADMIN));
        admin(() -> counts.arrive(b, LocalDateTime.of(2026, 12, 11, 10, 0), "직접 받음", ver(box(b)), ADMIN));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "ARRIVAL_CHECKING");
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        track(no);
        assertThat(box(b)).containsEntry("PICKED_UP_AT", LocalDateTime.of(2026, 12, 9, 14, 0)).containsEntry("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD", null);
        count(m, no, 1);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
    }

    @Test
    @DisplayName("분실: 확정하면 도착 0, 미도착 = 분실로 완료한다")
    void lostBox() {
        Made m = made(2);
        String no = book(m, 2).trackingNos().get(0);
        clock.set(LocalDateTime.of(2026, 12, 15, 12, 0));
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(no, "LOST", LocalDateTime.of(2026, 12, 15, 10, 0));
        track(no);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "ARRIVAL_CHECKING");
        long b = boxId(no);
        admin(() -> counts.confirmLoss(b, ver(box(b)), ADMIN));
        assertThat(item(m)).containsEntry("ARRIVED_QTY", 0).containsEntry("NOT_ARRIVED_QTY", 2).containsEntry("COURIER_LOST_QTY", 2);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
    }

    // ---------------------------------------------------------------- 분실 환불 (CL-219 A)

    @Test
    @DisplayName("분실 환불: 두 벌이 모두 분실되면 회수가 끝날 때 한 번 환불한다. 재고 기록은 없고 신청은 승인 2로 끝나며, 같은 분실을 다시 확정해도 환불이 늘지 않는다")
    void allLostIsRefundedOnce() {
        Made m = made(2);
        String no = book(m, 2).trackingNos().get(0);
        lose(no);
        long b = boxId(no);
        admin(() -> counts.confirmLoss(b, ver(box(b)), ADMIN));
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 2).containsEntry("REJECTED_QTY", 0).containsEntry("CONFIRMED_COURIER_LOST_QTY", 2).containsEntry("ITEM_RESULT_CD", "APPROVED");
        assertThat(jdbc.queryForObject("SELECT CLAIM_STATUS_CD FROM CLM_CLAIM WHERE CLAIM_NO = ?", String.class, m.claimNo())).isEqualTo("COMPLETED");
        assertThat(orderItem(m)).containsEntry("RETURNED_QTY", 2).containsEntry("ORDER_ITEM_STATUS_CD", "RETURNED");
        assertThat(refunds(m)).containsExactly(paid(m));
        assertThat(ledgers(m)).isZero();
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> counts.confirmLoss(b, ver(box(b)), ADMIN));
        assertThat(refunds(m)).hasSize(1);
        noThreeWayViolation();
    }

    @Test
    @DisplayName("고객의 반품 화면: 접수 전에는 회수 주소를 바꿀 수 있고 접수하면 막힌다. 이름은 가리고, 박스마다 상태와 기록을 본다. 남의 반품 주소는 없는 것으로 답한다")
    void customerPickupView() {
        Made m = made(2);
        var before = pickupOf(m);
        assertThat(before.addressChangeable()).isTrue();
        assertThat(before.parcels()).isEmpty();
        assertThat(before.senderNm()).isEqualTo("김*문");
        var a = customerPickups.address(MEMBER, m.orderNo(), m.claimNo());
        assertThat(a.detailAddress()).isEqualTo("101동 1001호");
        fails(ErrorCode.PICKUP_NOT_FOUND, () -> customerPickups.address(MEMBER + 1, m.orderNo(), m.claimNo()));

        List<String> nos = book(m, 1, 1).trackingNos();
        assertThat(pickupOf(m).addressChangeable()).isFalse();
        event(nos.get(0), "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(nos.get(0), "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
        clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
        track(nos.get(0));
        var v = pickupOf(m);
        assertThat(v.partlyArrived()).isTrue();
        assertThat(v.lost()).isFalse();
        assertThat(v.parcels()).extracting("trackingNo", "waybillStatusCd", "hasHistory").containsExactly(org.assertj.core.api.Assertions.tuple(nos.get(0), "DELIVERED", true),
                org.assertj.core.api.Assertions.tuple(nos.get(1), "INVOICE_ISSUED", false));
        assertThat(orderQuery.waybillEvents(MEMBER, m.orderNo(), nos.get(0), 10, null).items()).extracting(e -> e.statusCd()).containsExactly("DELIVERED", "PICKED_UP");
    }

    @Autowired com.shop.pickup.service.CustomerPickupQuery customerPickups;
    @Autowired com.shop.order.service.OrderQueryService orderQuery;

    private com.shop.pickup.service.CustomerPickupQuery.View pickupOf(Made m) {
        return claims.viewForMember(MEMBER, m.orderNo()).claims().stream().filter(c -> c.claimNo().equals(m.claimNo())).findFirst().orElseThrow().pickup();
    }

    // ---------------------------------------------------------------- 고객 부담 반품 배송비 (CL-217 A)

    /** 시험 회원은 월 무료 횟수가 있는 등급이다. 배송비를 보지 않는 시험은 순서에 따라 금액이 달라지지 않게 무제한으로 둔다 */
    @org.junit.jupiter.api.BeforeEach
    void unlimitedFreeReturns() { freeReturns(null); }

    @AfterEach
    void originalFreeReturns() { freeReturns(2); }

    private void freeReturns(Integer limit) { jdbc.update("UPDATE MBR_GRADE SET MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT = ? WHERE GRADE_ID = 4", limit); }

    private Map<String, Object> claim(Made m) { return jdbc.queryForMap("SELECT * FROM CLM_CLAIM WHERE CLAIM_NO = ?", m.claimNo()); }

    private Made arrivedOne(int bought, int qty) {
        Made m = made(bought, qty);
        String no = book(m, qty).trackingNos().get(0);
        arrived(no);
        count(m, no, qty);
        return m;
    }

    private void feesExplained(Made... all) {
        assertThat(dailyChecks.check("RETURN_FEE_PER_PICKUP", 100)).isEmpty();
        for (Made m : all) assertThat(breakdown.ofOrder(num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo()))).isNotEmpty().allMatch(x -> x.consistent());
    }

    @Autowired com.shop.order.service.ReturnRefundBreakdown breakdown;

    @Test
    @DisplayName("반품 배송비: 택배로 회수한 단순 변심은 환불에서 편도 배송비를 한 번 뺀다. 나눠 확인해도 두 번 빼지 않고, 불량으로 확정하면 빼지 않는다. 미리 보기와 저장이 같다")
    void customerPaysReturnShippingOnce() {
        freeReturns(0);
        Made m = arrivedOne(2, 2);
        long item = l(orderItem(m).get("ORDER_ITEM_ID")), fee = num("SELECT RETURN_DELIVERY_FEE_AMT FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo());
        assertThat(fee).isPositive();
        var one = confirmReturn(item, 1);
        assertThat(one.returnShippingFeeDeductedAmt()).isEqualTo(fee);
        assertThat(claim(m)).containsEntry("CUSTOMER_SHIPPING_FEE_AMT", new java.math.BigDecimal(fee)).containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", null).containsEntry("FREE_COUNT_USED_YN", "N");
        assertThat(confirmReturn(item, 1).returnShippingFeeDeductedAmt()).isZero();
        assertThat(refunds(m).stream().mapToLong(x -> x).sum()).isEqualTo(paid(m) - fee);
        feesExplained(m);

        Made d = arrivedOne(1, 1);
        long ver = num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItem(d).get("ORDER_ITEM_ID"));
        var in = new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(1, 0, 1, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0), java.time.LocalDate.of(2026, 12, 11), null, ver,
                null, null, false, null, new ReturnRequestService.Decision("DEFECTIVE", "소매가 뜯어져 있음", "검수 사진 2장"));
        var v = admin(() -> returns.preview(l(orderItem(d).get("ORDER_ITEM_ID")), in));
        assertThat(v.returnShippingFeeDeductedAmt()).isZero();
        assertThat(v.refundAmt()).as("불량이면 배송비를 빼지 않아 더 많다").isGreaterThanOrEqualTo(v.refundAmtByRequestedReason() + fee);
        assertThat(admin(() -> returns.confirm(l(orderItem(d).get("ORDER_ITEM_ID")), 1, in)).refundAmt()).isEqualTo(v.refundAmt());
        assertThat(claim(d)).containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", "SELLER_FAULT").containsEntry("FAULT_PARTY_CD", "SELLER");
        feesExplained(d);
    }

    @Test
    @DisplayName("한 박스로 온 두 반품: 번호가 큰 것을 먼저 확인해도 배송비는 작은 번호가 한 번만 낸다")
    void onePickupOneFee() {
        freeReturns(0);
        Made a = made(1), b = made(1);
        sameGroup(a, b);
        String no = admin(() -> bookings.book(List.of(a.requestId(), b.requestId()), List.of(new Box("LARGE", List.of(new BoxLine(a.itemId(), 1), new BoxLine(b.itemId(), 1)))))).trackingNos().get(0);
        arrived(no);
        long box = boxId(no);
        admin(() -> counts.count(box, "BARCODE_SCAN", List.of(new CountLine(a.itemId(), 1, 0), new CountLine(b.itemId(), 1, 0)), ver(box(box)), ADMIN));
        inspect(b, 1);
        assertThat(claim(b)).containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", "SAME_PICKUP_CHARGED");
        assertThat(refunds(b)).containsExactly(paid(b));
        inspect(a, 1);
        assertThat(claim(a)).containsEntry("CUSTOMER_SHIPPING_FEE_AMT", new java.math.BigDecimal(3000));
        assertThat(refunds(a)).containsExactly(paid(a) - 3000);
        feesExplained(a, b);
    }

    @Autowired com.shop.claim.mapper.ReturnShippingFeeMapper feeMapper;

    /** @param seller 불량으로 확정하면 참 */
    private void inspectAs(Made m, boolean seller) {
        long item = l(orderItem(m).get("ORDER_ITEM_ID")), ver = num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", item);
        admin(() -> returns.confirm(item, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(1, seller ? 0 : 1, seller ? 1 : 0, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0),
                java.time.LocalDate.of(2026, 12, 11), null, ver, null, null, false, null, seller ? new ReturnRequestService.Decision("DEFECTIVE", "소매가 뜯어져 있음", "검수 사진 2장") : null)));
    }

    private long returnFeePaid(Made m) { return paid(m) - refunds(m).stream().mapToLong(x -> x).sum(); }

    private List<com.shop.claim.mapper.ReturnShippingFeeMapper.CompanyBorne> borne(Made m) {
        long p = num("SELECT MAX(w.PICKUP_ID) FROM DLV_PICKUP_WAYBILL w JOIN DLV_PICKUP_WAYBILL_ITEM wi ON wi.PICKUP_WAYBILL_ID = w.PICKUP_WAYBILL_ID WHERE wi.PICKUP_REQUEST_ITEM_ID = ?", m.itemId());
        return feeMapper.findCompanyBorne(LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2027, 1, 1, 0, 0)).stream().filter(x -> x.pickupId == p).toList();
    }

    @Test
    @DisplayName("한 박스의 두 반품: 누구 잘못이든, 어느 쪽을 먼저 확인하든 고객이 내는 배송비는 많아야 한 번이고, 아무도 내지 않은 상자는 회사 부담으로 셀 수 있다 (CL-233 A)")
    void onePickupFeeByFaultAndOrder() {
        freeReturns(0);
        for (boolean aSeller : List.of(false, true)) for (boolean bSeller : List.of(false, true)) for (boolean aFirst : List.of(true, false)) {
            String at = "첫째 " + (aSeller ? "판매자" : "고객") + ", 둘째 " + (bSeller ? "판매자" : "고객") + (aFirst ? ", 첫째부터" : ", 둘째부터");
            Made a = made(1), b = made(1);
            sameGroup(a, b);
            String no = admin(() -> bookings.book(List.of(a.requestId(), b.requestId()), List.of(new Box("LARGE", List.of(new BoxLine(a.itemId(), 1), new BoxLine(b.itemId(), 1)))))).trackingNos().get(0);
            arrived(no);
            long box = boxId(no);
            admin(() -> counts.count(box, "BARCODE_SCAN", List.of(new CountLine(a.itemId(), 1, 0), new CountLine(b.itemId(), 1, 0)), ver(box(box)), ADMIN));
            inspectAs(aFirst ? a : b, aFirst ? aSeller : bSeller);
            inspectAs(aFirst ? b : a, aFirst ? bSeller : aSeller);
            boolean company = aSeller && !bSeller && !aFirst;   // 둘째를 면제한 뒤 첫째가 판매자 잘못이 됐다
            assertThat(returnFeePaid(a)).as(at).isEqualTo(aSeller ? 0 : 3000);
            assertThat(returnFeePaid(b)).as(at).isEqualTo(aSeller && !bSeller && aFirst ? 3000 : 0);
            if (company) assertThat(borne(a)).as(at).singleElement().satisfies(x -> { assertThat(x.claimNo).isEqualTo(b.claimNo()); assertThat(x.payerClaimNo).isEqualTo(a.claimNo()); assertThat(x.feeAmt).isEqualTo(3000); assertThat(x.reasonCd).isEqualTo("SELLER_FAULT"); });
            else assertThat(borne(a)).as(at).isEmpty();
            feesExplained(a, b);
        }
    }

    @Test
    @DisplayName("한 번에 회수한 두 상자 가운데 첫째 반품이 분실되면 어느 쪽이 먼저 끝나든 고객은 배송비를 내지 않고, 회사 부담으로 셀 수 있다 (CL-233 A)")
    void onePickupFeeWhenFirstLost() {
        freeReturns(0);
        for (boolean lostFirst : List.of(true, false)) {
            Made a = made(1), b = made(1);
            sameGroup(a, b);
            List<String> nos = admin(() -> bookings.book(List.of(a.requestId(), b.requestId()), List.of(new Box("LARGE", List.of(new BoxLine(a.itemId(), 1))), new Box("LARGE", List.of(new BoxLine(b.itemId(), 1)))))).trackingNos();
            arrived(nos.get(1));
            count(b, nos.get(1), 1);
            if (!lostFirst) inspectAs(b, false);
            lose(nos.get(0));
            long box = boxId(nos.get(0));
            admin(() -> counts.confirmLoss(box, ver(box(box)), ADMIN));
            if (lostFirst) inspectAs(b, false);
            String at = lostFirst ? "분실 먼저" : "도착한 것 먼저";
            assertThat(returnFeePaid(a)).as(at).isZero();
            assertThat(returnFeePaid(b)).as(at).isZero();
            assertThat(borne(a)).as(at).singleElement().satisfies(x -> { assertThat(x.claimNo).isEqualTo(b.claimNo()); assertThat(x.reasonCd).isEqualTo("COURIER_LOSS"); });
            assertThat(dailyChecks.check("RETURN_FEE_PER_PICKUP", 100)).as(at).isEmpty();
        }
    }

    @Test
    @DisplayName("한 박스로 온 두 반품에서 월 무료 횟수는 한 번만 쓰고, 어느 쪽을 먼저 확인해도 둘 다 배송비를 내지 않는다 (23번이 찾음)")
    void onePickupOneFreeCount() {
        for (boolean smallFirst : List.of(true, false)) {
            int used = (int) num("SELECT COUNT(*) FROM CLM_CLAIM WHERE MEMBER_ID = ? AND FREE_COUNT_USED_YN = 'Y' AND REQUESTED_AT >= '2026-12-01' AND CLAIM_STATUS_CD NOT IN ('WITHDRAWN', 'REJECTED')", MEMBER);
            freeReturns(used + 1);
            Made a = made(1), b = made(1);
            sameGroup(a, b);
            String no = admin(() -> bookings.book(List.of(a.requestId(), b.requestId()), List.of(new Box("LARGE", List.of(new BoxLine(a.itemId(), 1), new BoxLine(b.itemId(), 1)))))).trackingNos().get(0);
            arrived(no);
            long box = boxId(no);
            admin(() -> counts.count(box, "BARCODE_SCAN", List.of(new CountLine(a.itemId(), 1, 0), new CountLine(b.itemId(), 1, 0)), ver(box(box)), ADMIN));
            inspect(smallFirst ? a : b, 1);
            inspect(smallFirst ? b : a, 1);
            assertThat(refunds(a)).as("작은 번호부터 " + smallFirst).containsExactly(paid(a));
            assertThat(refunds(b)).containsExactly(paid(b));
            assertThat(claim(a)).containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", "GRADE_FREE_COUNT").containsEntry("FREE_COUNT_USED_YN", "Y");
            assertThat(claim(b)).containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", "SAME_PICKUP_CHARGED").containsEntry("FREE_COUNT_USED_YN", "N");
            feesExplained(a, b);
        }
    }

    @Test
    @DisplayName("등급의 월 무료 횟수: 신청한 달에 남은 횟수를 먼저 쓰고 다 쓰면 배송비를 뺀다. 같은 회원의 두 반품을 동시에 확인해도 마지막 한 번을 함께 쓰지 않는다")
    void freeReturnCount() throws Exception {
        int used = (int) num("SELECT COUNT(*) FROM CLM_CLAIM WHERE MEMBER_ID = ? AND FREE_COUNT_USED_YN = 'Y' AND REQUESTED_AT >= '2026-12-01' AND CLAIM_STATUS_CD NOT IN ('WITHDRAWN', 'REJECTED')", MEMBER);
        freeReturns(used + 1);
        Made a = arrivedOne(1, 1), b = arrivedOne(1, 1);
        together(List.of(() -> { inspect(a, 1); return null; }, () -> { inspect(b, 1); return null; }));
        assertThat(List.of(claim(a).get("FREE_COUNT_USED_YN"), claim(b).get("FREE_COUNT_USED_YN"))).containsExactlyInAnyOrder("Y", "N");
        Made free = "Y".equals(claim(a).get("FREE_COUNT_USED_YN")) ? a : b, pays = free == a ? b : a;
        assertThat(claim(free)).containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", "GRADE_FREE_COUNT").containsEntry("FREE_COUNT_USE_SN", used + 1);
        assertThat(refunds(free)).containsExactly(paid(free));
        assertThat(refunds(pays)).containsExactly(paid(pays) - 3000);
        feesExplained(a, b);
    }

    @Test
    @DisplayName("분실로 환불한 뒤 찾은 상품을 반품 확인으로 다시 환불하지 못한다. 따로 보낸 다른 상품이라고 지금의 분실 수량으로 확인하면 받는다 (D23-40)")
    void foundAfterLossRefund() {
        Made m = made(3, 1);
        long item = num("SELECT oi.ORDER_ITEM_ID FROM ORD_ORDER_ITEM oi JOIN ORD_ORDER o ON o.ORDER_ID = oi.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
        String no = book(m, 1).trackingNos().get(0);
        lose(no);
        long b = boxId(no);
        admin(() -> counts.confirmLoss(b, ver(box(b)), ADMIN));
        assertThat(refunds(m)).hasSize(1);
        fails(ErrorCode.RETURN_LOST_REFUNDED, () -> confirmReturn(item, 1, true));
        fails(ErrorCode.RETURN_LOST_REFUNDED, () -> confirmReturn(item, 1, true, 2));   // 화면이 본 수량이 지금과 다르다
        assertThat(refunds(m)).hasSize(1);
        assertThat(ledgers(m)).isZero();
        assertThat(confirmReturn(item, 1, true, 1).returnedQty()).isEqualTo(2);
        assertThat(refunds(m)).hasSize(2);
    }

    @Test
    @DisplayName("분실 환불: 한 벌만 오고 한 벌이 분실되면 온 상품의 반품 확인을 기다렸다가 이어서 환불한다. 두 환불의 합은 낸 금액과 같고 재고는 온 한 벌만 는다")
    void oneArrivedOneLost() {
        Made m = made(2);
        List<String> nos = book(m, 1, 1).trackingNos();
        lose(nos.get(1));
        event(nos.get(0), "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(nos.get(0), "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
        track(nos.get(0));
        count(m, nos.get(0), 1);
        long b = boxId(nos.get(1));
        admin(() -> counts.confirmLoss(b, ver(box(b)), ADMIN));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        assertThat(refunds(m)).isEmpty();
        inspect(m, 1);
        assertThat(refunds(m)).hasSize(2);
        assertThat(refunds(m).stream().mapToLong(x -> x).sum()).isEqualTo(paid(m));
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 2).containsEntry("INSPECTED_NORMAL_QTY", 1).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("INSPECTED_NOT_ARRIVED_QTY", 0);
        assertThat(orderItem(m)).containsEntry("RETURNED_QTY", 2).containsEntry("ORDER_ITEM_STATUS_CD", "RETURNED");
        assertThat(ledgers(m)).isEqualTo(1);
        noThreeWayViolation();
    }

    @Test
    @DisplayName("매일 검증: 도착 1벌과 분실 1벌을 환불한 반품은 위반이 아니고, 도착도 분실도 아닌 수량까지 승인하거나 분실보다 많이 환불하면 위반이다")
    void approvedOverArrivedCountsLoss() {
        Made m = made(3);
        List<String> nos = book(m, 2, 1).trackingNos();
        lose(nos.get(1));
        event(nos.get(0), "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(nos.get(0), "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
        track(nos.get(0));
        count(m, nos.get(0), 2);
        long b = boxId(nos.get(1));
        admin(() -> counts.confirmLoss(b, ver(box(b)), ADMIN));
        inspect(m, 2);
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 3).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1);
        String key = "CLM_CLAIM_ITEM:" + claimItem(m).get("CLAIM_ITEM_ID");
        assertThat(dailyChecks.check("RETURN_APPROVED_OVER_ARRIVED", 100)).doesNotContain(key);
        long id = l(claimItem(m).get("CLAIM_ITEM_ID")), item = l(jdbc.queryForObject("SELECT PICKUP_REQUEST_ITEM_ID FROM DLV_PICKUP_REQUEST_ITEM WHERE CLAIM_ITEM_ID = ?", Long.class, id));
        for (String broken : List.of("UPDATE CLM_CLAIM_ITEM SET REQUESTED_QTY = 4, INSPECTED_NORMAL_QTY = INSPECTED_NORMAL_QTY + 1, APPROVED_QTY = 4 WHERE CLAIM_ITEM_ID = " + id,
                "UPDATE DLV_PICKUP_REQUEST_ITEM SET COURIER_LOST_QTY = 0 WHERE PICKUP_REQUEST_ITEM_ID = " + item))
            new org.springframework.transaction.support.TransactionTemplate(tm).executeWithoutResult(t -> {
                jdbc.update(broken);
                assertThat(dailyChecks.check("RETURN_APPROVED_OVER_ARRIVED", 100)).as(broken).contains(key);
                t.setRollbackOnly();
            });
    }

    @Autowired com.shop.pickup.mapper.PickupCheckMapper dailyChecks;

    @Test
    @DisplayName("분실 환불: 상자는 왔는데 한 벌이 모자라 분실로 나눠도 택배사가 인정하기 전에는 환불하지 않는다. 온 한 벌의 환불은 기다리지 않는다")
    void notAdmittedIsNotRefunded() {
        Made m = made(2);
        String no = book(m, 2).trackingNos().get(0);
        arrived(no);
        count(m, no, 1);
        long b = boxId(no);
        admin(() -> counts.resolve(b, m.itemId(), 1, 0, 0, null, lineVer(b, m.itemId()), ADMIN));
        inspect(m, 1);
        assertThat(refunds(m)).hasSize(1);
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 1).containsEntry("CONFIRMED_COURIER_LOST_QTY", 0).containsEntry("ITEM_RESULT_CD", "PENDING");
        assertThat(orderItem(m)).containsEntry("RETURNED_QTY", 1);

        // 택배사가 사고를 인정하면 그 자리에서 나머지 한 벌을 환불한다. 결정을 고쳐도 다시 환불하지 않는다
        var kind = com.shop.courier.domain.AccidentKind.PICKUP;
        LocalDateTime at = LocalDateTime.of(2026, 12, 11, 12, 0);
        var r = admin(() -> accidents.register(kind, b, new com.shop.courier.service.AccidentService.Register("PARTIAL_LOSS", "RETURN_INSPECTION", at, null, null, null, null, true)));
        var l = admin(() -> accidents.link(kind, r.accidentId(), List.of(m.itemId()), r.rowVersion()));
        var n = admin(() -> accidents.notifyCourier(kind, r.accidentId(), at, l.rowVersion()));
        var c = admin(() -> accidents.accepted(kind, r.accidentId(), "CJ-P", at, n.rowVersion()));
        var q = admin(() -> money.claim(kind, r.accidentId(), 50_000, at, null, c.rowVersion()));
        assertThat(refunds(m)).as("청구만으로는 환불하지 않는다").hasSize(1);
        var d = admin(() -> money.decide(kind, r.accidentId(), "APPROVED_PARTIAL", 30_000, null, at, q.rowVersion()));
        assertThat(refunds(m)).hasSize(2);
        assertThat(refunds(m).stream().mapToLong(x -> x).sum()).as("배상액과 상관없이 낸 금액을 돌려준다").isEqualTo(paid(m));
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 2).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1);
        admin(() -> money.correctDecision(kind, r.accidentId(), "APPROVED_FULL", 50_000, null, at, d.rowVersion()));
        assertThat(refunds(m)).hasSize(2);
        noThreeWayViolation();
    }

    @Autowired com.shop.courier.service.AccidentService accidents;
    @Autowired com.shop.courier.service.CompensationService money;

    private void lose(String no) {
        clock.set(LocalDateTime.of(2026, 12, 15, 12, 0));
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(no, "LOST", LocalDateTime.of(2026, 12, 15, 10, 0));
        track(no);
    }

    private void inspect(Made m, int qty) { confirmReturn(l(orderItem(m).get("ORDER_ITEM_ID")), qty); }

    private Map<String, Object> claimItem(Made m) { return jdbc.queryForMap("SELECT ci.* FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE c.CLAIM_NO = ?", m.claimNo()); }
    private Map<String, Object> orderItem(Made m) { return jdbc.queryForMap("SELECT d.* FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo()); }
    private List<Long> refunds(Made m) { return jdbc.queryForList("SELECT r.REFUND_TOTAL_AMT FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE o.ORDER_NO = ? ORDER BY r.REFUND_REQUEST_ID", Long.class, m.orderNo()); }
    private long ledgers(Made m) { return num("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE CONCAT('WITHDRAW_RETURN:', ?, ':%')", orderItem(m).get("ORDER_ITEM_ID")); }
    /** 모두 반품했을 때 돌려받을 금액: 상품에 낸 금액에서, 무료배송 기준으로 면제받은 배송비를 한 번 뺀 것 (OC-373 B) */
    private long paid(Made m) {
        return num("SELECT i.ITEM_PAYMENT_AMT - IF(o.DELIVERY_FEE_DISCOUNT_REASON_CD = 'FREE_THRESHOLD', o.BASE_DELIVERY_FEE_AMT, 0) FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
    }
    private static long l(Object v) { return ((Number) v).longValue(); }
    private void noThreeWayViolation() {
        assertThat(sums.find("RETURN_THREE_WAY", 1, 2, LocalDateTime.of(2026, 1, 1, 0, 0), 100)).isEmpty();
    }

    @Test
    @DisplayName("일부만 접수해 받으면 끝나지 않고, 남은 수량을 다시 접수해 받아야 끝난다 (DC-268 A)")
    void remainderBookedLater() {
        Made m = made(3);
        String first = book(m, 2).trackingNos().get(0);
        arrived(first);
        count(m, first, 2);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "ARRIVAL_CHECKING");
        assertThat(item(m)).containsEntry("PICKUP_REQUEST_ITEM_STATUS_CD", "EXCEPTION_CHECKING");
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> bookings.book(List.of(m.requestId()), List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 2))))));
        String second = book(m, 1).trackingNos().get(0);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_BOOKED");
        clock.set(LocalDateTime.of(2026, 12, 14, 12, 0));
        event(second, "PICKUP", LocalDateTime.of(2026, 12, 12, 14, 0));
        event(second, "ARRIVE", LocalDateTime.of(2026, 12, 14, 10, 0));
        track(second);
        count(m, second, 1);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED").containsEntry("LAST_BOX_ARRIVED_AT", LocalDateTime.of(2026, 12, 14, 10, 0));
    }

    @Test
    @DisplayName("더 온 상품은 고객 것이라 처리 방법을 정해야 끝난다. 정정하면 까닭과 바로 앞 수량이 남는다")
    void excessAndCorrection() {
        Made m = made(2);
        String no = book(m, 2).trackingNos().get(0);
        arrived(no);
        long b = boxId(no);
        count(m, no, 4);
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> counts.correct(b, m.itemId(), 3, " ", lineVer(b, m.itemId()), ADMIN));
        admin(() -> counts.correct(b, m.itemId(), 3, "한 벌은 다른 고객 것", lineVer(b, m.itemId()), ADMIN));
        assertThat(jdbc.queryForMap("SELECT PREVIOUS_COUNTED_QTY, COUNTED_QTY, COUNT_CORRECTION_REASON_CN FROM DLV_PICKUP_WAYBILL_ITEM WHERE PICKUP_WAYBILL_ID = ?", b))
                .containsEntry("PREVIOUS_COUNTED_QTY", 4).containsEntry("COUNTED_QTY", 3).containsEntry("COUNT_CORRECTION_REASON_CN", "한 벌은 다른 고객 것");
        assertThat(item(m)).containsEntry("ARRIVED_QTY", 2).containsEntry("EXCESS_ARRIVED_QTY", 1);
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "ARRIVAL_CHECKING");
        admin(() -> counts.handleExcess(m.itemId(), "RETURN_TO_CUSTOMER", ver(item(m)), ADMIN));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
    }

    @Test
    @DisplayName("회수지는 접수 전에만 바꾸고, 접수를 취소하면 다시 바꿀 수 있다. 접수 행의 주소는 그대로이고 이력에는 항목 이름만 남는다")
    void changeSender() {
        Made m = made(1);
        Sender s = new Sender("김주문", "010-9999-8888", "06236", "서울특별시 강남구 테헤란로 200", null, null, "202동 303호", "SECURITY_OFFICE", null);
        Booking b = book(m, 1);
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> requests.changeSender(m.requestId(), s, ver(request(m))));
        admin(() -> bookings.cancelBooking(b.pickupId(), "ADDRESS_CHANGED", "회수지 변경"));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_READY");
        assertThat(courier.isCanceled(b.trackingNos().get(0))).isTrue();
        admin(() -> requests.changeSender(m.requestId(), s, ver(request(m))));
        assertThat(pickup(b.pickupId())).containsEntry("ROAD_ADDR", "서울특별시 강남구 테헤란로 123");
        String changed = jdbc.queryForObject("SELECT CHANGED_ITEMS_JSON FROM DLV_PICKUP_STATUS_HIST WHERE PICKUP_REQUEST_ID = ? AND HISTORY_EVENT_TYPE_CD = 'SENDER_ADDRESS_CHANGED'", String.class, m.requestId());
        assertThat(changed).contains("휴대폰 번호", "주소", "상세 주소", "회수 장소", "요청 사항").doesNotContain("테헤란로", "9999");
        Booking again = book(m, 1);
        assertThat(pickup(again.pickupId())).containsEntry("ROAD_ADDR", "서울특별시 강남구 테헤란로 200").containsEntry("PICKUP_BOOKING_KEY_VAL", "PICKUP:" + m.requestId() + ":2");
    }

    @Test
    @DisplayName("확인되지 않은 제주·도서산간에서는 접수하지 않는다. 다른 관리자가 확인한 택배사 기준 행이 있으면 접수한다 (DC-253 B)")
    void remoteArea() {
        Made m = made(1);
        admin(() -> requests.changeSender(m.requestId(), new Sender("김주문", "01012345678", "63122", "제주특별자치도 제주시 첨단로 1", null, null, "1층", "DOOR", null), ver(request(m))));
        fails(ErrorCode.PICKUP_AREA_NOT_SUPPORTED, () -> bookings.book(List.of(m.requestId()), List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 1))))));
        jdbc.update("""
                INSERT INTO DLV_REMOTE_AREA_POSTCODE (POSTAL_CODE_VAL, REMOTE_AREA_CD, REGION_NM, APPLY_START_DT, DELIVERY_AVAILABLE_YN, PICKUP_AVAILABLE_YN, DELIVERY_ADDITIONAL_DAY_CNT,
                    PICKUP_ADDITIONAL_DAY_CNT, GUARANTEED_ARRIVAL_AVAILABLE_YN, BASIS_SOURCE_CD, BASIS_DOCUMENT_REF_VAL, BASIS_VERIFIED_DT, REGISTERED_BY_ADMIN_USER_ID, VERIFIED_BY_ADMIN_USER_ID,
                    VERIFIED_AT, VERIFIED_ROW_VER, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)
                VALUES ('63122', 'JEJU', '제주시', '2026-12-01', 'Y', 'Y', 1, 1, 'N', 'COURIER_CONTRACT', 'TEST', '2026-12-01', 21, 7, '2026-12-01 10:00:00', 0, 'ADMIN', '21', '2026-12-01 09:00:00')""");
        Booking b = book(m, 1);
        assertThat(pickup(b.pickupId())).containsEntry("REMOTE_AREA_CD", "JEJU");
        clock.set(LocalDateTime.of(2026, 12, 9, 15, 0));
        event(b.trackingNos().get(0), "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        track(b.trackingNos().get(0));
        assertThat(box(boxId(b.trackingNos().get(0)))).containsEntry("EXPECTED_DELIVERY_DT", java.sql.Date.valueOf("2026-12-14"));   // 12-09 + 2일 + 제주 1일, 토·일은 빼고
    }

    @Test
    @DisplayName("회수 취소: 택배사 취소가 실패하면 502이고 그대로다. 다시 보내면 송장과 요청이 함께 취소된다")
    void cancelRequest() {
        Made m = made(2);
        Booking b = book(m, 2);
        courier.prepare("CANCEL:" + b.trackingNos().get(0), Trouble.REJECT);
        long v = ver(request(m));
        fails(ErrorCode.CARRIER_ERROR, () -> requests.cancel(m.requestId(), "OTHER", "고객이 직접 보내기로", v));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_BOOKED").containsEntry("ROW_VER", v);
        admin(() -> requests.cancel(m.requestId(), "OTHER", "고객이 직접 보내기로", v));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED").containsEntry("PICKUP_REQUEST_CANCEL_REASON_CD", "OTHER");
        assertThat(item(m)).containsEntry("CANCELED_QTY", 2).containsEntry("BOOKED_QTY", 0).containsEntry("PICKUP_REQUEST_ITEM_STATUS_CD", "CANCELED");
        assertThat(pickup(b.pickupId())).containsEntry("PICKUP_STATUS_CD", "CANCELED");
        // 취소한 송장의 박스가 실제로 움직이면 저장만 하고 사람이 본다
        clock.set(LocalDateTime.of(2026, 12, 9, 15, 0));
        event(b.trackingNos().get(0), "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        track(b.trackingNos().get(0));
        assertThat(box(boxId(b.trackingNos().get(0)))).containsEntry("PICKUP_WAYBILL_STATUS_CD", "INVOICE_CANCELED").containsEntry("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD", "OTHER");
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED");
    }

    @Test
    @DisplayName("회수 취소의 까닭: 고객이 직접 보내면 회수 방법만 직접 발송으로 바뀌고 반품 신청은 남는다. 그 밖이면 방법은 그대로, 철회된 반품이면 고른 까닭과 상관없이 철회로 남는다 (DC-273 B)")
    void cancelReasons() {
        String claim = "SELECT c.CLAIM_STATUS_CD, c.PICKUP_METHOD_CD FROM CLM_CLAIM c JOIN DLV_PICKUP_REQUEST r ON r.CLAIM_ID = c.CLAIM_ID WHERE r.PICKUP_REQUEST_ID = ?";
        Made m = made(2);
        Booking b = book(m, 2);
        assertThat(jdbc.queryForMap(claim, m.requestId())).containsEntry("CLAIM_STATUS_CD", "APPROVED").containsEntry("PICKUP_METHOD_CD", "COURIER_PICKUP");
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> requests.cancel(m.requestId(), "OTHER", " ", ver(request(m))));
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> requests.cancel(m.requestId(), "CLAIM_WITHDRAWN", "철회", ver(request(m))));
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> bookings.cancelBooking(b.pickupId(), "CUSTOMER_SEND", "직접 보냄"));
        admin(() -> requests.cancel(m.requestId(), "CUSTOMER_SEND", "가까운 편의점에서 보내기로 함", ver(request(m))));
        assertThat(jdbc.queryForMap(claim, m.requestId())).containsEntry("CLAIM_STATUS_CD", "APPROVED").containsEntry("PICKUP_METHOD_CD", "CUSTOMER_SEND");
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED").containsEntry("PICKUP_REQUEST_CANCEL_REASON_CD", "CUSTOMER_SEND");
        assertThat(pickup(b.pickupId())).containsEntry("PICKUP_CANCEL_REASON_CD", "CUSTOMER_SEND");
        assertThat(item(m)).containsEntry("LAST_CANCEL_REASON_CD", "CUSTOMER_SEND");

        Made o = made(1);
        Booking ob = book(o, 1);
        admin(() -> bookings.cancelBooking(ob.pickupId(), "OTHER", "창고 휴무"));
        assertThat(pickup(ob.pickupId())).containsEntry("PICKUP_CANCEL_REASON_CD", "OTHER");
        admin(() -> requests.cancel(o.requestId(), "OTHER", "고객과 다시 정하기로 함", ver(request(o))));
        assertThat(request(o)).containsEntry("PICKUP_REQUEST_CANCEL_REASON_CD", "OTHER");
        assertThat(jdbc.queryForMap(claim, o.requestId())).containsEntry("PICKUP_METHOD_CD", "COURIER_PICKUP");
    }

    @Test
    @DisplayName("같이 신청한 두 반품을 한 박스로 접수한다. 묶음이 다르면 거절, 접수 취소와 완료는 둘 다 함께 간다")
    void mergedVisit() {
        Made a = made(1), b = made(2);
        List<Box> one = List.of(new Box("LARGE", List.of(new BoxLine(a.itemId(), 1), new BoxLine(b.itemId(), 2))));
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> bookings.book(List.of(a.requestId(), b.requestId()), one));
        sameGroup(a, b);
        Booking first = admin(() -> bookings.book(List.of(b.requestId(), a.requestId()), one));
        admin(() -> bookings.cancelBooking(first.pickupId(), "ADDRESS_CHANGED", "방문일 변경"));
        assertThat(request(a)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_READY");
        assertThat(request(b)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_READY");
        Booking second = admin(() -> bookings.book(List.of(a.requestId(), b.requestId()), one));
        String no = second.trackingNos().get(0);
        arrived(no);
        long box = boxId(no);
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> counts.count(box, "BARCODE_SCAN", List.of(new CountLine(a.itemId(), 1, 0)), ver(box(box)), ADMIN));
        admin(() -> counts.count(box, "BARCODE_SCAN", List.of(new CountLine(a.itemId(), 1, 0), new CountLine(b.itemId(), 2, 1)), ver(box(box)), ADMIN));
        assertThat(request(a)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        assertThat(request(b)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        assertThat(item(b)).containsEntry("COURIER_DAMAGED_QTY", 1);
    }

    /** 두 반품을 한 박스로 접수하고 a만 취소한다. 박스는 그대로 간다 */
    private String withdrawOne(Made a, Made b) {
        sameGroup(a, b);
        String no = admin(() -> bookings.book(List.of(a.requestId(), b.requestId()), List.of(new Box("LARGE", List.of(new BoxLine(a.itemId(), 1), new BoxLine(b.itemId(), 1)))))).trackingNos().get(0);
        admin(() -> requests.cancel(a.requestId(), "OTHER", "하나만 철회", ver(request(a))));
        assertThat(request(a)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED");
        assertThat(item(a)).containsEntry("CANCELED_QTY", 1).containsEntry("BOOKED_QTY", 0).containsEntry("PICKUP_REQUEST_ITEM_STATUS_CD", "CANCELED");
        assertThat(request(b)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_BOOKED");
        assertThat(box(boxId(no))).containsEntry("PICKUP_WAYBILL_STATUS_CD", "INVOICE_ISSUED");
        return no;
    }

    @Test
    @DisplayName("한 박스로 접수한 반품 하나만 철회(DC-271 A): 박스는 그대로 와서 남은 반품은 완료되고, 철회한 상품이 들어 있으면 더 온 상품으로 예외 처리한다")
    void withdrawOneOfMergedArrives() {
        Made a = made(1), b = made(1);
        String no = withdrawOne(a, b);
        arrived(no);
        long box = boxId(no);
        assertThat(box(box).get("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD")).isNull();
        admin(() -> counts.count(box, "BARCODE_SCAN", List.of(new CountLine(a.itemId(), 1, 0), new CountLine(b.itemId(), 1, 0)), ver(box(box)), ADMIN));
        assertThat(request(b)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        assertThat(item(b)).containsEntry("ARRIVED_QTY", 1);
        assertThat(item(a)).containsEntry("ARRIVED_QTY", 0).containsEntry("EXCESS_ARRIVED_QTY", 1).containsEntry("PICKUP_REQUEST_ITEM_STATUS_CD", "CANCELED");
        assertThat(request(a)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED").containsEntry("PICKUP_MANUAL_CHECK_REASON_CD", "OTHER").containsEntry("MANUAL_CHECK_RESOLVED_AT", null);
        admin(() -> counts.handleExcess(a.itemId(), "RETURN_TO_CUSTOMER", ver(item(a)), ADMIN));
        assertThat(item(a)).containsEntry("EXCESS_HANDLING_CD", "RETURN_TO_CUSTOMER");
        assertThat(request(a).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> counts.handleExcess(a.itemId(), "RETURN_TO_CUSTOMER", ver(item(a)), ADMIN));
    }

    @Test
    @DisplayName("한 박스로 접수한 반품 하나만 철회(DC-271 A): 철회한 상품이 없으면 묻지 않고 끝나고, 잘못 셌으면 고칠 수 있다. 둘 다 철회하면 송장도 취소된다")
    void withdrawOneOfMergedAbsent() {
        Made a = made(1), b = made(1);
        String no = withdrawOne(a, b);
        arrived(no);
        long box = boxId(no);
        admin(() -> counts.count(box, "MANUAL_COUNT", List.of(new CountLine(a.itemId(), 0, 0), new CountLine(b.itemId(), 1, 0)), ver(box(box)), ADMIN));
        assertThat(request(b)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        assertThat(request(a).get("PICKUP_MANUAL_CHECK_REASON_CD")).isNull();
        Map<String, Object> line = jdbc.queryForMap("SELECT * FROM DLV_PICKUP_WAYBILL_ITEM WHERE PICKUP_WAYBILL_ID = ? AND PICKUP_REQUEST_ITEM_ID = ?", box, a.itemId());
        assertThat(line).containsEntry("NOT_PACKED_QTY", 1);
        assertThat(line.get("DIFFERENCE_RESOLVED_AT")).isNotNull();
        admin(() -> counts.correct(box, a.itemId(), 1, "박스 바닥에서 찾음", ver(line), ADMIN));
        assertThat(item(a)).containsEntry("EXCESS_ARRIVED_QTY", 1);
        assertThat(request(a)).containsEntry("PICKUP_MANUAL_CHECK_REASON_CD", "OTHER");

        clock.set(DAY8);
        Made c = made(1), d = made(1);
        String both = withdrawOne(c, d);
        admin(() -> requests.cancel(d.requestId(), "OTHER", "나머지도 철회", ver(request(d))));
        assertThat(box(boxId(both))).containsEntry("PICKUP_WAYBILL_STATUS_CD", "INVOICE_CANCELED");
        assertThat(request(d)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED");
    }

    @Test
    @DisplayName("철회한 상품이 든 박스가 통째로 분실되면 저절로 정하지 않고 예외 처리함에 올린다. 판단 근거를 적어야 정할 수 있다")
    void withdrawOneOfMergedLost() {
        Made a = made(1), b = made(1);
        String no = withdrawOne(a, b);
        clock.set(LocalDateTime.of(2026, 12, 15, 12, 0));
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(no, "LOST", LocalDateTime.of(2026, 12, 15, 10, 0));
        track(no);
        long box = boxId(no);
        admin(() -> counts.confirmLoss(box, ver(box(box)), ADMIN));
        assertThat(item(b)).containsEntry("COURIER_LOST_QTY", 1);
        assertThat(request(b)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        assertThat(request(a)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED").containsEntry("PICKUP_MANUAL_CHECK_REASON_CD", "OTHER").containsEntry("MANUAL_CHECK_RESOLVED_AT", null);
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> counts.resolve(box, a.itemId(), 0, 1, 0, " ", lineVer(box, a.itemId()), ADMIN));
        admin(() -> counts.resolve(box, a.itemId(), 0, 1, 0, "집화 무게 0.8kg으로 한 벌만 들었고, 고객도 넣지 않았다고 함", lineVer(box, a.itemId()), ADMIN));
        assertThat(request(a).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> counts.resolve(box, a.itemId(), 1, 0, 0, "다시", lineVer(box, a.itemId()), ADMIN));
        assertThat(refunds(a)).isEmpty();
        assertThat(refunds(b)).hasSize(1);
    }

    @Test
    @DisplayName("철회한 상품도 분실된 박스에 들어 있었다고 근거를 적어 정하면 대리 신청으로 환불한다. 앞 신청은 철회로 남는다")
    void withdrawnButLostIsRefunded() {
        Made a = made(1), b = made(1);
        String no = withdrawOne(a, b);
        ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, a.orderNo(), a.claimNo()));   // 회수만 취소된 신청은 아직 끝나지 않았다
        lose(no);
        long box = boxId(no);
        admin(() -> counts.confirmLoss(box, ver(box(box)), ADMIN));
        admin(() -> counts.resolve(box, a.itemId(), 1, 0, 0, "집화 무게 1.6kg으로 두 벌이 들었다고 봄", lineVer(box, a.itemId()), ADMIN));
        assertThat(refunds(a)).containsExactly(paid(a));
        assertThat(orderItem(a)).containsEntry("RETURNED_QTY", 1).containsEntry("ORDER_ITEM_STATUS_CD", "RETURNED");
        assertThat(jdbc.queryForList("SELECT c.CLAIM_STATUS_CD FROM CLM_CLAIM c JOIN ORD_ORDER o ON o.ORDER_ID = c.ORDER_ID WHERE o.ORDER_NO = ? ORDER BY c.CLAIM_ID", String.class, a.orderNo())).containsExactly("WITHDRAWN", "COMPLETED");
        noThreeWayViolation();
    }

    // ---------------------------------------------------------------- 조회

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("조회: 상세는 이름과 연락처를 가리고, 할 수 있는 처리는 null이어도 칸을 보낸다. 목록·건수·송장번호는 담당 창고만")
    void queries() {
        Made m = made(1);
        String no = book(m, 1).trackingNos().get(0);
        Map<String, Object> d = queries.detail(m.requestId()).body();
        Map<String, Object> r = (Map<String, Object>) d.get("request");
        assertThat(r).containsEntry("SENDER_NM", "김*문").containsEntry("SENDER_MOBILE_PHONE_NUMBER", "010-****-5678").containsEntry("DETAIL_ADDRESS", "***");
        assertThat(d.toString()).doesNotContain("김주문", "12345678", "1001호", "경비실");
        Map<String, Object> actions = (Map<String, Object>) d.get("actions");
        assertThat(actions).containsKeys("BOOK", "CHANGE_SENDER", "CANCEL_BOOKING", "CANCEL", "CHECK_RESULT", "RESEND", "NOT_BOOKED").containsEntry("CANCEL", null).containsEntry("CANCEL_BOOKING", null);
        assertThat(actions.get("BOOK")).isEqualTo("이미 접수했습니다.");
        arrived(no);
        assertThat(queries.byTrackingNo(no.substring(0, 4) + "-" + no.substring(4), null).toString()).contains("NEXT_ACTION_CD=COUNT").doesNotContain("김");
        assertThat(((Number) queries.counts(null).get("COUNT_WAITING")).intValue()).isPositive();
        var page = queries.list(new PickupQueryService.Search(null, null, null, m.claimNo(), null, null, null, true, false, false, true, false), 1, 10, List.of(1L));
        assertThat(page.totalCnt()).isEqualTo(1);
        assertThat(page.items().get(0)).containsEntry("PICKUP_REQUEST_STATUS_CD", "ARRIVAL_CHECKING").containsEntry("ORDER_NO", m.orderNo());
        assertThat(queries.list(new PickupQueryService.Search(null, null, null, m.claimNo(), null, null, null, false, false, false, false, false), 1, 10, List.of(2L)).totalCnt()).isZero();
        fails(ErrorCode.ADMIN_SCOPE_DENIED, () -> queries.byTrackingNo(no, List.of(2L)));
        fails(ErrorCode.PICKUP_NOT_FOUND, () -> queries.byTrackingNo("999999999999", null));
    }

    // ---------------------------------------------------------------- 겹치는 처리

    /** 두 일을 동시에 시작해 결과(성공이면 OK, 아니면 오류 코드)를 모은다 */
    private List<String> together(List<Callable<?>> jobs) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(jobs.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<String>> fs = new ArrayList<>();
            for (Callable<?> j : jobs) fs.add(pool.submit(() -> {
                go.await();
                try {
                    admin(j);
                    return "OK";
                } catch (BusinessException e) {
                    return e.code().name();
                } catch (RowVersionConflictException e) {
                    return "ROW_VERSION_CONFLICT";
                }
            }));
            go.countDown();
            List<String> out = new ArrayList<>();
            for (Future<String> f : fs) out.add(f.get());
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시성: 두 담당자가 같은 회수를 함께 접수해도 하나만 되고 택배사에는 한 번만 간다")
    void twoBookings() throws Exception {
        for (int n = 0; n < 5; n++) {
            Made m = made(1);
            Callable<?> job = () -> bookings.book(List.of(m.requestId()), List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 1)))));
            assertThat(together(List.of(job, job))).containsExactlyInAnyOrder("OK", "PICKUP_STATE_CONFLICT");
            assertThat(courier.bookings("PICKUP:" + m.requestId() + ":")).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("동시성: 두 박스를 함께 세어도 합계가 맞고 회수가 끝난다")
    void twoBoxesCounted() throws Exception {
        for (int n = 0; n < 5; n++) {
            Made m = made(3);
            List<String> no = book(m, 1, 2).trackingNos();
            no.forEach(this::arrived);
            assertThat(together(List.of(() -> { count(m, no.get(0), 1); return null; }, () -> { count(m, no.get(1), 2); return null; }))).containsOnly("OK");
            assertThat(item(m)).containsEntry("ARRIVED_QTY", 3);
            assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        }
    }

    @Test
    @DisplayName("동시성: 같은 박스를 두 사람이 함께 세면 하나만 저장된다")
    void sameBoxCountedTwice() throws Exception {
        Made m = made(2);
        String no = book(m, 2).trackingNos().get(0);
        arrived(no);
        long b = boxId(no), v = ver(box(b));
        assertThat(together(List.of(() -> counts.count(b, "BARCODE_SCAN", List.of(new CountLine(m.itemId(), 2, 0)), v, ADMIN),
                () -> counts.count(b, "MANUAL_COUNT", List.of(new CountLine(m.itemId(), 1, 0)), v, ADMIN)))).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
    }

    // ---------------------------------------------------------------- 오지 않은 상품의 심사 (CL-220 A)

    @Autowired com.shop.order.service.LostClaimService lost;

    private static <T> T admin(long id, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(id), () -> {
            try { return c.call(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        });
    }
    private long itemOf(Made m) { return l(claimItem(m).get("CLAIM_ITEM_ID")); }
    private long claimVer(Made m) { return l(claim(m).get("ROW_VER")); }
    private void denied(long who, Callable<?> c) {
        assertThatThrownBy(() -> admin(who, c)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).as(e.getMessage()).isEqualTo(ErrorCode.PICKUP_STATE_CONFLICT));
    }
    /** 두 벌을 보냈다는데 한 벌만 왔다. packed = 담당자가 고객이 한 벌만 넣었다고 정함 */
    private Made oneMissing(boolean packed) {
        Made m = made(2);
        String no = book(m, 2).trackingNos().get(0);
        arrived(no);
        count(m, no, 1);
        long b = boxId(no);
        admin(() -> counts.resolve(b, m.itemId(), packed ? 1 : 0, packed ? 0 : 1, 0, null, lineVer(b, m.itemId()), ADMIN));
        return m;
    }

    @Test
    @DisplayName("택배사가 분실을 부인할 때: 온 한 벌은 먼저 환불하고, 나머지는 다른 관리자가 승인해야 환불한다. 요청한 사람은 승인하지 못한다. 재고는 온 한 벌만 는다 (CL-220 A)")
    void lostClaimApproved() {
        Made m = oneMissing(true);
        long id = itemOf(m);
        denied(ADMIN, () -> lost.request(id, "상자 무게 1.1kg", "저울 사진", true, claimVer(m)));   // 온 상품의 확인이 먼저
        inspect(m, 1);
        assertThat(refunds(m)).hasSize(1);
        assertThat(lost.list("START", null, null, null).items()).anySatisfy(r -> assertThat(l(r.get("CLAIM_ITEM_ID"))).isEqualTo(id));
        denied(7, () -> lost.approve(id, "요청 없이", claimVer(m)));
        admin(() -> lost.request(id, "상자 무게가 두 벌의 무게와 같음", "저울 사진, 포장 사진", true, claimVer(m)));
        denied(ADMIN, () -> lost.approve(id, "스스로", claimVer(m)));
        assertThat(refunds(m)).hasSize(1);
        long before = ledgers(m);
        admin(7, () -> lost.approve(id, "무게 기록이 고객의 말과 맞음", claimVer(m)));
        assertThat(refunds(m)).hasSize(2);
        assertThat(refunds(m).stream().mapToLong(x -> x).sum()).isEqualTo(paid(m));
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 2).containsEntry("REJECTED_QTY", 0).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("ITEM_RESULT_CD", "APPROVED");
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
        assertThat(ledgers(m)).isEqualTo(before);
        denied(7, () -> lost.approve(id, "두 번", claimVer(m)));
        for (String rule : List.of("LOST_CLAIM_REVIEW", "RETURN_APPROVED_OVER_ARRIVED")) assertThat(dailyChecks.check(rule, 100)).as(rule).isEmpty();
        noThreeWayViolation();
    }

    @Test
    @DisplayName("받아들이지 않으면 오지 않은 한 벌만 거절하고 까닭을 알린다. 이의를 적으면 다시 심사하고, 앞서 거절한 사람은 결정하지 못한다. 이의가 받아들여지면 한 번만 환불한다 (CL-220 A)")
    void lostClaimRejectedThenObjected() {
        Made m = oneMissing(false);   // 고객이 한 벌만 넣었다고 정한 것도 다툴 수 있다
        long id = itemOf(m);
        inspect(m, 1);
        admin(() -> lost.request(id, "상자가 한 벌 크기", "상자 사진", false, claimVer(m)));
        admin(7, () -> lost.reject(id, "내부 메모: 상자와 무게가 한 벌", "받은 상자의 무게가 한 벌과 같았습니다.", claimVer(m)));
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 1).containsEntry("REJECTED_QTY", 1).containsEntry("ITEM_RESULT_CD", "PARTIALLY_APPROVED");
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
        assertThat(refunds(m)).hasSize(1);
        String told = jdbc.queryForObject("SELECT TEMPLATE_VARIABLE_JSON FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", String.class, "CLM_REJECTED:" + id + ":1");
        assertThat(told).contains("받은 상자의 무게가 한 벌과 같았습니다.").doesNotContain("내부 메모");
        assertThat(lost.detail(id, ADMIN).steps().getLast().detail).contains("내부 메모", "customerReason");
        assertThat(lost.detail(id, ADMIN).review()).satisfies(v -> { assertThat(v.requestedAt()).isNotNull(); assertThat(v.decidedAt()).isNotNull(); assertThat(v.days()).isZero(); });
        long orderId = num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo());
        assertThat(String.valueOf(claims.list(orderId))).as("고객 화면의 반품 신청").doesNotContain("내부 메모");
        denied(ADMIN, () -> lost.request(id, "이의 없이 다시", "없음", true, claimVer(m)));

        admin(() -> lost.object(id, "두 벌을 넣는 영상이 있다고 함", claimVer(m)));
        admin(() -> lost.request(id, "영상에 두 벌이 보임", "고객 영상", true, claimVer(m)));
        denied(7, () -> lost.approve(id, "앞서 거절한 사람", claimVer(m)));
        admin(1, () -> lost.approve(id, "영상으로 확인", claimVer(m)));
        assertThat(claimItem(m)).containsEntry("APPROVED_QTY", 2).containsEntry("REJECTED_QTY", 0).containsEntry("INSPECTED_NOT_ARRIVED_QTY", 0).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("ITEM_RESULT_CD", "APPROVED");
        assertThat(refunds(m)).hasSize(2);
        assertThat(refunds(m).stream().mapToLong(x -> x).sum()).isEqualTo(paid(m));
        denied(ADMIN, () -> lost.object(id, "한 번 더", claimVer(m)));
        for (String rule : List.of("LOST_CLAIM_REVIEW", "RETURN_APPROVED_OVER_ARRIVED")) assertThat(dailyChecks.check(rule, 100)).as(rule).isEmpty();
    }

    @Test
    @DisplayName("오지 않은 두 벌 가운데 한 벌은 택배사가 인정하고 한 벌은 부인: 두 까닭으로 한 번씩 환불하고 합이 1원까지 같다. 심사할 것이 회수 상세에 보인다 (CL-219 A, CL-220 A)")
    void lostClaimAfterCourierPart() {
        Made m = made(3);
        String no = book(m, 3).trackingNos().get(0);
        arrived(no);
        count(m, no, 1);
        long b = boxId(no), id = itemOf(m);
        admin(() -> counts.resolve(b, m.itemId(), 1, 1, 0, null, lineVer(b, m.itemId()), ADMIN));   // 한 벌은 분실, 한 벌은 처음부터 없었다고 봄
        inspect(m, 1);
        var kind = com.shop.courier.domain.AccidentKind.PICKUP;
        LocalDateTime at = LocalDateTime.of(2026, 12, 11, 12, 0);
        var r = admin(() -> accidents.register(kind, b, new com.shop.courier.service.AccidentService.Register("PARTIAL_LOSS", "RETURN_INSPECTION", at, null, null, null, null, true)));
        var k = admin(() -> accidents.link(kind, r.accidentId(), List.of(m.itemId()), r.rowVersion()));
        var t = admin(() -> accidents.notifyCourier(kind, r.accidentId(), at, k.rowVersion()));
        var c = admin(() -> accidents.accepted(kind, r.accidentId(), "CJ-PART", at, t.rowVersion()));
        var q = admin(() -> money.claim(kind, r.accidentId(), 50_000, at, null, c.rowVersion()));
        admin(() -> money.decide(kind, r.accidentId(), "APPROVED_FULL", 50_000, null, at, q.rowVersion()));
        assertThat(refunds(m)).hasSize(2);
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("REJECTED_QTY", 1);
        assertThat(lost.list("START", null, null, null).items()).anySatisfy(x -> { assertThat(l(x.get("CLAIM_ITEM_ID"))).isEqualTo(id); assertThat(l(x.get("MISSING_QTY"))).isOne(); });
        admin(() -> lost.request(id, "세 벌을 넣는 영상", "고객 영상", true, claimVer(m)));
        admin(7, () -> lost.approve(id, "영상으로 확인", claimVer(m)));
        assertThat(refunds(m)).hasSize(3);
        assertThat(refunds(m).stream().mapToLong(x -> x).sum()).isEqualTo(paid(m));
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", 2).containsEntry("APPROVED_QTY", 3).containsEntry("REJECTED_QTY", 0).containsEntry("ITEM_RESULT_CD", "APPROVED");
        assertThat(num("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_KEY_VAL IN (?, ?)", "WITHDRAW_LOST:" + id, "WITHDRAW_LOST:" + id + ":REVIEW")).isEqualTo(2);
        assertThat(refused(() -> admin(() -> lost.request(id, "가".repeat(121), "자료", true, claimVer(m))))).isTrue();
        for (String rule : List.of("LOST_CLAIM_REVIEW", "RETURN_APPROVED_OVER_ARRIVED")) assertThat(dailyChecks.check(rule, 100)).as(rule).isEmpty();
        noThreeWayViolation();
    }

    private static boolean refused(Runnable r) { try { r.run(); return false; } catch (BusinessException e) { return true; } }

    @Test
    @DisplayName("동시성: 심사의 승인과 거절, 승인과 택배사의 인정이 겹쳐도 환불은 한 번이다 (CL-220 A)")
    void lostClaimRace() throws Exception {
        for (int n = 0; n < 3; n++) {
            Made m = oneMissing(true);
            long id = itemOf(m), b = num("SELECT PICKUP_WAYBILL_ID FROM DLV_PICKUP_WAYBILL_ITEM WHERE PICKUP_REQUEST_ITEM_ID = ?", m.itemId());
            inspect(m, 1);
            var kind = com.shop.courier.domain.AccidentKind.PICKUP;
            LocalDateTime at = LocalDateTime.of(2026, 12, 11, 12, 0);
            var r = admin(() -> accidents.register(kind, b, new com.shop.courier.service.AccidentService.Register("PARTIAL_LOSS", "RETURN_INSPECTION", at, null, null, null, null, true)));
            var k = admin(() -> accidents.link(kind, r.accidentId(), List.of(m.itemId()), r.rowVersion()));
            var t = admin(() -> accidents.notifyCourier(kind, r.accidentId(), at, k.rowVersion()));
            String receipt = "CJ-R" + n;
            var c = admin(() -> accidents.accepted(kind, r.accidentId(), receipt, at, t.rowVersion()));
            var q = admin(() -> money.claim(kind, r.accidentId(), 50_000, at, null, c.rowVersion()));
            admin(() -> lost.request(id, "무게가 맞음", "저울 사진", true, claimVer(m)));
            long v = claimVer(m);
            List<String> out = together(List.of(() -> admin(7, () -> lost.approve(id, "승인", v)), () -> admin(1, () -> lost.reject(id, "의견", "거절", v)),
                    () -> money.decide(kind, r.accidentId(), "APPROVED_FULL", 50_000, null, at, q.rowVersion())));
            assertThat(out.get(2)).isEqualTo("OK");
            assertThat(out.subList(0, 2).stream().filter("OK"::equals).count()).isLessThanOrEqualTo(1);
            assertThat(refunds(m)).as(out.toString()).hasSize(2);   // 거절한 뒤라도 택배사가 인정하면 환불한다
            assertThat(claimItem(m)).as(out.toString()).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("REJECTED_QTY", 0);
            assertThat(lost.list("REVIEW", null, null, null).items()).noneSatisfy(x -> assertThat(l(x.get("CLAIM_ITEM_ID"))).isEqualTo(id));
        }
    }

    // ---------------------------------------------------------------- 회사가 먼저 하는 환불 (CL-234 A)

    @Autowired com.shop.pickup.service.LossRefundService lossRefunds;
    @Autowired com.shop.notification.service.NotificationService notificationService;
    @Autowired org.springframework.transaction.PlatformTransactionManager txm;
    @Autowired com.shop.payment.pg.FakePgClient pg;

    /** 시험이 모두 회원 1이라 앞 시험의 분실이 "반복"으로 잡힌다. 두 해 전 일로 옮긴다. 하루 한 번 작업이라 같은 날짜로 여러 번 돌리려고 그 제한도 푼다 */
    private void forgetPriorLosses() {
        jdbc.update("UPDATE CLM_CLAIM_ITEM SET INSPECTED_AT = INSPECTED_AT - INTERVAL 24 MONTH WHERE CONFIRMED_COURIER_LOST_QTY > 0 AND INSPECTED_AT > '2026-01-01'");
        jdbc.update("UPDATE SYS_BATCH_JOB SET ONCE_PER_BASE_DATE_YN = 'N' WHERE JOB_CD = 'CLM_LOSS_REFUND'");
    }
    private void lossRun(int day) {
        clock.set(LocalDateTime.of(2026, 12, day, 9, 40));
        assertThat(lossRefunds.refundLosses().batchRunStatusCd).isEqualTo("SUCCEEDED");
    }
    /** 9일에 가져간 뒤 기록이 멈춘 상자. 14일 월요일에 멈춤으로 올랐으니 환불할 날은 17일 목요일 */
    private Made stuck(int qty) {
        Made m = made(qty);
        String no = book(m, qty).trackingNos().get(0);
        event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        clock.set(LocalDateTime.of(2026, 12, 9, 18, 0));
        track(no);
        jdbc.update("UPDATE DLV_PICKUP_WAYBILL SET PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD = 'TRACKING_STALLED', MANUAL_CHECK_FLAGGED_AT = '2026-12-14 09:00:00', MANUAL_CHECK_RESOLVED_AT = NULL WHERE TRACKING_NO = ?", no);
        return m;
    }
    private String trackingNo(Made m) { return jdbc.queryForObject("SELECT w.TRACKING_NO FROM DLV_PICKUP_WAYBILL w JOIN DLV_PICKUP_WAYBILL_ITEM l ON l.PICKUP_WAYBILL_ID = w.PICKUP_WAYBILL_ID WHERE l.PICKUP_REQUEST_ITEM_ID = ?", String.class, m.itemId()); }
    private long lossSteps(Made m, String reason) { return num("SELECT COUNT(*) FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ITEM_ID = ? AND STATUS_CHANGE_REASON_CD = ?", itemOf(m), reason); }
    private void lossRulesHold() {
        for (String rule : List.of("LOST_CLAIM_REVIEW", "LOST_AUTO_REFUND", "RETURN_APPROVED_OVER_ARRIVED")) assertThat(dailyChecks.check(rule, 100)).as(rule).isEmpty();
        noThreeWayViolation();
    }

    @Test
    @DisplayName("상자째 오지 않고 기록이 멈춤: 3영업일째에 한 번 환불하고 심사한 사람은 비운다. 다시 돌려도, 뒤늦게 상자가 와서 세어도 환불은 늘지 않는다 (CL-234 A)")
    void lossRefundedFirst() {
        forgetPriorLosses();
        Made m = stuck(1);
        lossRun(16);
        assertThat(refunds(m)).isEmpty();
        lossRun(17);
        assertThat(refunds(m)).containsExactly(paid(m));
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("APPROVED_QTY", 1).containsEntry("ITEM_RESULT_CD", "APPROVED").containsEntry("INSPECTED_BY_ADMIN_USER_ID", null);
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
        assertThat(ledgers(m)).isZero();
        lossRun(17);
        lossRun(18);
        String no = trackingNo(m);
        event(no, "ARRIVE", LocalDateTime.of(2026, 12, 21, 10, 0));
        clock.set(LocalDateTime.of(2026, 12, 21, 12, 0));
        track(no);
        count(m, no, 1);
        assertThat(refused(() -> inspect(m, 1))).as("이미 환불한 상품이라 반품 확인을 받지 않는다").isTrue();
        lossRun(22);
        assertThat(refunds(m)).containsExactly(paid(m));
        assertThat(lossSteps(m, "LOST_AUTO_REFUNDED")).isOne();
        assertThat(lost.detail(itemOf(m), ADMIN).actions().get("REQUEST")).isNotNull();
        lossRulesHold();
    }

    @Test
    @DisplayName("두 벌 가운데 한 벌만 옴: 온 상품을 확인하기 전에는 기다리고, 확인한 뒤 나머지를 환불한다. 확인한 사람이 남고 합이 낸 금액과 같다. 뒤에 택배사 책임으로 나눠도 더 환불하지 않는다 (CL-234 A)")
    void lossRefundedForShortage() {
        forgetPriorLosses();
        Made m = made(2);
        String no = book(m, 2).trackingNos().get(0);
        arrived(no);
        count(m, no, 1);   // 11일 금요일에 셌으니 환불할 날은 16일 수요일
        lossRun(16);
        assertThat(refunds(m)).isEmpty();
        clock.set(LocalDateTime.of(2026, 12, 16, 10, 0));
        inspect(m, 1);
        assertThat(refunds(m)).hasSize(1);
        lossRun(16);
        assertThat(refunds(m)).hasSize(2);
        assertThat(refunds(m).stream().mapToLong(x -> x).sum()).isEqualTo(paid(m));
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("INSPECTED_NORMAL_QTY", 1).containsEntry("INSPECTED_BY_ADMIN_USER_ID", ADMIN);
        long b = boxId(no);
        admin(() -> counts.resolve(b, m.itemId(), 1, 0, 0, null, lineVer(b, m.itemId()), ADMIN));
        assertThat(refunds(m)).hasSize(2);
        assertThat(ledgers(m)).isOne();
        lossRulesHold();
    }

    @Test
    @DisplayName("기준 금액을 넘으면 바로 보류하고 고객에게 한 번 알린다. 저절로는 끝내 환불하지 않고, 목표일을 넘기면 담당자와 승인 권한자에게 날마다 한 통씩 알린다. 회수가 끝나지 않아도 심사할 수 있다 (CL-234 A)")
    void lossHeldAndReviewed() {
        forgetPriorLosses();
        Made m = stuck(3);
        long id = itemOf(m);
        lossRun(15);
        assertThat(lossSteps(m, "LOST_REFUND_HELD")).isOne();
        assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_DETAIL_DESC FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ITEM_ID = ? AND STATUS_CHANGE_REASON_CD = 'LOST_REFUND_HELD'", String.class, id)).contains("OVER_AMOUNT", "2026-12-22");
        assertThat(num("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? AND SEND_ATTEMPT_SN = 1", "CLM_LOSS_CHECKING:" + id)).isOne();
        lossRun(18);
        assertThat(num("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? AND SEND_ATTEMPT_SN = 1", "CLM_LOSS_CHECKING:" + id)).isOne();
        lossRun(22);
        long people = java.util.stream.Stream.of("WRITE", "APPROVE").flatMap(a -> notificationService.activeAdminsWithPermission("DLV_SHIPMENT", a).stream()).distinct().count();
        assertThat(people).isPositive();
        lossRun(23);
        lossRun(23);
        assertThat(num("SELECT COUNT(DISTINCT SEND_KEY_VAL) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE 'CLM_DEADLINE_ALERT:LOSS_REVIEW:20261223:%'")).isEqualTo(people);
        assertThat(num("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE 'CLM_DEADLINE_ALERT:LOSS_REVIEW:20261223:%' AND SEND_ATTEMPT_SN = 1")).isEqualTo(people);
        assertThat(refunds(m)).isEmpty();
        admin(() -> lost.request(id, "택배사 기록이 멈춤", "추적 기록", true, claimVer(m)));
        admin(7, () -> lost.approve(id, "가져간 기록이 있음", claimVer(m)));
        assertThat(refunds(m)).containsExactly(paid(m));
        lossRun(24);
        assertThat(refunds(m)).hasSize(1);
        lossRulesHold();
    }

    @Test
    @DisplayName("같은 회원의 두 번째 분실과 담당자가 멈춘 상품은 저절로 환불하지 않는다 (CL-234 A)")
    void lossHeldForRepeatAndByAdmin() {
        forgetPriorLosses();
        Made first = stuck(1);
        lossRun(17);
        assertThat(refunds(first)).hasSize(1);
        Made second = stuck(1);
        lossRun(17);
        assertThat(refunds(second)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_DETAIL_DESC FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ITEM_ID = ? AND STATUS_CHANGE_REASON_CD = 'LOST_REFUND_HELD'", String.class, itemOf(second))).contains("REPEATED");
        forgetPriorLosses();
        Made third = stuck(1);
        admin(() -> lost.hold(itemOf(third), "고객이 상자를 다시 가져갔다고 함", claimVer(third)));
        denied(ADMIN, () -> lost.hold(itemOf(third), "두 번", claimVer(third)));
        lossRun(18);
        assertThat(refunds(third)).isEmpty();
        assertThat(lossSteps(third, "LOST_REFUND_HELD")).isOne();
        lossRulesHold();
    }

    @Test
    @DisplayName("스위치가 꺼져 있으면 저절로 환불하지도 보류하지도 않는다 (CL-234 A)")
    void lossRefundSwitchedOff() {
        forgetPriorLosses();
        Made m = stuck(1);
        clock.set(LocalDateTime.of(2026, 12, 18, 9, 40));
        org.springframework.test.util.ReflectionTestUtils.setField(lossRefunds, "enabled", false);
        try { assertThat(lossRefunds.refundLosses().batchRunStatusCd).isEqualTo("SUCCEEDED"); }
        finally { org.springframework.test.util.ReflectionTestUtils.setField(lossRefunds, "enabled", true); }
        assertThat(refunds(m)).isEmpty();
        assertThat(num("SELECT COUNT(*) FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ITEM_ID = ? AND STATUS_CHANGE_REASON_CD LIKE 'LOST%'", itemOf(m))).isZero();
        lossRun(18);   // 다음 시험에 남기지 않는다
    }

    @Test
    @DisplayName("동시성: 저절로 하는 환불이 담당자의 보류, 상자의 도착과 겹쳐도 환불은 많아야 한 번이고 이력도 하나다 (CL-234 A)")
    void lossRefundRace() throws Exception {
        for (int n = 0; n < 3; n++) {
            forgetPriorLosses();
            Made m = stuck(1);
            String no = trackingNo(m);
            event(no, "ARRIVE", LocalDateTime.of(2026, 12, 17, 9, 0));
            clock.set(LocalDateTime.of(2026, 12, 17, 9, 40));
            long id = itemOf(m), v = claimVer(m), box = boxId(no);
            List<String> out = together(List.of(() -> lossRefunds.refundLosses(), () -> lost.hold(id, "확인이 필요함", v), () -> tracking.refresh(box)));
            assertThat(out.get(0)).isEqualTo("OK");
            assertThat(refunds(m).size()).as(out.toString()).isEqualTo((int) lossSteps(m, "LOST_AUTO_REFUNDED")).isLessThanOrEqualTo(1);
            assertThat(lossSteps(m, "LOST_AUTO_REFUNDED") + lossSteps(m, "LOST_REFUND_HELD")).as(out.toString()).isLessThanOrEqualTo(1);
            lossRulesHold();
        }
    }

    @Test
    @DisplayName("저장하다 서버가 꺼지면 아무것도 남지 않고 다음 실행이 한 번 환불한다. PG가 답하지 않아도 환불 요청은 하나이고 다시 돌려도 늘지 않는다 (CL-234 A)")
    void lossRefundRestartAndPgSilence() {
        forgetPriorLosses();
        Made m = stuck(1);
        clock.set(LocalDateTime.of(2026, 12, 17, 9, 40));
        new org.springframework.transaction.support.TransactionTemplate(txm).executeWithoutResult(t -> {
            ActorContext.runAs(Actor.batch("CLM_LOSS_REFUND"), () -> {
                var c = lost.lockForAuto(itemOf(m));
                lost.autoRefund(c, LocalDate.of(2026, 12, 17));
            });
            assertThat(refunds(m)).hasSize(1);
            t.setRollbackOnly();   // 커밋하기 전에 꺼짐
        });
        assertThat(refunds(m)).isEmpty();
        assertThat(lossSteps(m, "LOST_AUTO_REFUNDED")).isZero();
        String cancelNo = jdbc.queryForObject("SELECT p.PAYMENT_NO FROM PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID = p.ORDER_ID WHERE o.ORDER_NO = ?", String.class, m.orderNo()) + "-C001";
        pg.prepareCancel(cancelNo, r -> { throw new com.shop.payment.pg.PgUnknownResultException("read timeout"); });
        lossRun(17);
        assertThat(refunds(m)).containsExactly(paid(m));
        lossRun(17);
        lossRun(18);
        assertThat(refunds(m)).hasSize(1);
        assertThat(pg.cancelCalls(cancelNo)).as("답을 잃은 취소를 이 작업이 다시 보내지 않는다. 결과 조회가 맡는다").isEqualTo(1);
        lossRulesHold();
    }

    // ---------------------------------------------------------------- 회수 기한 (CL-216 A)

    @Autowired com.shop.pickup.service.PickupExpiryService expiry;
    @Autowired com.shop.admin.query.AdminQueryMapper adminItems;

    private long notices(Made m, String type) { return num("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ? AND SEND_ATTEMPT_SN = 1", type + ":" + claim(m).get("CLAIM_ID")); }
    private void expiryAt(int day, int hour) {
        clock.set(LocalDateTime.of(2026, 12, day, hour, 20));
        assertThat(expiry.withdrawExpired().batchRunStatusCd).isEqualTo("SUCCEEDED");
    }
    /** 기사가 갔다가 못 가져온다 */
    private String failed(Made m, String reason) {
        String no = book(m, 1).trackingNos().get(0);
        clock.set(LocalDateTime.of(2026, 12, 9, 20, 0));
        LocalDateTime at = LocalDateTime.of(2026, 12, 9, 18, 0);
        courier.addEvent(no, new ReturnCourierClient.Event("PICKUP_FAIL", "PICKUP_FAIL", at, null, "F-" + no, "강남", reason, null));
        track(no);
        return no;
    }
    private void noticeArrives(Made m) {
        NotificationTestSupport.deliver(sender, jdbc, cipher, num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo()), "CLM_PICKUP_EXPIRY_NOTICE:" + claim(m).get("CLAIM_ID"));
    }

    @Test
    @DisplayName("회수 기한: 고객이 집에 없어 못 가져갔으면 3일 전에 한 번 알리고, 기한이 지나면 신청과 회수를 함께 끝내고 결과를 알린다. 다시 돌려도 그대로다 (CL-216 A)")
    void expiredByCustomer() {
        Made m = made(1);
        LocalDateTime due = (LocalDateTime) claim(m).get("PICKUP_DUE_AT");
        assertThat(due).isEqualTo(LocalDateTime.of(2026, 12, 21, 23, 59, 59));   // 12월 7일에 승인
        failed(m, "CUSTOMER_ABSENT");
        expiryAt(17, 9);
        assertThat(notices(m, "CLM_PICKUP_EXPIRY_NOTICE")).isZero();
        expiryAt(18, 9);
        expiryAt(18, 10);
        assertThat(notices(m, "CLM_PICKUP_EXPIRY_NOTICE")).isOne();
        noticeArrives(m);
        expiryAt(21, 23);
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "APPROVED");
        expiryAt(22, 0);
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "WITHDRAWN").containsEntry("WITHDRAWAL_REASON_CD", "PICKUP_DEADLINE_EXPIRED").containsEntry("WITHDRAWAL_ACTOR_TYPE_CD", "BATCH");
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED").containsEntry("PICKUP_REQUEST_CANCEL_REASON_CD", "CLAIM_WITHDRAWN");
        assertThat(notices(m, "CLM_WITHDRAWN")).isOne();
        long hist = num("SELECT COUNT(*) FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ID = ? AND STATUS_CHANGE_REASON_CD = 'AUTO_WITHDRAWN'", claim(m).get("CLAIM_ID"));
        expiryAt(22, 1);
        assertThat(num("SELECT COUNT(*) FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ID = ? AND STATUS_CHANGE_REASON_CD = 'AUTO_WITHDRAWN'", claim(m).get("CLAIM_ID"))).isEqualTo(hist).isOne();
        assertThat(num("SELECT COUNT(*) FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo())).isZero();
    }

    @Test
    @DisplayName("회수 기한: 기사가 오지 않았거나, 한 번도 접수하지 않았거나, 안내가 닿지 않았으면 끝내지 않고 확인 목록에 한 번만 올린다. 고객이 직접 보내면 기한이 없다")
    void expiredButCheck() {
        Made missed = made(1), never = made(1), unreached = made(1), self = made(1);
        failed(missed, "COURIER_MISSED");
        failed(unreached, "CUSTOMER_ABSENT");
        admin(() -> requests.cancel(self.requestId(), "CUSTOMER_SEND", "직접 부친다고 함", ver(request(self))));
        assertThat(claim(self).get("PICKUP_DUE_AT")).isNull();
        expiryAt(18, 9);
        assertThat(notices(missed, "CLM_PICKUP_EXPIRY_NOTICE")).isZero();
        assertThat(notices(unreached, "CLM_PICKUP_EXPIRY_NOTICE")).isOne();
        jdbc.update("UPDATE SYS_NOTIFICATION_SEND SET NOTIFICATION_SEND_STATUS_CD = 'CANCELED', RESULT_CONFIRMED_AT = ?, RETAIN_UNTIL_AT = ? WHERE SEND_KEY_VAL = ?",
                LocalDateTime.of(2026, 12, 18, 10, 0), LocalDateTime.of(2027, 12, 18, 10, 0), "CLM_PICKUP_EXPIRY_NOTICE:" + claim(unreached).get("CLAIM_ID"));
        expiryAt(22, 0);
        for (Made m : List.of(missed, never, unreached)) {
            assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "APPROVED");
            assertThat(request(m).get("PICKUP_MANUAL_CHECK_REASON_CD")).isNotNull();
            assertThat(request(m).get("MANUAL_CHECK_RESOLVED_AT")).isNull();
        }
        jdbc.update("UPDATE DLV_PICKUP_REQUEST SET MANUAL_CHECK_RESOLVED_AT = ? WHERE PICKUP_REQUEST_ID = ?", LocalDateTime.of(2026, 12, 22, 9, 0), missed.requestId());
        expiryAt(22, 10);
        assertThat(request(missed).get("MANUAL_CHECK_RESOLVED_AT")).as("담당자가 끝낸 것을 다시 올리지 않음").isNotNull();
        assertThat(claim(self)).containsEntry("CLAIM_STATUS_CD", "APPROVED");
    }

    @Test
    @DisplayName("동시성: 자동 철회와 뒤늦은 집화가 겹치면 회수가 이어지거나, 철회되고 그 박스가 확인으로 올라가거나 둘 중 하나다")
    void expiryWhilePickedUp() throws Exception {
        for (int n = 0; n < 5; n++) {
            Made m = made(1);
            String no = failed(m, "CUSTOMER_ABSENT");
            expiryAt(18, 9);
            noticeArrives(m);
            clock.set(LocalDateTime.of(2026, 12, 22, 0, 20));
            event(no, "PICKUP", LocalDateTime.of(2026, 12, 21, 23, 0));
            long b = boxId(no);
            assertThat(together(List.of(() -> expiry.withdrawExpired(), () -> tracking.refresh(b)))).containsOnly("OK");
            if ("WITHDRAWN".equals(claim(m).get("CLAIM_STATUS_CD"))) {
                assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "CANCELED");
                assertThat(box(b).get("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD")).isNotNull();
            } else {
                assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "APPROVED");
                assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_BOOKED");
                assertThat(notices(m, "CLM_WITHDRAWN")).isZero();
            }
        }
    }

    @Test
    @DisplayName("동시성: 회수 취소와 집화가 겹치면 취소되거나 회수가 이어지거나 둘 중 하나이고, 가져간 박스가 취소로 숨지 않는다")
    void cancelWhilePickedUp() throws Exception {
        for (int n = 0; n < 5; n++) {
            Made m = made(1);
            String no = book(m, 1).trackingNos().get(0);
            clock.set(LocalDateTime.of(2026, 12, 9, 15, 0));
            event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
            long v = ver(request(m)), b = boxId(no);
            List<String> r = together(List.of(() -> requests.cancel(m.requestId(), "OTHER", "철회", v), () -> tracking.refresh(b)));
            assertThat(r.get(1)).isEqualTo("OK");
            Object state = request(m).get("PICKUP_REQUEST_STATUS_CD");
            if (r.get(0).equals("OK")) {
                assertThat(state).isEqualTo("CANCELED");
                track(no);
                assertThat(box(b).get("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD")).isEqualTo("OTHER");
            } else {
                assertThat(state).isEqualTo("PICKUP_BOOKED");
                assertThat(box(b)).containsEntry("PICKUP_WAYBILL_STATUS_CD", "PICKED_UP");
            }
        }
    }

    @Test
    @DisplayName("동시성: 접수 결과를 두 번 함께 확인해도 박스는 한 번만 만들어진다")
    void resultCheckedTwice() throws Exception {
        for (int n = 0; n < 5; n++) {
            Made m = made(1);
            courier.prepare("BOOK:PICKUP:" + m.requestId() + ":1", Trouble.LOST_RESPONSE);
            long p = book(m, 1).pickupId();
            assertThat(together(List.of(() -> bookings.checkResult(p, null), () -> bookings.checkResult(p, null)))).contains("OK");
            assertThat(num("SELECT COUNT(*) FROM DLV_PICKUP_WAYBILL WHERE PICKUP_ID = ?", p)).isEqualTo(1);
            assertThat(item(m)).containsEntry("BOOKED_QTY", 1);
        }
    }

    @Autowired com.shop.pickup.service.PickupRetention retention;
    @Autowired org.springframework.transaction.PlatformTransactionManager tm;

    /** 주문이 끝날 때 OrderRecords가 부를 것과 같게: 주문을 잠근 트랜잭션에서 */
    private void orderClosed(Made m, java.time.LocalDate base) {
        long orderId = num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo());
        admin(() -> new org.springframework.transaction.support.TransactionTemplate(tm).execute(t -> {
            jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", orderId);
            jdbc.queryForList("SELECT STOCK_ID FROM INV_STOCK WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1 FOR UPDATE");   // 반품 확인은 재고를 먼저 잠근 뒤 여기로 온다 (3번의 지적)
            retention.apply(orderId, null, base, base.plusYears(5));
            return true;
        }));
    }

    @Test
    @DisplayName("두 주문을 묶은 접수의 개인정보 보유 날짜: 한 주문만 끝나면 비어 있고, 둘 다 끝나면 늦은 날. 동시에 끝나도 같다")
    void retentionOfMergedPickup() throws Exception {
        for (boolean together : new boolean[]{false, true}) {
            Made a = made(1), b = made(1);
            sameGroup(a, b);
            Booking k = admin(() -> bookings.book(List.of(a.requestId(), b.requestId()), List.of(new Box("MEDIUM", List.of(new BoxLine(a.itemId(), 1), new BoxLine(b.itemId(), 1))))));
            java.time.LocalDate early = java.time.LocalDate.of(2026, 12, 12), late = java.time.LocalDate.of(2026, 12, 15);
            if (together) {
                ExecutorService pool = Executors.newFixedThreadPool(2);
                try {
                    Future<?> x = pool.submit(() -> orderClosed(a, late)), y = pool.submit(() -> orderClosed(b, early));
                    x.get();
                    y.get();
                } finally {
                    pool.shutdownNow();
                }
            } else {
                orderClosed(a, late);
                assertThat(pickup(k.pickupId())).containsEntry("PII_RETENTION_END_DT", null);
                orderClosed(b, early);
            }
            assertThat(pickup(k.pickupId())).containsEntry("PII_RETENTION_BASE_DT", java.sql.Date.valueOf(late)).containsEntry("PII_RETENTION_END_DT", java.sql.Date.valueOf(late.plusYears(5)));
            assertThat(request(b)).containsEntry("PII_RETENTION_END_DT", java.sql.Date.valueOf(early.plusYears(5)));
        }
    }

    @Autowired com.shop.courier.service.AccidentQueryService accidentQueries;

    @Test
    @DisplayName("회수 박스의 일부 분실 사고: 부족을 택배사 분실로 확정한 상품만 잇고, 이은 뒤에는 센 수량을 고치지 못한다. 창고 도착일부터 기한을 센다")
    void pickupPartialLossAccident() {
        var kind = com.shop.courier.domain.AccidentKind.PICKUP;
        Made m = made(3);
        String no = book(m, 3).trackingNos().get(0);
        arrived(no);
        count(m, no, 2);
        long box = boxId(no);
        var r = admin(() -> accidents.register(kind, box, new com.shop.courier.service.AccidentService.Register("PARTIAL_LOSS", "RETURN_INSPECTION", clock.at.get().atZone(KST).toLocalDateTime(), null, null, null, null, false)));
        fails(ErrorCode.ACCIDENT_STATE_CONFLICT, () -> accidents.link(kind, r.accidentId(), List.of(m.itemId()), 0));   // 원인을 나누기 전
        admin(() -> counts.resolve(box, m.itemId(), 1, 0, 0, null, lineVer(box, m.itemId()), ADMIN));
        var l = admin(() -> accidents.link(kind, r.accidentId(), List.of(m.itemId()), 0));
        var d = accidentQueries.detail(kind, r.accidentId());
        assertThat(d.lines()).singleElement().satisfies(x -> {
            assertThat(x.orderNo).isEqualTo(m.orderNo());
            assertThat(x.itemNm).isNotNull();
            assertThat(x.lostQty).isEqualTo(1);
            assertThat(x.lossAccidentId).isEqualTo(r.accidentId());
        });
        assertThat(d.accident().deadlineBaseDt).isEqualTo(java.time.LocalDate.of(2026, 12, 11));
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> counts.correct(box, m.itemId(), 3, "다시 셈", lineVer(box, m.itemId()), ADMIN));
        LocalDateTime now = clock.at.get().atZone(KST).toLocalDateTime();
        var n = admin(() -> accidents.notifyCourier(kind, r.accidentId(), now, l.rowVersion()));
        var a = admin(() -> accidents.accepted(kind, r.accidentId(), "CJ-P-1", now, n.rowVersion()));
        assertThat(admin(() -> money.claim(kind, r.accidentId(), 50_000, now, null, a.rowVersion())).statusCd()).isEqualTo("COMPENSATION_CLAIMED");
    }

    @Autowired com.shop.pickup.service.PickupFreightService freight;

    @Test
    @DisplayName("무게를 재면 회수 단가를 복사한다. 단순 변심이면 고객 부담이고, 맞는 단가가 없으면 비운다. 신고 가액은 상품 값이 기준을 넘을 때만")
    void weightAndFreight() {
        Made m = made(3);
        Booking b = admin(() -> bookings.book(List.of(m.requestId()), List.of(new Box("SMALL", List.of(new BoxLine(m.itemId(), 1))), new Box("MEDIUM", List.of(new BoxLine(m.itemId(), 2))))));
        String small = b.trackingNos().get(0), medium = b.trackingNos().get(1);
        long unit = num("SELECT FLOOR(oi.ITEM_PAYMENT_AMT / oi.ORDER_QTY) FROM ORD_ORDER_ITEM oi JOIN ORD_ORDER o ON o.ORDER_ID = oi.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
        assertThat(box(boxId(small)).get("DECLARED_VALUE_AMT")).as("한 벌 값 " + unit).isEqualTo(unit > 500_000 ? java.math.BigDecimal.valueOf(unit) : null);
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> freight.measure(boxId(small), 700, ver(box(boxId(small)))));
        arrived(small);
        arrived(medium);
        admin(() -> freight.measure(boxId(small), 700, ver(box(boxId(small)))));
        assertThat(box(boxId(small))).containsEntry("WEIGHT_GRAM_VAL", 700).containsEntry("COURIER_RATE_ID", 4L).containsEntry("BASE_FREIGHT_AMT", java.math.BigDecimal.valueOf(3000)).containsEntry("FREIGHT_BEARER_CD", "CUSTOMER");
        assertThat(num("SELECT COUNT(*) FROM DLV_COURIER_RATE WHERE COURIER_RATE_ID = 4 AND FIRST_APPLIED_AT IS NOT NULL")).isEqualTo(1);
        admin(() -> freight.measure(boxId(small), 6000, ver(box(boxId(small)))));   // 5kg을 넘는 단가가 없다
        assertThat(box(boxId(small))).containsEntry("COURIER_RATE_ID", null).containsEntry("FREIGHT_BEARER_CD", null);
        admin(() -> freight.measure(boxId(medium), 900, ver(box(boxId(medium)))));
        assertThat(box(boxId(medium))).containsEntry("COURIER_RATE_ID", null);
    }

    @Autowired com.shop.pickup.service.PickupManualCheckService checks;

    @Test
    @DisplayName("예외 처리 완료: 화면에서 본 사유와 다르거나 이미 끝났으면 거절하고, 상태는 바뀌지 않는다. 가림 해제는 고른 항목만 준다")
    void resolveCheckAndUnmask() {
        Made m = made(1);
        String no = book(m, 1).trackingNos().get(0);
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> checks.resolveWaybill(boxId(no), "OTHER", ver(box(boxId(no)))));
        event(no, "NO_SUCH_CODE", LocalDateTime.of(2026, 12, 8, 12, 0));
        clock.set(LocalDateTime.of(2026, 12, 8, 15, 0));
        track(no);
        assertThat(box(boxId(no))).containsEntry("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD", "COURIER_CODE_UNMAPPED");
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> checks.resolveWaybill(boxId(no), "OTHER", ver(box(boxId(no)))));
        Object before = box(boxId(no)).get("PICKUP_WAYBILL_STATUS_CD");
        admin(() -> checks.resolveWaybill(boxId(no), "COURIER_CODE_UNMAPPED", ver(box(boxId(no)))));
        assertThat(box(boxId(no)).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        assertThat(box(boxId(no))).containsEntry("PICKUP_WAYBILL_STATUS_CD", before);
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> checks.resolveRequest(m.requestId(), "OTHER", ver(request(m))));

        Map<String, Object> contact = queries.unmask(m.requestId(), List.of("SENDER_CONTACT")).body();
        assertThat(contact).containsEntry("SENDER_NM", "김주문").containsEntry("SENDER_MOBILE_PHONE_NUMBER", "01012345678").doesNotContainKeys("ROAD_ADDR", "PICKUP_REQUEST_NOTE");
        assertThat(queries.unmask(m.requestId(), List.of("PICKUP_REQUEST_NOTE")).body()).containsEntry("PICKUP_REQUEST_NOTE", "경비실에 맡겨 주세요");
        fails(ErrorCode.PICKUP_INPUT_INVALID, () -> queries.unmask(m.requestId(), List.of("EMAIL")));
    }

    @Autowired com.shop.order.service.ConsumerWithdrawalReturnService returns;

    @Test
    @DisplayName("반품 확인은 창고에서 센 수량까지만 받는다: 두 벌 신청, 한 벌 도착이면 두 벌은 거절하고 한 벌만 재고와 환불에 들어간다 (D23-16)")
    void returnUpToCounted() {
        Made m = made(2);
        long item = num("SELECT oi.ORDER_ITEM_ID FROM ORD_ORDER_ITEM oi JOIN ORD_ORDER o ON o.ORDER_ID = oi.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
        String no = book(m, 2).trackingNos().get(0);
        arrived(no);
        fails(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, () -> confirmReturn(item, 1));   // 아직 세지 않음
        count(m, no, 1);
        long stock = num("SELECT NORMAL_QTY FROM INV_STOCK WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1");
        fails(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, () -> confirmReturn(item, 2));
        assertThat(num("SELECT NORMAL_QTY FROM INV_STOCK WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1")).isEqualTo(stock);
        assertThat(confirmReturn(item, 1).returnedQty()).isEqualTo(1);
        assertThat(num("SELECT NORMAL_QTY FROM INV_STOCK WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1")).isEqualTo(stock + 1);
        fails(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, () -> confirmReturn(item, 1));
        fails(ErrorCode.PICKUP_STATE_CONFLICT, () -> counts.correct(boxId(no), m.itemId(), 0, "다시 셈", lineVer(boxId(no), m.itemId()), ADMIN));   // 확인한 뒤에는 센 수량을 고치지 못한다
    }

    @Test
    @DisplayName("회수가 진행 중이어도 고객이 직접 부친 상품은 먼저 확인할 수 있다. 회수로 오고 있는 수량까지 확인하지는 못한다")
    void sentByCustomerWhilePickup() {
        Made m = made(3, 1);
        long item = num("SELECT oi.ORDER_ITEM_ID FROM ORD_ORDER_ITEM oi JOIN ORD_ORDER o ON o.ORDER_ID = oi.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
        String no = book(m, 1).trackingNos().get(0);
        clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));   // 직접 부친 상품이 온 날
        fails(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, () -> confirmReturn(item, 1, null));    // 어느 쪽인지 고르지 않았다
        fails(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, () -> confirmReturn(item, 1));          // 회수로 온 것이라면 아직 세지 않았다
        fails(ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED, () -> confirmReturn(item, 3, true));    // 3벌 가운데 1벌은 회수로 온다
        assertThat(adminItems.findOrderItems(num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo())).getFirst())
                .containsEntry("RETURN_PICKUP_YN", "Y").satisfies(x -> { assertThat(l(x.get("RETURN_PICKUP_CONFIRMABLE_QTY"))).isZero(); assertThat(l(x.get("RETURN_PICKUP_OPEN_QTY"))).isOne(); });   // 화면은 이 값으로 고르는 칸을 보인다
        assertThat(confirmReturn(item, 1, true).returnedQty()).isEqualTo(1);
        assertThat(num("SELECT ci.APPROVED_QTY FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE c.CLAIM_NO = ?", m.claimNo())).isZero();   // 회수 중인 신청은 그대로
        arrived(no);
        count(m, no, 1);
        assertThat(confirmReturn(item, 1).returnedQty()).isEqualTo(2);
        assertThat(num("SELECT ci.APPROVED_QTY FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE c.CLAIM_NO = ?", m.claimNo())).isEqualTo(1);
    }

    @Test
    @DisplayName("불량으로 신청한 1벌은 회수 중이고 1벌은 단순 변심으로 직접 부쳤다: 직접 부친 것에는 불량의 배송비 규칙을 쓰지 않아 면제했던 배송비를 뺀다. 불량 1벌은 빼지 않고, 처음 낸 배송비도 돌려주지 않는다 (STB-73)")
    void sellerFaultStaysWithItsBox() {
        Made m = made(2, 1);
        long order = num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo()), item = num("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", order);
        jdbc.update("UPDATE CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID SET ci.CUSTOMER_REASON_CD = 'DEFECTIVE' WHERE c.CLAIM_NO = ?", m.claimNo());
        jdbc.update("UPDATE ORD_ORDER SET DELIVERY_FEE_DISCOUNT_REASON_CD = 'FREE_THRESHOLD', FREE_DELIVERY_THRESHOLD_AMT = PRODUCT_TOTAL_AMT - GRADE_DISCOUNT_AMT WHERE ORDER_ID = ?", order);
        String no = book(m, 1).trackingNos().get(0);
        clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
        var direct = confirmReturn(item, 1, true);
        assertThat(direct.waivedDeliveryFeeDeductedAmt()).isEqualTo(3000);
        assertThat(direct.deliveryFeeRefundedAmt()).isZero();
        arrived(no);
        count(m, no, 1);
        var defect = confirmReturn(item, 1);
        assertThat(defect.waivedDeliveryFeeDeductedAmt()).isZero();
        assertThat(defect.deliveryFeeRefundedAmt()).isZero();
        assertThat(defect.orderItemStatusCd()).isEqualTo("RETURNED");
    }

    private com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult confirmReturn(long orderItemId, int qty) { return confirmReturn(orderItemId, qty, false); }

    private com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult confirmReturn(long orderItemId, int qty, Boolean sentByCustomer) { return confirmReturn(orderItemId, qty, sentByCustomer, null); }

    private com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult confirmReturn(long orderItemId, int qty, Boolean sentByCustomer, Integer lostSeen) {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 12, 0);
        return admin(() -> returns.confirm(orderItemId, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(qty, qty, 0, "PHONE", at,
                java.time.LocalDate.of(2026, 12, 11), null, num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItemId), null, null, sentByCustomer, lostSeen, null)));
    }
}
