package com.shop.delivery;

import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.notification.vendor.FakeNotificationVendorClient;
import com.shop.common.crypto.FieldCipher;
import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.ShipmentTrackingService;
import com.shop.delivery.service.ShipmentTrackingService.TrackingResult;
import com.shop.delivery.tracking.FakeShipmentTrackingClient;
import com.shop.delivery.tracking.ShipmentTrackingClient;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.DeliveryCompletionService.CompletionResult;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.PurchaseConfirmService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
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

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 출고 추적 (배송 2차, DC-263 A, DC-188 A). DeliveryCompletionTest와 같은 방법으로 2026-12-06(일) 12:00에 출발한 주문을 만들고 가짜 택배사 기록을 받는다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DeliveryCompletionTest.Clocks.class})
class ShipmentTrackingTest {

    static final LocalDateTime NOW = DeliveryCompletionTest.NOW;
    static final long MEMBER = 1;
    static final Actor WORKER = Actor.admin(7);

    @Autowired JdbcTemplate jdbc;
    @Autowired NotificationSender ntfSender;
    @Autowired FakeNotificationVendorClient ntfVendor;
    @Autowired FieldCipher ntfCipher;
    @Autowired DeliveryCompletionTest.MovableClock clock;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired PurchaseConfirmService confirm;

    long maxOrderId;
    long maxShipmentId;
    long maxExceptionId;
    long maxLedgerId;
    long maxRunId;
    List<Map<String, Object>> savedStock;
    List<Map<String, Object>> savedJobs;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        maxShipmentId = jdbc.queryForObject("SELECT COALESCE(MAX(SHIPMENT_ID), 0) FROM DLV_SHIPMENT", Long.class);
        maxExceptionId = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_EXCEPTION_ID), 0) FROM INV_STOCK_EXCEPTION", Long.class);
        maxLedgerId = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_LEDGER_ID), 0) FROM INV_STOCK_LEDGER", Long.class);
        maxRunId = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT * FROM SYS_BATCH_JOB WHERE JOB_CD IN ('ORD_AUTO_PURCHASE_CONFIRM', 'PAY_REFUND_PROCESS', 'PAY_CANCEL_INQUIRY')");
    }

    @AfterEach
    void restore() {
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
        clock.set(NOW);
        jdbc.update("DELETE FROM DLV_SHIPMENT_TRACKING_EVENT WHERE SHIPMENT_WAYBILL_ID IN (SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ?)", maxShipmentId);
        jdbc.update("DELETE FROM DLV_COURIER_INTERFACE_LOG WHERE SHIPMENT_WAYBILL_ID IN (SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ?)", maxShipmentId);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ?", maxOrderId);   // 출고 일시 정정의 처리 기록
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedgerId);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExceptionId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ? AND CORRECTED_SHIPMENT_STATUS_HIST_ID IS NOT NULL", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE wi FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ") AND AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?,"
                            + " STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_OUTBOUND_AT"), r.get("STOCK_ID"));
        for (Map<String, Object> j : savedJobs)
            jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = ?, CURRENT_BATCH_RUN_ID = ?, LAST_ALERTED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE BATCH_JOB_ID = ?",
                    j.get("LOCK_EXPIRES_AT"), j.get("LOCK_OWNER_INSTANCE_NM"), j.get("CURRENT_BATCH_RUN_ID"), j.get("LAST_ALERTED_AT"),
                    j.get("UPDATED_BY_TYPE_CD"), j.get("UPDATED_BY"), j.get("UPDATED_AT"), j.get("BATCH_JOB_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    record Shipped(long orderId, String orderNo, long orderItemId, String orderItemNo, long requestId, long requestItemId, long shipmentId,
                   List<Long> waybillIds) {}

    /** 회원 1이 코트 블랙 M을 qty벌 사서 결제하고, 박스마다 boxQty만큼 담아 12-06 12:00에 출발시킨다. 박스 합계가 qty보다 작으면 나머지는 출고 요청에 남는다 */
    private Shipped shipped(int qty, int... boxQty) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, qty));
        long amount;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_CHANGED);
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);   // 알림 발송·결과 조회로 교부 (IM-235 A)
        Map<String, Object> oi = jdbc.queryForMap("SELECT ORDER_ITEM_ID, ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", orderId);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        List<Long> waybills = new ArrayList<>();
        for (int q : boxQty) {
            IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, q)), "MEDIUM"));
            asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
            waybills.add(w.waybillId());
        }
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        return new Shipped(orderId, orderNo, l(oi.get("ORDER_ITEM_ID")), (String) oi.get("ORDER_ITEM_NO"), req, reqItem, s.shipmentId, waybills);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

    private <T> T asWorker(Callable<T> c) {
        return ActorContext.callAs(WORKER, () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private CompletionResult deliver(long waybillId, LocalDateTime at) {
        return asWorker(() -> completion.markDelivered(waybillId, at, "택배사 조회 화면 문 앞 배달"));
    }

    private Map<String, Object> item(long orderItemId) {
        return jdbc.queryForMap("SELECT * FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItemId);
    }

    private Map<String, Object> shipment(long shipmentId) {
        return jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", shipmentId);
    }

    private Map<String, Object> waybill(long waybillId) {
        return jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", waybillId);
    }

    private List<Map<String, Object>> itemHist(long orderItemId) {
        return jdbc.queryForList("SELECT * FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? ORDER BY AFTER_ORDER_ITEM_ROW_VER", orderItemId);
    }

    private List<String> shipmentHist(long shipmentId) {
        return jdbc.queryForList("SELECT CONCAT(HISTORY_EVENT_TYPE_CD, ':', COALESCE(BEFORE_STATUS_CD, '-'), '>', AFTER_STATUS_CD, ':', STATUS_CHANGE_REASON_CD, ':',"
                + " AFTER_DELIVERED_WAYBILL_CNT, '/', AFTER_VALID_WAYBILL_CNT) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID", String.class, shipmentId);
    }

    private String orderStatus(long orderId) {
        return jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId);
    }

    private static void code(Runnable r, ErrorCode expected) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- 출고 추적

    @Autowired ShipmentTrackingService tracking;
    @Autowired FakeShipmentTrackingClient courier;

    static final String PICKED = "11", MOVE = "41", OUT = "82", FAIL = "84", DONE = "91", BACK = "71", BACK_DONE = "72", LOST = "99";

    private void event(long waybillId, String code, LocalDateTime at) {
        courier.addEvent((String) waybill(waybillId).get("TRACKING_NO"), ShipmentTrackingClient.Event.of(code, at));
    }

    private TrackingResult refresh(long waybillId) {
        return ActorContext.callAs(Actor.batch("TEST"), () -> tracking.refresh(waybillId));
    }

    private static LocalDateTime dec(int day, int hour) {
        return LocalDateTime.of(2026, 12, day, hour, 0);
    }

    /** 처리 판정 순서대로: 출처:대응 상태:판정[:무효] */
    private List<String> events(long waybillId) {
        return jdbc.queryForList("SELECT CONCAT(EVENT_SOURCE_CD, ':', COALESCE(WAYBILL_STATUS_CD, '-'), ':', STATUS_DECISION_CD, IF(INVALIDATED_AT IS NULL, '', ':무효'))"
                + " FROM DLV_SHIPMENT_TRACKING_EVENT WHERE SHIPMENT_WAYBILL_ID = ? ORDER BY TRACKING_EVENT_ID", String.class, waybillId);
    }

    private String step(long waybillId) {
        return (String) waybill(waybillId).get("SHIPMENT_WAYBILL_STATUS_CD");
    }

    @Test
    @DisplayName("집화 → 배송 출발 → 배송 완료: 출고 배송 중 → 배송 완료, 주문 상품은 택배사가 알려 준 배달 시각으로 배송 완료(계기 WAYBILL_DELIVERED), 안내 1건, 다시 물어도 그대로")
    void trackingToDelivered() {
        Shipped s = shipped(2, 2);
        long w = s.waybillIds().getFirst();
        event(w, PICKED, dec(6, 18));
        clock.set(dec(6, 20));
        assertThat(refresh(w)).isEqualTo(new TrackingResult("PICKED_UP", "IN_TRANSIT", 1, 0, 0, false));
        assertThat(waybill(w)).containsEntry("PICKED_UP_AT", dec(6, 18)).containsEntry("STATUS_EVENT_OCCURRED_AT", dec(6, 18));
        assertThat(waybill(w).get("EXPECTED_DELIVERY_DT").toString()).isEqualTo("2026-12-08");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");

        event(w, OUT, dec(8, 9));
        courier.addEvent((String) waybill(w).get("TRACKING_NO"), new ShipmentTrackingClient.Event(DONE, "배송 완료 김철수 기사 010-1234-5678", dec(8, 14), "강남 영업소", "B0105", null, null, null, null, null, "DOOR", "POD-1"));
        clock.set(dec(8, 20));
        assertThat(refresh(w)).isEqualTo(new TrackingResult("DELIVERED", "DELIVERED", 2, 1, 0, false));
        assertThat(waybill(w)).containsEntry("DELIVERED_AT", dec(8, 14)).containsEntry("OUT_FOR_DELIVERY_AT", dec(8, 9)).containsEntry("DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL", DONE)
                .containsEntry("DELIVERY_HANDOVER_METHOD_CD", "DOOR").containsEntry("DELIVERY_EVIDENCE_PROOF_REF_VAL", "POD-1").containsEntry("MANUAL_DELIVERY_INPUT_AT", null);
        assertThat(shipment(s.shipmentId())).containsEntry("DELIVERED_AT", dec(8, 14)).containsEntry("CLOSED_AT", dec(8, 20));
        assertThat(shipmentHist(s.shipmentId())).endsWith("STATUS_CHANGED:SHIPPED>IN_TRANSIT:COURIER_EVENT_APPLIED:0/1", "STATUS_CHANGED:IN_TRANSIT>DELIVERED:COURIER_EVENT_APPLIED:1/1");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", dec(8, 14));
        assertThat(itemHist(s.orderItemId()).getLast()).containsEntry("DELIVERY_JUDGMENT_TRIGGER_CD", "WAYBILL_DELIVERED").containsEntry("STATUS_CHANGED_AT", dec(8, 14)).containsEntry("CREATED_BY_TYPE_CD", "BATCH");
        assertThat(events(w)).containsExactly("COURIER:PICKED_UP:APPLIED", "COURIER:OUT_FOR_DELIVERY:STALE_EVENT", "COURIER:DELIVERED:APPLIED");
        assertThat(jdbc.queryForObject("SELECT COURIER_EVENT_NM FROM DLV_SHIPMENT_TRACKING_EVENT WHERE SHIPMENT_WAYBILL_ID = ? AND WAYBILL_STATUS_CD = 'DELIVERED'", String.class, w))
                .doesNotContain("김철수").doesNotContain("1234");

        int hist = itemHist(s.orderItemId()).size();
        assertThat(refresh(w)).isEqualTo(new TrackingResult("DELIVERED", "DELIVERED", 0, 3, 0, false));
        assertThat(itemHist(s.orderItemId())).hasSize(hist);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class, "DLV_DELIVERED:" + w)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT CONCAT(RECEIVED_EVENT_CNT, '=', STORED_EVENT_CNT, '+', DUPLICATE_EVENT_CNT, '+', REJECTED_EVENT_CNT) FROM DLV_COURIER_INTERFACE_LOG WHERE SHIPMENT_WAYBILL_ID = ? ORDER BY 1",
                String.class, w)).containsExactly("1=1+0+0", "3=0+3+0", "3=2+1+0");
    }

    @Test
    @DisplayName("되돌림: 배송 완료 기록을 무효로 하고 그 앞 상태로. 같은 기록이 다시 와도 되살아나지 않고, 새 배송 완료 기록은 받는다")
    void revertTracked() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        event(w, PICKED, dec(6, 18));
        event(w, MOVE, dec(7, 3));
        event(w, DONE, dec(7, 14));
        clock.set(dec(7, 20));
        assertThat(refresh(w).shipmentWaybillStatusCd()).isEqualTo("DELIVERED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");

        CompletionResult r = asWorker(() -> completion.revertDelivered(w, "다른 집에 배달된 기록"));
        assertThat(r.shipmentWaybillStatusCd()).isEqualTo("IN_TRANSIT");
        assertThat(r.shipmentStatusCd()).isEqualTo("IN_TRANSIT");
        assertThat(waybill(w)).containsEntry("DELIVERED_AT", null).containsEntry("DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL", null).containsEntry("STATUS_EVENT_OCCURRED_AT", dec(7, 3));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("DELIVERED_AT", null);
        assertThat(events(w)).containsExactly("COURIER:PICKED_UP:STALE_EVENT", "COURIER:IN_TRANSIT:STALE_EVENT", "COURIER:DELIVERED:APPLIED:무효", "ADMIN_CORRECTION:IN_TRANSIT:APPLIED");

        assertThat(refresh(w)).isEqualTo(new TrackingResult("IN_TRANSIT", "IN_TRANSIT", 0, 3, 0, false));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
        assertThat(events(w).get(2)).endsWith(":무효");

        event(w, DONE, dec(8, 10));
        clock.set(dec(8, 12));
        assertThat(refresh(w).shipmentWaybillStatusCd()).isEqualTo("DELIVERED");
        assertThat(item(s.orderItemId())).containsEntry("DELIVERED_AT", dec(8, 10));
    }

    @Test
    @DisplayName("구매 확정 뒤에는 추적으로 된 배송 완료도 되돌리지 않고 예외로 올린다. 기록은 무효가 되지 않는다")
    void revertAfterConfirm() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        event(w, DONE, dec(7, 14));
        clock.set(dec(7, 20));
        refresh(w);
        ActorContext.runAs(Actor.member(MEMBER), () -> confirm.confirmByCustomer(MEMBER, s.orderNo(), s.orderItemNo()));
        CompletionResult r = asWorker(() -> completion.revertDelivered(w, "잘못된 기록"));
        assertThat(r.done()).isFalse();
        assertThat(waybill(w)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "DELIVERED").containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "OTHER");
        assertThat(events(w)).containsExactly("COURIER:DELIVERED:APPLIED");
    }

    @Test
    @DisplayName("늦게 온 기록: 순서가 바뀌어 와도 발생 순서로 정하고, 배송 완료 뒤에 온 이동·분실 기록은 상태를 되돌리지 않는다. 분실은 예외로")
    void lateEvents() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        event(w, OUT, dec(8, 9));
        clock.set(dec(8, 10));
        assertThat(refresh(w).shipmentWaybillStatusCd()).isEqualTo("OUT_FOR_DELIVERY");
        event(w, MOVE, dec(7, 3));   // 늦게 온 앞 기록
        event(w, PICKED, dec(6, 18));
        assertThat(refresh(w)).isEqualTo(new TrackingResult("OUT_FOR_DELIVERY", "IN_TRANSIT", 2, 1, 0, false));
        assertThat(waybill(w)).containsEntry("PICKED_UP_AT", dec(6, 18)).containsEntry("STATUS_EVENT_OCCURRED_AT", dec(8, 9));

        event(w, DONE, dec(8, 14));
        clock.set(dec(8, 15));
        refresh(w);
        event(w, MOVE, dec(8, 16));
        clock.set(dec(9, 10));
        assertThat(refresh(w)).isEqualTo(new TrackingResult("DELIVERED", "DELIVERED", 1, 4, 0, false));
        event(w, LOST, dec(9, 11));
        clock.set(dec(9, 12));
        assertThat(refresh(w)).isEqualTo(new TrackingResult("DELIVERED", "DELIVERED", 1, 5, 0, true));
        assertThat(waybill(w)).containsEntry("DELIVERED_AT", dec(8, 14)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "COURIER_RECONCILIATION_MISMATCH");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", dec(8, 14));
        assertThat(events(w).getLast()).isEqualTo("COURIER:LOST:INVALID_TRANSITION");
    }

    @Test
    @DisplayName("고객의 배송 기록: 최신부터 나눠 읽고, 받아들일 수 없는 기록과 무효로 한 기록은 보이지 않는다. 남의 주문이나 다른 주문의 송장은 없는 것으로 답한다")
    void customerEvents() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        String no = (String) waybill(w).get("TRACKING_NO");
        assertThat(orderQuery.detail(MEMBER, s.orderNo()).waybills.getFirst().hasHistory).isFalse();
        event(w, PICKED, dec(6, 18));
        event(w, MOVE, dec(7, 3));
        event(w, DONE, dec(7, 14));
        clock.set(dec(7, 20));
        refresh(w);
        event(w, LOST, dec(8, 9));
        clock.set(dec(8, 10));
        refresh(w);
        var first = orderQuery.waybillEvents(MEMBER, s.orderNo(), no, 2, null);
        assertThat(first.items()).extracting(e -> e.statusCd() + " " + e.occurredAt()).containsExactly("DELIVERED " + dec(7, 14), "IN_TRANSIT " + dec(7, 3));
        var next = orderQuery.waybillEvents(MEMBER, s.orderNo(), no, 2, first.nextCursor());
        assertThat(next.items()).extracting(e -> e.statusCd()).containsExactly("PICKED_UP");
        assertThat(next.nextCursor()).isNull();
        assertThat(orderQuery.detail(MEMBER, s.orderNo()).waybills.getFirst().hasHistory).isTrue();
        asWorker(() -> completion.revertDelivered(w, "입력 오류"));
        assertThat(orderQuery.waybillEvents(MEMBER, s.orderNo(), no, 10, null).items()).extracting(e -> e.statusCd()).doesNotContain("DELIVERED");
        for (Runnable r : List.<Runnable>of(() -> orderQuery.waybillEvents(MEMBER + 1, s.orderNo(), no, 10, null), () -> orderQuery.waybillEvents(MEMBER, s.orderNo(), "없는송장", 10, null)))
            org.assertj.core.api.Assertions.assertThatThrownBy(r::run).isInstanceOf(com.shop.common.web.BusinessException.class);
    }

    @Autowired com.shop.order.service.OrderQueryService orderQuery;

    @Test
    @DisplayName("며칠 늦게 온 배송 완료: 배송 완료 일시는 배달된 날이고 자동 구매 확정은 최초 수신 48시간 뒤 날짜부터 (DC-277 B)")
    // 근거: ord_content.py DC-277 B·대기-23 B — 배송일 기준 일수와 최초 수신 48시간 중 늦은 때를 따른다.
    void lateDeliveredAndAutoConfirm() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        event(w, DONE, dec(7, 14));
        clock.set(dec(13, 20));   // 6일 뒤에 받음
        refresh(w);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", dec(7, 14));
        clock.set(dec(14, 2));
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        clock.set(dec(15, 2));   // 최초 수신 후 30시간: 확정 금지
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        clock.set(dec(15, 19).plusMinutes(59));   // 최초 수신 후 48시간 직전
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        clock.set(dec(16, 2));   // 저장된 예정일 도달, 48시간 경과
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("관리자 입력과 추적: 집화 뒤에도 관리자가 배송 완료를 넣을 수 있고, 뒤에 온 택배사 기록은 날짜가 같으면 그대로, 다르면 예외. 되돌리면 이동 중으로")
    void adminAndTracking() {
        Shipped s = shipped(2, 1, 1);
        long w1 = s.waybillIds().get(0), w2 = s.waybillIds().get(1);
        for (long w : List.of(w1, w2)) event(w, PICKED, dec(6, 18));
        clock.set(dec(7, 12));
        refresh(w1);
        refresh(w2);
        deliver(w1, dec(7, 10));
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "PARTIALLY_DELIVERED");
        deliver(w2, dec(7, 11));
        event(w1, DONE, dec(7, 9));
        event(w2, DONE, dec(6, 21));
        assertThat(refresh(w1).needsManualCheck()).isFalse();
        assertThat(refresh(w2).needsManualCheck()).isTrue();
        assertThat(waybill(w2)).containsEntry("DELIVERED_AT", dec(7, 11)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "COURIER_RECONCILIATION_MISMATCH");

        CompletionResult r = asWorker(() -> completion.revertDelivered(w1, "입력 오류"));
        assertThat(r.shipmentWaybillStatusCd()).isEqualTo("PICKED_UP");
        assertThat(r.shipmentStatusCd()).isEqualTo("PARTIALLY_DELIVERED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
        assertThat(events(w1)).containsExactly("COURIER:PICKED_UP:APPLIED", "COURIER:DELIVERED:STATUS_UNCHANGED:무효", "ADMIN_CORRECTION:PICKED_UP:APPLIED");
    }

    @Test
    @DisplayName("여러 박스의 출고 상태: 남은 박스가 모두 반송 중이면 반송 중, 배송 완료와 분실로 끝나면 섞임 종결(배송 완료 일시는 빔), 주문 상품은 그대로")
    void mixedBoxes() {
        Shipped s = shipped(3, 1, 1, 1);
        long a = s.waybillIds().get(0), b = s.waybillIds().get(1), c = s.waybillIds().get(2);
        for (long w : s.waybillIds()) event(w, PICKED, dec(6, 18));
        event(a, BACK, dec(7, 9));
        event(b, BACK, dec(7, 9));
        clock.set(dec(7, 12));
        refresh(a);
        refresh(b);
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "IN_TRANSIT");
        event(c, BACK, dec(7, 10));
        refresh(c);
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "COURIER_RETURNING");
        code(() -> deliver(a, dec(7, 11)), ErrorCode.SHIPMENT_STATE_CONFLICT);
        event(a, BACK_DONE, dec(9, 9));
        event(b, BACK_DONE, dec(9, 9));
        event(c, BACK_DONE, dec(9, 9));
        clock.set(dec(9, 12));
        for (long w : s.waybillIds()) assertThat(refresh(w).needsManualCheck()).isTrue();
        Map<String, Object> sh = shipment(s.shipmentId());
        assertThat(sh).containsEntry("SHIPMENT_STATUS_CD", "COURIER_RETURNED").containsEntry("CLOSED_AT", dec(9, 12)).containsEntry("DELIVERED_AT", null);
        assertThat(l(sh.get("COURIER_RETURNED_WAYBILL_CNT"))).isEqualTo(3);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");

        Shipped m = shipped(2, 1, 1);
        long d = m.waybillIds().get(0), e = m.waybillIds().get(1);
        event(d, PICKED, dec(9, 13));
        event(d, LOST, dec(11, 9));
        event(e, DONE, dec(11, 10));
        clock.set(dec(11, 12));
        refresh(d);
        assertThat(shipment(m.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "IN_TRANSIT");
        refresh(e);
        assertThat(shipment(m.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "CLOSED_MIXED").containsEntry("DELIVERED_AT", null).containsEntry("CLOSED_AT", dec(11, 12));
        assertThat(item(m.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
    }

    @Test
    @DisplayName("받지 않는 기록: 앞날, 송장보다 오래된 것, 같은 번호인데 시각이 다른 것. 모르는 코드는 저장하고 예외로. 출고보다 이른 배송 완료는 반영하지 않는다. 조회 실패는 로그만")
    void refused() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        String no = (String) waybill(w).get("TRACKING_NO");
        event(w, DONE, dec(9, 9));
        event(w, PICKED, dec(1, 9));
        courier.addEvent(no, new ShipmentTrackingClient.Event(PICKED, null, dec(6, 18), null, null, null, "E1", null, null, null, null, null));
        courier.addEvent(no, new ShipmentTrackingClient.Event(PICKED, null, dec(6, 19), null, null, null, "E1", null, null, null, null, null));
        clock.set(dec(7, 12));
        assertThat(refresh(w)).isEqualTo(new TrackingResult("PICKED_UP", "IN_TRANSIT", 1, 0, 3, true));
        assertThat(waybill(w)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "COURIER_RECONCILIATION_MISMATCH").containsEntry("PICKED_UP_AT", dec(6, 18));

        Shipped u = shipped(1, 1);
        long x = u.waybillIds().getFirst();
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET WAYBILL_ISSUED_AT = ? WHERE SHIPMENT_WAYBILL_ID = ?", dec(7, 8), x);
        event(x, "55", dec(7, 10));
        event(x, DONE, dec(7, 9));   // 창고 출발(12시)보다 이름
        assertThat(refresh(x)).isEqualTo(new TrackingResult("WAYBILL_ISSUED", "SHIPPED", 2, 0, 0, true));
        assertThat(waybill(x)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "COURIER_CODE_UNMAPPED").containsEntry("DELIVERED_AT", null);
        assertThat(item(u.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");

        courier.failNext((String) waybill(x).get("TRACKING_NO"));
        code(() -> refresh(x), ErrorCode.CARRIER_ERROR);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_COURIER_INTERFACE_LOG WHERE SHIPMENT_WAYBILL_ID = ? AND API_CALL_RESULT_CD = 'FAILURE'", Integer.class, x)).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 같은 배송 완료 기록을 네 곳에서 동시에 받고 관리자도 동시에 입력해도 주문 상품은 한 번만 배송 완료, 안내 1건")
    void concurrent() throws Exception {
        Shipped s = shipped(2, 1, 1);
        long w1 = s.waybillIds().get(0), w2 = s.waybillIds().get(1);
        event(w1, DONE, dec(7, 10));
        event(w2, DONE, dec(7, 10));
        clock.set(dec(7, 12));
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> fs = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                long w = i % 2 == 0 ? w1 : w2;
                fs.add(pool.submit(() -> { go.await(); return refresh(w); }));
            }
            for (long w : List.of(w1, w2)) fs.add(pool.submit(() -> {
                go.await();
                try {
                    return deliver(w, dec(7, 10));
                } catch (BusinessException e) {
                    assertThat(e.code()).isEqualTo(ErrorCode.SHIPMENT_STATE_CONFLICT);
                    return null;
                }
            }));
            go.countDown();
            for (Future<?> f : fs) f.get(30, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(l(shipment(s.shipmentId()).get("DELIVERED_WAYBILL_CNT"))).isEqualTo(2);
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "DELIVERED");
        assertThat(itemHist(s.orderItemId()).stream().filter(h -> "DELIVERED".equals(h.get("AFTER_STATUS_CD")))).hasSize(1);
        for (long w : List.of(w1, w2)) {
            assertThat(events(w)).hasSize(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class, "DLV_DELIVERED:" + w)).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("추적 기록이 없는 출고는 1차와 같다: 되돌리면 송장 발번·출고, 추적 행 없음")
    void withoutTracking() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(dec(7, 12));
        deliver(w, dec(7, 10));
        CompletionResult r = asWorker(() -> completion.revertDelivered(w, "입력 오류"));
        assertThat(r.shipmentWaybillStatusCd()).isEqualTo("WAYBILL_ISSUED");
        assertThat(r.shipmentStatusCd()).isEqualTo("SHIPPED");
        assertThat(events(w)).isEmpty();
        assertThat(refresh(w)).isEqualTo(new TrackingResult("WAYBILL_ISSUED", "SHIPPED", 0, 0, 0, false));
    }

    // ---------------------------------------------------------------- 다시 묻기와 멈춤 표시 (DC-274 B, DC-275 B, DC-276 A)

    @Autowired com.shop.courier.service.TrackingMonitorService monitor;

    private static final Map<String, String> TOUCHED = Map.of(
            "DLV_SHIPMENT_WAYBILL", "SHIPMENT_WAYBILL_ID,SHIPMENT_WAYBILL_STATUS_CD,SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD,MANUAL_CHECK_FLAGGED_AT,MANUAL_CHECK_RESOLVED_AT,ROW_VER,UPDATED_BY_TYPE_CD,UPDATED_BY,UPDATED_AT",
            "DLV_PICKUP_WAYBILL", "PICKUP_WAYBILL_ID,PICKUP_WAYBILL_STATUS_CD,DELIVERED_AT,DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL,PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD,MANUAL_CHECK_FLAGGED_AT,MANUAL_CHECK_RESOLVED_AT,ROW_VER,UPDATED_BY_TYPE_CD,UPDATED_BY,UPDATED_AT",
            "DLV_PICKUP_REQUEST", "PICKUP_REQUEST_ID,PICKUP_REQUEST_STATUS_CD,INTERNAL_PICKUP_TARGET_DT,PICKUP_MANUAL_CHECK_REASON_CD,MANUAL_CHECK_FLAGGED_AT,MANUAL_CHECK_RESOLVED_AT,ROW_VER,UPDATED_BY_TYPE_CD,UPDATED_BY,UPDATED_AT");

    /** 두 작업은 모든 박스를 본다. 테스트 데이터의 행을 돌려놓는다 */
    private void keepingTestdata(Runnable body) {
        Map<String, List<Map<String, Object>>> saved = new HashMap<>();
        TOUCHED.forEach((t, cols) -> saved.put(t, jdbc.queryForList("SELECT " + cols + " FROM " + t)));
        long log = jdbc.queryForObject("SELECT COALESCE(MAX(COURIER_INTERFACE_LOG_ID), 0) FROM DLV_COURIER_INTERFACE_LOG", Long.class);
        try {
            body.run();
        } finally {
            saved.forEach((t, rows) -> rows.forEach(r -> {
                List<String> cols = List.of(TOUCHED.get(t).split(","));
                List<Object> v = new ArrayList<>(cols.stream().skip(1).map(r::get).toList());
                v.add(r.get(cols.getFirst()));
                jdbc.update("UPDATE " + t + " SET " + String.join(" = ?, ", cols.subList(1, cols.size())) + " = ? WHERE " + cols.getFirst() + " = ?", v.toArray());
            }));
            jdbc.update("DELETE FROM DLV_COURIER_INTERFACE_LOG WHERE COURIER_INTERFACE_LOG_ID > ?", log);
            jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = NULL, LOCK_OWNER_INSTANCE_NM = NULL, CURRENT_BATCH_RUN_ID = NULL, LAST_ALERTED_AT = NULL, UPDATED_BY_TYPE_CD = NULL, UPDATED_BY = NULL, UPDATED_AT = NULL WHERE JOB_CD IN ('DLV_TRACKING_POLL', 'DLV_STALL_MONITOR')");
        }
    }

    /** 하루 한 번 작업이라 같은 날 두 번째는 건너뛴다. 시험에서 같은 날 두 시각을 보려고 앞 실행을 지운다 */
    private void forgetStallRuns() {
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ? AND BATCH_JOB_ID = (SELECT BATCH_JOB_ID FROM SYS_BATCH_JOB WHERE JOB_CD = 'DLV_STALL_MONITOR')", maxRunId);
    }

    private int asked(long waybillId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM DLV_COURIER_INTERFACE_LOG WHERE SHIPMENT_WAYBILL_ID = ? AND COURIER_API_TYPE_CD = 'TRACKING_INQUIRY'", Integer.class, waybillId);
    }

    @Test
    @DisplayName("다시 묻기: 60분이 지난 박스만 묻고, 하나가 실패해도 나머지는 반영한다. 배송이 끝난 박스는 묻지 않는다. 바로 다시 돌면 아무것도 묻지 않는다")
    void poll() {
        Shipped s = shipped(3, 1, 1, 1);
        long a = s.waybillIds().get(0), b = s.waybillIds().get(1), c = s.waybillIds().get(2);
        event(a, DONE, dec(7, 9));
        event(c, PICKED, dec(7, 9));
        keepingTestdata(() -> {
            clock.set(dec(7, 12));
            courier.failNext((String) waybill(b).get("TRACKING_NO"));
            BatchRunRow r = monitor.poll();
            assertThat(r.batchRunStatusCd).as(r.errorSummaryCn).isEqualTo("PARTIALLY_FAILED");
            assertThat(r.failureCnt).isEqualTo(1);
            assertThat(List.of(step(a), step(b), step(c))).containsExactly("DELIVERED", "WAYBILL_ISSUED", "PICKED_UP");
            assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "PARTIALLY_DELIVERED");
            clock.set(dec(7, 12).plusMinutes(59));
            assertThat(monitor.poll().targetCnt).isEqualTo(2);   // 묻는 박스는 없고 예외를 닫는 두 단계만
            clock.set(dec(7, 13).plusMinutes(1));
            assertThat(monitor.poll().batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(List.of(asked(a), asked(b), asked(c))).containsExactly(1, 2, 2);
        });
    }

    @Test
    @DisplayName("추적 멈춤: 72시간이 지난 배송 중 박스만 올리고 배송이 끝난 박스는 뺀다(도서산간도 답 전에는 같은 72시간). 다시 움직이면 저절로 닫히고, 사람이 닫은 뒤에는 그때부터 다시 센다")
    void stalled() {
        Shipped s = shipped(2, 1, 1), far = shipped(1, 1);
        long a = s.waybillIds().get(0), done = s.waybillIds().get(1), island = far.waybillIds().getFirst();
        jdbc.update("UPDATE DLV_SHIPMENT SET REMOTE_AREA_CD = 'JEJU', REMOTE_AREA_POSTCODE_ID = 1 WHERE SHIPMENT_ID = ?", far.shipmentId());
        for (long w : List.of(a, done, island)) event(w, PICKED, dec(7, 9));   // 월요일 9시
        event(done, DONE, dec(7, 15));
        clock.set(dec(7, 18));
        for (long w : List.of(a, done, island)) refresh(w);
        keepingTestdata(() -> {
            clock.set(dec(10, 8).plusMinutes(59));   // 71시간 59분
            monitor.stall();
            assertThat(waybill(a)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", null);
            forgetStallRuns();
            clock.set(dec(10, 9));   // 72시간
            BatchRunRow r = monitor.stall();
            assertThat(r.batchRunStatusCd).as(r.errorSummaryCn).isEqualTo("SUCCEEDED");
            assertThat(waybill(a)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "TRACKING_STALLED").containsEntry("MANUAL_CHECK_FLAGGED_AT", dec(10, 9)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "PICKED_UP");
            assertThat(waybill(island)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "TRACKING_STALLED");
            assertThat(waybill(done)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", null);

            event(a, MOVE, dec(11, 10));
            clock.set(dec(11, 12));
            monitor.poll();
            assertThat(waybill(a)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "IN_TRANSIT").containsEntry("MANUAL_CHECK_RESOLVED_AT", dec(11, 12));
            assertThat(waybill(island)).containsEntry("MANUAL_CHECK_RESOLVED_AT", null);
            jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET MANUAL_CHECK_RESOLVED_AT = ? WHERE SHIPMENT_WAYBILL_ID = ?", dec(11, 13), island);
            clock.set(dec(12, 9));
            monitor.stall();
            assertThat(waybill(island)).containsEntry("MANUAL_CHECK_RESOLVED_AT", dec(11, 13));
        });
    }

    @Test
    @DisplayName("평일인 공휴일은 세지 않고 토·일은 센다: 24일(목) 18시에 멈추면 28일 9시는 63시간이라 올리지 않고, 28일 18시(72시간)에 올린다")
    void holiday() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        event(w, PICKED, dec(24, 18));
        clock.set(dec(24, 20));
        refresh(w);
        assertThat(jdbc.queryForObject("SELECT COURIER_PICKUP_YN FROM SYS_BUSINESS_CALENDAR WHERE CALENDAR_DT = '2026-12-25'", String.class)).isEqualTo("N");
        keepingTestdata(() -> {
            clock.set(dec(28, 9));
            monitor.stall();
            assertThat(waybill(w)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", null);
            forgetStallRuns();
            clock.set(dec(28, 18));
            monitor.stall();
            assertThat(waybill(w)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "TRACKING_STALLED");
        });
    }

    @Test
    @DisplayName("회수: 목표일이 지난 접수 대기 요청을 한 번만 올리고 접수되면 닫는다. 오래 조용한 회수 박스도 올린다")
    void pickups() {
        keepingTestdata(() -> {
            jdbc.update("UPDATE DLV_PICKUP_REQUEST SET PICKUP_REQUEST_STATUS_CD = 'PICKUP_READY', INTERNAL_PICKUP_TARGET_DT = '2026-12-07', PICKUP_MANUAL_CHECK_REASON_CD = NULL, MANUAL_CHECK_FLAGGED_AT = NULL, MANUAL_CHECK_RESOLVED_AT = NULL WHERE PICKUP_REQUEST_ID = 2");
            jdbc.update("UPDATE DLV_PICKUP_WAYBILL SET PICKUP_WAYBILL_STATUS_CD = 'IN_TRANSIT', DELIVERED_AT = NULL, DELIVERY_EVIDENCE_COURIER_EVENT_RAW_VAL = NULL, PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD = NULL, MANUAL_CHECK_FLAGGED_AT = NULL, MANUAL_CHECK_RESOLVED_AT = NULL WHERE PICKUP_WAYBILL_ID = 2");
            String q = "SELECT CONCAT(COALESCE(PICKUP_MANUAL_CHECK_REASON_CD, '-'), ':', COALESCE(DATE_FORMAT(MANUAL_CHECK_FLAGGED_AT, '%d'), '-'), ':', IF(MANUAL_CHECK_RESOLVED_AT IS NULL, '열림', '닫힘')) FROM DLV_PICKUP_REQUEST WHERE PICKUP_REQUEST_ID = 2";
            clock.set(dec(7, 9));
            monitor.stall();
            assertThat(jdbc.queryForObject(q, String.class)).isEqualTo("-:-:열림");   // 목표일 당일
            assertThat(jdbc.queryForObject("SELECT PICKUP_WAYBILL_MANUAL_CHECK_REASON_CD FROM DLV_PICKUP_WAYBILL WHERE PICKUP_WAYBILL_ID = 2", String.class)).isEqualTo("TRACKING_STALLED");
            clock.set(dec(8, 9));
            monitor.stall();
            assertThat(jdbc.queryForObject(q, String.class)).isEqualTo("INTERNAL_TARGET_EXCEEDED:08:열림");
            jdbc.update("UPDATE DLV_PICKUP_REQUEST SET PICKUP_REQUEST_STATUS_CD = 'PICKUP_BOOKED' WHERE PICKUP_REQUEST_ID = 2");
            clock.set(dec(8, 10));
            monitor.poll();
            assertThat(jdbc.queryForObject(q, String.class)).isEqualTo("INTERNAL_TARGET_EXCEEDED:08:닫힘");
            jdbc.update("UPDATE DLV_PICKUP_REQUEST SET PICKUP_REQUEST_STATUS_CD = 'PICKUP_READY' WHERE PICKUP_REQUEST_ID = 2");
            clock.set(dec(9, 9));
            monitor.stall();
            assertThat(jdbc.queryForObject(q, String.class)).isEqualTo("INTERNAL_TARGET_EXCEEDED:08:닫힘");
        });
    }

    // ---------------------------------------------------------------- 한 박스만 집화된 출고 (DC-119 A)

    @Autowired com.shop.delivery.service.DispatchVoidService voids;

    @Test
    @DisplayName("두 박스 가운데 하나만 집화됨: 남은 박스는 무효로 할 수 있고 출고는 배송 중 그대로, 재고는 그 박스 몫만 돌아온다. 집화된 박스는 409")
    void voidRemaining() {
        Shipped s = shipped(3, 2, 1);
        long picked = s.waybillIds().get(0), left = s.waybillIds().get(1);
        event(picked, PICKED, dec(7, 9));
        clock.set(dec(7, 10));
        refresh(picked);
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "IN_TRANSIT");
        String q = "SELECT SUM(NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?";
        assertThat(jdbc.queryForObject(q, Integer.class, s.shipmentId())).isEqualTo(-3);
        code(() -> asWorker(() -> voids.voidDispatch(s.shipmentId(), List.of(picked), "NOT_LOADED", "상차 누락", true, false)), ErrorCode.SHIPMENT_STATE_CONFLICT);
        asWorker(() -> voids.voidDispatch(s.shipmentId(), List.of(left), "NOT_LOADED", "상차 누락", true, false));
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "IN_TRANSIT");
        assertThat(List.of(step(picked), step(left))).containsExactly("PICKED_UP", "WAYBILL_CANCELED");
        assertThat(jdbc.queryForObject(q, Integer.class, s.shipmentId())).isEqualTo(-2);
        // 출고 일시는 첫 집화 기록보다 늦게 고칠 수 없다
        code(() -> asWorker(() -> { voids.correctShippedAt(s.shipmentId(), dec(7, 9).plusMinutes(1), "시각을 잘못 넣음"); return null; }), ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("무효로 하는 사이에 집화 기록이 들어오면 무효가 거절되고 재고는 그대로다")
    void voidMeetsPickup() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        event(w, PICKED, dec(7, 9));
        clock.set(dec(7, 10));
        refresh(w);
        code(() -> asWorker(() -> voids.voidDispatch(s.shipmentId(), null, "NOT_LOADED", "상차 누락", true, false)), ErrorCode.SHIPMENT_STATE_CONFLICT);
        assertThat(jdbc.queryForObject("SELECT SUM(NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?", Integer.class, s.shipmentId())).isEqualTo(-1);
        assertThat(step(w)).isEqualTo("PICKED_UP");
    }

    @Test
    @DisplayName("한 박스만 집화된 뒤 출고 일시 정정: 집화된 박스의 도착 예정일은 그대로, 남은 박스만 새 출고 일자로 바뀐다")
    void shippedAtCorrectionKeepsPickedUp() {
        Shipped s = shipped(2, 1, 1);
        long picked = s.waybillIds().get(0), left = s.waybillIds().get(1);
        event(picked, PICKED, dec(9, 9));
        clock.set(dec(9, 10));
        refresh(picked);
        Object pickedDt = waybill(picked).get("EXPECTED_DELIVERY_DT"), leftDt = waybill(left).get("EXPECTED_DELIVERY_DT");
        asWorker(() -> { voids.correctShippedAt(s.shipmentId(), dec(8, 18), "하루 늦게 떠남"); return null; });
        assertThat(waybill(picked).get("EXPECTED_DELIVERY_DT")).isEqualTo(pickedDt);
        assertThat(waybill(left).get("EXPECTED_DELIVERY_DT")).isNotEqualTo(leftDt);
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPPED_AT", dec(8, 18)).containsEntry("SHIPMENT_STATUS_CD", "IN_TRANSIT");
    }
}
