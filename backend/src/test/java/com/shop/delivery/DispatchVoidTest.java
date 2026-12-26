package com.shop.delivery;

import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.common.crypto.FieldCipher;
import com.shop.NotificationInsertHook;
import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.DispatchVoidService;
import com.shop.delivery.service.DispatchVoidService.VoidResult;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WaybillShortageService;
import com.shop.delivery.service.WaybillShortageService.ReshipInput;
import com.shop.delivery.service.WaybillShortageService.ReshipResult;
import com.shop.delivery.service.WaybillShortageService.ShortageInput;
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
 * 출고 확정 무효와 출고 일시 정정 (배송 DC-119 A, 구현 IM-821~IM-828). 회원 1이 코트 블랙 M(SKU 1)을 사서 2026-12-06(일) 12:00에 출발한 출고를
 * 관리자 7이 되돌린다. 재고 대사와 매일 검증까지 이어 보는 흐름은 Phase1ScenarioTest에 있다.
 * 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, com.shop.NotificationInsertHook.class, DispatchVoidTest.Clocks.class})
class DispatchVoidTest {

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
    @Autowired FieldCipher ntfCipher;
    @Autowired MovableClock clock;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired PurchaseConfirmService confirm;
    @Autowired WaybillShortageService shortages;
    @Autowired DispatchVoidService voids;
    @Autowired com.shop.delivery.carrier.FakeCourierClient carrier;

    long maxOrderId;
    long maxShipmentId;
    long maxExceptionId;
    long maxLedgerId;
    long maxRunId;
    long maxSendId;
    long maxCommitmentId;
    List<Map<String, Object>> savedStock;
    List<Map<String, Object>> savedJobs;

    @BeforeEach
    void save() {
        clock.set(NOW);
        maxSendId = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        maxCommitmentId = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_COMMITMENT_ID), 0) FROM INV_STOCK_COMMITMENT", Long.class);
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
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSendId);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.STOCK_COMMITMENT_ID > ?", maxCommitmentId);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY STOCK_LEDGER_ID DESC", maxLedgerId);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExceptionId);
        String reship = "SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_REASON_CD = 'MISSING_ITEM_RESHIPMENT' AND SHIPMENT_REQUEST_ID IN (" + reqs + ")";
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ") AND AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ? AND CORRECTED_SHIPMENT_STATUS_HIST_ID IS NOT NULL", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID"
                + " WHERE c.SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID IN (SELECT * FROM (" + reship + ") x)");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_REASON_CD = 'MISSING_ITEM_RESHIPMENT' AND ORDER_ID > ?", maxOrderId);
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

    private void deliver(long waybillId, LocalDateTime at) {
        asWorker(() -> completion.markDelivered(waybillId, at, "택배사 조회 화면 배달 완료"));
    }

    private VoidResult voidAll(long shipmentId, boolean cancelWork) {
        return asWorker(() -> voids.voidDispatch(shipmentId, null, "NOT_LOADED", "상차 누락", true, cancelWork));
    }

    private VoidResult voidBox(long shipmentId, long waybillId) {
        return asWorker(() -> voids.voidDispatch(shipmentId, List.of(waybillId), "NOT_LOADED", "상차 누락", true, false));
    }

    /** 창고 작업 중인 요청을 새 출고로 다시 보낸다. [출고 ID, 운송장 ID] */
    private long[] sendAgain(long requestItemId, int qty, Long... requestIds) {
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(requestIds)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(requestItemId, qty)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        return new long[]{s.shipmentId, w.waybillId()};
    }

    private static void code(Runnable r, ErrorCode expected) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(expected));
    }

    private Map<String, Object> row(String sql, Object... args) {
        return jdbc.queryForMap(sql, args);
    }

    private Map<String, Object> item(long orderItemId) {
        return row("SELECT * FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItemId);
    }

    private Map<String, Object> shipment(long id) {
        return row("SELECT * FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", id);
    }

    private String requestStatus(long id) {
        return (String) row("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", id).get("SHIPMENT_REQUEST_STATUS_CD");
    }

    /** 이천 코트 블랙 M의 [정상, 할당] 변화. 할당은 남은 할당 확보 합계와, 정상은 이번 원장 합계와 같이 움직여야 한다 */
    private void stockMoved(int normal, int allocated) {
        long id = l(row("SELECT STOCK_ID FROM INV_STOCK WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1").get("STOCK_ID"));
        Map<String, Object> b = savedStock.stream().filter(r -> l(r.get("STOCK_ID")) == id).findFirst().orElseThrow();
        Map<String, Object> n = row("SELECT NORMAL_QTY, ALLOCATED_QTY FROM INV_STOCK WHERE STOCK_ID = ?", id);
        assertThat(l(n.get("NORMAL_QTY")) - l(b.get("NORMAL_QTY"))).as("정상").isEqualTo(normal);
        assertThat(l(n.get("ALLOCATED_QTY")) - l(b.get("ALLOCATED_QTY"))).as("할당").isEqualTo(allocated);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(NORMAL_DELTA_QTY), 0) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? AND STOCK_ID = ?", Integer.class, maxLedgerId, id)).as("원장").isEqualTo(normal);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(REMAINING_COMMITTED_QTY), 0) FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_ID > ? AND STOCK_ID = ?", Integer.class, maxCommitmentId, id))
                .as("남은 확보").isEqualTo(allocated);
    }

    private List<String> ledger(long shipmentId) {
        return jdbc.queryForList("SELECT CONCAT(SUBSTRING_INDEX(LEDGER_KEY_VAL, ':', 1), ' ', NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ? ORDER BY STOCK_LEDGER_ID", String.class, shipmentId);
    }

    private List<String> notices(long shipmentId) {
        return jdbc.queryForList("SELECT CONCAT(NOTIFICATION_TYPE_CD, ':', NOTIFICATION_SEND_STATUS_CD) FROM SYS_NOTIFICATION_SEND WHERE BUSINESS_REF_TYPE_CD = 'DLV_SHIPMENT'"
                + " AND BUSINESS_REF_ID = ? ORDER BY NOTIFICATION_SEND_ID", String.class, shipmentId);
    }

    private String tracking(long waybillId) {
        return (String) row("SELECT TRACKING_NO FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", waybillId).get("TRACKING_NO");
    }

    // ---------------------------------------------------------------- 출고 전체 무효

    @Test
    @DisplayName("전체 무효: 송장 취소·출고 무효·재고 되돌림과 새 할당 확보·요청 작업 중·주문 상품 출고 요청(정정 이력), 대기 중 안내는 취소. 다시 출고하면 새 일시")
    void wholeThenShipAgain() {
        Shipped s = shipped(2, 2);
        stockMoved(-2, 0);
        Object released = row("SELECT WAREHOUSE_RELEASED_AT FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", s.requestId()).get("WAREHOUSE_RELEASED_AT");
        clock.set(NOW.plusMinutes(20));
        VoidResult r = voidAll(s.shipmentId(), false);
        assertThat(r.shipmentStatusCd()).isEqualTo("DISPATCH_VOIDED");
        assertThat(r.voidedWaybillIds()).isEqualTo(s.waybillIds());
        assertThat(r.workCanceledRequestIds()).isEmpty();

        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "DISPATCH_VOIDED").containsEntry("DISPATCH_VOID_REASON_CD", "NOT_LOADED")
                .containsEntry("SHIPPED_AT", NOW).containsEntry("CLOSED_AT", NOW.plusMinutes(20)).containsEntry("VALID_WAYBILL_CNT", 0);   // 잘못 기록된 출고 일시는 그대로 (DC-119 A)
        assertThat(row("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", s.waybillIds().getFirst())).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "WAYBILL_CANCELED");
        assertThat(row("SELECT * FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID DESC LIMIT 1", s.shipmentId()))
                .containsEntry("STATUS_CHANGE_REASON_CD", "DISPATCH_VOIDED").containsEntry("STATUS_CHANGE_REASON_CN", "상차 누락");
        assertThat(row("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", s.requestId())).containsEntry("SHIPMENT_REQUEST_STATUS_CD", "WAREHOUSE_WORKING")
                .containsEntry("REQUEST_COMPLETED_AT", null).containsEntry("WAREHOUSE_RELEASED_AT", released);
        assertThat(row("SELECT * FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", s.requestItemId())).containsEntry("SHIPPED_QTY", 0).containsEntry("PACKED_TOTAL_QTY", 0);

        stockMoved(0, 2);
        assertThat(ledger(s.shipmentId())).containsExactly("SALES_SHIPMENT -2", "REVERSAL 2");
        // 원래 확보는 종결 그대로, 새 할당 확보 2 (IC-244 A)
        assertThat(jdbc.queryForList("SELECT CONCAT(STOCK_COMMITMENT_STATUS_CD, ' ', COMMITTED_QTY, ' ', SHIPPED_QTY) FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ? ORDER BY STOCK_COMMITMENT_ID",
                String.class, s.orderItemId())).containsExactly("CLOSED 2 2", "ALLOCATED 2 0");
        Map<String, Object> e = row("SELECT e.* FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID = ?", s.orderItemId());
        assertThat(e).containsEntry("STOCK_COMMITMENT_EVENT_TYPE_CD", "SHIPMENT_REVERSAL").containsEntry("EVENT_QTY", 2).containsEntry("BEFORE_REMAINING_COMMITTED_QTY", 0);
        assertThat(l(e.get("REVERSED_SHIPMENT_WAYBILL_ID"))).isEqualTo(s.waybillIds().getFirst());
        assertThat(e.get("RELATED_STOCK_COMMITMENT_ID")).isNotNull();

        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPMENT_REQUESTED").containsEntry("FIRST_SHIPPED_AT", null);
        assertThat(row("SELECT * FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? ORDER BY ORDER_ITEM_STATUS_HIST_ID DESC LIMIT 1", s.orderItemId()))
                .containsEntry("STATUS_CHANGE_REASON_CD", "CORRECTION").containsEntry("STATUS_CORRECTION_TYPE_CD", "DISPATCH_VOIDED").containsEntry("STATUS_CHANGE_REASON_CN", "상차 누락");
        assertThat(row("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", s.orderId())).containsEntry("ORDER_STATUS_CD", "SHIPMENT_REQUESTED");
        assertThat(notices(s.shipmentId())).containsExactly("DLV_SHIPPED:CANCELED");   // 아직 안 나간 안내는 취소만 (NT-65 A)
        code(() -> voidAll(s.shipmentId(), false), ErrorCode.SHIPMENT_STATE_CONFLICT);

        LocalDateTime again = NOW.plusHours(3);
        clock.set(again);
        long[] x = sendAgain(s.requestItemId(), 2, s.requestId());
        stockMoved(-2, 0);
        assertThat(requestStatus(s.requestId())).isEqualTo("SHIPPED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("FIRST_SHIPPED_AT", again);
        assertThat(notices(x[0])).containsExactly("DLV_SHIPPED:PENDING");
    }

    @Test
    @DisplayName("창고 작업도 취소를 고르면 요청이 출고 대기로 돌아간다. 출고 안내가 이미 나갔으면 출고 취소 안내를 보낸다")
    void cancelWorkAndNotice() {
        Shipped s = shipped(1, 1);
        NotificationTestSupport.deliver(ntfSender, jdbc, ntfCipher, s.orderId(), "DLV_SHIPPED:" + s.shipmentId());
        assertThat(voidAll(s.shipmentId(), true).workCanceledRequestIds()).containsExactly(s.requestId());
        assertThat(requestStatus(s.requestId())).isEqualTo("READY");
        assertThat(notices(s.shipmentId())).hasSize(2).last().isEqualTo("DLV_DISPATCH_VOIDED:PENDING");
        Map<String, Object> n = row("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "DLV_DISPATCH_VOIDED:" + s.shipmentId() + ":" + s.waybillIds().getFirst());
        assertThat(n.get("TEMPLATE_VARIABLE_JSON").toString()).contains(s.orderNo()).contains(tracking(s.waybillIds().getFirst()));
        assertThat(l(n.get("MEMBER_ID"))).isEqualTo(MEMBER);
    }

    // ---------------------------------------------------------------- 박스 일부

    @Test
    @DisplayName("박스 일부: 출고·주문 상품은 출고 그대로, 원장은 정정 + 재기록, 요청은 일부 출고, 안내는 남은 송장으로 다시. 남은 박스까지 되돌리면 출고 무효")
    void oneBoxThenTheOther() {
        Shipped s = shipped(3, 1, 2);
        long b1 = s.waybillIds().get(0), b2 = s.waybillIds().get(1);
        assertThat(voidBox(s.shipmentId(), b2).shipmentStatusCd()).isEqualTo("SHIPPED");
        stockMoved(-1, 2);
        assertThat(ledger(s.shipmentId())).containsExactly("SALES_SHIPMENT -3", "REVERSAL 3", "REPOST -1");
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "SHIPPED").containsEntry("VALID_WAYBILL_CNT", 1).containsEntry("DISPATCH_VOIDED_AT", null);
        Map<String, Object> h = row("SELECT * FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID DESC LIMIT 1", s.shipmentId());
        assertThat(h).containsEntry("HISTORY_EVENT_TYPE_CD", "CORRECTION").containsEntry("STATUS_CHANGE_REASON_CD", "DISPATCH_VOIDED").containsEntry("AFTER_STATUS_CD", "SHIPPED");
        assertThat(l(h.get("SOURCE_SHIPMENT_WAYBILL_ID"))).isEqualTo(b2);
        assertThat(requestStatus(s.requestId())).isEqualTo("PARTIALLY_SHIPPED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("FIRST_SHIPPED_AT", NOW);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_RECORD WHERE ORDER_ID = ?", Integer.class, s.orderId())).isZero();   // 첫 출고 일시가 그대로라 기록 없음
        assertThat(notices(s.shipmentId())).containsExactly("DLV_SHIPPED:CANCELED", "DLV_SHIPPED:PENDING");   // NT-66 A
        assertThat(row("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "DLV_SHIPPED:" + s.shipmentId() + ":AFTER_VOID:" + b2).get("TEMPLATE_VARIABLE_JSON").toString())
                .contains(tracking(b1)).doesNotContain(tracking(b2));

        // 둘째: 진행 중인 할당 확보에 더한다
        assertThat(voidBox(s.shipmentId(), b1).shipmentStatusCd()).isEqualTo("DISPATCH_VOIDED");
        stockMoved(0, 3);
        assertThat(ledger(s.shipmentId())).containsExactly("SALES_SHIPMENT -3", "REVERSAL 3", "REPOST -1", "REVERSAL 1");
        assertThat(jdbc.queryForList("SELECT CONCAT(STOCK_COMMITMENT_STATUS_CD, ' ', COMMITTED_QTY) FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ? ORDER BY STOCK_COMMITMENT_ID",
                String.class, s.orderItemId())).containsExactly("CLOSED 3", "ALLOCATED 3");
        assertThat(requestStatus(s.requestId())).isEqualTo("WAREHOUSE_WORKING");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPMENT_REQUESTED");
        assertThat(notices(s.shipmentId())).containsExactly("DLV_SHIPPED:CANCELED", "DLV_SHIPPED:CANCELED");
    }

    @Test
    @DisplayName("한 박스를 배송 완료로 넣은 뒤 다른 박스를 무효로 하면 출고는 배송 완료가 되고, 다시 보낸 박스까지 도착해야 주문 상품이 배송 완료다")
    void otherBoxDelivered() {
        Shipped s = shipped(2, 1, 1);
        clock.set(NOW.plusDays(1));
        deliver(s.waybillIds().get(0), NOW.plusHours(20));
        code(() -> voidAll(s.shipmentId(), false), ErrorCode.SHIPMENT_STATE_CONFLICT);                              // 배송 완료 박스가 섞임
        code(() -> voidBox(s.shipmentId(), s.waybillIds().get(0)), ErrorCode.SHIPMENT_STATE_CONFLICT);
        assertThat(voidBox(s.shipmentId(), s.waybillIds().get(1)).shipmentStatusCd()).isEqualTo("DELIVERED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
        long[] x = sendAgain(s.requestItemId(), 1, s.requestId());
        clock.set(NOW.plusDays(2));
        deliver(x[1], NOW.plusDays(2).minusHours(1));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        stockMoved(-2, 0);
    }

    @Test
    @DisplayName("나눠 보낸 첫 출고를 무효로 하면 주문 상품 첫 출고 일시가 둘째 출고로 바뀌고 주문 처리 기록에 정정 행이 남는다 (OC-383 A)")
    void firstOfTwoShipments() {
        Shipped s = shipped(2, 1);   // 1장만 보냄: 확보는 아직 할당
        clock.set(NOW.plusDays(1));
        sendAgain(s.requestItemId(), 1, s.requestId());
        assertThat(item(s.orderItemId())).containsEntry("FIRST_SHIPPED_AT", NOW);
        voidAll(s.shipmentId(), false);
        stockMoved(-1, 1);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("FIRST_SHIPPED_AT", NOW.plusDays(1));
        Map<String, Object> r = row("SELECT * FROM ORD_ORDER_RECORD WHERE ORDER_ID = ?", s.orderId());
        assertThat(r).containsEntry("ORDER_CHANGE_TYPE_CD", "FULFILLMENT_TIME_CORRECTION").containsEntry("REQUESTER_TYPE_CD", "ADMIN").containsEntry("CHANGE_REASON_CN", "상차 누락");
        assertThat(l(r.get("ORDER_ITEM_ID"))).isEqualTo(s.orderItemId());
        assertThat(r.get("BEFORE_VALUE_JSON").toString()).contains("2026-12-06T12:00");
        assertThat(r.get("AFTER_VALUE_JSON").toString()).contains("2026-12-07T12:00");
    }

    @Test
    @DisplayName("일부만 보낸 출고: 할당 중인 원래 확보의 출고 수량을 되돌리고 마지막 출고 일시를 비운다")
    void openCommitment() {
        Shipped s = shipped(2, 1);
        voidAll(s.shipmentId(), false);
        stockMoved(0, 2);
        assertThat(row("SELECT * FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ?", s.orderItemId())).containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED")
                .containsEntry("SHIPPED_QTY", 0).containsEntry("REMAINING_COMMITTED_QTY", 2).containsEntry("LAST_SHIPPED_AT", null);
        assertThat(row("SELECT e.* FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID = ?", s.orderItemId()))
                .containsEntry("RELATED_STOCK_COMMITMENT_ID", null).containsEntry("BEFORE_REMAINING_COMMITTED_QTY", 1).containsEntry("AFTER_REMAINING_COMMITTED_QTY", 2);
    }

    @Test
    @DisplayName("합포장 출고를 무효로 하면 두 주문의 요청·주문 상품·원장이 모두 되돌아가고 안내는 회원마다 한 건이다")
    void merged() {
        Shipped a = shipped(1, 1), b = shipped(1, 1);
        voidAll(a.shipmentId(), false);
        voidAll(b.shipmentId(), false);
        ShipmentRow m = asWorker(() -> work.createShipment(List.of(a.requestId(), b.requestId())));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(m.shipmentId, List.of(new PackLine(a.requestItemId(), 1), new PackLine(b.requestItemId(), 1)), "LARGE"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(m.shipmentId)).done()).isTrue();
        NotificationTestSupport.deliver(ntfSender, jdbc, ntfCipher, a.orderId(), "DLV_SHIPPED:" + m.shipmentId);
        assertThat(voidAll(m.shipmentId, true).workCanceledRequestIds()).containsExactly(a.requestId(), b.requestId());
        stockMoved(0, 2);
        assertThat(ledger(m.shipmentId)).containsExactlyInAnyOrder("SALES_SHIPMENT -1", "SALES_SHIPMENT -1", "REVERSAL 1", "REVERSAL 1");
        assertThat(List.of(item(a.orderItemId()).get("ORDER_ITEM_STATUS_CD"), item(b.orderItemId()).get("ORDER_ITEM_STATUS_CD"))).containsOnly("SHIPMENT_REQUESTED");
        assertThat(notices(m.shipmentId)).filteredOn(n -> n.startsWith("DLV_DISPATCH_VOIDED")).containsExactly("DLV_DISPATCH_VOIDED:PENDING");
    }

    @Test
    @DisplayName("출고 누락 재발송 출고: 재발송 원장·확보만 되돌리고 주문 상품 상태와 출고 일시는 그대로. 재발송이 있는 원래 박스는 무효로 할 수 없다")
    void reship() {
        Shipped s = shipped(2, 2);
        long w = s.waybillIds().getFirst();
        clock.set(NOW.plusDays(1));
        deliver(w, NOW.plusHours(20));
        asWorker(() -> shortages.confirm(w, List.of(new ShortageInput(s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null)), "고객 사진 확인"));
        ReshipResult r = asWorker(() -> shortages.requestMissingReship(w, List.of(new ReshipInput(s.requestItemId(), 1))));
        assertThat(asWorker(() -> work.release(r.shipmentRequestId())).done()).isTrue();
        long item = r.shipmentRequestItemIds().getFirst();
        long[] x = sendAgain(item, 1, r.shipmentRequestId());
        stockMoved(-3, 0);
        voidAll(x[0], false);
        stockMoved(-2, 1);
        assertThat(ledger(x[0])).containsExactly("RESHIP_SHIPMENT -1", "REVERSAL 1");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("FIRST_SHIPPED_AT", NOW);
        assertThat(requestStatus(r.shipmentRequestId())).isEqualTo("WAREHOUSE_WORKING");
        sendAgain(item, 1, r.shipmentRequestId());
        stockMoved(-3, 0);
        asWorker(() -> completion.revertDelivered(w, "배송 완료 입력 오류"));
        code(() -> voidAll(s.shipmentId(), false), ErrorCode.SHIPMENT_STATE_CONFLICT);
    }

    // ---------------------------------------------------------------- 막는 조건·택배사 실패

    @Test
    @DisplayName("막는 조건: 집화 전 확인 없음·사유 코드·빈 설명 400, 관리자 아님 403, 출발 전 출고·남의 박스 409")
    void rejects() {
        Shipped s = shipped(1, 1);
        code(() -> asWorker(() -> voids.voidDispatch(s.shipmentId(), null, "NOT_LOADED", "상차 누락", false, false)), ErrorCode.INVALID_REQUEST);
        code(() -> asWorker(() -> voids.voidDispatch(s.shipmentId(), null, "SOMETHING", "상차 누락", true, false)), ErrorCode.INVALID_REQUEST);
        code(() -> asWorker(() -> voids.voidDispatch(s.shipmentId(), null, "OTHER", " ", true, false)), ErrorCode.INVALID_REQUEST);
        code(() -> ActorContext.callAs(Actor.member(MEMBER), () -> voids.voidDispatch(s.shipmentId(), null, "OTHER", "상차 누락", true, false)), ErrorCode.ADMIN_ACTOR_REQUIRED);
        code(() -> voidBox(s.shipmentId(), 1), ErrorCode.SHIPMENT_STATE_CONFLICT);
        code(() -> voidAll(999_999, false), ErrorCode.SHIPMENT_NOT_FOUND);
        voidAll(s.shipmentId(), false);
        ShipmentRow n = asWorker(() -> work.createShipment(List.of(s.requestId())));
        code(() -> voidAll(n.shipmentId, false), ErrorCode.SHIPMENT_STATE_CONFLICT);
        assertThat(carrier.calls("CANCEL:" + tracking(s.waybillIds().getFirst()))).isLessThanOrEqualTo(1);
    }

    @Test
    @DisplayName("택배사 취소가 실패하면 재고·주문은 그대로이고 운송장에 예외가 남는다. 다시 보내면 이어지고, 실제로 배달됐으면 배송 완료 입력이 예외를 푼다")
    void carrierFailure() {
        Shipped s = shipped(2, 1, 1);
        long b1 = s.waybillIds().get(0), b2 = s.waybillIds().get(1);
        carrier.prepareFailure("CANCEL:" + tracking(b2), "이미 집화됨");
        code(() -> voidAll(s.shipmentId(), false), ErrorCode.CARRIER_ERROR);
        stockMoved(-2, 0);
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPMENT_STATUS_CD", "SHIPPED");
        assertThat(row("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", b2)).containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "COURIER_INTERFACE_FAILED").containsEntry("MANUAL_CHECK_RESOLVED_AT", null);
        assertThat(voidBox(s.shipmentId(), b1).shipmentStatusCd()).isEqualTo("SHIPPED");
        clock.set(NOW.plusDays(1));
        deliver(b2, NOW.plusHours(20));
        assertThat(row("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", b2)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "DELIVERED").containsEntry("MANUAL_CHECK_RESOLVED_AT", NOW.plusDays(1));
        stockMoved(-1, 1);
    }

    // ---------------------------------------------------------------- 출고 일시 정정 (IM-828 A)

    @Test
    @DisplayName("출고 일시 정정: 출고·주문 상품·도착 예정일이 함께 바뀌고 정정 이력과 처리 기록이 남는다. 재고 원장은 그대로")
    void shippedAtCorrection() {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        assertThat(row("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", w).get("EXPECTED_DELIVERY_DT")).isEqualTo(java.sql.Date.valueOf("2026-12-08"));
        LocalDateTime real = NOW.plusDays(1).minusHours(2);
        clock.set(NOW.plusDays(1));
        code(() -> asWorker(() -> { voids.correctShippedAt(s.shipmentId(), NOW.minusMinutes(1), "잘못된 시각"); return null; }), ErrorCode.INVALID_REQUEST);   // 송장 발급 전
        code(() -> asWorker(() -> { voids.correctShippedAt(s.shipmentId(), NOW.plusDays(2), "잘못된 시각"); return null; }), ErrorCode.INVALID_REQUEST);     // 미래
        code(() -> asWorker(() -> { voids.correctShippedAt(s.shipmentId(), NOW, "같은 시각"); return null; }), ErrorCode.INVALID_REQUEST);
        asWorker(() -> { voids.correctShippedAt(s.shipmentId(), real, "다음 날 첫 집화에 떠남"); return null; });
        assertThat(shipment(s.shipmentId())).containsEntry("SHIPPED_AT", real).containsEntry("SHIPMENT_STATUS_CD", "SHIPPED");
        assertThat(item(s.orderItemId())).containsEntry("FIRST_SHIPPED_AT", real).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
        assertThat(row("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", w).get("EXPECTED_DELIVERY_DT")).isEqualTo(java.sql.Date.valueOf("2026-12-09"));
        Map<String, Object> h = row("SELECT * FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID DESC LIMIT 1", s.shipmentId());
        assertThat(h).containsEntry("HISTORY_EVENT_TYPE_CD", "CORRECTION").containsEntry("STATUS_CHANGE_REASON_CD", "CORRECTION").containsEntry("CHANGED_AT", real);
        assertThat(row("SELECT STATUS_CHANGE_REASON_CD FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_STATUS_HIST_ID = ?", h.get("CORRECTED_SHIPMENT_STATUS_HIST_ID"))).containsEntry("STATUS_CHANGE_REASON_CD", "DISPATCHED");
        assertThat(row("SELECT * FROM ORD_ORDER_RECORD WHERE ORDER_ID = ?", s.orderId())).containsEntry("ORDER_CHANGE_TYPE_CD", "FULFILLMENT_TIME_CORRECTION")
                .containsEntry("CHANGE_REASON_CN", "다음 날 첫 집화에 떠남");
        assertThat(ledger(s.shipmentId())).containsExactly("SALES_SHIPMENT -1");
        deliver(w, NOW.plusDays(1));
        code(() -> asWorker(() -> { voids.correctShippedAt(s.shipmentId(), real.plusMinutes(5), "배송 완료 뒤"); return null; }), ErrorCode.SHIPMENT_STATE_CONFLICT);
    }

    // ---------------------------------------------------------------- 동시성

    private List<Boolean> race(Callable<?> a, Callable<?> b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Boolean>> fs = new ArrayList<>();
            for (Callable<?> c : List.of(a, b)) fs.add(ex.submit(() -> {
                go.await();
                try {
                    asWorker(c);
                    return true;
                } catch (BusinessException e) {
                    assertThat(e.code()).isIn(ErrorCode.SHIPMENT_STATE_CONFLICT, ErrorCode.ROW_VERSION_CONFLICT);
                    return false;
                }
            }));
            go.countDown();
            return List.of(fs.get(0).get(), fs.get(1).get());
        } finally {
            ex.shutdown();
        }
    }

    @Test
    @DisplayName("같은 출고를 동시에 두 번 무효로 해도 재고는 한 번만 돌아온다")
    void concurrentVoid() throws Exception {
        Shipped s = shipped(2, 2);
        Callable<VoidResult> v = () -> voids.voidDispatch(s.shipmentId(), null, "WRONG_CONFIRM", "잘못 확정", true, false);
        assertThat(race(v, v)).containsExactlyInAnyOrder(true, false);
        stockMoved(0, 2);
        assertThat(ledger(s.shipmentId())).containsExactly("SALES_SHIPMENT -2", "REVERSAL 2");
    }

    @Test
    @DisplayName("무효와 배송 완료 입력이 겹치면 하나만 이긴다")
    void voidVersusDelivered() throws Exception {
        Shipped s = shipped(1, 1);
        long w = s.waybillIds().getFirst();
        clock.set(NOW.plusDays(1));
        List<Boolean> r = race(() -> voids.voidDispatch(s.shipmentId(), null, "WRONG_CONFIRM", "잘못 확정", true, false),
                () -> completion.markDelivered(w, NOW.plusHours(20), "택배사 조회 화면 배달 완료"));
        assertThat(r).containsExactlyInAnyOrder(true, false);
        if (r.get(0)) {
            stockMoved(0, 1);
            assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPMENT_REQUESTED");
        } else {
            stockMoved(-1, 0);
            assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        }
    }

    // ---------------------------------------------------------------- 회원 → 재고 잠금 순서 (구현 IM-970 B~IM-971 A, 3번 세션)

    /** 같은 회원이 코트 블랙 M(SKU 1) 1벌을 새로 주문한다 (금액은 서버 미리 보기). 주문번호 */
    private String intruderOrder() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 1));
        long amt = orders.quote(MEMBER, SalesChannel.APP, new com.shop.order.service.OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        return orders.create(MEMBER, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, amt, ad, "TERMS-2026-11")).orderNo();
    }

    /** SKU 1 현재고마다 예약·할당 = 진행 중 확보 합계 */
    private void assertSku1StockMatchesCommitments() {
        assertThat(jdbc.queryForList("""
                SELECT s.STOCK_ID FROM INV_STOCK s LEFT JOIN INV_STOCK_COMMITMENT c ON c.STOCK_ID = s.STOCK_ID
                 WHERE s.SKU_ID = 1 GROUP BY s.STOCK_ID, s.RESERVED_QTY, s.ALLOCATED_QTY
                HAVING s.RESERVED_QTY <> COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'RESERVED' THEN c.REMAINING_COMMITTED_QTY END), 0)
                    OR s.ALLOCATED_QTY <> COALESCE(SUM(CASE WHEN c.STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED' THEN c.REMAINING_COMMITTED_QTY END), 0)""")).isEmpty();
    }

    private static void assertBothOk(String what, NotificationInsertHook.Race r) {
        System.out.println("[잠금 순서] " + what + ": " + r);
        assertThat(r.holder().error()).as(what + " 처리 오류").isNull();
        assertThat(r.intruder().error()).as("같은 회원 새 주문 오류").isNull();
        assertThat(r.retries()).as("교착 재시도 없이 (잠금 순서로 해결)").isZero();
    }

    @Test
    @DisplayName("잠금 순서: 출고 확정 무효가 출고 취소 안내 INSERT 직전에 있을 때 같은 회원이 같은 SKU를 새로 주문해도 교착 없이 둘 다 성공")
    void voidVersusSameMemberOrder() throws Exception {
        Shipped s = shipped(1, 1);
        NotificationTestSupport.deliver(ntfSender, jdbc, ntfCipher, s.orderId(), "DLV_SHIPPED:" + s.shipmentId());
        NotificationInsertHook.Race r = NotificationInsertHook.race("DLV_DISPATCH_VOIDED", NotificationInsertHook.Mode.PAUSE_BEFORE,
                () -> voidAll(s.shipmentId(), true).shipmentStatusCd(), this::intruderOrder);
        assertBothOk("출고 확정 무효", r);
        assertThat(r.holder().value()).isEqualTo("DISPATCH_VOIDED");
        assertSku1StockMatchesCommitments();
    }
}
