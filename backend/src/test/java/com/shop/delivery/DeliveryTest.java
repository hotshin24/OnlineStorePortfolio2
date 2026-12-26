package com.shop.delivery;

import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.common.crypto.FieldCipher;
import com.shop.NotificationInsertHook;
import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.carrier.FakeCourierClient;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.delivery.service.WarehouseWorkService.WorkResult;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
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

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 결제 완료 주문의 출고 (IM-62 B~IM-70 B). 회원 1(PLATINUM)이 코트 블랙 M(SKU 1) 1벌을 카드로 결제하면 같은 트랜잭션에서 출고 요청이 생기고,
 * 창고 작업자(관리자 7)가 작업 지시 → 출고 생성 → 발번 → 포장 확인 → 출발을 한다. 택배사는 가짜(FakeCourierClient).
 * 계약 서면 교부 일시는 알림 발송 결과가 채우는 값이라 알림 구현 전인 지금은 테스트가 SQL로 넣는다.
 * 시각은 2026-12-06(일) 12:00 KST 고정. 모두 커밋되므로 테스트가 끝나면 이번에 만든 행을 지우고 현재고를 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, com.shop.NotificationInsertHook.class, DeliveryTest.FixedClock.class})
class DeliveryTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1;
    static final long AMOUNT = 351_820;
    static final Actor WORKER = Actor.admin(7);

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId kst = ZoneId.of("Asia/Seoul");
            return Clock.fixed(ZonedDateTime.of(NOW, kst).toInstant(), kst);
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired NotificationSender ntfSender;
    @Autowired FieldCipher ntfCipher;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired com.shop.delivery.service.DeliveryManualCheckService manualChecks;
    @Autowired FakeCourierClient carrier;
    @Autowired com.shop.delivery.service.WarehouseUndoService undo;
    @Autowired com.shop.order.service.OrderHoldService orderHolds;
    @Autowired com.shop.order.service.OrderCancelService orderCancel;
    @Autowired com.shop.admin.query.AdminQueryService adminQuery;
    @Autowired com.shop.order.service.OrderQueryService orderQuery;

    long maxOrderId;
    long maxShipmentId;
    List<Map<String, Object>> savedStock;

    @BeforeEach
    void save() {
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        maxShipmentId = jdbc.queryForObject("SELECT COALESCE(MAX(SHIPMENT_ID), 0) FROM DLV_SHIPMENT", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
    }

    @AfterEach
    void restore() {
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE wi FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ? ORDER BY SHIPMENT_WAYBILL_ID DESC", maxShipmentId);   // 재발번 행이 이전 행을 가리킴
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?,"
                            + " STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_OUTBOUND_AT"), r.get("STOCK_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    /** 회원 1이 코트 블랙 M 1벌을 주문하고 카드로 결제한다. 주문 ID */
    private long paidOrder() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        OrderCreateRequest req = new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), AMOUNT, ad, "TERMS-2026-11");
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", req).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), AMOUNT));
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    /** 알림 발송 결과가 채우는 계약 서면 교부 (3-9 A, IM-235 A) */
    private void issueContract(long orderId) {
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);   // 알림 발송·결과 조회로 교부 (IM-235 A)
    }

    private long requestId(long orderId) {
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
    }

    private long requestItemId(long requestId) {
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, requestId);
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

    /** 결제 → 교부 → 작업 지시 → 출고 생성 → 발번 → 포장 확인까지 마친 출고. [주문 ID, 출고 요청 ID, 출고 ID] */
    private long[] readyShipment() {
        long orderId = paidOrder();
        issueContract(orderId);
        long req = requestId(orderId);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(requestItemId(req), 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        return new long[]{orderId, req, s.shipmentId};
    }

    private long stockId(long sku, long warehouse) {
        return jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK WHERE SKU_ID = ? AND WAREHOUSE_ID = ?", Long.class, sku, warehouse);
    }

    private List<String> requestHist(long req) {
        return jdbc.queryForList("SELECT CONCAT(HISTORY_EVENT_TYPE_CD, ':', COALESCE(BEFORE_STATUS_CD, '-'), '>', AFTER_STATUS_CD, ':', STATUS_CHANGE_REASON_CD, ':',"
                + " AFTER_TARGET_ROW_VER) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID", String.class, req);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    // ---------------------------------------------------------------- 출고 요청

    @Test
    @DisplayName("결제 승인 트랜잭션에서 출고 요청: 키·기한·출고 센터, 요청 상품 1줄, 주문 상품·주문 출고 요청, 요청 생성 이력")
    void createdWithPayment() {
        long orderId = paidOrder();
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", orderId);
        long req = ((Number) r.get("SHIPMENT_REQUEST_ID")).longValue();
        assertThat(r.get("SHIPMENT_REQUEST_KEY_VAL")).isEqualTo("ORDER:" + orderId + ":STANDARD:NONE");   // IM-64 B
        assertThat(r.get("SHIPMENT_REQUEST_REASON_CD")).isEqualTo("ORDER");
        assertThat(r.get("SHIPMENT_REQUEST_STATUS_CD")).isEqualTo("READY");
        assertThat(r.get("LEGAL_SHIP_DUE_BASE_DT")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 12, 6)));
        assertThat(r.get("LEGAL_SHIP_DUE_DT")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 12, 9)));   // 일요일 + 3영업일 (IM-69 A)
        assertThat(r.get("SHIP_DUE_DT")).isEqualTo(java.sql.Date.valueOf(LocalDate.of(2026, 12, 9)));
        assertThat(((Number) r.get("WAREHOUSE_ID")).longValue()).isEqualTo(1);   // 이천 출고 센터
        Map<String, Object> i = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", req);
        assertThat(((Number) i.get("REQUEST_QTY")).intValue()).isEqualTo(1);
        assertThat(i.get("BUNDLE_DELIVERY_YN")).isEqualTo("Y");
        assertThat(((Number) i.get("SKU_ID")).longValue()).isEqualTo(1);
        Map<String, Object> d = jdbc.queryForMap("SELECT d.* FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = d.ORDER_ITEM_ID WHERE oi.ORDER_ID = ?", orderId);
        assertThat(d.get("ORDER_ITEM_STATUS_CD")).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(d.get("SHIPMENT_REQUESTED_AT")).isEqualTo(NOW);
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId)).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = h.ORDER_ITEM_ID"
                + " WHERE oi.ORDER_ID = ? AND h.STATUS_CHANGE_REASON_CD = 'SHIPMENT_REQUESTED' AND h.SOURCE_SHIPMENT_REQUEST_ID = ?", orderId, req)).isEqualTo(1);
        assertThat(requestHist(req)).containsExactly("CREATED:->READY:REQUEST_CREATED:0");
    }

    @Test
    @DisplayName("보관 센터 재고로 확보한 주문은 재고 입고 대기로 만들고 작업 지시를 받지 않는다 (IM-65 A)")
    void storageCommitmentWaitsStock() {
        long ich = stockId(1, 1);
        jdbc.update("UPDATE INV_STOCK SET SAFETY_STOCK_QTY = NORMAL_QTY - RESERVED_QTY - ALLOCATED_QTY, SOLD_OUT_AT = ? WHERE STOCK_ID = ?", NOW, ich);
        long orderId = paidOrder();
        issueContract(orderId);
        long req = requestId(orderId);
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, req))
                .isEqualTo("WAITING_STOCK");
        assertThat(jdbc.queryForObject("SELECT st.WAREHOUSE_ID FROM INV_STOCK_COMMITMENT c JOIN INV_STOCK st ON st.STOCK_ID = c.STOCK_ID"
                + " JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = c.ORDER_ITEM_ID WHERE oi.ORDER_ID = ?", Long.class, orderId)).isEqualTo(2L);
        assertThatThrownBy(() -> asWorker(() -> work.release(req)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.SHIPMENT_STATE_CONFLICT));
    }

    // ---------------------------------------------------------------- 작업 지시

    @Test
    @DisplayName("작업 지시: 관리자만, 계약 서면 교부 전이면 거절, 주문 보류 중이면 요청을 주문 보류로 보류하고 커밋")
    void releaseChecks() {
        long orderId = paidOrder();
        long req = requestId(orderId);
        assertThatThrownBy(() -> ActorContext.callAs(Actor.member(MEMBER), () -> work.release(req)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_ACTOR_REQUIRED));
        assertThatThrownBy(() -> asWorker(() -> work.release(req)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CONTRACT_DOCUMENT_NOT_ISSUED));
        issueContract(orderId);
        jdbc.update("UPDATE ORD_ORDER SET HOLD_REASON_CD = 'PAYMENT_REVIEW', HELD_AT = ? WHERE ORDER_ID = ?", NOW, orderId);
        WorkResult r = asWorker(() -> work.release(req));
        assertThat(r.done()).isFalse();
        assertThat(r.blockedReasonCd()).isEqualTo("ORDER_HOLD");
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", req);
        assertThat(row.get("SHIPMENT_REQUEST_STATUS_CD")).isEqualTo("READY");
        assertThat(((Number) row.get("ACTIVE_HOLD_CNT")).intValue()).isEqualTo(1);
        assertThat(row.get("SHIPMENT_HOLD_REASON_CD")).isEqualTo("ORDER_HOLD");
        assertThat(requestHist(req)).containsExactly("CREATED:->READY:REQUEST_CREATED:0", "HOLD_APPLIED:READY>READY:HOLD_CHANGED:1");
        assertThat(asWorker(() -> work.release(req)).blockedReasonCd()).isEqualTo("REQUEST_HELD");   // 보류가 남아 있으면 다시 보류하지 않음
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ?", req)).isEqualTo(2);
    }

    // ---------------------------------------------------------------- 발번·출발

    @Test
    @DisplayName("작업 지시 → 출고 생성 → 발번 → 포장 확인 → 출발: 출고·요청·재고 확보·현재고·원장·운송장 상품·주문이 한 번에, 다시 출발하면 그대로")
    void fullFlow() {
        long orderId = paidOrder();
        issueContract(orderId);
        long req = requestId(orderId);
        long reqItem = requestItemId(req);
        String orderNo = jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId);
        // 고객 주문 상세 (IM-511 A·IM-512 A): 작업 지시 전에는 취소 가능, 운송장 없음
        assertThat(orderQuery.detail(MEMBER, orderNo).cancelable).isTrue();
        assertThat(orderQuery.detail(MEMBER, orderNo).waybills).isEmpty();
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        assertThat(orderQuery.detail(MEMBER, orderNo).cancelable).isFalse();
        Map<String, Object> rr = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", req);
        assertThat(rr.get("SHIPMENT_REQUEST_STATUS_CD")).isEqualTo("WAREHOUSE_WORKING");
        assertThat(rr.get("WAREHOUSE_RELEASED_AT")).isNotNull();

        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        assertThat(s.shipmentNo).matches("20261206-[2-9A-HJKMNP-Z]{6}");   // DC-172 A
        Map<String, Object> sh = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", s.shipmentId);
        assertThat(sh.get("SHIPMENT_STATUS_CD")).isEqualTo("AWAITING_DISPATCH");
        assertThat(sh.get("RECIPIENT_NM")).isEqualTo("김주문");
        assertThat(sh.get("REMOTE_AREA_CD")).isEqualTo("NONE");

        // 묶음 배송·수량 검사
        assertThatThrownBy(() -> asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, 2)), "MEDIUM")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.PACK_QTY_EXCEEDED));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, 1)), "MEDIUM"));
        assertThat(carrier.calls("ISSUE:" + s.shipmentNo + ":1")).isEqualTo(1);
        Map<String, Object> wb = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", w.waybillId());
        assertThat(wb.get("TRACKING_NO")).isEqualTo(w.trackingNo());
        assertThat(wb.get("COURIER_CUSTOMER_CD")).isEqualTo("30012345");   // 이천 창고 행 (DC-190 A)
        assertThat(((Number) wb.get("EXTERNAL_VENDOR_ID")).longValue()).isEqualTo(41);
        assertThat(wb.get("SHIPMENT_WAYBILL_STATUS_CD")).isEqualTo("WAYBILL_ISSUED");
        assertThat(count("SELECT VALID_WAYBILL_CNT FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", s.shipmentId)).isEqualTo(1);
        assertThat(count("SELECT PACKED_TOTAL_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", reqItem)).isEqualTo(1);

        // 포장 확인 전 출발은 막고 예외 수동 처리로 표시 (DC-77 B)
        WorkResult blocked = asWorker(() -> work.dispatch(s.shipmentId));
        assertThat(blocked.blockedReasonCd()).isEqualTo("PACK_NOT_VERIFIED");
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_MANUAL_CHECK_REASON_CD FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", String.class, s.shipmentId))
                .isEqualTo("PACK_NOT_VERIFIED");
        // 예외 처리 완료 (DC-25 A, IM-894 A): 화면에서 본 사유가 다르면 막고, 맞으면 완료 일시만 채우고 사유는 남김. 두 번째는 막음
        assertThatThrownBy(() -> manualChecks.resolveShipment(s.shipmentId, "STOCK_MISMATCH"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MANUAL_CHECK_NOT_OPEN));
        assertThat(manualChecks.resolveShipment(s.shipmentId, "PACK_NOT_VERIFIED")).isNotNull();
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_MANUAL_CHECK_REASON_CD FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND MANUAL_CHECK_RESOLVED_AT IS NOT NULL",
                String.class, s.shipmentId)).isEqualTo("PACK_NOT_VERIFIED");
        assertThatThrownBy(() -> manualChecks.resolveShipment(s.shipmentId, "PACK_NOT_VERIFIED"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.MANUAL_CHECK_NOT_OPEN));

        long stock = stockId(1, 1);
        Map<String, Object> st0 = jdbc.queryForMap("SELECT NORMAL_QTY, ALLOCATED_QTY FROM INV_STOCK WHERE STOCK_ID = ?", stock);
        asWorker(() -> { work.verifyPack(w.waybillId(), "MANUAL_COUNT"); return null; });
        assertThat(count("SELECT PACK_VERIFIED_BY_ADMIN_USER_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", w.waybillId())).isEqualTo(7);
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();

        sh = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", s.shipmentId);
        assertThat(sh.get("SHIPMENT_STATUS_CD")).isEqualTo("SHIPPED");
        assertThat(sh.get("SHIPPED_AT")).isEqualTo(NOW);
        assertThat(sh.get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        rr = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", req);
        assertThat(rr.get("SHIPMENT_REQUEST_STATUS_CD")).isEqualTo("SHIPPED");
        assertThat(rr.get("REQUEST_COMPLETED_AT")).isNotNull();
        assertThat(count("SELECT SHIPPED_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", reqItem)).isEqualTo(1);

        Map<String, Object> c = jdbc.queryForMap("SELECT c.* FROM INV_STOCK_COMMITMENT c JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = c.ORDER_ITEM_ID WHERE oi.ORDER_ID = ?", orderId);
        assertThat(c.get("STOCK_COMMITMENT_STATUS_CD")).isEqualTo("CLOSED");
        assertThat(((Number) c.get("SHIPPED_QTY")).intValue()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT STOCK_COMMITMENT_ID FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ?", Long.class, w.waybillId()))
                .isEqualTo(((Number) c.get("STOCK_COMMITMENT_ID")).longValue());   // DC-75 A
        Map<String, Object> st1 = jdbc.queryForMap("SELECT NORMAL_QTY, ALLOCATED_QTY, LAST_OUTBOUND_AT FROM INV_STOCK WHERE STOCK_ID = ?", stock);
        assertThat(((Number) st1.get("NORMAL_QTY")).intValue()).isEqualTo(((Number) st0.get("NORMAL_QTY")).intValue() - 1);
        assertThat(((Number) st1.get("ALLOCATED_QTY")).intValue()).isEqualTo(((Number) st0.get("ALLOCATED_QTY")).intValue() - 1);
        assertThat(st1.get("LAST_OUTBOUND_AT")).isEqualTo(NOW);
        Map<String, Object> l = jdbc.queryForMap("SELECT * FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?", s.shipmentId);
        assertThat(l.get("LEDGER_KEY_VAL")).isEqualTo("SALES_SHIPMENT:" + s.shipmentId + ":" + req + ":" + stock);
        assertThat(l.get("STOCK_LEDGER_REASON_CD")).isEqualTo("SALES_SHIPMENT");
        assertThat(((Number) l.get("NORMAL_DELTA_QTY")).intValue()).isEqualTo(-1);
        assertThat(((Number) l.get("SHIPMENT_REQUEST_ID")).longValue()).isEqualTo(req);

        Map<String, Object> d = jdbc.queryForMap("SELECT d.* FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = d.ORDER_ITEM_ID WHERE oi.ORDER_ID = ?", orderId);
        assertThat(d.get("ORDER_ITEM_STATUS_CD")).isEqualTo("SHIPPED");
        assertThat(d.get("FIRST_SHIPPED_AT")).isEqualTo(NOW);
        assertThat(jdbc.queryForObject("SELECT CONCAT(STATUS_CHANGE_REASON_CD, ':', AFTER_STATUS_CD, ':', SOURCE_SHIPMENT_ID, ':', CHANGE_SHIPPED_QTY) FROM ORD_ORDER_ITEM_STATUS_HIST"
                + " WHERE ORDER_ITEM_ID = ? ORDER BY ORDER_ITEM_STATUS_HIST_ID DESC LIMIT 1", String.class, d.get("ORDER_ITEM_ID")))
                .isEqualTo("DELIVERY_UPDATE:SHIPPED:" + s.shipmentId + ":1");
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId)).isEqualTo("SHIPPED");
        assertThat(requestHist(req)).containsExactly("CREATED:->READY:REQUEST_CREATED:0", "STATUS_CHANGED:READY>WAREHOUSE_WORKING:WAREHOUSE_RELEASED:1",
                "STATUS_CHANGED:WAREHOUSE_WORKING>SHIPPED:SHIPPED:2");
        assertThat(jdbc.queryForList("SELECT CONCAT(HISTORY_EVENT_TYPE_CD, ':', AFTER_STATUS_CD, ':', AFTER_VALID_WAYBILL_CNT) FROM DLV_SHIPMENT_STATUS_HIST"
                + " WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID", String.class, s.shipmentId)).containsExactly("CREATED:AWAITING_DISPATCH:0", "STATUS_CHANGED:SHIPPED:1");

        // 고객 주문 상세에 창고를 떠난 운송장 (IM-511 A): 송장번호·택배사·조회 주소·도착 예정일·담긴 주문 상품
        var view = orderQuery.detail(MEMBER, orderNo);
        assertThat(view.cancelable).isFalse();
        assertThat(view.waybills).hasSize(1);
        var vw = view.waybills.get(0);
        assertThat(vw.trackingNo).isEqualTo(w.trackingNo());
        assertThat(vw.carrierNm).isEqualTo("CJ Logistics");
        assertThat(vw.trackingUrl).endsWith("gnbInvcNo=" + w.trackingNo());
        assertThat(vw.expectedDeliveryDt).isNotNull();   // DC-231 A
        assertThat(vw.orderItemNos).containsExactly(view.items.get(0).orderItemNo);

        // 같은 출고를 다시 출발 확정해도 그대로 (DC-121 A)
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).blockedReasonCd()).isEqualTo("ALREADY_DISPATCHED");
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?", s.shipmentId)).isEqualTo(1);
    }

    @Test
    @DisplayName("택배사 발번 실패는 아무것도 남기지 않고, 다시 보내면 같은 요청 키로 발번")
    void carrierFailureRetry() {
        long orderId = paidOrder();
        issueContract(orderId);
        long req = requestId(orderId);
        asWorker(() -> work.release(req));
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        String key = "ISSUE:" + s.shipmentNo + ":1";
        carrier.prepareFailure(key, "택배사 점검");
        assertThatThrownBy(() -> asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(requestItemId(req), 1)), "SMALL")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CARRIER_ERROR));
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ?", s.shipmentId)).isZero();
        // 받는 사람 정보를 비운 출고(V34)로는 택배사를 부르지 않는다
        byte[] address = jdbc.queryForObject("SELECT DETAIL_ADDRESS_ENC FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", byte[].class, s.shipmentId);
        jdbc.update("UPDATE DLV_SHIPMENT SET DETAIL_ADDRESS_ENC = NULL WHERE SHIPMENT_ID = ?", s.shipmentId);
        assertThatThrownBy(() -> asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(requestItemId(req), 1)), "SMALL")))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.SHIPMENT_STATE_CONFLICT));
        assertThat(carrier.calls(key)).isEqualTo(1);
        jdbc.update("UPDATE DLV_SHIPMENT SET DETAIL_ADDRESS_ENC = ? WHERE SHIPMENT_ID = ?", address, s.shipmentId);
        asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(requestItemId(req), 1)), "SMALL"));
        assertThat(carrier.calls(key)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ?", s.shipmentId)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("같은 출고를 동시에 두 번 출발 확정하면 한 번만 반영된다 (원장 1행, 확보 출고 1)")
    void concurrentDispatch() throws Exception {
        long[] x = readyShipment();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<WorkResult> task = () -> { go.await(); return asWorker(() -> work.dispatch(x[2])); };
            Future<WorkResult> a = ex.submit(task), b = ex.submit(task);
            go.countDown();
            List<WorkResult> rs = List.of(a.get(), b.get());
            assertThat(rs.stream().filter(WorkResult::done).count()).isEqualTo(1);
            assertThat(rs.stream().filter(r -> "ALREADY_DISPATCHED".equals(r.blockedReasonCd())).count()).isEqualTo(1);
        } finally {
            ex.shutdown();
        }
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?", x[2])).isEqualTo(1);
        assertThat(count("SELECT c.SHIPPED_QTY FROM INV_STOCK_COMMITMENT c JOIN ORD_ORDER_ITEM oi ON oi.ORDER_ITEM_ID = c.ORDER_ITEM_ID WHERE oi.ORDER_ID = ?", x[0])).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ?", x[2])).isEqualTo(2);
        // 출고 안내도 1건 (구현 IM-264 A ③)
        assertThat(count("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = CONCAT('DLV_SHIPPED:', ?)", x[2])).isEqualTo(1);
    }

    @Test
    @DisplayName("출발과 보류가 동시에 오면 주문 → 출고 요청 잠금 순서로 한쪽이 기다린다: 보류가 먼저면 출발을 막고, 출발이 먼저면 보류는 그 뒤 행 버전")
    void dispatchVersusHold() throws Exception {
        long[] x = readyShipment();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        WorkResult dispatched;
        try {
            Future<WorkResult> d = ex.submit(() -> { go.await(); return asWorker(() -> work.dispatch(x[2])); });
            Future<Long> h = ex.submit(() -> { go.await(); return asWorker(() -> work.hold(x[1], "ADDRESS_CHECK")); });
            go.countDown();
            dispatched = d.get();
            h.get();
        } finally {
            ex.shutdown();
        }
        long holdVer = jdbc.queryForObject("SELECT AFTER_TARGET_ROW_VER FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? AND HISTORY_EVENT_TYPE_CD = 'HOLD_APPLIED'", Long.class, x[1]);
        if (dispatched.done()) {
            long shipVer = jdbc.queryForObject("SELECT AFTER_TARGET_ROW_VER FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? AND AFTER_STATUS_CD = 'SHIPPED'"
                    + " AND HISTORY_EVENT_TYPE_CD <> 'HOLD_APPLIED'", Long.class, x[1]);   // 출발 뒤 보류 행도 다음 상태가 SHIPPED
            assertThat(holdVer).isGreaterThan(shipVer);
            assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?", x[2])).isEqualTo(1);
        } else {
            assertThat(dispatched.blockedReasonCd()).isEqualTo("REQUEST_HELD");
            assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?", x[2])).isZero();
            assertThat(jdbc.queryForObject("SELECT SHIPMENT_STATUS_CD FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", String.class, x[2])).isEqualTo("AWAITING_DISPATCH");
        }
    }

    // ---------------------------------------------------------------- 출발 전 되돌리기 (IM-795 A~IM-802 A)

    private static void conflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable c, ErrorCode code) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    private void run(Runnable r) {
        asWorker(() -> { r.run(); return null; });
    }

    private String requestStatus(long req) {
        return jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, req);
    }

    private String shipmentStatus(long shipmentId) {
        return jdbc.queryForObject("SELECT SHIPMENT_STATUS_CD FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", String.class, shipmentId);
    }

    private int packed(long req) {
        return count("SELECT SUM(PACKED_TOTAL_QTY) FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", req);
    }

    private Map<String, Object> validWaybill(long shipmentId) {
        return jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ? AND SHIPMENT_WAYBILL_STATUS_CD <> 'WAYBILL_CANCELED'", shipmentId);
    }

    private String orderNo(long orderId) {
        return jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId);
    }

    @Test
    @DisplayName("창고 작업 취소: 출고 대기로 돌아가 배송지를 바꾸고 다시 작업 지시, 고객은 주문을 취소할 수 있다. 송장이 있으면 409")
    void workCancel() {
        long orderId = paidOrder();
        issueContract(orderId);
        long req = requestId(orderId);
        conflict(() -> run(() -> undo.cancelWork(req, "아직 지시 전")), ErrorCode.SHIPMENT_STATE_CONFLICT);
        asWorker(() -> work.release(req));
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("이수령", "010-9876-5432", "03925", "서울특별시 마포구 월드컵로 240", null,
                "2층", "DOOR", null, null, null, null);
        var who = new com.shop.order.service.OrderHoldService.Requester("ORDERER", "PHONE", "ORDER_INFO_MATCH");
        long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
        conflict(() -> asWorker(() -> orderHolds.changeAddress(orderNo(orderId), ad, "고객 전화", who, ver)), ErrorCode.ADDRESS_CHANGE_NOT_ALLOWED);

        conflict(() -> run(() -> undo.cancelWork(req, " ")), ErrorCode.INVALID_REQUEST);
        run(() -> undo.cancelWork(req, "고객 배송지 변경"));
        assertThat(requestStatus(req)).isEqualTo("READY");
        assertThat(requestHist(req)).last().isEqualTo("STATUS_CHANGED:WAREHOUSE_WORKING>READY:WAREHOUSE_WORK_CANCELED:2");
        assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_REASON_CN FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID DESC LIMIT 1", String.class, req))
                .isEqualTo("고객 배송지 변경");
        asWorker(() -> orderHolds.changeAddress(orderNo(orderId), ad, "고객 전화", who, ver));

        // 다시 작업 지시하면 지시 일시를 덮어쓰고, 새 출고는 새 배송지를 쓴다
        jdbc.update("UPDATE DLV_SHIPMENT_REQUEST SET WAREHOUSE_RELEASED_AT = ? WHERE SHIPMENT_REQUEST_ID = ?", NOW.minusHours(1), req);
        asWorker(() -> work.release(req));
        assertThat(jdbc.queryForObject("SELECT WAREHOUSE_RELEASED_AT FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", LocalDateTime.class, req)).isEqualTo(NOW);
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        assertThat(s.recipientNm).isEqualTo("이수령");
        asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(requestItemId(req), 1)), "MEDIUM"));
        conflict(() -> run(() -> undo.cancelWork(req, "송장 있음")), ErrorCode.SHIPMENT_STATE_CONFLICT);

        // 출발 전 취소(창고 작업도 취소) 뒤 고객 주문 취소
        run(() -> undo.requestCancel(s.shipmentId, "ORDER_CANCELED", "고객 변심"));
        var r = asWorker(() -> undo.confirmCancel(s.shipmentId, true, "박스 해체 확인"));
        assertThat(r.readyRequestIds()).containsExactly(req);
        ActorContext.callAs(Actor.member(MEMBER), () -> { orderCancel.cancelByCustomer(MEMBER, orderNo(orderId)); return null; });
        assertThat(requestStatus(req)).isEqualTo("CANCELED");
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId)).isEqualTo("ALL_CANCELED");
    }

    @Test
    @DisplayName("출발 전 취소: 요청하면 출발·박스 추가·재발번을 막고, 철회하면 다시 출발할 수 있고, 확정하면 송장 취소·포장 수량 0·출고 종결")
    void dispatchCancel() {
        long[] x = readyShipment();
        long wb = ((Number) validWaybill(x[2]).get("SHIPMENT_WAYBILL_ID")).longValue();
        String tracking = (String) validWaybill(x[2]).get("TRACKING_NO");
        conflict(() -> asWorker(() -> undo.confirmCancel(x[2], false, "요청 전")), ErrorCode.SHIPMENT_STATE_CONFLICT);
        conflict(() -> run(() -> undo.requestCancel(x[2], "NO_SUCH", "사유")), ErrorCode.INVALID_REQUEST);
        run(() -> undo.requestCancel(x[2], "SHIPMENT_REBUILT", "박스 다시 싸기"));
        conflict(() -> run(() -> undo.requestCancel(x[2], "OTHER", "두 번")), ErrorCode.SHIPMENT_STATE_CONFLICT);
        assertThat(asWorker(() -> work.dispatch(x[2])).blockedReasonCd()).isEqualTo("CANCEL_REQUESTED");
        conflict(() -> asWorker(() -> undo.reissue(wb, null, "취소 중")), ErrorCode.SHIPMENT_STATE_CONFLICT);
        run(() -> undo.withdrawCancel(x[2], "그대로 보냄"));
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ? AND CANCEL_REQUESTED_AT IS NULL AND SHIPMENT_CANCEL_REASON_CD IS NULL", x[2])).isEqualTo(1);

        run(() -> undo.requestCancel(x[2], "SHIPMENT_REBUILT", "박스 다시 싸기"));
        // 택배사 실패: DB는 그대로, 취소 요청은 남고 철회도 막힘 → 다시 확정하면 끝난다 (IM-797 A)
        carrier.prepareFailure("CANCEL:" + tracking, "응답 없음");
        conflict(() -> asWorker(() -> undo.confirmCancel(x[2], false, "박스 해체")), ErrorCode.CARRIER_ERROR);
        assertThat(shipmentStatus(x[2])).isEqualTo("AWAITING_DISPATCH");
        assertThat(validWaybill(x[2]).get("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD")).isEqualTo("COURIER_INTERFACE_FAILED");
        assertThat(packed(x[1])).isEqualTo(1);
        conflict(() -> run(() -> undo.withdrawCancel(x[2], "철회")), ErrorCode.SHIPMENT_STATE_CONFLICT);

        var r = asWorker(() -> undo.confirmCancel(x[2], false, "박스 해체"));
        assertThat(r.canceledWaybillCnt()).isEqualTo(1);
        assertThat(r.keptRequestIds()).containsExactly(x[1]);
        assertThat(requestStatus(x[1])).isEqualTo("WAREHOUSE_WORKING");   // 창고 작업은 그대로 (IM-796 A)
        assertThat(packed(x[1])).isZero();
        Map<String, Object> sh = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", x[2]);
        assertThat(sh.get("SHIPMENT_STATUS_CD")).isEqualTo("CANCELED_BEFORE_DISPATCH");
        assertThat(sh.get("CANCELED_AT")).isEqualTo(NOW);
        assertThat(sh.get("CLOSED_AT")).isEqualTo(NOW);
        assertThat(((Number) sh.get("VALID_WAYBILL_CNT")).intValue()).isZero();
        Map<String, Object> w = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", wb);
        assertThat(w.get("SHIPMENT_WAYBILL_STATUS_CD")).isEqualTo("WAYBILL_CANCELED");
        assertThat(w.get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ?", wb)).isEqualTo(1);   // 줄은 남긴다 (IM-798 A)
        assertThat(jdbc.queryForList("SELECT HISTORY_EVENT_TYPE_CD FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID = ? ORDER BY SHIPMENT_STATUS_HIST_ID", String.class, x[2]))
                .containsExactly("CREATED", "DISPATCH_CANCEL_REQUESTED", "DISPATCH_CANCEL_REVOKED", "DISPATCH_CANCEL_REQUESTED", "STATUS_CHANGED");

        // 새 출고로 다시 싸서 보낸다: 취소한 박스는 출발 수량·재고에 섞이지 않는다
        ShipmentRow s2 = asWorker(() -> work.createShipment(List.of(x[1])));
        IssuedWaybill w2 = asWorker(() -> work.issueWaybill(s2.shipmentId, List.of(new PackLine(requestItemId(x[1]), 1)), "LARGE"));
        run(() -> work.verifyPack(w2.waybillId(), "BARCODE_SCAN"));
        assertThat(asWorker(() -> work.dispatch(s2.shipmentId)).done()).isTrue();
        assertThat(requestStatus(x[1])).isEqualTo("SHIPPED");
        assertThat(orderQuery.detail(MEMBER, orderNo(x[0])).waybills).extracting(v -> v.trackingNo).containsExactly(w2.trackingNo());
    }

    @Test
    @DisplayName("합포장 출고를 취소하면 묶인 두 주문의 요청이 모두 출고 대기로 돌아간다")
    void mergedCancel() {
        long o1 = paidOrder(), o2 = paidOrder();
        issueContract(o1);
        issueContract(o2);
        long r1 = requestId(o1), r2 = requestId(o2);
        asWorker(() -> work.release(r1));
        asWorker(() -> work.release(r2));
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(r1, r2)));
        asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(requestItemId(r1), 1), new PackLine(requestItemId(r2), 1)), "LARGE"));
        run(() -> undo.requestCancel(s.shipmentId, "ADDRESS_CHANGED", "주문 하나만 주소 변경"));
        var r = asWorker(() -> undo.confirmCancel(s.shipmentId, true, "박스 해체"));
        assertThat(r.readyRequestIds()).containsExactly(r1, r2);
        assertThat(List.of(requestStatus(r1), requestStatus(r2))).containsOnly("READY");
        assertThat(packed(r1) + packed(r2)).isZero();
    }

    @Test
    @DisplayName("재발번: 같은 상자면 포장 확인을 이어 쓰고, 상자를 바꾸면 비운다. 중간에 실패하면 출발을 막고 다시 보내면 같은 새 송장번호")
    void reissue() {
        long[] x = readyShipment();
        Map<String, Object> old = validWaybill(x[2]);
        long oldId = ((Number) old.get("SHIPMENT_WAYBILL_ID")).longValue();
        String key = "REISSUE:" + oldId;

        // 새 송장 발번만 실패: 이전 송장은 멀쩡하므로 표시하지 않는다
        carrier.prepareFailure(key, "점검");
        conflict(() -> asWorker(() -> undo.reissue(oldId, null, "송장 훼손")), ErrorCode.CARRIER_ERROR);
        assertThat(validWaybill(x[2]).get("SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD")).isNull();
        // 이전 송장 취소 실패: 출발을 막는다
        carrier.prepareFailure("CANCEL:" + old.get("TRACKING_NO"), "응답 없음");
        conflict(() -> asWorker(() -> undo.reissue(oldId, null, "송장 훼손")), ErrorCode.CARRIER_ERROR);
        WorkResult blocked = asWorker(() -> work.dispatch(x[2]));
        assertThat(blocked.done()).isFalse();
        assertThat(blocked.blockedReasonCd()).isEqualTo("OTHER");

        IssuedWaybill n = asWorker(() -> undo.reissue(oldId, null, "송장 훼손"));
        assertThat(carrier.calls(key)).isEqualTo(3);
        Map<String, Object> w = validWaybill(x[2]);
        assertThat(((Number) w.get("SHIPMENT_WAYBILL_ID")).longValue()).isEqualTo(n.waybillId());
        assertThat(((Number) w.get("REISSUED_FROM_SHIPMENT_WAYBILL_ID")).longValue()).isEqualTo(oldId);
        assertThat(w.get("TRACKING_NO")).isEqualTo(n.trackingNo()).isNotEqualTo(old.get("TRACKING_NO"));
        assertThat(w.get("PACK_VERIFIED_AT")).isEqualTo(old.get("PACK_VERIFIED_AT"));
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ?", oldId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ?", n.waybillId())).isEqualTo(1);
        assertThat(packed(x[1])).isEqualTo(1);
        conflict(() -> asWorker(() -> undo.reissue(oldId, null, "이미 바뀐 송장")), ErrorCode.SHIPMENT_STATE_CONFLICT);

        asWorker(() -> undo.reissue(n.waybillId(), "LARGE", "상자 터짐"));
        assertThat(validWaybill(x[2]).get("BOX_SIZE_CD")).isEqualTo("LARGE");
        assertThat(asWorker(() -> work.dispatch(x[2])).blockedReasonCd()).isEqualTo("PACK_NOT_VERIFIED");
        run(() -> work.verifyPack(((Number) validWaybill(x[2]).get("SHIPMENT_WAYBILL_ID")).longValue(), "MANUAL_COUNT"));
        assertThat(asWorker(() -> work.dispatch(x[2])).done()).isTrue();
        assertThat(count("SELECT VALID_WAYBILL_CNT FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", x[2])).isEqualTo(1);
        assertThat(count("SELECT SUM(SHIPPED_QTY) FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", x[1])).isEqualTo(1);
    }

    @Autowired com.shop.courier.service.CourierRateService rates;

    private long shipRate(String box, int min, Integer max, long base) {
        long id = asWorker(() -> rates.create(new com.shop.courier.service.CourierRateService.Input("SHIP-T", "SHIP", "STANDARD", box, "NONE", min, max, base, 0, 3000L, false,
                java.time.LocalDate.of(2026, 12, 1), null, null, "INITIAL", null, null), 7));
        ActorContext.callAs(Actor.admin(1), () -> { rates.verify(id, 0, 1); return null; });
        return id;
    }

    @Test
    @DisplayName("운임 (DC-252 A): 포장 확인 때 그날의 단가를 복사한다. 무게를 모르거나 맞는 단가가 없으면 비우고 출고는 된다. 같은 상자의 재발번은 운임을 잇고, 두 상자를 동시에 확인해도 막히지 않는다")
    void freight() throws Exception {
        long[] a = readyShipment(), b = readyShipment();
        long wa = ((Number) validWaybill(a[2]).get("SHIPMENT_WAYBILL_ID")).longValue(), wb = ((Number) validWaybill(b[2]).get("SHIPMENT_WAYBILL_ID")).longValue();
        assertThat(validWaybill(a[2]).get("COURIER_RATE_ID")).as("단가가 없을 때").isNull();
        // 시험 자료의 중형 단가(1번)는 이 시험의 단가와 기간이 겹치므로 11월까지만 쓰던 것으로 두고 끝나면 되돌린다
        Object ended = jdbc.queryForMap("SELECT APPLY_END_DT FROM DLV_COURIER_RATE WHERE COURIER_RATE_ID = 1").get("APPLY_END_DT");
        List<Long> made = new ArrayList<>();
        try {
            jdbc.update("UPDATE DLV_COURIER_RATE SET APPLY_END_DT = '2026-11-30' WHERE COURIER_RATE_ID = 1");
            made.add(shipRate("MEDIUM", 0, 5000, 2300));
            made.add(shipRate("MEDIUM", 5000, null, 4100));
            run(() -> work.verifyPack(wa, "BARCODE_SCAN"));
            assertThat(validWaybill(a[2]).get("COURIER_RATE_ID")).as("무게를 모르면 어느 구간인지 정하지 못한다").isNull();

            var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            var gate = new java.util.concurrent.CountDownLatch(1);
            try {
                var f = java.util.stream.Stream.of(wa, wb).map(w -> pool.submit(() -> { gate.await(); run(() -> work.verifyPack(w, "BARCODE_SCAN", 1200)); return null; })).toList();
                gate.countDown();
                for (var x : f) x.get(30, java.util.concurrent.TimeUnit.SECONDS);   // 같은 단가를 처음 쓰는 두 사람
            } finally {
                pool.shutdownNow();
            }
            Map<String, Object> w = validWaybill(a[2]);
            assertThat(((Number) w.get("COURIER_RATE_ID")).longValue()).isEqualTo(made.get(0));
            assertThat(((Number) w.get("BASE_FREIGHT_AMT")).longValue()).isEqualTo(2300);
            assertThat(((Number) w.get("SURCHARGE_FREIGHT_AMT")).longValue()).isZero();
            assertThat(w).containsEntry("FREIGHT_BEARER_CD", "COMPANY").containsEntry("WEIGHT_GRAM_VAL", 1200);
            assertThat(((Number) validWaybill(b[2]).get("BASE_FREIGHT_AMT")).longValue()).isEqualTo(2300);

            asWorker(() -> undo.reissue(wa, null, "송장 훼손"));
            assertThat(((Number) validWaybill(a[2]).get("BASE_FREIGHT_AMT")).longValue()).isEqualTo(2300);
            asWorker(() -> undo.reissue(wb, "LARGE", "상자 터짐"));
            assertThat(validWaybill(b[2])).containsEntry("COURIER_RATE_ID", null).containsEntry("WEIGHT_GRAM_VAL", null);
            assertThat(asWorker(() -> work.dispatch(a[2])).done()).isTrue();
        } finally {
            for (long id : made) {
                jdbc.update("UPDATE DLV_SHIPMENT_WAYBILL SET COURIER_RATE_ID = NULL, BASE_FREIGHT_AMT = NULL, SURCHARGE_FREIGHT_AMT = NULL, FREIGHT_BEARER_CD = NULL WHERE COURIER_RATE_ID = ?", id);
                jdbc.update("DELETE FROM DLV_COURIER_RATE WHERE COURIER_RATE_ID = ?", id);
            }
            jdbc.update("UPDATE DLV_COURIER_RATE SET APPLY_END_DT = ? WHERE COURIER_RATE_ID = 1", ended);
        }
    }

    @Test
    @DisplayName("출고 목록 정체 조건: 취소 요청 4시간·출발 대기 24시간이 지난 출고만 (IM-800 A)")
    void stalledFilters() {
        var base = adminQuery.shipmentStallCounts(null);   // 홈 카드 건수 (관리자 24 IM-811 B): 목록 조건과 같은 조회
        long[] x = readyShipment();
        assertThat(stalled(x[0], true, false)).isZero();
        assertThat(stalled(x[0], false, true)).isZero();
        jdbc.update("UPDATE DLV_SHIPMENT SET STATUS_CHANGED_AT = ? WHERE SHIPMENT_ID = ?", NOW.minusHours(24), x[2]);
        assertThat(stalled(x[0], false, true)).isEqualTo(1);
        run(() -> undo.requestCancel(x[2], "OTHER", "확인 지연 시험"));
        assertThat(stalled(x[0], true, false)).isZero();
        jdbc.update("UPDATE DLV_SHIPMENT SET CANCEL_REQUESTED_AT = ? WHERE SHIPMENT_ID = ?", NOW.minusHours(4), x[2]);
        assertThat(stalled(x[0], true, false)).isEqualTo(1);
        var after = adminQuery.shipmentStallCounts(null);
        assertThat(after.cancelStalledCnt() - base.cancelStalledCnt()).isEqualTo(1);
        assertThat(after.dispatchStalledCnt() - base.dispatchStalledCnt()).isEqualTo(1);
        assertThat(after.cancelStalledHours()).isEqualTo(4);
        assertThat(adminQuery.shipmentStallCounts(java.util.List.of()).cancelStalledCnt()).isZero();
    }

    private long stalled(long orderId, boolean cancel, boolean dispatch) {
        return adminQuery.shipments(new com.shop.admin.query.AdminQueryService.ShipmentSearch(null, null, null, null, orderNo(orderId), null, null, null, null,
                false, false, false, false, false, cancel, dispatch, null), new com.shop.admin.query.AdminQueryService.Paging(null, null), null).totalCnt();
    }

    @Test
    @DisplayName("출발 확정과 취소 요청이 동시에 오면 하나만 성공한다")
    void dispatchVersusCancelRequest() throws Exception {
        long[] x = readyShipment();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        WorkResult dispatched;
        boolean requested;
        try {
            Future<WorkResult> d = ex.submit(() -> { go.await(); return asWorker(() -> work.dispatch(x[2])); });
            Future<Boolean> c = ex.submit(() -> {
                go.await();
                try {
                    run(() -> undo.requestCancel(x[2], "OTHER", "동시 요청"));
                    return true;
                } catch (BusinessException e) {
                    assertThat(e.code()).isEqualTo(ErrorCode.SHIPMENT_STATE_CONFLICT);
                    return false;
                }
            });
            go.countDown();
            dispatched = d.get();
            requested = c.get();
        } finally {
            ex.shutdown();
        }
        assertThat(dispatched.done()).isNotEqualTo(requested);
        assertThat(shipmentStatus(x[2])).isEqualTo(requested ? "AWAITING_DISPATCH" : "SHIPPED");
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID = ?", x[2])).isEqualTo(requested ? 0 : 1);
    }

    @Test
    @DisplayName("같은 송장을 동시에 두 번 재발번하면 새 운송장은 하나다")
    void concurrentReissue() throws Exception {
        long[] x = readyShipment();
        long oldId = ((Number) validWaybill(x[2]).get("SHIPMENT_WAYBILL_ID")).longValue();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Boolean> task = () -> {
            go.await();
            try {
                asWorker(() -> undo.reissue(oldId, null, "동시 재발번"));
                return true;
            } catch (BusinessException e) {
                assertThat(e.code()).isEqualTo(ErrorCode.SHIPMENT_STATE_CONFLICT);
                return false;
            }
        };
        try {
            Future<Boolean> a = ex.submit(task), b = ex.submit(task);
            go.countDown();
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(true, false);
        } finally {
            ex.shutdown();
        }
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE REISSUED_FROM_SHIPMENT_WAYBILL_ID = ?", oldId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID = ?", x[2])).isEqualTo(2);
        assertThat(packed(x[1])).isEqualTo(1);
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
    @DisplayName("잠금 순서: 출고 확정이 출고 안내 INSERT 직전에 있을 때 같은 회원이 같은 SKU를 새로 주문해도 교착 없이 둘 다 성공")
    void dispatchVersusSameMemberOrder() throws Exception {
        long[] x = readyShipment();
        NotificationInsertHook.Race r = NotificationInsertHook.race("DLV_SHIPPED", NotificationInsertHook.Mode.PAUSE_BEFORE,
                () -> asWorker(() -> work.dispatch(x[2])).done(), this::intruderOrder);
        assertBothOk("출고 확정", r);
        assertThat(r.holder().value()).isEqualTo(true);
        assertThat(shipmentStatus(x[2])).isEqualTo("SHIPPED");
        assertSku1StockMatchesCommitments();
    }

    @Test
    @DisplayName("잠금 순서: 피킹 결품이 공급 곤란 통지 INSERT 직전에 있을 때 같은 회원이 같은 SKU를 새로 주문해도 교착 없이 둘 다 성공")
    void pickShortageVersusSameMemberOrder() throws Exception {
        long orderId = paidOrder();
        issueContract(orderId);
        long req = requestId(orderId);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        long item = requestItemId(req);
        String no = "N" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        NotificationInsertHook.Race r = NotificationInsertHook.race("ORD_SUPPLY_DIFFICULTY", NotificationInsertHook.Mode.PAUSE_BEFORE,
                () -> asWorker(() -> work.reportPickShortage(item, 1, no)), this::intruderOrder);
        assertBothOk("피킹 결품", r);
        assertThat(requestStatus(req)).isEqualTo("CANCELED");
        assertSku1StockMatchesCommitments();
    }
}
