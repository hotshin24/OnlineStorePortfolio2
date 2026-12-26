package com.shop.delivery;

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
import com.shop.delivery.service.WaybillShortageService;
import com.shop.delivery.service.FoundItemService;
import com.shop.delivery.service.WaybillShortageService.ConfirmResult;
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
 * 1차 미수령 확정과 출고 누락 재발송 (IM-126 A~IM-138 A). 회원 1이 코트 블랙 M(SKU 1)을 사서 2026-12-06(일) 12:00에 출발,
 * 12-07 배송 완료 뒤 관리자 7이 미수령을 확정하고 재발송을 요청해 출발·배송 완료까지 확인한다.
 * 모두 커밋되므로 끝나면 이번 행을 지우고 현재고·작업 행을 되돌린다 (재발송 줄이 원래 운송장 상품을 가리키므로 재발송 쪽부터 지운다).
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ShortageReshipTest.Clocks.class})
class ShortageReshipTest {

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
    @Autowired com.shop.delivery.carrier.FakeCourierClient carrier;
    @Autowired com.shop.batch.SumChecks sumChecks;
    @Autowired DeliveryCompletionService completion;
    @Autowired PurchaseConfirmService confirm;
    @Autowired WaybillShortageService shortages;
    @Autowired FoundItemService foundItems;
    @Autowired com.shop.admin.query.AdminQueryService queries;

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
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedgerId);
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
        Shipped o = opened(qty);
        List<Long> waybills = new ArrayList<>();
        for (int q : boxQty) {
            IssuedWaybill w = asWorker(() -> work.issueWaybill(o.shipmentId(), List.of(new PackLine(o.requestItemId(), q)), "MEDIUM"));
            asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
            waybills.add(w.waybillId());
        }
        assertThat(asWorker(() -> work.dispatch(o.shipmentId())).done()).isTrue();
        return new Shipped(o.orderId(), o.orderNo(), o.orderItemId(), o.orderItemNo(), o.requestId(), o.requestItemId(), o.shipmentId(), waybills);
    }

    /** 결제하고 작업 지시한 뒤 출고만 만든 상태 (박스 없음) */
    private Shipped opened(int qty) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", "PASSWORD", "1234#", "부재 시 문 앞에 놓아 주세요", null);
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
        return new Shipped(orderId, orderNo, l(oi.get("ORDER_ITEM_ID")), (String) oi.get("ORDER_ITEM_NO"), req, reqItem, s.shipmentId, List.of());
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


    private ConfirmResult confirmLine(long waybillId, long reqItem, int shortage, String cause, int damaged, String damageCause) {
        return asWorker(() -> shortages.confirm(waybillId, List.of(new ShortageInput(reqItem, shortage, cause, damaged, damageCause)), "고객 전화: 박스 안 1벌 없음"));
    }

    private ReshipResult reship(long waybillId, long reqItem, int qty) {
        return asWorker(() -> shortages.requestMissingReship(waybillId, List.of(new ReshipInput(reqItem, qty))));
    }

    private Map<String, Object> waybillItem(long waybillId, long reqItem) {
        return jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ? AND SHIPMENT_REQUEST_ITEM_ID = ?", waybillId, reqItem);
    }

    private Map<String, Object> stock1() {
        return jdbc.queryForMap("SELECT NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY FROM INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = s.WAREHOUSE_ID"
                + " WHERE s.SKU_ID = 1 AND w.WAREHOUSE_ROLE_CD = 'FULFILLMENT'");
    }

    /** 2벌을 한 박스로 보내 12-07 10:00 배송 완료, 지금 시각 12-07 12:00 */
    private Shipped deliveredTwo() {
        clock.set(NOW);
        Shipped s = shipped(2, 2);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(s.waybillIds().getFirst(), LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        return s;
    }

    // ---------------------------------------------------------------- 미수령 확정 (IM-127~IM-132)

    @Test
    @DisplayName("미수령 1 확정: 운송장 상품 확정 칸·직전 값, 주문 상품 배송 완료 → 출고 정정(RECEIPT_SHORTAGE, SYSTEM), 다시 0으로 확정하면 배송 완료로 복귀(SHORTAGE_QTY_DECREASED)")
    void confirmRevertsThenRestores() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        ConfirmResult r = confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        assertThat(r.orderItems()).extracting(ShortageReshipTest::outcome).containsExactly("REVERTED");
        Map<String, Object> wi = waybillItem(w, s.requestItemId());
        assertThat(wi).containsEntry("CONFIRMED_SHORTAGE_QTY", 1).containsEntry("PREVIOUS_CONFIRMED_SHORTAGE_QTY", 0)
                .containsEntry("SHORTAGE_CAUSE_CD", "WAREHOUSE_OMISSION").containsEntry("SHORTAGE_DAMAGE_CONFIRMED_AT", LocalDateTime.of(2026, 12, 7, 12, 0))
                .containsEntry("SHORTAGE_DAMAGE_CONFIRMATION_BASIS_CN", "고객 전화: 박스 안 1벌 없음");
        assertThat(l(wi.get("SHORTAGE_DAMAGE_CONFIRMED_BY_ADMIN_USER_ID"))).isEqualTo(7);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("DELIVERED_AT", null);
        Map<String, Object> h = itemHist(s.orderItemId()).getLast();
        assertThat(h).containsEntry("BEFORE_STATUS_CD", "DELIVERED").containsEntry("AFTER_STATUS_CD", "SHIPPED")
                .containsEntry("STATUS_CHANGE_REASON_CD", "CORRECTION").containsEntry("STATUS_CORRECTION_TYPE_CD", "RECEIPT_SHORTAGE")
                .containsEntry("SHORTAGE_DELTA_QTY", 1).containsEntry("SHORTAGE_RECONFIRMED_AT", LocalDateTime.of(2026, 12, 7, 12, 0))
                .containsEntry("CREATED_AT", LocalDateTime.of(2026, 12, 7, 12, 0)).containsEntry("CREATED_BY_TYPE_CD", "SYSTEM");
        assertThat(l(h.get("SHORTAGE_RECONFIRM_SHIPMENT_WAYBILL_ID"))).isEqualTo(w);
        assertThat(l(h.get("SHORTAGE_RECONFIRM_SHIPMENT_REQUEST_ITEM_ID"))).isEqualTo(s.requestItemId());
        assertThat(orderStatus(s.orderId())).isEqualTo("SHIPPED");

        clock.set(LocalDateTime.of(2026, 12, 7, 15, 0));
        ConfirmResult r2 = confirmLine(w, s.requestItemId(), 0, "NO_SHORTAGE", 0, null);
        assertThat(r2.orderItems()).extracting(ShortageReshipTest::outcome).containsExactly("RESTORED");
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("CONFIRMED_SHORTAGE_QTY", 0).containsEntry("PREVIOUS_CONFIRMED_SHORTAGE_QTY", 1);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 10, 0));
        Map<String, Object> h2 = itemHist(s.orderItemId()).getLast();
        assertThat(h2).containsEntry("DELIVERY_JUDGMENT_TRIGGER_CD", "SHORTAGE_QTY_DECREASED").containsEntry("SHORTAGE_DELTA_QTY", -1)
                .containsEntry("STATUS_CHANGED_AT", LocalDateTime.of(2026, 12, 7, 10, 0)).containsEntry("CREATED_AT", LocalDateTime.of(2026, 12, 7, 15, 0))
                .containsEntry("JUDGMENT_DELIVERED_QTY", 2).containsEntry("JUDGMENT_CONFIRMED_SHORTAGE_QTY", 0);
        assertThat(orderStatus(s.orderId())).isEqualTo("DELIVERED");
    }

    @Test
    @DisplayName("입력 검사: 관리자만, 근거 필수, 원인·수량 조합, 담은 수량 초과, 배송 완료 전 운송장은 409, 훼손만 확정하면 상태 그대로")
    void inputChecks() {
        Shipped s = shipped(2, 2);
        long w = s.waybillIds().getFirst();
        long ri = s.requestItemId();
        code(() -> confirmLine(w, ri, 1, "WAREHOUSE_OMISSION", 0, null), ErrorCode.SHIPMENT_STATE_CONFLICT);   // 배송 완료 전
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        code(() -> ActorContext.callAs(Actor.member(MEMBER), () -> shortages.confirm(w, List.of(new ShortageInput(ri, 1, "WAREHOUSE_OMISSION", 0, null)), "근거")),
                ErrorCode.ADMIN_ACTOR_REQUIRED);
        code(() -> asWorker(() -> shortages.confirm(w, List.of(new ShortageInput(ri, 1, "WAREHOUSE_OMISSION", 0, null)), " ")), ErrorCode.SHORTAGE_INPUT_INVALID);
        code(() -> confirmLine(w, ri, 0, "WAREHOUSE_OMISSION", 0, null), ErrorCode.SHORTAGE_INPUT_INVALID);
        code(() -> confirmLine(w, ri, 1, "NO_SHORTAGE", 0, null), ErrorCode.SHORTAGE_INPUT_INVALID);
        code(() -> confirmLine(w, ri, 0, "NO_SHORTAGE", 1, null), ErrorCode.SHORTAGE_INPUT_INVALID);
        code(() -> confirmLine(w, ri, 2, "WAREHOUSE_OMISSION", 1, "COURIER_DAMAGE"), ErrorCode.SHORTAGE_INPUT_INVALID);   // 2 + 1 > 2
        assertThat(waybillItem(w, ri).get("SHORTAGE_DAMAGE_CONFIRMED_AT")).isNull();

        ConfirmResult r = confirmLine(w, ri, 0, "NO_SHORTAGE", 1, "COURIER_DAMAGE");
        assertThat(r.orderItems()).extracting(ShortageReshipTest::outcome).containsExactly("UNCHANGED");
        assertThat(waybillItem(w, ri)).containsEntry("CONFIRMED_DAMAGED_QTY", 1).containsEntry("DAMAGE_CAUSE_CD", "COURIER_DAMAGE");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
    }

    @Test
    @DisplayName("구매 확정 뒤 미수령: 주문 상품은 그대로, 운송장을 예외 수동 처리 SHORTAGE_AFTER_PURCHASE_CONFIRM으로 (IM-131 A)")
    void afterPurchaseConfirmFlags() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        ActorContext.runAs(Actor.member(MEMBER), () -> confirm.confirmByCustomer(MEMBER, s.orderNo(), s.orderItemNo()));
        ConfirmResult r = confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        assertThat(r.manualCheckFlagged()).isTrue();
        assertThat(r.orderItems()).extracting(ShortageReshipTest::outcome).containsExactly("PURCHASE_CONFIRMED_FLAGGED");
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
        assertThat(waybill(w)).containsEntry("SHIPMENT_WAYBILL_STATUS_CD", "DELIVERED").containsEntry("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD", "SHORTAGE_AFTER_PURCHASE_CONFIRM")
                .containsEntry("MANUAL_CHECK_FLAGGED_AT", LocalDateTime.of(2026, 12, 7, 12, 0));
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("CONFIRMED_SHORTAGE_QTY", 1);
    }

    // ---------------------------------------------------------------- 출고 누락 재발송 (IM-133~IM-136)

    @Test
    @DisplayName("창고에서 찾은 상품: 출고 원장 되돌림(REVERSAL·REPOST), 정상 +1·할당 그대로(바로 팔 수 있는 재고), 운송장 상품 되돌림 1·실제 출발 1. 확정 미수령 넘기·원인 다름·행 버전 다름 거부")
    void foundInWarehouse() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        long ri = s.requestItemId();
        long v0 = l(waybillItem(w, ri).get("ROW_VER"));
        code(() -> found(w, ri, 1, v0), ErrorCode.SHIPMENT_STATE_CONFLICT);   // 미수령 확정 전 (원인 없음)
        confirmLine(w, ri, 1, "WAREHOUSE_OMISSION", 0, null);
        reship(w, ri, 1);
        Map<String, Object> before = stock1();
        long ver = l(waybillItem(w, ri).get("ROW_VER"));
        code(() -> found(w, ri, 1, ver + 5), ErrorCode.ROW_VERSION_CONFLICT);
        code(() -> found(w, ri, 2, ver), ErrorCode.SHIPMENT_STATE_CONFLICT);   // 확정 미수령 1을 넘음
        FoundItemService.Result r = found(w, ri, 1, ver);
        assertThat(r.shipmentReversedQty()).isEqualTo(1);
        assertThat(waybillItem(w, ri)).containsEntry("SHIPMENT_REVERSED_QTY", 1).containsEntry("NET_SHIPPED_QTY", 1)
                .containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 1).containsEntry("CONFIRMED_SHORTAGE_QTY", 1);
        Map<String, Object> after = stock1();
        assertThat(((Number) after.get("NORMAL_QTY")).intValue()).isEqualTo(((Number) before.get("NORMAL_QTY")).intValue() + 1);
        assertThat(after.get("ALLOCATED_QTY")).isEqualTo(before.get("ALLOCATED_QTY"));
        assertThat(jdbc.queryForList("SELECT CONCAT(SUBSTRING_INDEX(LEDGER_KEY_VAL, ':', 1), ':', NORMAL_DELTA_QTY) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?"
                + " AND (LEDGER_KEY_VAL LIKE 'REVERSAL:%' OR LEDGER_KEY_VAL LIKE 'REPOST:%') ORDER BY STOCK_LEDGER_ID", String.class, maxLedgerId))
                .containsExactly("REVERSAL:2", "REPOST:-1");
        code(() -> found(w, ri, 1, ver + 1), ErrorCode.SHIPMENT_STATE_CONFLICT);   // 누계 2 > 확정 1
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");   // 주문 상품 상태는 그대로 (재발송 출고 전)
    }

    private FoundItemService.Result found(long w, long ri, int qty, long ver) {
        return asWorker(() -> foundItems.returnFound(w, ri, qty, "포장대 아래에서 1벌 발견", ver));
    }

    @Test
    @DisplayName("출고 누락 재발송: 요청·요청 상품·재발송 캐시·출고 센터 할당, 출발하면 재발송 출고 원장·주문 상품 그대로, 배송 완료로 주문 상품 배송 완료")
    void reshipFlow() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        Map<String, Object> before = stock1();

        code(() -> reship(w, s.requestItemId(), 2), ErrorCode.RESHIP_QTY_EXCEEDED);
        ReshipResult r = reship(w, s.requestItemId(), 1);
        assertThat(r.shipmentRequestKeyVal()).isEqualTo("MISSING:" + w + ":1");
        assertThat(r.shipmentRequestStatusCd()).isEqualTo("READY");
        assertThat(r.internalShipTargetDt()).isEqualTo(LocalDate.of(2026, 12, 9));   // 12-07(월) + 2영업일
        Map<String, Object> req = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", r.shipmentRequestId());
        assertThat(req).containsEntry("SHIPMENT_REQUEST_REASON_CD", "MISSING_ITEM_RESHIPMENT").containsEntry("LEGAL_SHIP_DUE_DT", null);
        assertThat(l(req.get("SOURCE_SHIPMENT_WAYBILL_ID"))).isEqualTo(w);
        long rri = r.shipmentRequestItemIds().getFirst();
        Map<String, Object> ri = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", rri);
        assertThat(ri).containsEntry("RESHIPMENT_BASIS_CD", "SHORTAGE").containsEntry("REQUEST_QTY", 1);
        assertThat(l(ri.get("ORIGINAL_SHIPMENT_REQUEST_ITEM_ID"))).isEqualTo(s.requestItemId());
        assertThat(l(ri.get("ORDER_ITEM_ID"))).isEqualTo(s.orderItemId());
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 1);
        Map<String, Object> c = jdbc.queryForMap("SELECT * FROM INV_STOCK_COMMITMENT WHERE SHIPMENT_REQUEST_ITEM_ID = ?", rri);
        assertThat(c).containsEntry("STOCK_COMMITMENT_STATUS_CD", "ALLOCATED").containsEntry("COMMITTED_QTY", 1).containsEntry("ORDER_ITEM_ID", null);
        assertThat(stock1().get("ALLOCATED_QTY")).isEqualTo(((Number) before.get("ALLOCATED_QTY")).intValue() + 1);
        code(() -> reship(w, s.requestItemId(), 1), ErrorCode.RESHIP_QTY_EXCEEDED);                                   // 남은 수량 0
        code(() -> confirmLine(w, s.requestItemId(), 0, "NO_SHORTAGE", 0, null), ErrorCode.SHORTAGE_BELOW_RESHIPPED);   // 재발송보다 작게

        // 출발: 기존 창고 흐름
        clock.set(LocalDateTime.of(2026, 12, 8, 9, 0));
        assertThat(asWorker(() -> work.release(r.shipmentRequestId())).done()).isTrue();
        ShipmentRow sh = asWorker(() -> work.createShipment(List.of(r.shipmentRequestId())));
        IssuedWaybill nw = asWorker(() -> work.issueWaybill(sh.shipmentId, List.of(new PackLine(rri, 1)), "SMALL"));
        asWorker(() -> { work.verifyPack(nw.waybillId(), "BARCODE_SCAN"); return null; });
        int histBefore = itemHist(s.orderItemId()).size();
        assertThat(asWorker(() -> work.dispatch(sh.shipmentId)).done()).isTrue();
        assertThat(itemHist(s.orderItemId())).hasSize(histBefore);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
        assertThat(jdbc.queryForObject("SELECT STOCK_LEDGER_REASON_CD FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? ORDER BY STOCK_LEDGER_ID DESC LIMIT 1",
                String.class, maxLedgerId)).isEqualTo("RESHIP_SHIPMENT");
        assertThat(jdbc.queryForObject("SELECT STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT WHERE SHIPMENT_REQUEST_ITEM_ID = ?", String.class, rri))
                .isEqualTo("CLOSED");

        clock.set(LocalDateTime.of(2026, 12, 9, 12, 0));
        deliver(nw.waybillId(), LocalDateTime.of(2026, 12, 9, 10, 0));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 9, 10, 0));
        assertThat(itemHist(s.orderItemId()).getLast()).containsEntry("JUDGMENT_RESHIP_DELIVERED_QTY", 1).containsEntry("JUDGMENT_CONFIRMED_SHORTAGE_QTY", 1);
    }

    @Test
    @DisplayName("재발송할 상품이 창고에 없음 (STB-78): 재발송에 잡은 재고만 풀리고 실물이 줄며 요청이 닫힌다. 주문 상품·환불·원래 출고에 남은 확보는 그대로고, 재고가 있으면 다시 재발송할 수 있다")
    void reshipShortage() {
        Shipped s = shipped(3, 2);   // 1벌은 원래 출고 요청에 남아 확보가 살아 있다
        long w = s.waybillIds().getFirst();
        clock.set(NOW.plusDays(1));
        deliver(w, NOW.plusDays(1).minusHours(1));
        confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        long open = queries.shipmentStallCounts(null).missingOpenCnt();   // 이 박스가 들어 있다
        Map<String, Object> free = stock1();
        ReshipResult rs = reship(w, s.requestItemId(), 1);
        assertThat(queries.shipmentStallCounts(null).missingOpenCnt()).as("재발송하면 빠진다").isEqualTo(open - 1);
        long rri = rs.shipmentRequestItemIds().getFirst();
        String own = "SELECT STOCK_COMMITMENT_STATUS_CD, REMAINING_COMMITTED_QTY, RELEASED_QTY FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ?";
        Map<String, Object> commitment = jdbc.queryForMap(own, s.orderItemId()), item = item(s.orderItemId());
        assertThat(commitment).containsEntry("REMAINING_COMMITTED_QTY", 1);
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 1);

        var done = asWorker(() -> work.reportPickShortage(rri, 1, "RESHIPSHORT1"));
        assertThat(done.done()).isTrue();
        assertThat(done.refundRequestId()).isNull();
        assertThat(jdbc.queryForMap("SELECT SHIPMENT_REQUEST_STATUS_CD, SHIPMENT_REQUEST_CANCEL_REASON_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", rs.shipmentRequestId()))
                .containsEntry("SHIPMENT_REQUEST_STATUS_CD", "CANCELED").containsEntry("SHIPMENT_REQUEST_CANCEL_REASON_CD", "OUT_OF_STOCK");
        assertThat(jdbc.queryForMap("SELECT STOCK_COMMITMENT_STATUS_CD, RELEASED_QTY FROM INV_STOCK_COMMITMENT WHERE SHIPMENT_REQUEST_ITEM_ID = ?", rri))
                .containsEntry("STOCK_COMMITMENT_STATUS_CD", "CLOSED").containsEntry("RELEASED_QTY", 1);
        assertThat(stock1()).containsEntry("ALLOCATED_QTY", free.get("ALLOCATED_QTY")).containsEntry("NORMAL_QTY", ((Number) free.get("NORMAL_QTY")).intValue() - 1);
        assertThat(queries.shipmentStallCounts(null).missingOpenCnt()).as("재발송이 품절로 닫히면 다시 보인다").isEqualTo(open);
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 0);
        assertThat(jdbc.queryForMap(own, s.orderItemId())).isEqualTo(commitment);
        assertThat(item(s.orderItemId())).isEqualTo(item);
        assertThat(refunds(s.orderId())).isZero();
        code(() -> asWorker(() -> work.reportPickShortage(rri, 1, "RESHIPSHORT1")), ErrorCode.SHORTAGE_QTY_EXCEEDED);   // 두 번 보내도 한 번
        shortageSumsMatch(s, rri);

        long again = reship(w, s.requestItemId(), 1).shipmentRequestItemIds().getFirst();
        assertThat(again).isNotEqualTo(rri);
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 1);

        assertThat(asWorker(() -> work.reportPickShortage(s.requestItemId(), 1, "ORDERSHORT01")).done()).isTrue();   // 원래 주문 출고의 결품은 전과 같다
        assertThat(jdbc.queryForMap(own, s.orderItemId())).containsEntry("REMAINING_COMMITTED_QTY", 0).containsEntry("RELEASED_QTY", 1);
        assertThat(refunds(s.orderId())).isEqualTo(1);
        shortageSumsMatch(s, rri, again);
    }

    @Test
    @DisplayName("재발송 2벌 가운데 1벌만 없음 (STB-78): 요청은 열려 있고 남은 1벌은 그대로 떠난다. 같은 결품을 함께 두 번 보내도 한 번만 된다")
    void reshipShortagePartial() throws Exception {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        confirmLine(w, s.requestItemId(), 2, "WAREHOUSE_OMISSION", 0, null);
        ReshipResult rs = reship(w, s.requestItemId(), 2);
        long rri = rs.shipmentRequestItemIds().getFirst();
        int normal = ((Number) stock1().get("NORMAL_QTY")).intValue();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        int ok = 0;
        try {
            List<Future<Boolean>> fs = new ArrayList<>();
            for (int i = 0; i < 2; i++) fs.add(ex.submit(() -> { go.await(); return asWorker(() -> work.reportPickShortage(rri, 1, "RESHIPSHORT2")).done(); }));
            go.countDown();
            for (Future<Boolean> f : fs) if (f.get(60, TimeUnit.SECONDS)) ok++;   // 늦은 쪽은 이미 처리됨
        } finally {
            ex.shutdownNow();
        }
        assertThat(ok).isEqualTo(1);
        assertThat(((Number) stock1().get("NORMAL_QTY")).intValue()).isEqualTo(normal - 1);
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 1);
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, rs.shipmentRequestId())).isEqualTo("READY");
        assertThat(asWorker(() -> work.release(rs.shipmentRequestId())).done()).isTrue();
        ShipmentRow sh = asWorker(() -> work.createShipment(List.of(rs.shipmentRequestId())));
        IssuedWaybill nw = asWorker(() -> work.issueWaybill(sh.shipmentId, List.of(new PackLine(rri, 1)), "SMALL"));
        asWorker(() -> { work.verifyPack(nw.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(sh.shipmentId)).done()).isTrue();
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, rs.shipmentRequestId())).isEqualTo("SHIPPED");
        shortageSumsMatch(s, rri);
    }

    // ---------------------------------------------------------------- 다시 보낼 재고가 없는 미수령의 환불 (IM-979)

    /** 출고 센터 코트 블랙 M의 바로 잡을 수 있는 수량을 left로 */
    private void leaveStock(int left) {
        jdbc.update("UPDATE INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = s.WAREHOUSE_ID SET s.NORMAL_QTY = s.RESERVED_QTY + s.ALLOCATED_QTY + ?,"
                + " s.SOLD_OUT_AT = CASE WHEN s.FIRST_GENERAL_ORDERABLE_AT IS NOT NULL AND ? <= s.SAFETY_STOCK_QTY THEN COALESCE(s.SOLD_OUT_AT, '2026-12-06 12:00:00') END"
                + " WHERE s.SKU_ID = 1 AND w.WAREHOUSE_ROLE_CD = 'FULFILLMENT'", left, left);
    }

    private WaybillShortageService.MissingRefundQuote quote(long w, long reqItem, Integer qty) {
        return asWorker(() -> shortages.quoteMissingRefund(w, reqItem, qty));
    }

    private WaybillShortageService.MissingRefundResult refund(long w, long reqItem, int qty, long rowVer, long expected) {
        return asWorker(() -> shortages.refundMissing(w, new WaybillShortageService.MissingRefundInput(reqItem, qty, rowVer, expected, "문의 전화 12-07", null), r -> {}));
    }

    private String shortageRows() {
        var rule = com.shop.batch.SumCheckProbe.ALL.stream().filter(r -> r.code().equals("SHORTAGE_THREE_WAY")).findFirst().orElseThrow();
        return String.valueOf(com.shop.batch.SumCheckProbe.run(sumChecks, rule, clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDateTime(), null).getOrDefault("rows", ""));
    }

    @Test
    @DisplayName("못 받은 1벌 환불 (IM-979): 재고가 있으면 재발송해야 해 거절, 없으면 낸 돈의 절반을 한 번만 돌려주고 받은 1벌로 배송 완료가 된다. 재고는 그대로이고 합계 검증이 어긋난 값을 잡는다")
    void refundMissing() {
        long open = queries.shipmentStallCounts(null).missingOpenCnt();
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        code(() -> quote(w, it, 1), ErrorCode.MISSING_REFUND_NOT_ALLOWED);   // 미수령을 확정하기 전
        confirmLine(w, it, 1, "WAREHOUSE_OMISSION", 0, null);
        assertThat(queries.shipmentStallCounts(null).missingOpenCnt()).as("못 받은 수량이 남은 박스 (IM-982)").isEqualTo(open + 1);
        assertThat(quote(w, it, null)).extracting("qty", "maxQty", "customerMaxQty", "reshippableQty", "refundAmt").containsExactly(0, 0, 1, 1, 0L);
        var have = quote(w, it, 1);
        code(() -> refund(w, it, 1, have.rowVer(), have.refundAmt()), ErrorCode.MISSING_REFUND_NOT_ALLOWED);   // 재고가 있으면 재발송이 기본

        leaveStock(0);
        Map<String, Object> stock = stock1();
        long pay = jdbc.queryForObject("SELECT ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, s.orderItemId());
        var q = quote(w, it, 1);
        assertThat(q.itemNm()).isNotBlank();
        assertThat(q).extracting("qty", "maxQty", "reshippableQty", "refundAmt", "deliveryFeeAmt").containsExactly(1, 1, 0, pay / 2, 0L);
        assertThat(refunds(s.orderId())).isZero();
        code(() -> refund(w, it, 1, q.rowVer(), q.refundAmt() + 1), ErrorCode.REFUND_AMOUNT_CHANGED);
        code(() -> refund(w, it, 2, q.rowVer(), q.refundAmt()), ErrorCode.MISSING_REFUND_NOT_ALLOWED);

        var r = refund(w, it, 1, q.rowVer(), q.refundAmt());
        assertThat(r).extracting("orderItemStatusCd", "canceledQty", "refundAmt").containsExactly("DELIVERED", 1, pay / 2);
        assertThat(item(s.orderItemId())).containsEntry("CANCELED_QTY", 1).containsEntry("DELIVERED_AT", LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(waybillItem(w, it)).containsEntry("CANCELED_INSTEAD_OF_RESHIPMENT_QTY", 1).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 0);
        assertThat(stock1()).isEqualTo(stock);
        assertThat(queries.shipmentStallCounts(null).missingOpenCnt()).isEqualTo(open);
        assertThat(jdbc.queryForMap("SELECT REFUND_TOTAL_AMT, REFUND_REQUEST_STATUS_CD, PAYMENT_REFUND_REASON_CD FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", s.orderId()))
                .containsEntry("REFUND_REQUEST_STATUS_CD", "COMPLETED").containsEntry("PAYMENT_REFUND_REASON_CD", "OUT_OF_STOCK_REFUND")
                .satisfies(m -> assertThat(l(m.get("REFUND_TOTAL_AMT"))).isEqualTo(pay / 2));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?", Integer.class, "PAY_REFUND_COMPLETED:" + r.refundRequestId() + "%")).isEqualTo(1);
        shortageSumsMatch(s);
        assertThat(shortages.missingRefunds(w)).singleElement().satisfies(x -> assertThat(x).extracting("refundRequestId", "stateCd", "refundAmt").containsExactly(r.refundRequestId(), "SUCCEEDED", pay / 2));

        code(() -> refund(w, it, 1, q.rowVer(), q.refundAmt()), ErrorCode.MISSING_REFUND_NOT_ALLOWED);   // 두 번 눌러도 한 번
        leaveStock(5);
        code(() -> reship(w, it, 1), ErrorCode.RESHIP_QTY_EXCEEDED);
        code(() -> confirmLine(w, it, 0, "NO_SHORTAGE", 0, null), ErrorCode.SHORTAGE_BELOW_RESHIPPED);
        assertThat(refunds(s.orderId())).isEqualTo(1);

        String line = "DLV_SHIPMENT_WAYBILL_ITEM:" + w + ":" + it;
        assertThat(shortageRows()).doesNotContain(line, "PAY_REFUND_REQUEST:" + r.refundRequestId());
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET CANCELED_INSTEAD_OF_RESHIPMENT_QTY = 0 WHERE SHIPMENT_WAYBILL_ID = ? AND SHIPMENT_REQUEST_ITEM_ID = ?", w, it);
        assertThat(shortageRows()).as("환불은 있는데 상자에 적히지 않음").contains("PAY_REFUND_REQUEST:" + r.refundRequestId());
        jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL_ITEM SET CANCELED_INSTEAD_OF_RESHIPMENT_QTY = 1, CONFIRMED_SHORTAGE_QTY = 2, PACKED_QTY = 2 WHERE SHIPMENT_WAYBILL_ID = ? AND SHIPMENT_REQUEST_ITEM_ID = ?", w, it);
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET CANCELED_QTY = 0 WHERE ORDER_ITEM_ID = ?", s.orderItemId());
        assertThat(shortageRows()).as("주문 상품의 취소 수량이 모자람").contains(line);
    }

    @Test
    @DisplayName("주문한 2벌을 모두 못 받음 (IM-979): 한 벌씩 나눠 환불해도 끝수까지 맞고, 마지막에 처음 낸 배송비도 돌려주며 주문이 취소로 끝난다")
    void refundMissingWholeOrder() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        confirmLine(w, it, 2, "COURIER_PARTIAL_LOSS", 0, null);
        leaveStock(0);
        long paid = jdbc.queryForObject("SELECT APPROVED_AMT FROM PAY_PAYMENT WHERE ORDER_ID = ?", Long.class, s.orderId());
        var q1 = quote(w, it, 1);
        assertThat(refund(w, it, 1, q1.rowVer(), q1.refundAmt()).orderItemStatusCd()).isEqualTo("SHIPPED");   // 두 벌 가운데 받은 것이 없음
        code(() -> refund(w, it, 1, q1.rowVer(), q1.refundAmt()), ErrorCode.ROW_VERSION_CONFLICT);
        var q2 = quote(w, it, 1);
        var r2 = refund(w, it, 1, q2.rowVer(), q2.refundAmt());
        assertThat(r2.orderItemStatusCd()).isEqualTo("CANCELED");
        assertThat(q1.refundAmt() + q2.refundAmt()).isEqualTo(paid);
        assertThat(orderStatus(s.orderId())).isEqualTo("ALL_CANCELED");
        assertThat(jdbc.queryForObject("SELECT REFUNDABLE_AMT FROM PAY_PAYMENT WHERE ORDER_ID = ?", Long.class, s.orderId())).isZero();
        shortageSumsMatch(s);
    }

    @Test
    @DisplayName("동시성 (IM-979): 같은 환불 두 번, 환불과 재발송이 함께 와도 하나만 된다. 못 받은 수량보다 많이 처리되지 않는다")
    void refundMissingConcurrent() throws Exception {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        confirmLine(w, it, 2, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(0);
        var q = quote(w, it, 1);
        assertThat(together(() -> refund(w, it, 1, q.rowVer(), q.refundAmt()))).isEqualTo(1);
        assertThat(refunds(s.orderId())).isEqualTo(1);

        leaveStock(20);   // 다음 주문을 받을 재고 (안전 재고 5)
        Shipped t = deliveredTwo();
        long v = t.waybillIds().getFirst(), ti = t.requestItemId();
        confirmLine(v, ti, 2, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(1);   // 한 벌은 재발송할 수 있고, 한 벌은 근거 없이 환불할 수 있다
        var p = quote(v, ti, 1);
        assertThat(p).extracting("maxQty", "customerMaxQty", "reshippableQty").containsExactly(1, 2, 1);
        java.util.concurrent.atomic.AtomicInteger turn = new java.util.concurrent.atomic.AtomicInteger();
        assertThat(together(() -> turn.getAndIncrement() == 0 ? (Object) refund(v, ti, 1, p.rowVer(), p.refundAmt())
                : asWorker(() -> shortages.requestMissingReship(v, List.of(new ReshipInput(ti, 1, p.rowVer())))))).isEqualTo(1);
        Map<String, Object> wi = waybillItem(v, ti);
        assertThat(l(wi.get("SHORTAGE_RESHIPMENT_REQUEST_QTY")) + l(wi.get("CANCELED_INSTEAD_OF_RESHIPMENT_QTY"))).isEqualTo(1);
    }

    /** 상품 판매 집계의 계산 프로시저가 그날의 SKU 1에 준 값: 판매 수량, 판매 금액, 취소 수량, 취소 금액 */
    private List<Long> sold(java.time.LocalDate day) {
        return new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource())).execute(st -> {
            jdbc.execute("CALL PRD_SALES_CALC('" + day.minusDays(7) + "', '" + day + "', '2027-01-01 00:00:00', 0)");
            return jdbc.query("SELECT ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCELED_AMT FROM tmp_prd_sales WHERE SALES_DT = ? AND SKU_ID = 1",
                    (rs, i) -> List.of(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)), day).stream().findFirst().orElse(List.of(0L, 0L, 0L, 0L));
        });
    }

    @Test
    @DisplayName("판매 집계 (STB-111): 못 받은 수량을 이틀에 나눠 1벌씩 환불하면 그날그날 취소 수량 1과 단가만큼 늘고, 처음 판매한 날의 수량과 금액은 그대로다")
    void missingRefundInSalesStat() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        confirmLine(w, it, 2, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(0);
        java.time.LocalDate paid = jdbc.queryForObject("SELECT DATE(PAYMENT_COMPLETED_AT) FROM ORD_ORDER WHERE ORDER_ID = ?", java.time.LocalDate.class, s.orderId());
        long unit = jdbc.queryForObject("SELECT UNIT_PRICE_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, s.orderItemId());
        java.time.LocalDate d1 = java.time.LocalDate.of(2026, 12, 8), d2 = d1.plusDays(1);
        List<Long> first = sold(paid), b1 = sold(d1), b2 = sold(d2);
        clock.set(d1.atTime(9, 0));
        var q = quote(w, it, 1);
        refund(w, it, 1, q.rowVer(), q.refundAmt());
        clock.set(d2.atTime(9, 0));
        var r = quote(w, it, 1);
        refund(w, it, 1, r.rowVer(), r.refundAmt());
        assertThat(sold(d1)).containsExactly(b1.get(0), b1.get(1), b1.get(2) + 1, b1.get(3) + unit);
        assertThat(sold(d2)).as("누계가 아니라 그날의 수량").containsExactly(b2.get(0), b2.get(1), b2.get(2) + 1, b2.get(3) + unit);
        assertThat(sold(paid)).as("처음 판매한 날").isEqualTo(first);

        // 재발송하려던 것이 품절로 닫히고(재고 확보 해제) 환불되면 한 번만 센다
        clock.set(NOW);
        leaveStock(20);
        Shipped t = deliveredTwo();
        long v = t.waybillIds().getFirst(), ti = t.requestItemId();
        confirmLine(v, ti, 1, "WAREHOUSE_OMISSION", 0, null);
        java.time.LocalDate d3 = d2.plusDays(1);
        List<Long> b3 = sold(d3);
        clock.set(d3.atTime(9, 0));
        long rri = reship(v, ti, 1).shipmentRequestItemIds().getFirst();
        asWorker(() -> work.reportPickShortage(rri, 1, "RESHIPSTAT01"));
        assertThat(sold(d3)).as("재발송의 결품은 판매 취소가 아님").isEqualTo(b3);
        leaveStock(0);
        var z = quote(v, ti, 1);
        refund(v, ti, 1, z.rowVer(), z.refundAmt());
        assertThat(sold(d3)).containsExactly(b3.get(0), b3.get(1), b3.get(2) + 1, b3.get(3) + unit);
    }

    @Test
    @DisplayName("저장의 답이 끊김 (환불 화면 조건 5): 미리 받은 요청 키로 처리 상태를 확인한다. 저장 전에는 없음, 저장이 도는 동안 물으면 끝난 다음의 답, 저장이 되돌려지면 없음, 같은 키로 다시 저장하면 거절")
    void refundStatusByRequestKey() throws Exception {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        confirmLine(w, it, 2, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(0);
        assertThat(quote(w, it, null).requestKey()).isNull();
        var q = quote(w, it, 1);
        assertThat(q.requestKey()).isEqualTo("MISSING_REFUND:" + w + ":" + it + ":1");
        java.util.function.IntFunction<com.shop.payment.service.RefundRequestService.RefundStatus> status = cum -> asWorker(() -> shortages.missingRefundStatus(w, it, cum));
        assertThat(status.apply(1)).extracting("stateCd", "saved", "refundRequestId").containsExactly("NONE", false, null);
        java.util.function.BiFunction<String, java.util.function.Consumer<WaybillShortageService.MissingRefundResult>, WaybillShortageService.MissingRefundResult> save = (key, audit) ->
                asWorker(() -> shortages.refundMissing(w, new WaybillShortageService.MissingRefundInput(it, 1, q.rowVer(), q.refundAmt(), "문의 전화 12-07", null, key), audit));
        code(() -> save.apply("MISSING_REFUND:" + w + ":" + it + ":2", r -> {}), ErrorCode.ROW_VERSION_CONFLICT);

        for (boolean fail : new boolean[] {true, false}) {
            CountDownLatch saving = new CountDownLatch(1), finish = new CountDownLatch(1);
            ExecutorService ex = Executors.newFixedThreadPool(2);
            try {
                Future<?> saved = ex.submit(() -> save.apply(q.requestKey(), r -> {
                    saving.countDown();
                    try { finish.await(60, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                    if (fail) throw new IllegalStateException("저장 실패");
                }));
                assertThat(saving.await(60, TimeUnit.SECONDS)).isTrue();
                var asked = ex.submit(() -> status.apply(1));
                assertThatThrownBy(() -> asked.get(1, TimeUnit.SECONDS)).as("도는 중에는 없다고 답하지 않는다").isInstanceOf(java.util.concurrent.TimeoutException.class);
                finish.countDown();
                assertThat(asked.get(60, TimeUnit.SECONDS)).extracting("saved").isEqualTo(!fail);
                if (fail) assertThatThrownBy(() -> saved.get(60, TimeUnit.SECONDS)).hasRootCauseMessage("저장 실패");
                else saved.get(60, TimeUnit.SECONDS);
            } finally {
                finish.countDown();
                ex.shutdownNow();
            }
        }
        assertThat(status.apply(1)).extracting("stateCd", "saved", "refundAmt").containsExactly("SUCCEEDED", true, q.refundAmt());
        assertThat(status.apply(2).saved()).isFalse();
        code(() -> save.apply(q.requestKey(), r -> {}), ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(refunds(s.orderId())).isEqualTo(1);
    }

    @Test
    @DisplayName("재고가 있어도 고객이 환불을 요청했으면 근거를 적고 환불한다 (IM-979). 근거가 틀리거나 처리 기록을 남기지 못하면 아무것도 바뀌지 않고, 재발송이 진행 중인 수량은 환불되지 않는다")
    void refundMissingOnCustomerRequest() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        confirmLine(w, it, 1, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(5);
        var q = quote(w, it, 1);
        assertThat(q).extracting("maxQty", "customerMaxQty").containsExactly(0, 1);
        LocalDateTime now = LocalDateTime.of(2026, 12, 7, 12, 0);
        java.util.function.BiFunction<WaybillShortageService.CustomerRequest, java.util.function.Consumer<WaybillShortageService.MissingRefundResult>, WaybillShortageService.MissingRefundResult> go =
                (cr, audit) -> asWorker(() -> shortages.refundMissing(w, new WaybillShortageService.MissingRefundInput(it, 1, q.rowVer(), q.refundAmt(), "문의 전화 12-07", cr), audit));
        code(() -> go.apply(new WaybillShortageService.CustomerRequest("CHAT", now, "다른 곳에서 삼"), r -> {}), ErrorCode.INVALID_REQUEST);
        code(() -> go.apply(new WaybillShortageService.CustomerRequest("PHONE", now.plusHours(1), "다른 곳에서 삼"), r -> {}), ErrorCode.INVALID_REQUEST);
        var ok = new WaybillShortageService.CustomerRequest("PHONE", now.minusHours(1), "다른 곳에서 삼");
        assertThatThrownBy(() -> go.apply(ok, r -> { throw new IllegalStateException("기록 실패"); })).isInstanceOf(IllegalStateException.class);
        assertThat(refunds(s.orderId())).isZero();
        assertThat(waybillItem(w, it)).containsEntry("CANCELED_INSTEAD_OF_RESHIPMENT_QTY", 0);
        assertThat(go.apply(ok, r -> {}).orderItemStatusCd()).isEqualTo("DELIVERED");
        assertThat(refunds(s.orderId())).isEqualTo(1);
        assertThat(item(s.orderItemId())).as("고객이 요청한 환불은 공급 곤란이 아님").containsEntry("SUPPLY_DIFFICULTY_REASON_CD", null);
        String notice = "SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL LIKE ?";
        assertThat(jdbc.queryForObject(notice, Integer.class, "ORD_SUPPLY_DIFFICULTY:" + s.orderItemId() + ":%")).isZero();

        leaveStock(20);   // 다음 주문을 받을 재고 (안전 재고 5)
        Shipped u = deliveredTwo();   // 운송 중 분실은 재발송할 길이 없어 재고가 있어도 근거 없이 환불한다
        long uw = u.waybillIds().getFirst(), ui = u.requestItemId();
        confirmLine(uw, ui, 1, "COURIER_PARTIAL_LOSS", 0, null);
        var lost = quote(uw, ui, 1);
        assertThat(lost).extracting("maxQty", "customerMaxQty", "reshippableQty").containsExactly(1, 1, 0);
        assertThat(refund(uw, ui, 1, lost.rowVer(), lost.refundAmt()).orderItemStatusCd()).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject(notice, Integer.class, "ORD_SUPPLY_DIFFICULTY:" + u.orderItemId() + ":%")).isEqualTo(1);

        Shipped t = deliveredTwo();
        long v = t.waybillIds().getFirst();
        confirmLine(v, t.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        reship(v, t.requestItemId(), 1);
        code(() -> quote(v, t.requestItemId(), 1), ErrorCode.MISSING_REFUND_NOT_ALLOWED);
        assertThat(quote(v, t.requestItemId(), null).customerMaxQty()).isZero();
    }

    @Test
    @DisplayName("PG가 늦거나 답하지 않음 (IM-979): 화면에는 결과 미확인으로 보이고, 다시 눌러도 환불은 한 번이며 PG에 같은 번호로만 다시 묻는다")
    void refundMissingPgUnknown(@Autowired com.shop.payment.pg.FakePgClient pg) {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        confirmLine(w, it, 1, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(0);
        String cno = jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = ?", String.class, s.orderId()) + "-C001";
        pg.prepareCancel(cno, x -> { throw new com.shop.payment.pg.PgUnknownResultException("read timeout"); });
        var q = quote(w, it, 1);
        refund(w, it, 1, q.rowVer(), q.refundAmt());
        assertThat(shortages.missingRefunds(w)).singleElement().satisfies(x -> assertThat(x.stateCd()).isEqualTo("UNKNOWN"));
        code(() -> refund(w, it, 1, q.rowVer(), q.refundAmt()), ErrorCode.MISSING_REFUND_NOT_ALLOWED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_PAYMENT_REFUND c JOIN PAY_REFUND_REQUEST r ON r.REFUND_REQUEST_ID = c.REFUND_REQUEST_ID WHERE r.ORDER_ID = ?", Integer.class, s.orderId())).isEqualTo(1);
    }

    @Test
    @DisplayName("구매 확정 뒤에 안 미수령 (IM-979): 상태는 구매 확정 그대로 두고 그 수량만 취소하고 환불한다")
    void refundMissingAfterPurchaseConfirmed() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst(), it = s.requestItemId();
        ActorContext.callAs(Actor.member(MEMBER), () -> { confirm.confirmByCustomer(MEMBER, s.orderNo(), s.orderItemNo()); return null; });
        confirmLine(w, it, 1, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(0);
        var q = quote(w, it, 1);
        assertThat(refund(w, it, 1, q.rowVer(), q.refundAmt()).orderItemStatusCd()).isEqualTo("PURCHASE_CONFIRMED");
        assertThat(item(s.orderItemId())).containsEntry("CANCELED_QTY", 1).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
        shortageSumsMatch(s);
    }

    // ---------------------------------------------------------------- 매출 인식과 미수령 환불의 차례 (STB-140 의심, 11번)

    /** 이력에서 배송 완료와 되돌림만: 뒤 상태와 판정한 필요 수량 */
    private List<String> judged(Shipped s) {
        return itemHist(s.orderItemId()).stream().filter(h -> "DELIVERED".equals(h.get("AFTER_STATUS_CD")) || "DELIVERED".equals(h.get("BEFORE_STATUS_CD")))
                .map(h -> h.get("AFTER_STATUS_CD") + " " + h.get("JUDGMENT_REQUIRED_QTY")).toList();
    }

    private void refundOne(Shipped s, long w) {
        confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        leaveStock(0);
        var q = quote(w, s.requestItemId(), 1);
        refund(w, s.requestItemId(), 1, q.rowVer(), q.refundAmt());
    }

    @Test
    @DisplayName("STB-140 의심 ②, 구매 확정 전: 3벌 배송, 1벌 미수령 환불, 배송 완료 되돌림, 다시 배송 완료면 매출은 2벌과 낸 돈의 3분의 2. 단계마다 돌려도 한 번에 돌려도 같음")
    void revenueAfterMissingRefundAndRedelivery(@Autowired com.shop.settlement.RevenueMapper revenue) {
        java.time.YearMonth dec = java.time.YearMonth.of(2026, 12);
        var daily = new com.shop.settlement.RevenueProbe(revenue);
        Shipped s = shipped(3, 3);
        long w = s.waybillIds().getFirst(), pay = jdbc.queryForObject("SELECT ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, s.orderItemId());
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        daily.run(s.orderId(), dec);
        assertThat(daily.qty(s.orderItemId())).isEqualTo(3);

        clock.set(LocalDateTime.of(2026, 12, 7, 13, 0));
        refundOne(s, w);
        daily.run(s.orderId(), dec);
        assertThat(daily.qty(s.orderItemId())).as("환불 뒤 " + daily.events()).isEqualTo(2);

        clock.set(LocalDateTime.of(2026, 12, 7, 14, 0));
        assertThat(asWorker(() -> completion.revertDelivered(w, "다른 상자를 잘못 입력")).done()).isTrue();
        daily.run(s.orderId(), dec);
        assertThat(daily.qty(s.orderItemId())).as("되돌린 뒤 " + daily.events()).isZero();

        clock.set(LocalDateTime.of(2026, 12, 7, 15, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 14, 30));
        daily.run(s.orderId(), dec);
        var once = new com.shop.settlement.RevenueProbe(revenue);
        once.run(s.orderId(), dec);
        assertThat(judged(s)).containsExactly("DELIVERED 3", "SHIPPED null", "DELIVERED 2", "SHIPPED null", "DELIVERED 2");
        assertThat(daily.qty(s.orderItemId())).as("다시 배송 완료 " + daily.events()).isEqualTo(2);
        assertThat(once.events()).isEqualTo(daily.events());
        assertThat(daily.net(s.orderItemId())).isEqualTo(once.net(s.orderItemId())).isBetween(pay * 2 / 3 - 1, pay * 2 / 3 + 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID = ?", Integer.class, s.orderItemId())).as("구매 확정 전의 미수령은 상세를 적지 않는다").isZero();
    }

    @Test
    @DisplayName("STB-140 의심 ②, 구매 확정 뒤: 1벌을 미수령 환불한 상품은 배송 완료를 되돌릴 수 없어 이력에 되돌림도 재배송도 생기지 않음")
    void noRedeliveryAfterConfirmedMissingRefund() {
        Shipped s = shipped(3, 3);
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w, LocalDateTime.of(2026, 12, 7, 10, 0));
        ActorContext.callAs(Actor.member(MEMBER), () -> { confirm.confirmByCustomer(MEMBER, s.orderNo(), s.orderItemNo()); return null; });
        refundOne(s, w);
        assertThat(item(s.orderItemId())).containsEntry("CANCELED_QTY", 1).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
        CompletionResult r = asWorker(() -> completion.revertDelivered(w, "다른 상자를 잘못 입력"));
        assertThat(r).extracting("done", "blockedReasonCd").containsExactly(false, "PURCHASE_CONFIRMED");
        code(() -> deliver(w, LocalDateTime.of(2026, 12, 7, 11, 0)), ErrorCode.SHIPMENT_STATE_CONFLICT);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
        assertThat(judged(s)).containsExactly("DELIVERED 3", "PURCHASE_CONFIRMED null");
    }

    /** 결품, 재고 해제, 환불의 합계 검증에 이 시험이 만든 줄이 걸리지 않는다 */
    private void shortageSumsMatch(Shipped s, long... reshipItemIds) {
        var rule = com.shop.batch.SumCheckProbe.ALL.stream().filter(r -> r.code().equals("SHORTAGE_THREE_WAY")).findFirst().orElseThrow();
        Map<String, Object> m = com.shop.batch.SumCheckProbe.run(sumChecks, rule, clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDateTime(), null);
        assertThat(m.get("status")).isIn("PASSED", "VIOLATED");
        String rows = String.valueOf(m.getOrDefault("rows", ""));
        assertThat(rows).doesNotContain("ORD_ORDER_ITEM:" + s.orderItemId(), "DLV_SHIPMENT_REQUEST_ITEM:" + s.requestItemId());
        for (long id : reshipItemIds) assertThat(rows).doesNotContain("DLV_SHIPMENT_REQUEST_ITEM:" + id);
    }

    @Test
    @DisplayName("택배사 발번 요청에 수령 장소·배송 요청·공동현관 출입 방법이 들어가고, 요청을 글로 찍어도 비밀번호와 주소는 나오지 않는다 (STB-79)")
    void issueRequestCarriesDeliveryNotes() {
        Shipped s = shipped(1, 1);
        var r = carrier.request("ISSUE:" + shipment(s.shipmentId()).get("SHIPMENT_NO") + ":1");
        assertThat(r.deliveryPlaceCd()).isEqualTo("DOOR");
        assertThat(r.deliveryRequest()).isEqualTo("부재 시 문 앞에 놓아 주세요");
        assertThat(r.entranceAccessMethodCd()).isEqualTo("PASSWORD");
        assertThat(r.entranceAccess()).isEqualTo("1234#");
        assertThat(r.toString()).doesNotContain("1234#").doesNotContain("1001호").doesNotContain("김주문");
    }

    @Test
    @DisplayName("결품을 고객에게 알리면 그때가 주문 상품과 출고 요청에 함께 남는다 (STB-79)")
    void supplyNoticeMarksRequest() {
        Shipped s = shipped(2, 1);
        assertThat(asWorker(() -> work.reportPickShortage(s.requestItemId(), 1, "ORDERSHORT02")).done()).isTrue();
        String q = "SELECT SUPPLY_DIFFICULTY_NOTIFIED_AT FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?";
        assertThat(jdbc.queryForMap(q, s.requestId())).containsEntry("SUPPLY_DIFFICULTY_NOTIFIED_AT", null);
        NotificationTestSupport.deliver(ntfSender, jdbc, ntfCipher, s.orderId(), "ORD_SUPPLY_DIFFICULTY:" + s.orderItemId());
        assertThat(jdbc.queryForMap(q, s.requestId()).get("SUPPLY_DIFFICULTY_NOTIFIED_AT")).isNotNull().isEqualTo(item(s.orderItemId()).get("SUPPLY_DIFFICULTY_NOTIFIED_AT"));
    }

    private int refunds(long orderId) { return jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, orderId); }

    @Test
    @DisplayName("재발송 거절: 운송 중 일부 분실 줄은 사고 재발송(2차)이라 400, 확정 전 줄은 409")
    void reshipRejects() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        code(() -> reship(w, s.requestItemId(), 1), ErrorCode.RESHIP_QTY_EXCEEDED);
        confirmLine(w, s.requestItemId(), 1, "COURIER_PARTIAL_LOSS", 0, null);
        code(() -> reship(w, s.requestItemId(), 1), ErrorCode.RESHIP_CAUSE_NOT_ALLOWED);
    }

    // ---------------------------------------------------------------- 동시성 (IM-138 A)

    @Test
    @DisplayName("같은 재발송 요청이 두 번 (STB-94): 행 버전을 보지 않으면 요청과 재고 할당이 두 번 되고, 화면에서 본 행 버전을 주면 차례로 와도 함께 와도 한 번만 된다")
    void sameReshipTwice() throws Exception {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        confirmLine(w, s.requestItemId(), 2, "WAREHOUSE_OMISSION", 0, null);
        int allocated = ((Number) stock1().get("ALLOCATED_QTY")).intValue();
        reship(w, s.requestItemId(), 1);   // 막기 전의 모양: 남은 미수령이 있으면 똑같은 두 번째 요청도 받는다
        reship(w, s.requestItemId(), 1);
        assertThat(reships(w)).isEqualTo(2);
        assertThat(((Number) stock1().get("ALLOCATED_QTY")).intValue()).isEqualTo(allocated + 2);

        Shipped t = deliveredTwo();
        long v = t.waybillIds().getFirst();
        confirmLine(v, t.requestItemId(), 2, "WAREHOUSE_OMISSION", 0, null);
        allocated = ((Number) stock1().get("ALLOCATED_QTY")).intValue();
        long seen = l(waybillItem(v, t.requestItemId()).get("ROW_VER"));
        Callable<ReshipResult> request = () -> asWorker(() -> shortages.requestMissingReship(v, List.of(new ReshipInput(t.requestItemId(), 1, seen))));
        assertThat(together(request)).isEqualTo(1);
        code(() -> { try { request.call(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); } }, ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(reships(v)).isEqualTo(1);
        assertThat(((Number) stock1().get("ALLOCATED_QTY")).intValue()).isEqualTo(allocated + 1);
        // 화면을 다시 읽으면 남은 1벌은 일부러 나눠 보낼 수 있다
        long now = l(waybillItem(v, t.requestItemId()).get("ROW_VER"));
        asWorker(() -> shortages.requestMissingReship(v, List.of(new ReshipInput(t.requestItemId(), 1, now))));
        assertThat(reships(v)).isEqualTo(2);
    }

    @Test
    @DisplayName("같은 송장 발번 요청이 두 번 (STB-94): 행 버전을 보지 않으면 박스와 송장이 두 개 되고, 화면에서 본 행 버전을 주면 한 번만 되며 택배사에도 새 송장을 청하지 않는다")
    void sameWaybillTwice() throws Exception {
        Shipped s = opened(2);
        for (int i = 0; i < 2; i++) asWorker(() -> work.issueWaybill(s.shipmentId(), List.of(new PackLine(s.requestItemId(), 1)), "MEDIUM"));
        assertThat(boxes(s.shipmentId())).isEqualTo(2);

        Shipped t = opened(2);
        long seen = requestItemVer(t.requestItemId());
        Callable<IssuedWaybill> request = () -> asWorker(() -> work.issueWaybill(t.shipmentId(), List.of(new PackLine(t.requestItemId(), 1, seen)), "MEDIUM"));
        assertThat(together(request)).isEqualTo(1);
        code(() -> { try { request.call(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); } }, ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(boxes(t.shipmentId())).isEqualTo(1);
        String no = (String) shipment(t.shipmentId()).get("SHIPMENT_NO");
        assertThat(carrier.calls("ISSUE:" + no + ":1")).isPositive();
        assertThat(carrier.calls("ISSUE:" + no + ":2")).as("거절될 요청이 택배사에 두 번째 송장을 만들지 않음").isZero();
        long now = requestItemVer(t.requestItemId());
        asWorker(() -> work.issueWaybill(t.shipmentId(), List.of(new PackLine(t.requestItemId(), 1, now)), "MEDIUM"));
        assertThat(boxes(t.shipmentId())).isEqualTo(2);
    }

    /** 같은 요청 둘을 함께 보내 된 수. 안 된 것은 행 버전이나 상태 충돌이어야 한다 */
    private static <T> int together(Callable<T> request) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        int ok = 0;
        try {
            List<Future<T>> fs = new ArrayList<>();
            for (int i = 0; i < 2; i++) fs.add(ex.submit(() -> { go.await(); return request.call(); }));
            go.countDown();
            for (Future<T> f : fs) {
                try {
                    f.get(60, TimeUnit.SECONDS);
                    ok++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOfSatisfying(BusinessException.class, b -> assertThat(b.code()).isIn(ErrorCode.ROW_VERSION_CONFLICT, ErrorCode.SHIPMENT_STATE_CONFLICT));
                }
            }
        } finally {
            ex.shutdownNow();
        }
        return ok;
    }

    private int reships(long waybillId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SOURCE_SHIPMENT_WAYBILL_ID = ?", Integer.class, waybillId);
    }

    private int boxes(long shipmentId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ?", Integer.class, shipmentId);
    }

    private long requestItemVer(long id) {
        return jdbc.queryForObject("SELECT ROW_VER FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, id);
    }

    @Test
    @DisplayName("동시성: 미수령 1벌에 재발송 1벌 요청 두 건이 함께 오면 하나만 만들어진다")
    void concurrentReship() throws Exception {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        int ok = 0, rejected = 0;
        try {
            List<Future<ReshipResult>> fs = new ArrayList<>();
            for (int i = 0; i < 2; i++) fs.add(ex.submit(() -> { go.await(); return reship(w, s.requestItemId(), 1); }));
            go.countDown();
            for (Future<ReshipResult> f : fs) {
                try {
                    f.get(60, TimeUnit.SECONDS);
                    ok++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOfSatisfying(BusinessException.class, b -> assertThat(b.code()).isEqualTo(ErrorCode.RESHIP_QTY_EXCEEDED));
                    rejected++;
                }
            }
        } finally {
            ex.shutdownNow();
        }
        assertThat(ok).isEqualTo(1);
        assertThat(rejected).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SOURCE_SHIPMENT_WAYBILL_ID = ?", Integer.class, w)).isEqualTo(1);
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 1);
    }

    @Test
    @DisplayName("동시성: 미수령 확정과 자동 구매 확정 배치가 같은 주문 상품에 함께 오면 주문 행 잠금으로 출고 정정이나 예외 수동 처리 중 하나")
    void confirmVsAutoConfirm() throws Exception {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<ConfirmResult> a = ex.submit(() -> { go.await(); return confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null); });
            Future<BatchRunRow> b = ex.submit(() -> { go.await(); return confirm.autoConfirm(); });
            go.countDown();
            ConfirmResult r = a.get(60, TimeUnit.SECONDS);
            b.get(60, TimeUnit.SECONDS);
            String st = (String) item(s.orderItemId()).get("ORDER_ITEM_STATUS_CD");
            if (r.manualCheckFlagged()) {
                assertThat(st).isEqualTo("PURCHASE_CONFIRMED");
                assertThat(waybill(w).get("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD")).isEqualTo("SHORTAGE_AFTER_PURCHASE_CONFIRM");
            } else {
                assertThat(st).isEqualTo("SHIPPED");
                assertThat(r.orderItems()).extracting(ShortageReshipTest::outcome).containsExactly("REVERTED");
                assertThat(waybill(w).get("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD")).isNull();
            }
        } finally {
            ex.shutdownNow();
        }
    }

    @Test
    @DisplayName("미수령을 확정했다가 0으로 되돌려 같은 배송 완료가 다시 기록돼도 자동 구매 확정이 늦춰지지 않는다 (DC-277 B)")
    void restoredDeliveryDoesNotExtendAutoConfirm() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        clock.set(LocalDateTime.of(2026, 12, 14, 9, 0));
        confirmLine(w, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        clock.set(LocalDateTime.of(2026, 12, 14, 15, 0));
        confirmLine(w, s.requestItemId(), 0, "NO_SHORTAGE", 0, null);
        clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
        confirm.autoConfirm();
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("분할 배송: 3벌을 W1 2벌(09:00)·W2 1벌(10:00)로 받은 뒤 W1 미수령 1 → 출고 정정, 0으로 다시 확정하면 복귀 행의 판정 근거는 W2·10:00")
    void splitShipmentRestoreBasis() {
        Shipped s = shipped(3, 2, 1);
        long w1 = s.waybillIds().get(0), w2 = s.waybillIds().get(1);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliver(w1, LocalDateTime.of(2026, 12, 7, 9, 0));
        deliver(w2, LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        confirmLine(w1, s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null);
        assertThat(item(s.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
        clock.set(LocalDateTime.of(2026, 12, 8, 9, 0));
        confirmLine(w1, s.requestItemId(), 0, "NO_SHORTAGE", 0, null);
        Map<String, Object> h = itemHist(s.orderItemId()).getLast();
        assertThat(h).containsEntry("DELIVERY_JUDGMENT_TRIGGER_CD", "SHORTAGE_QTY_DECREASED").containsEntry("STATUS_CHANGED_AT", LocalDateTime.of(2026, 12, 7, 10, 0))
                .containsEntry("JUDGMENT_CONTRIBUTING_WAYBILL_CNT", 2).containsEntry("JUDGMENT_DELIVERED_QTY", 3);
        assertThat(l(h.get("DELIVERY_BASIS_SHIPMENT_WAYBILL_ID"))).isEqualTo(w2);
        assertThat(l(h.get("SHORTAGE_RECONFIRM_SHIPMENT_WAYBILL_ID"))).isEqualTo(w1);
    }

    @Test
    @DisplayName("재발송 재고: 출고 센터 판매 가능 수량이 모자라면 409 OUT_OF_STOCK이고 요청을 만들지 않음, 안전 재고까지 쓰면 확보 행에 사용 수량 (IM-134 A)")
    void reshipStock() {
        Shipped s = deliveredTwo();
        long w = s.waybillIds().getFirst();
        confirmLine(w, s.requestItemId(), 2, "WAREHOUSE_OMISSION", 0, null);
        // 출고 센터 코트 블랙 M: 판매 가능(정상 − 예약 − 할당) 1, 안전 재고 2
        jdbc.update("UPDATE INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = s.WAREHOUSE_ID SET s.NORMAL_QTY = s.RESERVED_QTY + s.ALLOCATED_QTY + 1,"
                + " s.SAFETY_STOCK_QTY = 2,"
                + " s.SOLD_OUT_AT = COALESCE(s.SOLD_OUT_AT, s.FIRST_GENERAL_ORDERABLE_AT) WHERE s.SKU_ID = 1 AND w.WAREHOUSE_ROLE_CD = 'FULFILLMENT'");
        code(() -> reship(w, s.requestItemId(), 2), ErrorCode.OUT_OF_STOCK);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE SOURCE_SHIPMENT_WAYBILL_ID = ?", Integer.class, w)).isZero();
        assertThat(waybillItem(w, s.requestItemId())).containsEntry("SHORTAGE_RESHIPMENT_REQUEST_QTY", 0);
        ReshipResult r = reship(w, s.requestItemId(), 1);
        assertThat(jdbc.queryForObject("SELECT SAFETY_STOCK_USED_QTY FROM INV_STOCK_COMMITMENT WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Integer.class,
                r.shipmentRequestItemIds().getFirst())).isEqualTo(1);
    }

    private static String outcome(WaybillShortageService.ItemOutcome o) {
        return o.outcomeCd();
    }
}
