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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 23번의 독립 시험 (실제 MySQL): 회수의 서로 다른 처리가 겹칠 때. 준비 부분은 16번의 PickupFlowTest를 그대로 옮겼고, 겹침과 기대값은 23번이 정했다.
 * 교착은 잡지 않으므로 나면 시험이 실패한다. 시험마다 끝에 모든 회수의 합계와 이력도 다시 본다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PickupRaceTest.Clocks.class})
class PickupRaceTest {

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
        MovableClock raceClock() {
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

    static final int TIMES = 24;
    private int round;
    private final Map<String, Integer> seen = new TreeMap<>();

    private List<String> race(Callable<?>... jobs) throws Exception {
        // 시작을 0~24ms씩 어긋나게 해 어느 쪽이 먼저인 경우도 나오게 한다
        int gap = (round++ % 12) * 4 - 20;
        List<Callable<?>> late = new ArrayList<>();
        for (int i = 0; i < jobs.length; i++) {
            Callable<?> j = jobs[i];
            int wait = i == 0 ? Math.max(gap, 0) : Math.max(-gap, 0);
            late.add(() -> { Thread.sleep(wait); return j.call(); });
        }
        List<String> r = together(late);
        seen.merge(String.join(" / ", r), 1, Integer::sum);
        return r;
    }

    @AfterEach
    void show(org.junit.jupiter.api.TestInfo t) { System.out.println(t.getDisplayName() + "\n   나온 결과 " + seen); }

    private static long ok(List<String> r) { return r.stream().filter("OK"::equals).count(); }

    private Made[] pair() {
        Made a = made(1), b = made(1);
        sameGroup(a, b);
        return new Made[]{a, b};
    }

    private Callable<?> bookAll(Made... ms) {
        return () -> bookings.book(java.util.Arrays.stream(ms).map(Made::requestId).toList(), List.of(new Box("MEDIUM", java.util.Arrays.stream(ms).map(m -> new BoxLine(m.itemId(), 1)).toList())));
    }

    @Test
    @DisplayName("접수 취소 ∥ 도착 입력: 하나만 된다. 도착한 박스가 취소로 바뀌지 않는다")
    void cancelBookingAndArrive() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(1);
            Booking b = book(m, 1);
            long box = boxId(b.trackingNos().get(0)), v = ver(box(box));
            clock.set(LocalDateTime.of(2026, 12, 10, 12, 0));
            List<String> r = race(() -> bookings.cancelBooking(b.pickupId(), "주소가 바뀜"), () -> counts.arrive(box, LocalDateTime.of(2026, 12, 10, 10, 0), "창고에서 봄", v, ADMIN));
            assertThat(ok(r)).as(r.toString()).isEqualTo(1);
            boolean canceled = r.get(0).equals("OK");
            assertThat(box(box)).containsEntry("PICKUP_WAYBILL_STATUS_CD", canceled ? "INVOICE_CANCELED" : "DELIVERED");
            assertThat(pickup(b.pickupId()).get("PICKUP_STATUS_CD").equals("CANCELED")).isEqualTo(canceled);
            assertThat(item(m)).containsEntry("BOOKED_QTY", canceled ? 0 : 1);
        }
    }

    @Test
    @DisplayName("회수지 변경 ∥ 접수: 둘 다 되었으면 접수에 새 주소가 있다. 옛 주소로 기사가 가지 않는다")
    void senderAndBook() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(1);
            long v = ver(request(m));
            Sender s = new Sender("이새로", "010-2222-3333", "06236", "서울특별시 강남구 새주소로 " + (n + 1), null, null, "202호", "DOOR", null);
            List<String> r = race(() -> requests.changeSender(m.requestId(), s, v), bookAll(m));
            assertThat(r.get(1)).isEqualTo("OK");
            Map<String, Object> p = pickup(((Number) request(m).get("CURRENT_PICKUP_ID")).longValue());
            assertThat(p.get("ROAD_ADDR")).as(r.toString()).isEqualTo(request(m).get("ROAD_ADDR"));
            assertThat(p.get("SENDER_NM")).isEqualTo(request(m).get("SENDER_NM"));
            assertThat(s.roadAddress().equals(p.get("ROAD_ADDR"))).isEqualTo(r.get(0).equals("OK"));
        }
    }

    @Test
    @DisplayName("센 수량 정정 ∥ 부족한 까닭 나누기: 하나만 된다. 부족이 없어졌는데 까닭이 남지 않는다")
    void correctAndResolve() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(2);
            String no = book(m, 2).trackingNos().get(0);
            arrived(no);
            count(m, no, 1);
            long box = boxId(no), v = lineVer(box, m.itemId());
            List<String> r = race(() -> counts.correct(box, m.itemId(), 2, "다시 셈", v, ADMIN), () -> counts.resolve(box, m.itemId(), 0, 1, 0, null, v, ADMIN));
            assertThat(ok(r)).as(r.toString()).isEqualTo(1);
            assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
            assertThat(item(m)).containsEntry("ARRIVED_QTY", r.get(0).equals("OK") ? 2 : 1).containsEntry("NOT_ARRIVED_QTY", r.get(0).equals("OK") ? 0 : 1);
        }
    }

    @Test
    @DisplayName("합친 접수 ∥ 그중 하나의 접수, 합친 접수끼리 거꾸로: 하나만 되고 교착이 없고 택배사에 한 번만 간다")
    void mergedAndSingle() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made[] p = pair();
            List<String> r = n % 2 == 0 ? race(bookAll(p[0], p[1]), bookAll(p[1])) : race(bookAll(p[0], p[1]), bookAll(p[1], p[0]));
            assertThat(ok(r)).as(r.toString()).isEqualTo(1);
            assertThat(courier.bookings("PICKUP:" + p[0].requestId() + ":") + courier.bookings("PICKUP:" + p[1].requestId() + ":")).isEqualTo(1);
            assertThat(item(p[1])).containsEntry("BOOKED_QTY", 1);
        }
    }

    @Test
    @DisplayName("기사가 가져감 ∥ 요청 취소: 취소가 먼저면 오는 상품을 사람이 보게 되고, 가져간 것이 먼저면 취소를 거절한다")
    void pickedUpAndCancel() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(1);
            String no = book(m, 1).trackingNos().get(0);
            long box = boxId(no), v = ver(request(m));
            clock.set(LocalDateTime.of(2026, 12, 9, 15, 0));
            event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
            List<String> r = race(() -> tracking.refresh(box), () -> requests.cancel(m.requestId(), "고객이 마음을 바꿈", v));
            assertThat(r.get(0)).as("택배사 기록은 언제나 저장됨").isEqualTo("OK");
            assertThat(num("SELECT COUNT(*) FROM DLV_PICKUP_TRACKING_EVENT WHERE PICKUP_WAYBILL_ID = ?", box)).isEqualTo(1);
            boolean canceled = request(m).get("PICKUP_REQUEST_STATUS_CD").equals("CANCELED");
            assertThat(canceled).as(r.toString()).isEqualTo(r.get(1).equals("OK"));
            if (canceled) assertThat(box(box).get("PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD")).as("취소한 회수의 상품이 오고 있음 " + r).isNotNull();
            else assertThat(box(box)).containsEntry("PICKUP_WAYBILL_STATUS_CD", "PICKED_UP");
        }
    }

    @Test
    @DisplayName("같은 택배사 기록을 셋이 함께 읽음: 기록은 한 번만 저장되고 상태도 한 번만 바뀐다")
    void sameEventsRead() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(1);
            String no = book(m, 1).trackingNos().get(0);
            long box = boxId(no);
            clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
            event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
            event(no, "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
            assertThat(race(() -> tracking.refresh(box), () -> tracking.refresh(box), () -> tracking.refresh(box))).containsOnly("OK");
            assertThat(num("SELECT COUNT(*) FROM DLV_PICKUP_TRACKING_EVENT WHERE PICKUP_WAYBILL_ID = ?", box)).isEqualTo(2);
            assertThat(box(box)).containsEntry("PICKUP_WAYBILL_STATUS_CD", "DELIVERED");
        }
    }

    @Test
    @DisplayName("같은 반품의 회수 요청을 둘이 함께 만듦: 요청은 하나, 오류는 500이 아니다")
    void sameClaimTwice() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(1);
            String claim = m.claimNo();
            // 준비가 만든 요청을 지워, 아직 회수 요청이 없는 반품으로 되돌린다
            jdbc.update("DELETE FROM DLV_PICKUP_STATUS_HIST WHERE PICKUP_REQUEST_ID = ?", m.requestId());
            jdbc.update("DELETE FROM DLV_PICKUP_REQUEST_ITEM WHERE PICKUP_REQUEST_ID = ?", m.requestId());
            jdbc.update("DELETE FROM DLV_PICKUP_REQUEST WHERE PICKUP_REQUEST_ID = ?", m.requestId());
            List<String> r = race(() -> requests.create(claim, null, null), () -> requests.create(claim, null, null));
            assertThat(ok(r)).as(r.toString()).isEqualTo(1);
            assertThat(num("SELECT COUNT(*) FROM DLV_PICKUP_REQUEST r JOIN CLM_CLAIM c ON c.CLAIM_ID = r.CLAIM_ID WHERE c.CLAIM_NO = ? AND r.PICKUP_REQUEST_STATUS_CD <> 'CANCELED'", claim)).isEqualTo(ok(r));
        }
    }

    // ---------------------------------------------------------------- 한 박스의 두 반품 (DC-271 A)

    @Test
    @DisplayName("한 박스의 두 반품을 함께 취소: 거절된 쪽을 다시 하면 둘 다 취소되고, 아무도 취소하지 않은 송장이 남지 않는다")
    void bothOfMergedCanceled() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made[] p = pair();
            Booking b = (Booking) admin(bookAll(p));
            String no = b.trackingNos().get(0);
            long v0 = ver(request(p[0])), v1 = ver(request(p[1]));
            List<String> r = race(() -> requests.cancel(p[0].requestId(), "철회", v0), () -> requests.cancel(p[1].requestId(), "철회", v1));
            assertThat(ok(r)).as(r.toString()).isGreaterThanOrEqualTo(1);
            for (Made m : p) if (!request(m).get("PICKUP_REQUEST_STATUS_CD").equals("CANCELED")) admin(() -> requests.cancel(m.requestId(), "다시", ver(request(m))));
            assertThat(box(boxId(no))).as(r.toString()).containsEntry("PICKUP_WAYBILL_STATUS_CD", "INVOICE_CANCELED");
            assertThat(courier.isCanceled(no)).as("기사가 헛걸음한다 " + r).isTrue();
            assertThat(pickup(b.pickupId())).containsEntry("PICKUP_STATUS_CD", "CANCELED");
        }
    }

    @Test
    @DisplayName("한 박스의 두 반품 중 하나 취소 ∥ 기사가 가져감: 남은 반품은 끝까지 가고, 철회한 상품은 반품으로 세지 않는다")
    void oneOfMergedCanceledAndPickedUp() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made[] p = pair();
            Booking b = (Booking) admin(bookAll(p));
            String no = b.trackingNos().get(0);
            long box = boxId(no), v = ver(request(p[0]));
            clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
            event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
            List<String> r = race(() -> tracking.refresh(box), () -> requests.cancel(p[0].requestId(), "철회", v));
            assertThat(r.get(0)).isEqualTo("OK");
            boolean canceled = r.get(1).equals("OK");
            assertThat(request(p[0]).get("PICKUP_REQUEST_STATUS_CD").equals("CANCELED")).as(r.toString()).isEqualTo(canceled);
            assertThat(courier.isCanceled(no)).as("남은 반품의 송장이 취소됨 " + r).isFalse();
            event(no, "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
            track(no);
            admin(() -> counts.count(box, "MANUAL_COUNT", List.of(new CountLine(p[0].itemId(), 1, 0), new CountLine(p[1].itemId(), 1, 0)), ver(box(box)), ADMIN));
            assertThat(request(p[1])).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
            assertThat(item(p[0])).as(r.toString()).containsEntry("ARRIVED_QTY", canceled ? 0 : 1).containsEntry("EXCESS_ARRIVED_QTY", canceled ? 1 : 0);
            if (canceled) assertThat(request(p[0]).get("PICKUP_MANUAL_CHECK_REASON_CD")).as("철회한 상품이 왔는데 아무도 모름").isNotNull();
        }
    }

    // ---------------------------------------------------------------- 반품 확인과 센 수량 (D23-16)

    @Autowired com.shop.order.service.ConsumerWithdrawalReturnService returns;

    private Object confirmReturn(long orderItem, int qty, long ver) {
        return returns.confirm(orderItem, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(qty, qty, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0), LocalDate.of(2026, 12, 11), null, ver, false));
    }

    @Test
    @DisplayName("센 수량을 2에서 1로 정정 ∥ 두 벌의 반품 확인: 센 것보다 많이 재고에 들어가거나 환불되지 않는다 (D23-16)")
    void correctAndReturn() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(2);
            // 끝나면 고칠 수 없으니, 두 상자로 접수해 한 상자만 세어 회수를 열어 둔다
            Booking b = book(m, 1, 1);
            String no = b.trackingNos().get(0);
            arrived(no);
            count(m, no, 1);
            long orderItem = num("SELECT oi.ORDER_ITEM_ID FROM ORD_ORDER_ITEM oi JOIN ORD_ORDER o ON o.ORDER_ID = oi.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
            long box = boxId(no), lv = lineVer(box, m.itemId()), ov = num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItem);
            assertThatThrownBy(() -> admin(() -> confirmReturn(orderItem, 2, ov))).as("센 것은 하나").isInstanceOf(BusinessException.class);
            List<String> r = race(() -> counts.correct(box, m.itemId(), 0, "다시 셈", lv, ADMIN), () -> confirmReturn(orderItem, 1, ov));
            long counted = num("SELECT ARRIVED_QTY FROM DLV_PICKUP_REQUEST_ITEM WHERE PICKUP_REQUEST_ITEM_ID = ?", m.itemId());
            long returned = num("SELECT RETURNED_QTY FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItem);
            assertThat(ok(r)).as(r.toString()).isEqualTo(1);
            assertThat(returned).as("센 것 " + counted + ", 반품 " + returned + " " + r).isLessThanOrEqualTo(counted);
            assertThat(num("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_KEY_VAL LIKE ?", "WITHDRAW:" + orderItem + ":%")).isEqualTo(returned);
        }
    }

    private Object confirmDirect(long orderItem, int qty, long ver) {
        return returns.confirm(orderItem, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(qty, qty, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0), LocalDate.of(2026, 12, 11), "직접 부침", ver, true));
    }

    @Test
    @DisplayName("회수 요청 취소 ∥ 고객이 직접 부친 상품의 확인: 회수로 오는 중이면 거절, 취소된 뒤에만 되고, 산 수량보다 많이 반품되지 않는다 (D23-18)")
    void cancelAndDirect() throws Exception {
        for (int n = 0; n < TIMES; n++) {
            Made m = made(2);
            book(m, 2);
            clock.set(LocalDateTime.of(2026, 12, 11, 12, 0));
            long orderItem = num("SELECT oi.ORDER_ITEM_ID FROM ORD_ORDER_ITEM oi JOIN ORD_ORDER o ON o.ORDER_ID = oi.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
            long ov = num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItem), rv = ver(request(m));
            assertThatThrownBy(() -> admin(() -> confirmReturn(orderItem, 1, ov))).as("아직 세지 않음").isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> admin(() -> returns.confirm(orderItem, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0),
                    LocalDate.of(2026, 12, 11), null, ov)))).as("고르지 않음").isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> admin(() -> confirmDirect(orderItem, 1, ov))).as("두 벌 모두 택배로 오는 중").isInstanceOf(BusinessException.class);
            List<String> r = race(() -> requests.cancel(m.requestId(), "직접 부침", rv), () -> confirmDirect(orderItem, 2, ov));
            boolean canceled = request(m).get("PICKUP_REQUEST_STATUS_CD").equals("CANCELED");
            long returned = num("SELECT RETURNED_QTY FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItem);
            assertThat(returned).as(r.toString()).isEqualTo(r.get(1).equals("OK") ? 2 : 0);
            assertThat(returned == 0 || canceled).as("택배로 오는 중인데 직접 부친 것으로 반품됨 " + r).isTrue();
            assertThat(num("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_KEY_VAL LIKE ?", "WITHDRAW:" + orderItem + ":%")).isEqualTo(returned / 2);
        }
    }

    // ---------------------------------------------------------------- 준비: 함께 시작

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
}
