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
@Import({TestcontainersConfiguration.class, RewardLossIndependentTest.Clocks.class})
class RewardLossIndependentTest {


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

    @Autowired com.shop.review.service.ReviewSubmitService reviews;
    @Autowired com.shop.payment.point.PointLedgerService points;

    @org.junit.jupiter.params.ParameterizedTest(name = "[23] 상품평 적립과 반품: {0}, 구매 확정 {1}, 회수 중 분실 {2}")
    @org.junit.jupiter.params.provider.CsvSource({"DEFECTIVE,true,true", "DEFECTIVE,true,false", "DEFECTIVE,false,true", "DEFECTIVE,false,false",
            "SIMPLE_CHANGE_OF_MIND,true,true", "SIMPLE_CHANGE_OF_MIND,true,false", "SIMPLE_CHANGE_OF_MIND,false,true", "SIMPLE_CHANGE_OF_MIND,false,false"})
    @DisplayName("[23] 회사 잘못으로 돌려받으면 상품평 적립을 거두지 않는다: 택배사가 회수 중에 잃어버려도, 구매 확정 전이어도 같다. 고객 사정이면 거둔다 (PM-201 A, D23-61, D23-62)")
    void rewardKeptWhenSellerAtFault(String reason, boolean confirmed, boolean lost) {
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET ACCRUAL_TRIGGER_CD = 'REVIEW_WRITTEN', NEW_MEMBER_JOIN_DAY_CNT = NULL, FIRST_PURCHASE_ONLY_YN = 'N' WHERE DISCOUNT_POLICY_ID = 107");
        Made m = made(1);
        String itemNo = jdbc.queryForObject("SELECT i.ORDER_ITEM_NO FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", String.class, m.orderNo());
        long item = num("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_NO = ?", itemNo);
        if (confirmed) jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED', PURCHASE_CONFIRMED_AT = ?, PURCHASE_CONFIRMATION_METHOD_CD = 'CUSTOMER', FINAL_STATUS_REACHED_AT = ? WHERE ORDER_ITEM_ID = ?", DAY8, DAY8, item);
        jdbc.update("UPDATE CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID SET ci.CUSTOMER_REASON_CD = ? WHERE c.CLAIM_NO = ?", reason, m.claimNo());
        long id = ActorContext.callAs(Actor.member(MEMBER), () -> reviews.write(MEMBER, m.orderNo(), itemNo, new com.shop.review.service.ReviewWriteService.Input(5, "TRUE_TO_SIZE", Map.of(), "색이 사진과 같고 어깨가 편해요", List.of(), null), List.of()));
        String given = jdbc.queryForObject("SELECT CONCAT_WS(' ', w.REWARD_AMT, w.REVOKED_AMT, l.POINT_LEDGER_STATUS_CD) FROM PRM_REVIEW_REWARD w JOIN PAY_POINT_LEDGER l ON l.POINT_LEDGER_ID = w.POINT_LEDGER_ID WHERE w.REVIEW_ID = ?", String.class, id);
        assertThat(given).as("쓴 때").isEqualTo("2000 0 " + (confirmed ? "CONFIRMED" : "SCHEDULED"));

        String no = book(m, 1).trackingNos().getFirst();
        if (lost) {
            clock.set(LocalDateTime.of(2026, 12, 15, 12, 0));
            event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
            event(no, "LOST", LocalDateTime.of(2026, 12, 15, 10, 0));
            track(no);
            long b = boxId(no);
            admin(() -> counts.confirmLoss(b, ver(box(b)), ADMIN));
        } else {
            arrived(no);
            count(m, no, 1);
            admin(() -> returns.confirm(item, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0),
                    LocalDate.of(2026, 12, 11), null, num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", item), null, null, false, null, null)));
        }
        assertThat(jdbc.queryForObject("SELECT ORDER_ITEM_STATUS_CD FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", String.class, item)).isEqualTo("RETURNED");
        String end = jdbc.queryForObject("SELECT CONCAT_WS(' ', w.REWARD_AMT, w.REVOKED_AMT, w.REWARD_STATUS_CD, l.POINT_LEDGER_STATUS_CD) FROM PRM_REVIEW_REWARD w JOIN PAY_POINT_LEDGER l ON l.POINT_LEDGER_ID = w.POINT_LEDGER_ID WHERE w.REVIEW_ID = ?", String.class, id);
        System.out.println("[23] 적립과 반품 " + reason + (confirmed ? " 확정 뒤" : " 확정 전") + (lost ? " 분실" : " 도착") + ": " + given + " → " + end);
        if (reason.equals("DEFECTIVE")) assertThat(end).as("고객이 쓸 수 있는 적립으로 남아야 함").isEqualTo("2000 0 GRANTED CONFIRMED");
        else assertThat(end).startsWith("2000 2000 REVOKED");
    }
}
