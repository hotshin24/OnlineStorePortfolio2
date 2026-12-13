package com.shop.order;

import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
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
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderHoldService;
import com.shop.order.service.PurchaseConfirmService;
import com.shop.order.service.WithdrawalReturnService;
import com.shop.order.service.WithdrawalReturnService.ReturnRequest;
import com.shop.order.service.WithdrawalReturnService.ReturnResult;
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
 * 1차 고객 출고 전 취소와 청약철회 반품 확인 (주문 OC-370 A~OC-372 A, 결제 PYC-218 A·PYC-219 B, 재고 IC-544 A, 구현 IM-386 A~IM-394 A),
 * 1차 도착 예정일 (배송 DC-231 A, 구현 IM-393 A). 회원 1이 코트 블랙 M(SKU 1)을 산다. 시각은 2026-12-06(일) 12:00부터 테스트가 옮긴다.
 * 모두 커밋되므로 끝나면 이번 행을 지우고 현재고·작업 행을 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, CustomerCancelReturnTest.Clocks.class})
class CustomerCancelReturnTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1;
    static final Actor WORKER = Actor.admin(21);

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
    @Autowired FieldCipher ntfCipher;
    @Autowired MovableClock clock;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired PurchaseConfirmService confirm;
    @Autowired OrderCancelService cancel;
    @Autowired WithdrawalReturnService returns;
    @Autowired OrderHoldService holds;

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
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_SELLABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT * FROM SYS_BATCH_JOB WHERE JOB_CD IN ('ORD_AUTO_PURCHASE_CONFIRM', 'PAY_REFUND_PROCESS', 'PAY_CANCEL_INQUIRY')");
    }

    @AfterEach
    void restore() {
        clock.set(NOW);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedgerId);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExceptionId);
        String reship = "SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE REQUEST_REASON_CD = 'MISSING_RESHIP' AND SHIPMENT_REQUEST_ID IN (" + reqs + ")";
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ") AND AUTO_CONFIRM_BASIS_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_ID > ? AND CORRECTED_STATUS_HIST_ID IS NOT NULL", maxShipmentId);
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ") AND RELEASED_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID"
                + " WHERE c.SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE REQUEST_REASON_CD = 'MISSING_RESHIP' AND ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_ID > ? AND CORRECTED_STATUS_HIST_ID IS NOT NULL", maxShipmentId);
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE wi FROM DLV_WAYBILL_ITEM wi JOIN DLV_WAYBILL w ON w.WAYBILL_ID = wi.WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_WAYBILL WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ") AND RELEASED_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM DLV_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE d FROM PAY_PAYMENT_CANCEL_DETAIL d JOIN PAY_PAYMENT_CANCEL c ON c.PAYMENT_CANCEL_ID = d.PAYMENT_CANCEL_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_CANCEL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ") AND AUTO_CONFIRM_BASIS_STATUS_HIST_ID IS NOT NULL");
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
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, DEFECTIVE_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_SELLABLE_AT = ?, SOLD_OUT_AT = ?,"
                            + " STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("DEFECTIVE_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_SELLABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_OUTBOUND_AT"), r.get("STOCK_ID"));
        for (Map<String, Object> j : savedJobs)
            jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = ?, CURRENT_BATCH_RUN_ID = ?, LAST_ALERTED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE BATCH_JOB_ID = ?",
                    j.get("LOCK_EXPIRES_AT"), j.get("LOCK_OWNER_INSTANCE_NM"), j.get("CURRENT_BATCH_RUN_ID"), j.get("LAST_ALERTED_AT"),
                    j.get("UPDATED_BY_TYPE_CD"), j.get("UPDATED_BY"), j.get("UPDATED_AT"), j.get("BATCH_JOB_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    record Paid(long orderId, String orderNo, long orderItemId, String orderItemNo, long requestId, long requestItemId, long paymentId, long amount) {}

    /** 회원 1이 코트 블랙 M을 qty벌 사서 결제하고 계약 서면까지 교부 */
    private Paid paid(int qty) {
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
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);
        Map<String, Object> oi = jdbc.queryForMap("SELECT ORDER_ITEM_ID, ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", orderId);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long payId = jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", Long.class, orderId);
        return new Paid(orderId, orderNo, l(oi.get("ORDER_ITEM_ID")), (String) oi.get("ORDER_ITEM_NO"), req, reqItem, payId, amount);
    }

    /** 한 박스로 보내 at에 출발 */
    private long ship(Paid p, int qty, LocalDateTime at) {
        clock.set(at);
        assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(p.requestId())));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(p.requestItemId(), qty)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        return w.waybillId();
    }

    /** 2벌을 12-06 12:00에 출발, 12-07 10:00 배송 완료 */
    private Paid deliveredTwo() {
        Paid p = paid(2);
        long w = ship(p, 2, NOW);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
        assertThat(item(p.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        return p;
    }

    private ReturnResult giveBack(Paid p, int qty, int normal, int defective, LocalDateTime receivedAt, LocalDate arrivedDt) {
        long ver = l(item(p.orderItemId()).get("ROW_VERSION_NO"));
        return asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(qty, normal, defective, "PHONE", receivedAt, arrivedDt, "단순 변심", ver)));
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

    private void cancelAsMember(String orderNo) {
        ActorContext.callAs(Actor.member(MEMBER), () -> { cancel.cancelByCustomer(MEMBER, orderNo); return null; });
    }

    private Map<String, Object> item(long orderItemId) {
        return jdbc.queryForMap("SELECT * FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItemId);
    }

    private String orderStatus(long orderId) {
        return jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId);
    }

    private List<Map<String, Object>> refunds(long orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? ORDER BY REFUND_REQUEST_ID", orderId);
        rows.forEach(r -> r.replaceAll((k, v) -> v instanceof java.sql.Date d ? d.toLocalDate() : v));
        return rows;
    }

    private Map<String, Object> stock(long skuId, String role) {
        return jdbc.queryForMap("SELECT s.STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY FROM INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = s.WAREHOUSE_ID"
                + " WHERE s.SKU_ID = ? AND w.WAREHOUSE_ROLE_CD = ?", skuId, role);
    }

    private long itemPaymentAmt(long orderItemId) {
        return jdbc.queryForObject("SELECT ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, orderItemId);
    }

    private long orderVer(long orderId) {
        return jdbc.queryForObject("SELECT ROW_VERSION_NO FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
    }

    private Map<String, Object> request(long requestId) {
        return jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", requestId);
    }

    private OrderHoldService.Done hold(Paid p, String reason, String memo) {
        return asWorker(() -> holds.hold(p.orderNo(), reason, memo, orderVer(p.orderId())));
    }

    private OrderHoldService.Done unhold(Paid p, String reason) {
        return asWorker(() -> holds.release(p.orderNo(), reason, null, orderVer(p.orderId()), 21));
    }

    private int notices(String typeCd, String key) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = ? AND SEND_KEY_VAL = ?", Integer.class, typeCd, key);
    }

    private static OrderCreateRequest.Address newAddress() {
        return new OrderCreateRequest.Address("이수령", "010-9876-5432", "03925", "서울특별시 마포구 월드컵로 240", null,
                "2층 사무실", "SECURITY_OFFICE", "PASSWORD", "1234#", "경비실에 맡겨 주세요", "1144012700");
    }

    private static void code(Runnable r, ErrorCode expected) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(expected));
    }

    // ---------------------------------------------------------------- 고객 출고 전 취소 (OC-370 A, IM-388 A·IM-389 B)

    @Test
    @DisplayName("출고 대기 주문 취소: 주문 상품·주문 취소(CUSTOMER_ACTION), 출고 요청 취소(ORDER_CANCELED), 확보 해제(DLV_REQ 키), 환불 요청 CANCEL 전액·기산일 오늘, 다시 누르면 200·환불 1건")
    void cancelReady() {
        Map<String, Object> before = stock(1, "FULFILLMENT");
        Paid p = paid(2);
        cancelAsMember(p.orderNo());
        assertThat(item(p.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "CANCELED").containsEntry("CANCELED_QTY", 2);
        assertThat(orderStatus(p.orderId())).isEqualTo("ALL_CANCELED");
        Map<String, Object> h = jdbc.queryForMap("SELECT * FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? ORDER BY ORDER_ITEM_STATUS_HIST_ID DESC LIMIT 1", p.orderItemId());
        assertThat(h).containsEntry("PREVIOUS_STATUS_CD", "SHIPMENT_REQUESTED").containsEntry("NEW_STATUS_CD", "CANCELED")
                .containsEntry("STATUS_CHANGE_REASON_CD", "CUSTOMER_ACTION").containsEntry("CREATED_BY_TYPE_CD", "MEMBER");
        assertThat(jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", p.requestId()))
                .containsEntry("SHIPMENT_REQUEST_STATUS_CD", "CANCELED").containsEntry("SHIPMENT_REQUEST_CANCEL_REASON_CD", "ORDER_CANCELED")
                .containsEntry("CANCELED_AT", NOW);
        assertThat(jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", p.requestItemId()))
                .containsEntry("CANCELED_QTY", 2).containsEntry("LAST_CANCEL_REASON_CD", "ORDER_CANCELED");
        assertThat(jdbc.queryForMap("SELECT e.* FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID"
                + " WHERE c.ORDER_ITEM_ID = ?", p.orderItemId()))
                .containsEntry("RELEASE_REASON_CD", "ORDER_CANCELED").containsEntry("EVENT_KEY_VAL", "DLV_REQ:" + p.requestItemId() + ":2")
                .containsEntry("BEFORE_STATUS_CD", "ALLOCATED").containsEntry("AFTER_STATUS_CD", "CLOSED");
        assertThat(stock(1, "FULFILLMENT")).containsEntry("ALLOCATED_QTY", before.get("ALLOCATED_QTY")).containsEntry("NORMAL_QTY", before.get("NORMAL_QTY"));
        List<Map<String, Object>> rs = refunds(p.orderId());
        assertThat(rs).hasSize(1);
        assertThat(rs.getFirst()).containsEntry("REFUND_REQUEST_KEY_VAL", "CANCEL:" + p.orderId() + ":" + p.paymentId())
                .containsEntry("PAYMENT_REFUND_REASON_CD", "CUSTOMER_WITHDRAWAL_REFUND")
                .containsEntry("REFUND_BASE_DT", LocalDate.of(2026, 12, 6)).containsEntry("REFUND_DUE_DT", LocalDate.of(2026, 12, 9));
        assertThat(l(rs.getFirst().get("REFUND_TOTAL_AMT"))).isEqualTo(p.amount());
        // 커밋 뒤 환불 처리기가 PG 취소를 보낸다 (취소 사유 CUSTOMER_WITHDRAWAL_CANCEL)
        assertThat(jdbc.queryForObject("SELECT PAYMENT_CANCEL_REASON_CD FROM PAY_PAYMENT_CANCEL WHERE PAYMENT_ID = ?", String.class, p.paymentId()))
                .isEqualTo("CUSTOMER_WITHDRAWAL_CANCEL");
        // 두 번 누름: 그대로 200, 환불 요청은 1건
        cancelAsMember(p.orderNo());
        assertThat(refunds(p.orderId())).hasSize(1);
    }

    @Test
    @DisplayName("재고 입고 대기(보관 센터 확보) 주문도 취소된다 (IM-389 B): 부산 할당이 풀림")
    void cancelWaitingStock() {
        long ich = l(stock(1, "FULFILLMENT").get("STOCK_ID"));
        jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY, SOLD_OUT_AT = ? WHERE STOCK_ID = ?", NOW, ich);
        Map<String, Object> bsnBefore = stock(1, "STORAGE");
        Paid p = paid(1);
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, p.requestId()))
                .isEqualTo("WAITING_STOCK");
        cancelAsMember(p.orderNo());
        assertThat(item(p.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "CANCELED");
        assertThat(stock(1, "STORAGE")).containsEntry("ALLOCATED_QTY", bsnBefore.get("ALLOCATED_QTY"));
        assertThat(refunds(p.orderId())).hasSize(1);
    }

    @Test
    @DisplayName("작업 지시 뒤에는 409 ORDER_NOT_CANCELABLE이고 아무것도 바뀌지 않는다, 결제 전 주문도 409 (IM-389 B)")
    void cancelRejected() {
        Paid p = paid(1);
        assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        code(() -> cancelAsMember(p.orderNo()), ErrorCode.ORDER_NOT_CANCELABLE);
        assertThat(item(p.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPMENT_REQUESTED");
        assertThat(refunds(p.orderId())).isEmpty();

        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        String pending = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), p.amount(), ad, "TERMS-2026-11")).orderNo();
        code(() -> cancelAsMember(pending), ErrorCode.ORDER_NOT_CANCELABLE);
    }

    // ---------------------------------------------------------------- 1차 도착 예정일 (DC-231 A, IM-393 A)

    @Test
    @DisplayName("출발 확정이 운송장 도착 예정일을 채운다: 12-06(일) 출발, 일반 지역 2영업일 → 12-08(화)")
    void expectedDeliveryDate() {
        Paid p = paid(1);
        long w = ship(p, 1, NOW);
        assertThat(jdbc.queryForObject("SELECT EXPECTED_DELIVERY_DT FROM DLV_WAYBILL WHERE WAYBILL_ID = ?", LocalDate.class, w)).isEqualTo(LocalDate.of(2026, 12, 8));
    }

    // ---------------------------------------------------------------- 반품 확인 (OC-371 A·OC-372 A, IM-390 A~IM-392 A)

    @Test
    @DisplayName("반품 확인 1벌 정상 → 1벌 불량: 1회차는 상태 그대로·환불 분담액 절반, 2회차는 RETURNED·ADMIN_ACTION·남은 금액, 원장 WITHDRAW_RETURN·출고 처리 칸, 기산일 = 도착 일자")
    void returnPartialThenAll() {
        Paid p = deliveredTwo();
        Map<String, Object> before = stock(1, "FULFILLMENT");
        long share = itemPaymentAmt(p.orderItemId());
        ReturnResult r1 = giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
        assertThat(r1.seq()).isEqualTo(1);
        assertThat(r1.orderItemStatusCd()).isEqualTo("DELIVERED");
        assertThat(item(p.orderItemId())).containsEntry("RETURNED_QTY", 1).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        assertThat(r1.refundAmt()).isEqualTo(Math.floorDiv(share, 2));
        Map<String, Object> led = jdbc.queryForMap("SELECT * FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID = ?", r1.stockLedgerId());
        assertThat(led).containsEntry("STOCK_LEDGER_REASON_CD", "CUSTOMER_WITHDRAWAL_RETURN").containsEntry("NORMAL_DELTA_QTY", 1)
                .containsEntry("DEFECTIVE_DELTA_QTY", 0).containsEntry("LEDGER_KEY_VAL", "WITHDRAW_RETURN:" + p.orderItemId() + ":1:" + before.get("STOCK_ID"));
        assertThat(led.get("SHIPMENT_ID")).isNotNull();
        assertThat(refunds(p.orderId()).getFirst()).containsEntry("REFUND_REQUEST_KEY_VAL", "WITHDRAW:" + p.orderItemId() + ":1")
                .containsEntry("REFUND_BASE_DT", LocalDate.of(2026, 12, 7));

        ReturnResult r2 = giveBack(p, 1, 0, 1, LocalDateTime.of(2026, 12, 7, 11, 30), LocalDate.of(2026, 12, 7));
        assertThat(r2.seq()).isEqualTo(2);
        assertThat(r2.orderItemStatusCd()).isEqualTo("RETURNED");
        assertThat(r2.refundAmt()).isEqualTo(share - Math.floorDiv(share, 2));
        assertThat(orderStatus(p.orderId())).isEqualTo("ALL_RETURNED");
        Map<String, Object> h = jdbc.queryForMap("SELECT * FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? ORDER BY ORDER_ITEM_STATUS_HIST_ID DESC LIMIT 1", p.orderItemId());
        assertThat(h).containsEntry("PREVIOUS_STATUS_CD", "DELIVERED").containsEntry("NEW_STATUS_CD", "RETURNED").containsEntry("STATUS_CHANGE_REASON_CD", "ADMIN_ACTION")
                .containsEntry("CREATED_BY_TYPE_CD", "ADMIN");
        assertThat((String) h.get("STATUS_CHANGE_REASON_CN")).contains("PHONE").contains("2026-12-07");
        Map<String, Object> after = stock(1, "FULFILLMENT");
        assertThat(l(after.get("NORMAL_QTY"))).isEqualTo(l(before.get("NORMAL_QTY")) + 1);
        assertThat(l(after.get("DEFECTIVE_QTY"))).isEqualTo(l(before.get("DEFECTIVE_QTY")) + 1);
        // 남은 수량이 없으면 409
        code(() -> giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 40), LocalDate.of(2026, 12, 7)), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
    }

    @Test
    @DisplayName("구매 확정 뒤에도 배송 완료 + 7일 안에 접수했으면 반품 확인을 받고 구매 확정 → 반품 완료 (OC-372 A), 접수가 8일째면 409")
    void returnAfterPurchaseConfirmed() {
        Paid p = deliveredTwo();
        confirm.confirmByCustomer(MEMBER, p.orderNo(), p.orderItemNo());
        assertThat(item(p.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
        clock.set(LocalDateTime.of(2026, 12, 16, 10, 0));
        code(() -> giveBack(p, 2, 2, 0, LocalDateTime.of(2026, 12, 15, 9, 0), LocalDate.of(2026, 12, 16)), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
        ReturnResult r = giveBack(p, 2, 2, 0, LocalDateTime.of(2026, 12, 14, 18, 0), LocalDate.of(2026, 12, 16));
        assertThat(r.orderItemStatusCd()).isEqualTo("RETURNED");
        assertThat(item(p.orderItemId()).get("PURCHASE_CONFIRMED_AT")).isNotNull();
        assertThat(r.refundAmt()).isEqualTo(itemPaymentAmt(p.orderItemId()));
        Map<String, Object> h = jdbc.queryForMap("SELECT * FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? ORDER BY ORDER_ITEM_STATUS_HIST_ID DESC LIMIT 1", p.orderItemId());
        assertThat(h).containsEntry("PREVIOUS_STATUS_CD", "PURCHASE_CONFIRMED").containsEntry("NEW_STATUS_CD", "RETURNED");
        assertThat(refunds(p.orderId()).getFirst()).containsEntry("REFUND_BASE_DT", LocalDate.of(2026, 12, 16));
    }

    @Test
    @DisplayName("반품 확인 입력 검사: 화면 행 버전이 다르면 409, 정상 + 불량 ≠ 수량 400, 도착 일자가 배송 완료 전이면 400")
    void returnInputChecks() {
        Paid p = deliveredTwo();
        long ver = l(item(p.orderItemId()).get("ROW_VERSION_NO"));
        code(() -> asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0),
                LocalDate.of(2026, 12, 7), null, ver - 1))), ErrorCode.ROW_VERSION_CONFLICT);
        code(() -> giveBack(p, 2, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7)), ErrorCode.WITHDRAWAL_RETURN_INVALID);
        code(() -> giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 6)), ErrorCode.WITHDRAWAL_RETURN_INVALID);
        assertThat(refunds(p.orderId())).isEmpty();
    }

    // ---------------------------------------------------------------- 동시성 (IM-394 A)

    @Test
    @DisplayName("동시성: 고객 취소와 작업 지시가 겹치면 하나만 된다 (주문 행 잠금)")
    void cancelVersusRelease() throws Exception {
        Paid p = paid(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<String> c = ex.submit(() -> { go.await(); try { cancelAsMember(p.orderNo()); return "OK"; } catch (BusinessException e) { return e.code().name(); } });
        Future<String> r = ex.submit(() -> { go.await(); try { return asWorker(() -> work.release(p.requestId())).done() ? "OK" : "BLOCKED"; }
                catch (BusinessException e) { return e.code().name(); } });
        go.countDown();
        List<String> out = List.of(c.get(30, TimeUnit.SECONDS), r.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        assertThat(out).containsOnlyOnce("OK");
        String st = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, p.requestId());
        if ("OK".equals(out.get(0))) {
            assertThat(out.get(1)).isEqualTo("SHIPMENT_STATE_CONFLICT");
            assertThat(st).isEqualTo("CANCELED");
        } else {
            assertThat(out.get(0)).isEqualTo("ORDER_NOT_CANCELABLE");
            assertThat(st).isEqualTo("WAREHOUSE_WORKING");
        }
    }

    @Test
    @DisplayName("동시성: 같은 화면 행 버전으로 반품 확인 두 번 → 하나만 되고 반품·원장·환불은 1건 (IM-390 A)")
    void doubleReturn() throws Exception {
        Paid p = deliveredTwo();
        long ver = l(item(p.orderItemId()).get("ROW_VERSION_NO"));
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<String> task = () -> { go.await(); try { asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE",
                LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), null, ver))); return "OK"; } catch (BusinessException e) { return e.code().name(); } };
        Future<String> a = ex.submit(task);
        Future<String> b = ex.submit(task);
        go.countDown();
        List<String> out = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        assertThat(out).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
        assertThat(item(p.orderItemId())).containsEntry("RETURNED_QTY", 1);
        assertThat(refunds(p.orderId())).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_REASON_CD = 'CUSTOMER_WITHDRAWAL_RETURN' AND STOCK_LEDGER_ID > ?",
                Integer.class, maxLedgerId)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 환불 완료 안내 (알림 NT-60 A, 구현 IM-407 A·IM-408 A)

    @Test
    @DisplayName("환불 완료 안내: 고객 취소 환불이 완료되면 PAY_REFUND_COMPLETED 1건(키 환불 요청 ID, 변수 주문번호·환불금액·환불수단), 반품 환불도 1건")
    void refundCompletedNotice() {
        Paid p = paid(1);
        cancelAsMember(p.orderNo());
        Map<String, Object> r = refunds(p.orderId()).getFirst();
        assertThat(r).containsEntry("REFUND_REQUEST_STATUS_CD", "COMPLETED");
        long id = l(r.get("REFUND_REQUEST_ID"));
        assertThat(notices("PAY_REFUND_COMPLETED", "PAY_REFUND_COMPLETED:" + id)).isEqualTo(1);
        Map<String, Object> n = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "PAY_REFUND_COMPLETED:" + id);
        assertThat(n).containsEntry("BUSINESS_REF_TYPE_CD", "PAY_REFUND_REQUEST").containsEntry("MEMBER_ID", MEMBER);
        assertThat((String) n.get("TEMPLATE_VARIABLE_JSON")).contains(p.orderNo()).contains(String.format("%,d원", p.amount())).contains("카드");

        Paid q = deliveredTwo();
        ReturnResult rr = giveBack(q, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
        assertThat(notices("PAY_REFUND_COMPLETED", "PAY_REFUND_COMPLETED:" + rr.refundRequestId())).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 주문 보류 (주문 7-6 A, OC-74 B, AD-50 A, 구현 IM-400 A~IM-403 A)

    @Test
    @DisplayName("보류: 창고 작업 중 요청에도 ORDER_HOLD를 바로 걸어 출발이 막히고, 해제하면 같은 사유로 풀려 출발된다. 다시 걸기 409, 기타 사유는 메모 필수, 옛 행 버전 409")
    void holdThenRelease() {
        Paid p = paid(1);
        assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        code(() -> asWorker(() -> holds.hold(p.orderNo(), "OTHER", " ", orderVer(p.orderId()))), ErrorCode.INVALID_REQUEST);
        code(() -> asWorker(() -> holds.hold(p.orderNo(), "RESALE_SUSPECTED", null, orderVer(p.orderId()) - 1)), ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(hold(p, "RESALE_SUSPECTED", "같은 주소 30분 안 8벌").shipmentRequestCnt()).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT HOLD_YN, HOLD_REASON_CD, HOLD_AT FROM ORD_ORDER WHERE ORDER_ID = ?", p.orderId()))
                .containsEntry("HOLD_YN", "Y").containsEntry("HOLD_REASON_CD", "RESALE_SUSPECTED").containsEntry("HOLD_AT", NOW);
        assertThat(request(p.requestId())).containsEntry("ACTIVE_HOLD_CNT", 1).containsEntry("SHIPMENT_HOLD_REASON_CD", "ORDER_HOLD");
        code(() -> hold(p, "PAYMENT_REVIEW", null), ErrorCode.ORDER_ALREADY_HELD);
        // 출발이 막힘 (출고 예외 REQUEST_HELD)
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(p.requestId())));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(p.requestItemId(), 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isFalse();
        // 해제
        assertThat(unhold(p, "REVIEW_CLEARED").shipmentRequestCnt()).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT HOLD_YN, HOLD_RELEASE_REASON_CD, HOLD_RELEASED_ADMIN_ID FROM ORD_ORDER WHERE ORDER_ID = ?", p.orderId()))
                .containsEntry("HOLD_YN", "N").containsEntry("HOLD_RELEASE_REASON_CD", "REVIEW_CLEARED").containsEntry("HOLD_RELEASED_ADMIN_ID", 21L);
        assertThat(request(p.requestId())).containsEntry("ACTIVE_HOLD_CNT", 0).containsEntry("HOLD_RELEASED_AT", NOW);
        Map<String, Object> h = jdbc.queryForMap("SELECT * FROM DLV_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? AND HISTORY_EVENT_TYPE_CD = 'HOLD_RELEASED'", p.requestId());
        assertThat(h).containsEntry("HOLD_RELEASE_REASON_CD", "REVIEW_CLEARED").containsEntry("CREATED_BY", "21");
        code(() -> unhold(p, "REVIEW_CLEARED"), ErrorCode.ORDER_NOT_HELD);
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        // 출고가 끝난 주문은 보류를 받지 않는다
        code(() -> hold(p, "RESALE_SUSPECTED", null), ErrorCode.ORDER_NOT_HOLDABLE);
    }

    @Test
    @DisplayName("보류 중 고객이 취소하면 주문이 전체 취소가 되는 UPDATE에서 보류가 ORDER_CLOSED로 자동 해제된다 (OC-79 A, IM-402 A)")
    void holdAutoReleasedOnClose() {
        Paid p = paid(1);
        hold(p, "CUSTOMER_REQUEST", null);
        cancelAsMember(p.orderNo());
        assertThat(jdbc.queryForMap("SELECT ORDER_STATUS_CD, HOLD_YN, HOLD_RELEASE_REASON_CD, HOLD_RELEASED_ADMIN_ID, HOLD_RELEASED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", p.orderId()))
                .containsEntry("ORDER_STATUS_CD", "ALL_CANCELED").containsEntry("HOLD_YN", "N").containsEntry("HOLD_RELEASE_REASON_CD", "ORDER_CLOSED")
                .containsEntry("HOLD_RELEASED_ADMIN_ID", null).containsEntry("HOLD_RELEASED_AT", NOW);
    }

    // ---------------------------------------------------------------- 배송지 변경 (OC-224 C, AD-50 A, 구현 IM-404 A~IM-406 A)

    @Test
    @DisplayName("배송지 변경: 작업 지시 전이면 주문 상세를 덮어쓰고 해시를 다시 계산, 나중에 만든 출고가 새 주소를 복사. 작업 지시 뒤는 409")
    void changeAddress() {
        Paid p = paid(1);
        byte[] oldHash = jdbc.queryForObject("SELECT DELIVERY_ADDRESS_HASH FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", byte[].class, p.orderId());
        long ver = orderVer(p.orderId());
        OrderHoldService.Done d = asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), ver));
        assertThat(d.changedItems()).contains("RECIPIENT_NM", "RECIPIENT_MOBILE_PHONE_NUMBER_ENC", "ROAD_ADDR", "DETAIL_ADDRESS_ENC", "DELIVERY_PLACE_CD",
                "ENTRANCE_ACCESS_ENC", "DELIVERY_REQUEST_ENC").doesNotContain("REMOTE_AREA_CD");
        Map<String, Object> det = jdbc.queryForMap("SELECT * FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", p.orderId());
        assertThat(det).containsEntry("ROAD_ADDR", "서울특별시 마포구 월드컵로 240").containsEntry("RECIPIENT_NM", "이수령").containsEntry("REMOTE_AREA_CD", "NONE");
        assertThat((byte[]) det.get("DELIVERY_ADDRESS_HASH")).isNotEqualTo(oldHash);
        assertThat(orderVer(p.orderId())).isEqualTo(ver + 1);
        code(() -> asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), ver)), ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(p.requestId())));
        assertThat(jdbc.queryForMap("SELECT RECIPIENT_NM, ROAD_ADDR FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", s.shipmentId))
                .containsEntry("RECIPIENT_NM", "이수령").containsEntry("ROAD_ADDR", "서울특별시 마포구 월드컵로 240");
        code(() -> asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), orderVer(p.orderId()))), ErrorCode.ADDRESS_CHANGE_NOT_ALLOWED);
    }

    // ---------------------------------------------------------------- 동시성 (구현 IM-410 A)

    @Test
    @DisplayName("동시성: 보류와 작업 지시가 겹쳐도 요청에는 ORDER_HOLD 보류 1건이 남는다 (주문 행 → 출고 요청 잠금)")
    void holdVersusRelease() throws Exception {
        Paid p = paid(1);
        long ver = orderVer(p.orderId());
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<String> h = ex.submit(() -> { go.await(); try { asWorker(() -> holds.hold(p.orderNo(), "RESALE_SUSPECTED", null, ver)); return "OK"; }
                catch (BusinessException e) { return e.code().name(); } });
        Future<String> r = ex.submit(() -> { go.await(); try { return asWorker(() -> work.release(p.requestId())).done() ? "OK" : "BLOCKED"; }
                catch (BusinessException e) { return e.code().name(); } });
        go.countDown();
        String hr = h.get(30, TimeUnit.SECONDS);
        String rr = r.get(30, TimeUnit.SECONDS);
        ex.shutdown();
        // 작업 지시가 먼저면 주문 행 버전이 그대로라 보류가 되고 창고 작업 중 요청에 걸린다. 보류가 먼저면 작업 지시가 보류된 요청이라 막힌다.
        assertThat(hr).isEqualTo("OK");
        assertThat(rr).isIn("OK", "BLOCKED");
        assertThat(request(p.requestId())).containsEntry("ACTIVE_HOLD_CNT", 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? AND HISTORY_EVENT_TYPE_CD = 'HOLD_APPLIED'",
                Integer.class, p.requestId())).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 같은 주문 행 버전으로 배송지 변경 두 번 → 하나만 되고 하나는 409 (IM-409 A)")
    void doubleAddressChange() throws Exception {
        Paid p = paid(1);
        long ver = orderVer(p.orderId());
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<String> task = () -> { go.await(); try { asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), ver)); return "OK"; }
                catch (BusinessException e) { return e.code().name(); } };
        Future<String> a = ex.submit(task);
        Future<String> b = ex.submit(task);
        go.countDown();
        List<String> out = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        assertThat(out).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
        assertThat(orderVer(p.orderId())).isEqualTo(ver + 1);
    }
}
