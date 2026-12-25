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
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PickupLossIndependentTest.Clocks.class})
class PickupLossIndependentTest {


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


    @Autowired com.shop.order.service.ConsumerWithdrawalReturnService returns;
    @Autowired com.shop.pickup.mapper.PickupCheckMapper checks;

    static final java.util.Set<String> SELLER = java.util.Set.of("DEFECTIVE", "WRONG_DELIVERY", "MISREPRESENTATION");
    static final List<String> REASONS = List.of("DEFECTIVE", "WRONG_DELIVERY", "MISREPRESENTATION", "SIMPLE_CHANGE_OF_MIND", "SIZE_TOO_SMALL", "OTHER");

    /** 서버의 셈을 부르지 않고 규칙만으로 따로 만든 환불 계산. 회차를 차례로 넣는다 */
    static class Model {
        final long net, threshold, deliveryPaid; final int orderQty; final boolean freeByThreshold;
        int live; long gross; boolean allSeller = true;
        Model(long net, int qty, long threshold, boolean freeByThreshold, long deliveryPaid) { this.net = net; this.orderQty = this.live = qty; this.threshold = threshold; this.freeByThreshold = freeByThreshold; this.deliveryPaid = deliveryPaid; }
        private long worth(int n) { return net * n / orderQty; }
        long quote(int q, boolean seller) {
            long g = q == live ? net - gross : net * q / orderQty;
            long before = worth(seller ? live - q : live), after = worth(live - q);
            long fee = freeByThreshold && before >= threshold && after < threshold ? 3_000 : 0;
            return g - Math.min(fee, g) + (seller && allSeller && q == live ? deliveryPaid : 0);
        }
        long apply(int q, boolean seller) {
            long r = quote(q, seller);
            gross += q == live ? net - gross : net * q / orderQty;
            live -= q; allSeller &= seller;
            return r;
        }
    }

    private void policy(String cd, String v) { jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ?, ATTR5_VAL = '9999999' WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = ?", v, cd); codes.reload(); }

    private com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult confirm(long item, int qty, Boolean sent, Integer lost, ReturnRequestService.Decision d) {
        return admin(() -> returns.confirm(item, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(qty, qty, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0),
                LocalDate.of(2026, 12, 11), null, num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", item), null, null, sent, lost, d)));
    }

    private void at15() { clock.set(LocalDateTime.of(2026, 12, 15, 12, 0)); }

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] 무작위 회수 {0}")
    @org.junit.jupiter.params.provider.ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30})
    void randomLossArrivalAndReason(int seed) {
        java.util.Random r = new java.util.Random(seed * 7919L);
        long threshold = List.of(50_000L, 450_000L, 700_000L).get(r.nextInt(3));
        policy("FREE_DELIVERY_THRESHOLD", String.valueOf(threshold));
        jdbc.update("UPDATE MBR_MEMBER SET GRADE_ID = ? WHERE MEMBER_ID = ?", r.nextInt(4) == 0 ? 4 : 1, MEMBER);
        int bought = 1 + r.nextInt(5), claimed = 1 + r.nextInt(bought);
        Made m;
        try { m = made(bought, claimed); } finally { jdbc.update("UPDATE MBR_MEMBER SET GRADE_ID = 4 WHERE MEMBER_ID = ?", MEMBER); }
        long item = l(orderItem(m).get("ORDER_ITEM_ID"));
        // 나누어떨어지지 않는 금액으로 만든다
        jdbc.update("UPDATE ORD_ORDER_ITEM SET ITEM_PAYMENT_AMT = ITEM_PAYMENT_AMT - ? WHERE ORDER_ITEM_ID = ?", r.nextInt(7), item);
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET ITEM_GRADE_DISCOUNT_AMT = (SELECT PRODUCT_AMT - ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?) WHERE ORDER_ITEM_ID = ?", item, item);
        Map<String, Object> o = jdbc.queryForMap("SELECT * FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo());
        long net = num("SELECT ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", item);
        long deliveryPaid = num("SELECT o.PAYMENT_AMT - (SELECT SUM(UNIT_PRICE_AMT * ORDER_QTY) FROM ORD_ORDER_ITEM WHERE ORDER_ID = o.ORDER_ID) FROM ORD_ORDER o WHERE o.ORDER_NO = ?", m.orderNo());
        boolean byThreshold = "FREE_THRESHOLD".equals(o.get("DELIVERY_FEE_DISCOUNT_REASON_CD"));
        if (deliveryPaid < 0) deliveryPaid = 0;   // 등급 할인이 있는 회원은 배송비도 무료다
        Model model = new Model(net, bought, threshold, byThreshold, deliveryPaid);
        String reason = REASONS.get(r.nextInt(REASONS.size())), first = reason;
        jdbc.update("UPDATE CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID SET ci.CUSTOMER_REASON_CD = ? WHERE c.CLAIM_NO = ?", reason, m.claimNo());

        List<Integer> sizes = new ArrayList<>();
        for (int left = claimed; left > 0; ) { int q = sizes.size() == 2 ? left : 1 + r.nextInt(left); sizes.add(q); left -= q; }
        List<String> nos = book(m, sizes.stream().mapToInt(x -> x).toArray()).trackingNos();
        at15();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < nos.size(); i++) order.add(i);
        java.util.Collections.shuffle(order, r);
        int lost = 0, waiting = 0, arrived = 0, confirmed = 0, rounds = 0, decided = 0, notPacked = 0;
        boolean fixed = false;
        List<Long> expected = new ArrayList<>();
        StringBuilder log = new StringBuilder("[23] seed " + seed + " " + bought + "벌 중 " + claimed + ", 기준 " + threshold + ", " + first + ":");
        for (int step = 0; step <= order.size(); step++) {
            if (step < order.size()) {
                int i = order.get(step), q = sizes.get(i);
                String no = nos.get(i);
                long b = boxId(no);
                event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
                if (r.nextInt(2) == 0) {
                    event(no, "LOST", LocalDateTime.of(2026, 12, 15, 10, 0));
                    track(no);
                    admin(() -> counts.confirmLoss(b, ver(box(b)), ADMIN));
                    lost += q; log.append(" 분실").append(q);
                } else {
                    event(no, "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
                    track(no);
                    int came = r.nextInt(4) == 0 ? r.nextInt(q + 1) : q;
                    count(m, no, came);
                    if (came < q) { int miss = q - came; admin(() -> counts.resolve(b, m.itemId(), 0, miss, 0, "상자에 없었음", lineVer(b, m.itemId()), ADMIN)); notPacked += miss; }
                    waiting += came; arrived += came; log.append(" 도착").append(came).append('/').append(q);
                }
            }
            while (waiting > 0 && (step == order.size() || r.nextInt(2) == 0)) {
                int q = 1 + r.nextInt(waiting);
                ReturnRequestService.Decision d = null;
                String next = reason;
                if (r.nextInt(2) == 0) {
                    next = REASONS.get(r.nextInt(REASONS.size()));
                    var bare = new ReturnRequestService.Decision(next, null, null);
                    d = new ReturnRequestService.Decision(next, "검수해 보니 다름", "사진 " + seed);
                    var full = d;
                    if (fixed && !next.equals(reason)) {
                        fails(ErrorCode.RETURN_REASON_FIXED, () -> confirm(item, q, false, null, full));
                        log.append(" 사유고정"); next = reason; d = null;
                    } else if (!next.equals(first)) fails(ErrorCode.WITHDRAWAL_RETURN_INVALID, () -> confirm(item, q, false, null, bare));
                }
                long asked = model.quote(q, SELLER.contains(first)), want = model.apply(q, SELLER.contains(next));
                var decision = d;
                var got = confirm(item, q, false, null, decision);
                if (d != null) {
                    decided++;
                    var h = jdbc.queryForMap("""
                            SELECT JSON_UNQUOTE(JSON_EXTRACT(h.STATUS_CHANGE_DETAIL_DESC, '$.from')) f, JSON_UNQUOTE(JSON_EXTRACT(h.STATUS_CHANGE_DETAIL_DESC, '$.to')) t, CAST(JSON_EXTRACT(h.STATUS_CHANGE_DETAIL_DESC, '$.before') AS SIGNED) b,
                                   CAST(JSON_EXTRACT(h.STATUS_CHANGE_DETAIL_DESC, '$.after') AS SIGNED) a, h.CREATED_BY w FROM CLM_CLAIM_STATUS_HIST h JOIN CLM_CLAIM c ON c.CLAIM_ID = h.CLAIM_ID
                             WHERE c.CLAIM_NO = ? AND h.STATUS_CHANGE_REASON_CD = 'ITEM_RESULT_CHANGED' ORDER BY h.CLAIM_STATUS_HIST_ID DESC LIMIT 1""", m.claimNo());
                    assertThat(h).as(log.toString()).containsEntry("f", first).containsEntry("t", next).containsEntry("b", asked).containsEntry("a", want).containsEntry("w", String.valueOf(ADMIN));
                }
                reason = next; fixed = true;
                expected.add(want);
                waiting -= q; confirmed += q; rounds++;
                log.append(" 확인").append(q).append(d == null ? "" : "→" + next);
                assertThat(got.refundAmt()).as(log.toString()).isEqualTo(want);
            }
        }
        if (lost > 0) expected.add(model.apply(lost, SELLER.contains(reason)));
        System.out.println(log + " = " + expected);
        assertThat(refunds(m)).as(log.toString()).isEqualTo(expected);
        assertThat(orderItem(m)).as(log.toString()).containsEntry("RETURNED_QTY", confirmed + lost).containsEntry("ORDER_ITEM_STATUS_CD", confirmed + lost == bought ? "RETURNED" : "DELIVERED");
        assertThat(num("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE CONCAT('WITHDRAW_RETURN:', ?, ':%')", item)).as("재고는 온 것만").isEqualTo(rounds);
        assertThat(num("SELECT COUNT(*) FROM CLM_CLAIM_STATUS_HIST h JOIN CLM_CLAIM c ON c.CLAIM_ID = h.CLAIM_ID WHERE c.CLAIM_NO = ? AND h.STATUS_CHANGE_REASON_CD = 'ITEM_RESULT_CHANGED'", m.claimNo())).isEqualTo(decided);
        assertThat(claimItem(m)).as(log.toString()).containsEntry("CUSTOMER_REASON_CD", first).containsEntry("APPROVED_QTY", confirmed + lost).containsEntry("CONFIRMED_COURIER_LOST_QTY", lost);
        for (String rule : com.shop.pickup.mapper.PickupCheckMapper.RULES)
            if (rule.startsWith("RETURN_") || rule.startsWith("PICKUP_ITEM")) assertThat(checks.check(rule, 10)).as(rule + " " + log).isEmpty();
        // 분실로 환불했으면 다시 온 상품을 그냥은 받지 않는다
        if (lost > 0 && confirmed + lost < bought) fails(ErrorCode.RETURN_LOST_REFUNDED, () -> confirm(item, 1, true, null, null));
        policy("FREE_DELIVERY_THRESHOLD", "50000");
    }

    @Test
    @DisplayName("[23] 분실 환불과 '고객이 직접 부친 상품'의 반품 확인이 겹치면: 확인이 먼저면 둘 다, 분실이 먼저면 확인은 멈춘다. 교착이 없고 두 번 환불하지 않는다 (D23-40)")
    void lossMeetsConfirm() throws Exception {
        java.util.Map<String, Integer> seen = new java.util.TreeMap<>();
        for (int i = 0; i < 16; i++) {
            Made m = made(3, 1);
            long item = l(orderItem(m).get("ORDER_ITEM_ID"));
            String no = book(m, 1).trackingNos().get(0);
            lose(no);
            long b = boxId(no), v = ver(box(b));
            List<Callable<?>> jobs = List.of(() -> counts.confirmLoss(b, v, ADMIN), () -> confirm(item, 1, true, null, null));
            List<String> got = together(jobs);
            seen.merge(got.get(1), 1, Integer::sum);
            assertThat(got.get(0)).isEqualTo("OK");
            boolean both = "OK".equals(got.get(1));
            assertThat(got.get(1)).isIn("OK", "RETURN_LOST_REFUNDED", "ROW_VERSION_CONFLICT");
            assertThat(refunds(m)).hasSize(both ? 2 : 1);
            assertThat(orderItem(m)).containsEntry("RETURNED_QTY", both ? 2 : 1);
            assertThat(l(claimItem(m).get("CONFIRMED_COURIER_LOST_QTY"))).isEqualTo(1);
            fails(ErrorCode.RETURN_LOST_REFUNDED, () -> confirm(item, 1, true, null, null));
        }
        System.out.println("[23] 겹침 " + seen);
    }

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
