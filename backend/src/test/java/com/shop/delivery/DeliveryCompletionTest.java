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
 * 1차 배송 완료와 구매 확정 (IM-101 A~IM-113 A). 회원 1이 코트 블랙 M(SKU 1)을 사서 2026-12-06(일) 12:00에 출발한 뒤,
 * 관리자 7이 운송장 배송 완료를 넣고(수기, DC-70 A), 자동 구매 확정 배치·고객 확정을 확인한다.
 * 시각을 앞으로 옮겨야 해서 테스트 전용 시계(MovableClock)를 쓴다. 모두 커밋되므로 끝나면 이번 행을 지우고 현재고·작업 행을 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, DeliveryCompletionTest.Clocks.class})
class DeliveryCompletionTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1;
    static final Actor WORKER = Actor.admin(7);

    /** 테스트가 옮길 수 있는 시계 */
    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();

        void set(LocalDateTime t) {
            at.set(t.atZone(KST).toInstant());
        }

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

    @Autowired JdbcTemplate jdbc;
    @Autowired NotificationSender ntfSender;
    @Autowired FakeNotificationVendorClient ntfVendor;
    @Autowired FieldCipher ntfCipher;
    @Autowired MovableClock clock;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired PurchaseConfirmService confirm;
    @Autowired com.shop.common.code.CodeCache codes;
    @Autowired com.shop.order.service.OrderQueryService orderQuery;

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
        try {
            // 이 시험이 만든 모든 주문 상품: 끝 상태면 도달 일시가 그 상태가 된 이력의 시각이고, 아니면 비어 있다 (STB-130)
            assertThat(jdbc.queryForList("SELECT CONCAT(d.ORDER_ITEM_ID, ' ', d.ORDER_ITEM_STATUS_CD, ' ', COALESCE(d.FINAL_STATUS_REACHED_AT, '-'), ' ', COALESCE(x.AT, '-')) FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID"
                    + " LEFT JOIN (SELECT ORDER_ITEM_ID, AFTER_STATUS_CD, MAX(STATUS_CHANGED_AT) AS AT FROM ORD_ORDER_ITEM_STATUS_HIST WHERE AFTER_STATUS_CD IN ('PURCHASE_CONFIRMED', 'CANCELED', 'RETURNED')"
                    + "   AND NOT (BEFORE_STATUS_CD <=> AFTER_STATUS_CD) GROUP BY ORDER_ITEM_ID, AFTER_STATUS_CD) x ON x.ORDER_ITEM_ID = d.ORDER_ITEM_ID AND x.AFTER_STATUS_CD = d.ORDER_ITEM_STATUS_CD"
                    + " WHERE i.ORDER_ID > ? AND NOT (d.FINAL_STATUS_REACHED_AT <=> x.AT)", String.class, maxOrderId)).isEmpty();
        } finally {
            cleanRows();
        }
    }

    private void cleanRows() {
        clock.set(NOW);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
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

    // ---------------------------------------------------------------- 고객 안내 알림 (구현 IM-258~IM-264)

    @Test
    @DisplayName("고객 안내: 출발 확정에 출고 안내 1건(키 출고 ID·송장 모두), 배송 완료 입력 → 되돌림 → 다시 입력해도 운송장마다 1건, 알림톡 실패면 LMS 대체 (IM-259 A, IM-260 A, IM-264 A)")
    void customerNotices() {
        Shipped s = shipped(2, 1, 1);
        long w1 = s.waybillIds().get(0), w2 = s.waybillIds().get(1);
        List<String> tracking = jdbc.queryForList("SELECT TRACKING_NO FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_WAYBILL_ID", String.class, s.shipmentId());
        Map<String, Object> shipped = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "DLV_SHIPPED:" + s.shipmentId());
        assertThat(shipped).containsEntry("NOTIFICATION_TYPE_CD", "DLV_SHIPPED").containsEntry("NOTIFICATION_CHANNEL_CD", "ALIMTALK")
                .containsEntry("NOTIFICATION_SEND_STATUS_CD", "PENDING").containsEntry("BUSINESS_REF_TYPE_CD", "DLV_SHIPMENT");
        assertThat(l(shipped.get("MEMBER_ID"))).isEqualTo(MEMBER);
        assertThat(shipped.get("TEMPLATE_VARIABLE_JSON").toString()).contains(s.orderNo()).contains(String.join(", ", tracking));

        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w1, LocalDateTime.of(2026, 12, 7, 10, 0));
        asWorker(() -> completion.revertDelivered(w1, "다른 운송장 번호를 보고 잘못 입력"));
        deliver(w1, LocalDateTime.of(2026, 12, 7, 11, 0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", Integer.class, "DLV_DELIVERED:" + w1 + "%")).isEqualTo(1);
        Map<String, Object> d1 = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "DLV_DELIVERED:" + w1);
        assertThat(d1.get("TEMPLATE_VARIABLE_JSON").toString()).contains(tracking.get(0)).contains("12월 7일").doesNotContain(tracking.get(1));
        deliver(w2, LocalDateTime.of(2026, 12, 7, 11, 30));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class, "DLV_DELIVERED:" + w2)).isEqualTo(1);

        // 발송: 출고 안내는 알림톡 접수, 배송 완료 1은 알림톡이 거절되어 LMS 대체 행으로 (IM-262 A)
        try {
            NotificationTestSupport.deliver(ntfSender, jdbc, ntfCipher, s.orderId(), "DLV_SHIPPED:" + s.shipmentId());
            ntfVendor.prepareSendFailure(NotificationTestSupport.MEMBER_PHONE, "ALIMTALK", "RECIPIENT_REJECTED");
            NotificationTestSupport.deliver(ntfSender, jdbc, ntfCipher, s.orderId(), "DLV_DELIVERED:" + w1);
        } finally {
            ntfVendor.clearPrepared();
        }
        assertThat(jdbc.queryForObject("SELECT NOTIFICATION_SEND_STATUS_CD FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", String.class,
                "DLV_SHIPPED:" + s.shipmentId())).isIn("ACCEPTED", "DELIVERED");
        assertThat(jdbc.queryForList("SELECT CONCAT(NOTIFICATION_CHANNEL_CD, ':', NOTIFICATION_SEND_STATUS_CD) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?"
                + " ORDER BY SEND_ATTEMPT_SN", String.class, "DLV_DELIVERED:" + w1)).hasSize(2).first().asString().startsWith("ALIMTALK:FAILED");
        assertThat(ntfVendor.calls()).anyMatch(c -> c.channelCd().equals("LMS") && c.body().contains(tracking.get(0)) && c.body().contains("배송 완료"));
    }

    // ---------------------------------------------------------------- 배송 완료 입력

    @Test
    @DisplayName("박스 2개: 첫 박스는 출고 일부 배송 완료·주문 상품 그대로, 둘째 박스에서 출고 배송 완료(종결)·주문 상품 배송 완료와 판정 근거 8칸")
    void twoBoxes() {
        Shipped s = shipped(2, 1, 1);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        long w1 = s.waybillIds().get(0), w2 = s.waybillIds().get(1);

        CompletionResult r1 = deliver(w1, LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(r1.shipmentStatusCd()).isEqualTo("PARTIALLY_DELIVERED");
        assertThat(r1.changedOrderItemIds()).isEmpty();
        assertThat(waybill(w1)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 10, 0))
                .containsEntry("MANUAL_DELIVERY_BASIS_CN", "택배사 조회 화면 문 앞 배달")
                .containsEntry("MANUAL_DELIVERY_INPUT_AT", LocalDateTime.of(2026, 12, 7, 12, 0));
        assertThat(l(waybill(w1).get("MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID"))).isEqualTo(7);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");

        CompletionResult r2 = deliver(w2, LocalDateTime.of(2026, 12, 7, 11, 0));
        assertThat(r2.shipmentStatusCd()).isEqualTo("DELIVERED");
        assertThat(r2.changedOrderItemIds()).containsExactly(s.orderItemId());
        Map<String, Object> sh = shipment(s.shipmentId());
        assertThat(sh).containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 11, 0)).containsEntry("CLOSED_AT", LocalDateTime.of(2026, 12, 7, 12, 0));
        assertThat(l(sh.get("DELIVERED_WAYBILL_CNT"))).isEqualTo(2);
        assertThat(shipmentHist(s.shipmentId())).containsExactly("CREATED:->AWAITING_DISPATCH:WAYBILL_ISSUED:0/0",
                "STATUS_CHANGED:AWAITING_DISPATCH>SHIPPED:DISPATCHED:0/2",
                "STATUS_CHANGED:SHIPPED>PARTIALLY_DELIVERED:ADMIN_ACTION:1/2",
                "STATUS_CHANGED:PARTIALLY_DELIVERED>DELIVERED:ADMIN_ACTION:2/2");
        assertThat(jdbc.queryForList("SELECT SOURCE_SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ? AND STATUS_CHANGE_REASON_CD = 'ADMIN_ACTION' ORDER BY SHIPMENT_STATUS_HIST_ID",
                Long.class, s.shipmentId())).containsExactly(w1, w2);

        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 11, 0));
        Map<String, Object> h = itemHist(s.orderItemId()).getLast();
        assertThat(h).containsEntry("BEFORE_STATUS_CD", "SHIPPED").containsEntry("AFTER_STATUS_CD", "DELIVERED")
                .containsEntry("STATUS_CHANGE_REASON_CD", "DELIVERY_UPDATE").containsEntry("DELIVERY_JUDGMENT_TRIGGER_CD", "ADMIN_ENTRY")
                .containsEntry("STATUS_CHANGED_AT", LocalDateTime.of(2026, 12, 7, 11, 0));
        assertThat(l(h.get("DELIVERY_BASIS_SHIPMENT_WAYBILL_ID"))).isEqualTo(w2);
        assertThat(l(h.get("SOURCE_SHIPMENT_ID"))).isEqualTo(s.shipmentId());
        assertThat(List.of(h.get("JUDGMENT_DELIVERED_QTY"), h.get("JUDGMENT_REQUIRED_QTY"), h.get("JUDGMENT_CONTRIBUTING_WAYBILL_CNT"),
                h.get("JUDGMENT_CONFIRMED_SHORTAGE_QTY"), h.get("JUDGMENT_RESHIP_DELIVERED_QTY"), h.get("JUDGMENT_DAMAGE_RESHIP_EXCLUDED_QTY")))
                .containsExactly(2, 2, 2, 0, 0, 0);
        assertThat((String) h.get("STATUS_CHANGE_REASON_CN")).contains("운송장 ID " + w2);
        assertThat(orderStatus(s.orderId())).isEqualTo("DELIVERED");
    }

    @Test
    @DisplayName("입력 검사: 관리자만, 확인 근거 필수, 배송 완료 일시는 출고 일시 ~ 입력 시각, 출발 전 출고·이미 배송 완료인 운송장은 거절 (IM-104 A)")
    void inputChecks() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        code(() -> ActorContext.callAs(Actor.member(MEMBER), () -> completion.markDelivered(w, NOW, "근거")), ErrorCode.ADMIN_ACTOR_REQUIRED);
        code(() -> asWorker(() -> completion.markDelivered(w, NOW, "  ")), ErrorCode.DELIVERY_INPUT_INVALID);
        code(() -> deliver(w, NOW.minusMinutes(1)), ErrorCode.DELIVERY_INPUT_INVALID);                       // 출고 전
        code(() -> deliver(w, LocalDateTime.of(2026, 12, 7, 12, 1)), ErrorCode.DELIVERY_INPUT_INVALID);       // 미래
        assertThat(waybill(w)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "WAYBILL_ISSUED");
        deliver(w, NOW);                                                                                     // 출고 일시와 같으면 받음
        code(() -> deliver(w, NOW), ErrorCode.SHIPMENT_STATE_CONFLICT);

        // 출발 전 출고의 운송장
        clock.set(NOW);
        Shipped t = shipped(1, 1);
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_STATUS_CD = 'AWAITING_DISPATCH', SHIPPED_AT = NULL WHERE SHIPMENT_ID = ?", t.shipmentId());
        code(() -> deliver(t.waybillIds().getFirst(), NOW), ErrorCode.SHIPMENT_STATE_CONFLICT);
        jdbc.update("UPDATE DLV_SHIPMENT SET SHIPMENT_STATUS_CD = 'SHIPPED', SHIPPED_AT = ? WHERE SHIPMENT_ID = ?", NOW, t.shipmentId());
    }

    @Test
    @DisplayName("결품 뒤 다시 판정: 3벌 중 2벌 박스가 12-07 배송 완료, 남은 1벌 피킹 결품이면 배송 완료이고 일시는 박스의 날 (IM-106 A, OC-256 A)")
    void shortageRejudges() {
        Shipped s = shipped(3, 2);
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, s.requestId()))
                .isEqualTo("PARTIALLY_SHIPPED");
        clock.set(LocalDateTime.of(2026, 12, 8, 9, 0));
        deliver(s.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");   // 2 < 3

        String notice = "N" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        assertThat(asWorker(() -> work.reportPickShortage(s.requestItemId(), 1, notice)).done()).isTrue();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 10, 0))
                .containsEntry("CANCELED_QTY", 1);
        Map<String, Object> h = itemHist(s.orderItemId()).getLast();
        assertThat(h).containsEntry("DELIVERY_JUDGMENT_TRIGGER_CD", "CANCEL_QTY_INCREASED").containsEntry("CHANGE_CANCELED_QTY", 1)
                .containsEntry("OUT_OF_STOCK_PROCESS_KEY_VAL", "DLV_PICK:" + s.requestItemId() + ":" + notice)
                .containsEntry("JUDGMENT_REQUIRED_QTY", 2).containsEntry("JUDGMENT_DELIVERED_QTY", 2)
                .containsEntry("STATUS_CHANGED_AT", LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(l(h.get("SOURCE_SHIPMENT_REQUEST_ITEM_ID"))).isEqualTo(s.requestItemId());
        assertThat(orderStatus(s.orderId())).isEqualTo("DELIVERED");
    }

    // ---------------------------------------------------------------- 되돌림 (IM-109 A)

    @Test
    @DisplayName("배송 완료 되돌림: 운송장 송장 발번·수기 칸 비움, 출고 정정 행·수 다시 계산, 주문 상품 배송 완료 → 출고 정정, 다시 넣을 수 있음")
    void revert() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        long deliveredHist = jdbc.queryForObject("SELECT MAX(SHIPMENT_STATUS_HIST_ID) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ?", Long.class, s.shipmentId());

        code(() -> asWorker(() -> completion.revertDelivered(w, "")), ErrorCode.DELIVERY_INPUT_INVALID);
        CompletionResult r = asWorker(() -> completion.revertDelivered(w, "다른 운송장 번호를 보고 잘못 입력"));
        assertThat(r.done()).isTrue();
        assertThat(r.changedOrderItemIds()).containsExactly(s.orderItemId());
        Map<String, Object> wb = waybill(w);
        assertThat(wb.get("SHIPMENT_WAYBILL_STATUS_CD")).isEqualTo("WAYBILL_ISSUED");
        assertThat(Arrays.asList(wb.get("DELIVERED_AT"), wb.get("MANUAL_DELIVERY_BASIS_CN"), wb.get("MANUAL_DELIVERY_INPUT_AT"), wb.get("MANUAL_DELIVERY_INPUT_BY_ADMIN_USER_ID")))
                .containsOnlyNulls();
        Map<String, Object> sh = shipment(s.shipmentId());
        assertThat(sh).containsEntry("SHIPMENT_STATUS_CD", "SHIPPED").containsEntry("DELIVERED_WAYBILL_CNT", 0);
        assertThat(Arrays.asList(sh.get("DELIVERED_AT"), sh.get("CLOSED_AT"))).containsOnlyNulls();
        Map<String, Object> corr = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID DESC LIMIT 1", s.shipmentId());
        assertThat(corr).containsEntry("HISTORY_EVENT_TYPE_CD", "CORRECTION").containsEntry("BEFORE_STATUS_CD", "DELIVERED").containsEntry("AFTER_STATUS_CD", "SHIPPED")
                .containsEntry("STATUS_CORRECTION_TYPE_CD", "ADMIN_ENTRY_ERROR").containsEntry("STATUS_CHANGE_REASON_CN", "다른 운송장 번호를 보고 잘못 입력");
        assertThat(l(corr.get("CORRECTED_SHIPMENT_STATUS_HIST_ID"))).isEqualTo(deliveredHist);

        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("DELIVERED_AT", null);
        Map<String, Object> h = itemHist(s.orderItemId()).getLast();
        assertThat(h).containsEntry("BEFORE_STATUS_CD", "DELIVERED").containsEntry("AFTER_STATUS_CD", "SHIPPED")
                .containsEntry("STATUS_CHANGE_REASON_CD", "CORRECTION").containsEntry("STATUS_CORRECTION_TYPE_CD", "ADMIN_ENTRY_ERROR");
        assertThat(orderStatus(s.orderId())).isEqualTo("SHIPPED");

        clock.set(LocalDateTime.of(2026, 12, 8, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 8, 9, 0));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 8, 9, 0));
    }

    @Test
    @DisplayName("구매 확정 뒤 되돌림은 바꾸지 않고 운송장을 예외 수동 처리(OTHER)로 올린다")
    void revertAfterConfirmFlags() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        ActorContext.runAs(Actor.member(MEMBER), () -> confirm.confirmByCustomer(MEMBER, s.orderNo(), s.orderItemNo()));
        CompletionResult r = asWorker(() -> completion.revertDelivered(w, "잘못 입력"));
        assertThat(r.done()).isFalse();
        assertThat(r.blockedReasonCd()).isEqualTo("PURCHASE_CONFIRMED");
        assertThat(waybill(w)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "DELIVERED").containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "OTHER")
                .containsEntry("MANUAL_CHECK_FLAGGED_AT", LocalDateTime.of(2026, 12, 7, 12, 0)).containsEntry("MANUAL_CHECK_RESOLVED_AT", null);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
    }

    // ---------------------------------------------------------------- 구매 확정

    @Test
    @DisplayName("자동 구매 확정: 12-07 배송 완료는 12-14 02:00에는 그대로, 12-15 02:00 배치가 확정하고 기준 일시·기준 이력 행·배치 실행 ID를 남긴다 (IM-110 A)")
    void autoConfirmBoundary() {
        Shipped s = shipped(1, 1);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(s.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
        long deliveredHist = l(itemHist(s.orderItemId()).getLast().get("ORDER_ITEM_STATUS_HIST_ID"));

        clock.set(LocalDateTime.of(2026, 12, 14, 2, 0));
        BatchRunRow early = confirm.autoConfirm();
        assertThat(early.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");

        clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
        BatchRunRow run = confirm.autoConfirm();
        assertThat(run.successCnt).isEqualTo(1);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED")
                .containsEntry("PURCHASE_CONFIRMATION_METHOD_CD", "AUTO").containsEntry("PURCHASE_CONFIRMED_AT", LocalDateTime.of(2026, 12, 15, 2, 0));
        Map<String, Object> h = itemHist(s.orderItemId()).getLast();
        assertThat(h).containsEntry("STATUS_CHANGE_REASON_CD", "AUTO_CONFIRMATION")
                .containsEntry("AUTO_CONFIRM_BASIS_DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(l(h.get("AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID"))).isEqualTo(deliveredHist);
        assertThat(l(h.get("SOURCE_BATCH_RUN_ID"))).isEqualTo(run.batchRunId);
        assertThat(orderStatus(s.orderId())).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("늦게 안 배송 완료: 12-07에 도착한 것을 12-17 02:01에 넣으면 48시간이 1분 모자란 12-19 02:00에는 그대로, 12-20 02:00에 확정한다. 저장한 예정일도 12-20이라 고객 화면에 지난 날이 나오지 않고 매일 검증도 걸리지 않는다. 같은 완료를 다시 넣어도 늘지 않는다 (DC-277 B, STB-126)")
    void autoConfirmWaitsAfterLateNotice() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 17, 2, 1));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(item(s.orderItemId()).get("AUTO_PURCHASE_CONFIRM_DUE_DT")).as("도착 + 8일은 12-15지만 12-17에 알았다").hasToString("2026-12-20");
        int n = itemHist(s.orderItemId()).size();
        clock.set(LocalDateTime.of(2026, 12, 18, 9, 0));
        assertThatThrownBy(() -> deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0))).isInstanceOf(BusinessException.class);
        assertThat(itemHist(s.orderItemId())).hasSize(n);

        clock.set(LocalDateTime.of(2026, 12, 19, 2, 0));
        BatchRunRow early = confirm.autoConfirm();
        assertThat(early.batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        assertThat(itemHist(s.orderItemId())).hasSize(n);

        clock.set(LocalDateTime.of(2026, 12, 20, 2, 0));
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 10, 0));
    }

    @Test
    @DisplayName("잘못 넣은 배송 완료를 되돌렸다가 다시 넣으면 다시 넣은 때부터 48시간을 센다. 예정일은 48시간이 되는 날의 다음 날이다 (DC-277 B, STB-126)")
    void autoConfirmCountsFromReentry() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        clock.set(LocalDateTime.of(2026, 12, 14, 9, 0));
        asWorker(() -> completion.revertDelivered(w, "다른 운송장 번호를 보고 잘못 입력"));
        clock.set(LocalDateTime.of(2026, 12, 15, 0, 30));   // 자정~02:00에 넣으면 48시간 뒤의 02:00 배치에는 아직 확정하지 않는다
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));   // 배송 완료 일시가 처음과 같아도
        assertThat(item(s.orderItemId()).get("AUTO_PURCHASE_CONFIRM_DUE_DT")).as("다시 넣은 12-15 00:30 + 48시간 = 12-17, 그 다음 날").hasToString("2026-12-18");

        clock.set(LocalDateTime.of(2026, 12, 16, 2, 0));   // 처음 넣은 때(12-07)로 세면 확정되는 날
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        clock.set(LocalDateTime.of(2026, 12, 17, 2, 0));
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).as("48시간은 됐지만 예정일 전").containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        clock.set(LocalDateTime.of(2026, 12, 18, 2, 0));
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("큰 DB 예행 도구가 맞게 세는지: 배송 완료 1건을 세 번 돌려 확정은 한 번, 다른 상품은 그대로")
    void rehearsal() {
        Shipped s = shipped(1, 1);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(s.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
        var r = com.shop.demo.ConfirmRehearsal.rehearse(jdbc, confirm, clock::set, true);
        r.forEach((k, v) -> System.out.println("[확정예행] " + k + " = " + v));
        assertThat(r).containsEntry("이력이 두 번 생긴 상품", 0L).containsEntry("배송 완료가 아니던 상품에 생긴 이력", 0L).containsEntry("배송 완료가 아니던 상품이 그대로", true).containsEntry("예정일보다 이른 확정", 0L);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
        assertThat((Long) r.get("새 확정 이력")).isEqualTo(r.get("이제 확정된 상품"));
        var again = com.shop.demo.ConfirmRehearsal.rehearse(jdbc, confirm, clock::set, false);   // 남긴 처음 상태에 이어서
        again.forEach((k, v) -> System.out.println("[확정예행 이어서] " + k + " = " + v));
        assertThat(again).containsEntry("이어서 센 것", true).containsEntry("새 확정 이력", r.get("새 확정 이력")).containsEntry("이력이 두 번 생긴 상품", 0L).containsEntry("배송 완료가 아니던 상품이 그대로", true);
    }

    @Test
    @DisplayName("고객 구매 확정: 출고 상태면 409, 배송 완료면 확정(CUSTOMER_ACTION), 다시 눌러도 그대로, 다른 회원은 404 (IM-112 A)")
    void customerConfirm() {
        Shipped s = shipped(1, 1);
        Runnable byMe = () -> ActorContext.runAs(Actor.member(MEMBER), () -> confirm.confirmByCustomer(MEMBER, s.orderNo(), s.orderItemNo()));
        code(byMe, ErrorCode.ORDER_ITEM_NOT_CONFIRMABLE);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(s.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
        clock.set(LocalDateTime.of(2026, 12, 8, 9, 0));
        byMe.run();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED").containsEntry("PURCHASE_CONFIRMATION_METHOD_CD", "CUSTOMER")
                .containsEntry("PURCHASE_CONFIRMED_AT", LocalDateTime.of(2026, 12, 8, 9, 0));
        assertThat(itemHist(s.orderItemId()).getLast()).containsEntry("STATUS_CHANGE_REASON_CD", "CUSTOMER_ACTION");
        int n = itemHist(s.orderItemId()).size();
        byMe.run();
        assertThat(itemHist(s.orderItemId())).hasSize(n);
        code(() -> ActorContext.runAs(Actor.member(2), () -> confirm.confirmByCustomer(2, s.orderNo(), s.orderItemNo())), ErrorCode.ORDER_NOT_FOUND);
        assertThat(orderStatus(s.orderId())).isEqualTo("COMPLETED");
    }

    // ---------------------------------------------------------------- 자동 구매 확정 예정일 (OC-396 A, STB-126)

    /** 정책값을 바꾸고 바로 읽게 한다. 시험 끝에 7로 되돌린다 */
    private void confirmDays(int days) {
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = ? WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = 'AUTO_PURCHASE_CONFIRM_DAYS'", String.valueOf(days));
        codes.reload();
    }

    private String due(Shipped s) {
        return jdbc.queryForObject("SELECT CAST(AUTO_PURCHASE_CONFIRM_DUE_DT AS CHAR) FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", String.class, s.orderItemId());
    }

    private String status(Shipped s) { return (String) item(s.orderItemId()).get("ORDER_ITEM_STATUS_CD"); }

    private java.time.LocalDate seen(Shipped s) { return orderQuery.detail(MEMBER, s.orderNo()).items.getFirst().autoPurchaseConfirmDueDt; }

    @Test
    @DisplayName("예정일: 14일일 때 받은 고객은 기준이 7일로 줄어도 14일 그대로, 줄인 뒤 받은 고객만 7일. 늘려도 이미 정한 날은 그대로")
    void dueKeepsPolicyOfDelivery() {
        try {
            confirmDays(14);
            Shipped a = shipped(1, 1);
            clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
            deliver(a.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
            assertThat(due(a)).isEqualTo("2026-12-22");
            confirmDays(7);
            clock.set(NOW);
            Shipped b = shipped(1, 1);
            clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
            deliver(b.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
            assertThat(due(b)).isEqualTo("2026-12-15");
            assertThat(seen(b)).isEqualTo("2026-12-15");
            confirmDays(30);
            assertThat(due(b)).isEqualTo("2026-12-15");
            confirmDays(7);
            clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
            assertThat(confirm.autoConfirm().successCnt).isEqualTo(1);
            assertThat(status(b)).isEqualTo("PURCHASE_CONFIRMED");
            assertThat(status(a)).isEqualTo("DELIVERED");
            assertThat(seen(b)).as("확정된 뒤에는 보이지 않음").isNull();
            assertThat(due(b)).isEqualTo("2026-12-15");
            clock.set(LocalDateTime.of(2026, 12, 22, 2, 0));
            confirm.autoConfirm();
            assertThat(status(a)).isEqualTo("PURCHASE_CONFIRMED");
        } finally {
            confirmDays(7);
        }
    }

    @Test
    @DisplayName("예정일: 배송 완료를 되돌려도 남고, 그사이 기준이 줄어도 다시 완료되면 늦은 날. 되돌린 동안에는 예정일이 지나도 확정하지 않는다")
    void dueSurvivesRevert() {
        try {
            confirmDays(14);
            Shipped s = shipped(1, 1);
            long w = s.waybillIds().getFirst();
            clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
            deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
            asWorker(() -> completion.revertDelivered(w, "다른 운송장"));
            assertThat(due(s)).isEqualTo("2026-12-22");
            assertThat(seen(s)).isNull();
            confirmDays(7);
            clock.set(LocalDateTime.of(2026, 12, 8, 12, 0));
            deliver(w, LocalDateTime.of(2026, 12, 8, 9, 0));
            assertThat(due(s)).as("새로 센 12-16보다 남은 12-22가 늦다").isEqualTo("2026-12-22");
            asWorker(() -> completion.revertDelivered(w, "날짜 잘못"));
            clock.set(LocalDateTime.of(2026, 12, 23, 2, 0));
            confirm.autoConfirm();
            assertThat(status(s)).as("되돌린 동안 예정일이 지남").isEqualTo("SHIPPED");
            clock.set(LocalDateTime.of(2026, 12, 23, 12, 0));
            deliver(w, LocalDateTime.of(2026, 12, 8, 9, 0));
            assertThat(due(s)).as("지난 12-22를 그대로 보이지 않고, 다시 안 12-23 12시부터 48시간이 지난 다음 날").isEqualTo("2026-12-26");
            asWorker(() -> completion.revertDelivered(w, "날짜 잘못"));
            deliver(w, LocalDateTime.of(2026, 12, 20, 9, 0));
            assertThat(due(s)).as("새로 센 날이 늦으면 그날").isEqualTo("2026-12-28");
        } finally {
            confirmDays(7);
        }
    }

    @Test
    @DisplayName("예정일: 예외 상품을 되돌렸다 다시 완료하면 더 늦은 예외 날짜는 지키고 근거는 정책으로 바뀐다 (OC-398 A)")
    void exceptionRedelivered() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 10, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = '2027-01-07', AUTO_PURCHASE_CONFIRM_BASIS_CD = 'MAX_PERIOD_EXCEPTION' WHERE ORDER_ITEM_ID = ?", s.orderItemId());
        asWorker(() -> completion.revertDelivered(w, "날짜 잘못"));
        assertThat(item(s.orderItemId())).containsEntry("AUTO_PURCHASE_CONFIRM_BASIS_CD", "MAX_PERIOD_EXCEPTION");
        deliver(w, LocalDateTime.of(2026, 12, 10, 9, 0));
        assertThat(due(s)).isEqualTo("2027-01-07");
        assertThat(item(s.orderItemId())).containsEntry("AUTO_PURCHASE_CONFIRM_BASIS_CD", "POLICY_AT_DELIVERY");
        // 보류로 미룬 날이 남으면 근거도 남고, 새로 센 날이 더 늦으면 정책으로 바뀐다 (OC-400 A)
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_BASIS_CD = 'HOLD_EXTENDED' WHERE ORDER_ITEM_ID = ?", s.orderItemId());
        asWorker(() -> completion.revertDelivered(w, "날짜 잘못"));
        deliver(w, LocalDateTime.of(2026, 12, 9, 9, 0));
        assertThat(due(s)).isEqualTo("2027-01-07");
        assertThat(item(s.orderItemId())).containsEntry("AUTO_PURCHASE_CONFIRM_BASIS_CD", "HOLD_EXTENDED");
        asWorker(() -> completion.revertDelivered(w, "날짜 잘못"));
        clock.set(LocalDateTime.of(2027, 1, 5, 12, 0));
        deliver(w, LocalDateTime.of(2027, 1, 5, 9, 0));
        assertThat(due(s)).isEqualTo("2027-01-13");
        assertThat(item(s.orderItemId())).containsEntry("AUTO_PURCHASE_CONFIRM_BASIS_CD", "POLICY_AT_DELIVERY");
    }

    @Test
    @DisplayName("예정일: 나눠 배송하면 마지막 박스가 도착한 날부터 센다. 배치가 며칠 멈췄다 두 번 돌아도 확정은 한 번")
    void dueOnSplitAndRerun() {
        Shipped s = shipped(2, 1, 1);
        clock.set(LocalDateTime.of(2026, 12, 9, 12, 0));
        deliver(s.waybillIds().get(0), LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(due(s)).isNull();
        deliver(s.waybillIds().get(1), LocalDateTime.of(2026, 12, 9, 11, 0));
        assertThat(due(s)).isEqualTo("2026-12-17");
        clock.set(LocalDateTime.of(2026, 12, 16, 2, 0));
        confirm.autoConfirm();
        assertThat(status(s)).isEqualTo("DELIVERED");
        clock.set(LocalDateTime.of(2026, 12, 20, 2, 0));
        assertThat(confirm.autoConfirm().successCnt).isEqualTo(1);
        int n = itemHist(s.orderItemId()).size();
        clock.set(LocalDateTime.of(2026, 12, 21, 2, 0));
        assertThat(confirm.autoConfirm().successCnt).isZero();
        assertThat(itemHist(s.orderItemId())).hasSize(n);
        assertThat(status(s)).isEqualTo("PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("예정일: 보류 중인 주문은 날이 지나도 자동 확정하지 않고 고객에게 날짜도 보이지 않는다. 풀리면 다음 실행에서 확정")
    void heldOrderIsNotConfirmed() {
        Shipped s = shipped(1, 1);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(s.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
        // 보류는 출고 전 상품이 남은 주문에만 걸 수 있다. 일부만 먼저 도착한 주문의 모습을 보류 칸만 채워 만든다
        jdbc.update("UPDATE ORD_ORDER SET HELD_AT = '2026-12-08 09:00:00', HOLD_REASON_CD = 'CUSTOMER_REQUEST', HOLD_RELEASED_AT = NULL, HOLD_RELEASE_REASON_CD = NULL WHERE ORDER_ID = ?", s.orderId());
        assertThat(seen(s)).isNull();
        clock.set(LocalDateTime.of(2026, 12, 20, 2, 0));
        confirm.autoConfirm();
        assertThat(status(s)).isEqualTo("DELIVERED");
        jdbc.update("UPDATE ORD_ORDER SET HOLD_RELEASED_AT = '2026-12-20 10:00:00', HOLD_RELEASE_REASON_CD = 'REVIEW_CLEARED' WHERE ORDER_ID = ?", s.orderId());
        assertThat(seen(s)).isEqualTo("2026-12-15");
        clock.set(LocalDateTime.of(2026, 12, 21, 2, 0));
        confirm.autoConfirm();
        assertThat(status(s)).isEqualTo("PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("예정일: 기준을 몰라 V47이 예외로 저장한 옛 상품만 배송 완료 + 31일. 보통 상품과 섞인 배치에서 따로 확정되고 근거가 이력에 구분된다 (OC-398 A)")
    void unknownBasisWaits31Days() {
        Shipped old = shipped(1, 1);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(old.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = '2027-01-07', AUTO_PURCHASE_CONFIRM_BASIS_CD = 'MAX_PERIOD_EXCEPTION' WHERE ORDER_ITEM_ID = ?", old.orderItemId());
        assertThat(seen(old)).isEqualTo("2027-01-07");
        clock.set(NOW);
        Shipped normal = shipped(1, 1);
        clock.set(LocalDateTime.of(2026, 12, 30, 12, 0));
        deliver(normal.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 29, 10, 0));
        assertThat(due(normal)).isEqualTo("2027-01-06");

        clock.set(LocalDateTime.of(2027, 1, 6, 2, 0));
        assertThat(confirm.autoConfirm().successCnt).isEqualTo(1);
        assertThat(status(normal)).isEqualTo("PURCHASE_CONFIRMED");
        assertThat(status(old)).as("31일째 전날").isEqualTo("DELIVERED");
        assertThat(itemHist(normal.orderItemId()).getLast().get("STATUS_CHANGE_REASON_CN")).isNull();
        clock.set(LocalDateTime.of(2027, 1, 7, 2, 0));
        assertThat(confirm.autoConfirm().successCnt).isEqualTo(1);
        assertThat(status(old)).isEqualTo("PURCHASE_CONFIRMED");
        assertThat(itemHist(old.orderItemId()).getLast()).containsEntry("STATUS_CHANGE_REASON_CN", PurchaseConfirmService.UNKNOWN_BASIS);
        assertThat(item(old.orderItemId())).containsEntry("AUTO_PURCHASE_CONFIRM_BASIS_CD", "MAX_PERIOD_EXCEPTION");
        assertThat(item(normal.orderItemId())).containsEntry("AUTO_PURCHASE_CONFIRM_BASIS_CD", "POLICY_AT_DELIVERY");
    }

    // ---------------------------------------------------------------- 동시성 (IM-113 A)

    @Test
    @DisplayName("동시성: 자동 구매 확정과 배송 완료 되돌림이 같은 주문 상품에 함께 오면 주문 행 잠금으로 한쪽만 반영된다")
    void autoConfirmVsRevert() throws Exception {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<BatchRunRow> a = ex.submit(() -> { go.await(); return confirm.autoConfirm(); });
            Future<CompletionResult> b = ex.submit(() -> { go.await(); return asWorker(() -> completion.revertDelivered(w, "잘못 입력")); });
            go.countDown();
            a.get(60, TimeUnit.SECONDS);
            CompletionResult rb = b.get(60, TimeUnit.SECONDS);
            String st = (String) item(s.orderItemId()).get("ORDER_ITEM_STATUS_CD");
            String ws = (String) waybill(w).get("SHIPMENT_WAYBILL_STATUS_CD");
            if (rb.done()) {
                assertThat(st).isEqualTo("SHIPPED");
                assertThat(ws).isEqualTo("WAYBILL_ISSUED");
            } else {
                assertThat(st).isEqualTo("PURCHASE_CONFIRMED");
                assertThat(ws).isEqualTo("DELIVERED");
                assertThat(waybill(w).get("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD")).isEqualTo("OTHER");
            }
        } finally {
            ex.shutdownNow();
        }
    }

    @Test
    @DisplayName("동시성: 같은 출고의 두 박스를 함께 넣어도 출고 수·상태가 맞고 주문 상품 배송 완료 이력은 한 번")
    void twoBoxesConcurrently() throws Exception {
        Shipped s = shipped(2, 1, 1);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            List<Future<CompletionResult>> fs = new ArrayList<>();
            for (long w : s.waybillIds())
                fs.add(ex.submit(() -> { go.await(); return deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0)); }));
            go.countDown();
            for (Future<CompletionResult> f : fs) assertThat(f.get(60, TimeUnit.SECONDS).done()).isTrue();
        } finally {
            ex.shutdownNow();
        }
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_WAYBILL_CNT", 2);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        assertThat(itemHist(s.orderItemId()).stream().filter(h -> "DELIVERED".equals(h.get("AFTER_STATUS_CD"))).count()).isEqualTo(1);
    }
}
