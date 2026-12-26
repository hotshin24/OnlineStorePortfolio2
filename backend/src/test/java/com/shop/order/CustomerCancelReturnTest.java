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
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult;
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
// 택배 회수를 끈 채로 돈다: 회수를 열기 전의 반품 확인이 그대로 되는지 이 시험이 본다 (실제 기본값도 꺼짐)
@SpringBootTest(properties = {"shop.claim.reason-change-notice-enabled=true", "shop.pickup.create-enabled=false"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, CustomerCancelReturnTest.Clocks.class, com.shop.NotificationInsertHook.class})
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

    @Autowired org.testcontainers.mysql.MySQLContainer mysql;
    @Autowired com.shop.order.service.ReturnRefundBreakdown breakdown;
    @Autowired com.shop.order.service.OrderSummaryWriter orderSummary;
    @Autowired org.springframework.transaction.PlatformTransactionManager txManager;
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
    @Autowired ConsumerWithdrawalReturnService returns;
    @Autowired OrderHoldService holds;
    @Autowired com.shop.order.service.ResaleCheckService resale;
    @Autowired com.shop.order.service.ResaleHoldAlertService resaleAlerts;
    @Autowired com.shop.order.mapper.OrderMapper orderMapper;
    @Autowired com.shop.claim.service.ReturnRequestService claims;
    @Autowired com.shop.claim.service.NotArrivedReturnService notArrived;
    @Autowired org.springframework.transaction.PlatformTransactionManager txm;
    @Autowired com.shop.notification.service.NotificationService notifications;

    @Autowired com.shop.member.service.MemberWithdrawalBatchService withdrawal;
    @Autowired com.shop.member.service.MemberAccountService accounts;
    @Autowired com.shop.order.service.OrderPiiArchiveService archives;
    @Autowired com.shop.order.mapper.OrderCheckMapper orderChecks;
    @Autowired com.shop.system.service.PiiArchive piiArchive;
    @Autowired com.shop.admin.query.AdminQueryService adminQueries;
    @Autowired com.shop.batch.SumChecks sumChecks;

    long maxMemberId;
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
        maxMemberId = jdbc.queryForObject("SELECT MAX(MEMBER_ID) FROM MBR_MEMBER", Long.class);
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        maxShipmentId = jdbc.queryForObject("SELECT COALESCE(MAX(SHIPMENT_ID), 0) FROM DLV_SHIPMENT", Long.class);
        maxExceptionId = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_EXCEPTION_ID), 0) FROM INV_STOCK_EXCEPTION", Long.class);
        maxLedgerId = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_LEDGER_ID), 0) FROM INV_STOCK_LEDGER", Long.class);
        maxRunId = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT * FROM SYS_BATCH_JOB WHERE JOB_CD IN ('MBR_WITHDRAWAL_BATCH', 'ORD_AUTO_PURCHASE_CONFIRM', 'PAY_REFUND_PROCESS', 'PAY_CANCEL_INQUIRY')");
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
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ") AND RELEASED_SHIPMENT_STATUS_HIST_ID IS NOT NULL");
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
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ") AND RELEASED_SHIPMENT_STATUS_HIST_ID IS NOT NULL");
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
        // 반품 확인이 만든 반품 신청 (클레임 CL-114 A·CL-115 A, 2026-12-20)
        jdbc.update("DELETE h FROM CLM_CLAIM_STATUS_HIST h JOIN CLM_CLAIM c ON c.CLAIM_ID = h.CLAIM_ID WHERE c.ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE i FROM CLM_CLAIM_ITEM i JOIN CLM_CLAIM c ON c.CLAIM_ID = i.CLAIM_ID WHERE c.ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM CLM_CLAIM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE SCREEN_FUNCTION_CD = 'RETURN_NOT_ARRIVED'");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ? ORDER BY ORDER_RECORD_ID DESC", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);
        jdbc.update("DELETE FROM SYS_PII_ARCHIVE WHERE MEMBER_ID > ?", maxMemberId);
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE MEMBER_ID > ?", maxMemberId);
        jdbc.update("DELETE FROM SYS_STATUS_HIST WHERE TARGET_TABLE_NM = 'MBR_MEMBER' AND TARGET_ROW_ID > ?", maxMemberId);
        jdbc.update("DELETE FROM MBR_MEMBER_DETAIL WHERE MEMBER_ID > ?", maxMemberId);
        jdbc.update("DELETE FROM MBR_MEMBER WHERE MEMBER_ID > ?", maxMemberId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, DEFECTIVE_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?,"
                            + " STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("DEFECTIVE_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_OUTBOUND_AT"), r.get("STOCK_ID"));
        for (Map<String, Object> j : savedJobs)
            jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = ?, CURRENT_BATCH_RUN_ID = ?, LAST_ALERTED_AT = ?,"
                            + " UPDATED_BY_TYPE_CD = ?, UPDATED_BY = ?, UPDATED_AT = ? WHERE BATCH_JOB_ID = ?",
                    j.get("LOCK_EXPIRES_AT"), j.get("LOCK_OWNER_INSTANCE_NM"), j.get("CURRENT_BATCH_RUN_ID"), j.get("LAST_ALERTED_AT"),
                    j.get("UPDATED_BY_TYPE_CD"), j.get("UPDATED_BY"), j.get("UPDATED_AT"), j.get("BATCH_JOB_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    record Paid(long orderId, String orderNo, long orderItemId, String orderItemNo, long requestId, long requestItemId, long paymentId, long amount) {}

    private boolean chargeDeliveryFee;

    /** 결제 전 주문을 배송비를 낸 주문으로 바꾼다 (회원 1은 등급 무료배송이라 그대로는 배송비가 0) */
    private long chargeFee(String orderNo) {
        long fee = jdbc.queryForObject("SELECT DELIVERY_FEE_DISCOUNT_AMT FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        assertThat(fee).isPositive();
        jdbc.update("UPDATE ORD_ORDER SET DELIVERY_FEE_DISCOUNT_AMT = 0, DELIVERY_FEE_DISCOUNT_REASON_CD = NULL, PAYMENT_AMT = PAYMENT_AMT + ?,"
                + " PG_VAT_AMT = TRUNCATE((PG_TAXABLE_AMT + ?) / 11, 0), PG_TAXABLE_AMT = PG_TAXABLE_AMT + ? WHERE ORDER_NO = ?", fee, fee, fee, orderNo);
        return fee;
    }

    /** 배송비를 낸 주문으로 2벌 배송 완료 */
    private Paid deliveredTwoWithFee() {
        chargeDeliveryFee = true;
        try { return deliveredTwo(); } finally { chargeDeliveryFee = false; }
    }

    private String proxyReturn(Paid p, int qty, String reason, LocalDateTime at) {
        return asWorker(() -> claims.requestByAdmin(1, p.orderNo(),
                List.of(new com.shop.claim.service.ReturnRequestService.Line(p.orderItemNo(), qty, reason)), "고객센터 접수", at));
    }

    /** 회원 1이 코트 블랙 M을 qty벌 사서 결제하고 계약 서면까지 교부 */
    private Paid paid(int qty) {
        return paid(MEMBER, qty, "101동 1001호");
    }

    private Paid paid(long member, int qty, String detailAddress) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                detailAddress, "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, qty));
        long amount;
        try {
            orders.create(member, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_CHANGED);
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(member, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        if (chargeDeliveryFee) amount += chargeFee(orderNo);
        String paymentNo = payments.start(member, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(member, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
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
        long ver = l(item(p.orderItemId()).get("ROW_VER"));
        ReturnResult r = asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(qty, normal, defective, "PHONE", receivedAt, arrivedDt, "단순 변심", ver)));
        // 저장한 글을 읽지 않고 다시 계산한 값이 처리할 때의 값과 같다 (STB-53)
        assertThat(breakdown.ofOrder(p.orderId())).filteredOn(x -> x.orderItemId() == p.orderItemId() && x.seq() == r.seq()).singleElement().satisfies(x -> {
            assertThat(x).extracting("qty", "waivedDeliveryFeeDeductedAmt", "deliveryFeeRefundedAmt", "refundAmt", "consistent")
                    .containsExactly(qty, r.waivedDeliveryFeeDeductedAmt(), r.deliveryFeeRefundedAmt(), r.refundAmt() == null ? 0L : r.refundAmt(), true);
            assertThat(x.productRefundAmt() - x.waivedDeliveryFeeDeductedAmt() + x.deliveryFeeRefundedAmt()).isEqualTo(x.refundAmt());
        });
        return r;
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
        return jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
    }

    private Map<String, Object> request(long requestId) {
        return jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", requestId);
    }

    private OrderHoldService.Done hold(Paid p, String reason, String memo) {
        return asWorker(() -> holds.hold(p.orderNo(), reason, memo, null, orderVer(p.orderId())));
    }

    private OrderHoldService.Done unhold(Paid p, String reason) {
        return asWorker(() -> holds.release(p.orderNo(), reason, null, null, orderVer(p.orderId()), 21));
    }

    private List<Map<String, Object>> records(long orderId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM ORD_ORDER_RECORD WHERE ORDER_ID = ? ORDER BY ORDER_RECORD_ID", orderId);
        rows.forEach(r -> r.replaceAll((k, v) -> v instanceof java.sql.Timestamp t ? t.toLocalDateTime() : v));
        return rows;
    }

    /** 무료배송 기준 충족으로 배송비를 면제받은 주문으로 바꾼다 (회원 1은 등급 무료배송이라, 기준 = 지금 남은 금액) */
    private long makeFreeThreshold(long orderId) {
        long net = jdbc.queryForObject("SELECT SUM(i.PRODUCT_AMT - d.ITEM_DISCOUNT_AMT) FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d"
                + " ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ?", Long.class, orderId);
        jdbc.update("UPDATE ORD_ORDER SET DELIVERY_FEE_DISCOUNT_REASON_CD = 'FREE_THRESHOLD', FREE_DELIVERY_THRESHOLD_AMT = ? WHERE ORDER_ID = ?", net, orderId);
        return jdbc.queryForObject("SELECT BASE_DELIVERY_FEE_AMT FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
    }

    private int notices(String typeCd, String key) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = ? AND SEND_KEY_VAL = ?", Integer.class, typeCd, key);
    }

    private static final OrderHoldService.Requester PHONE_ORDERER = new OrderHoldService.Requester("ORDERER", "PHONE", "ORDER_INFO_MATCH");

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
        assertThat(h).containsEntry("BEFORE_STATUS_CD", "SHIPMENT_REQUESTED").containsEntry("AFTER_STATUS_CD", "CANCELED")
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
        // 커밋 뒤 환불 처리기가 PG 취소를 보낸다 (취소 사유 CUSTOMER_WITHDRAWAL_REFUND)
        assertThat(jdbc.queryForObject("SELECT REFUND_EXECUTION_REASON_CD FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ?", String.class, p.paymentId()))
                .isEqualTo("CUSTOMER_WITHDRAWAL_REFUND");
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
        assertThat(jdbc.queryForObject("SELECT EXPECTED_DELIVERY_DT FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", LocalDate.class, w)).isEqualTo(LocalDate.of(2026, 12, 8));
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
        assertThat(led).containsEntry("STOCK_LEDGER_REASON_CD", "CONSUMER_WITHDRAWAL_RETURN").containsEntry("NORMAL_DELTA_QTY", 1)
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
        assertThat(h).containsEntry("BEFORE_STATUS_CD", "DELIVERED").containsEntry("AFTER_STATUS_CD", "RETURNED").containsEntry("STATUS_CHANGE_REASON_CD", "ADMIN_ACTION")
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
        assertThat(h).containsEntry("BEFORE_STATUS_CD", "PURCHASE_CONFIRMED").containsEntry("AFTER_STATUS_CD", "RETURNED");
        assertThat(refunds(p.orderId()).getFirst()).containsEntry("REFUND_BASE_DT", LocalDate.of(2026, 12, 16));
    }

    @Test
    @DisplayName("반품 확인 입력 검사: 화면 행 버전이 다르면 409, 정상 + 불량 ≠ 수량 400, 도착 일자가 배송 완료 전이면 400")
    void returnInputChecks() {
        Paid p = deliveredTwo();
        long ver = l(item(p.orderItemId()).get("ROW_VER"));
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
        long ver = l(item(p.orderItemId()).get("ROW_VER"));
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
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_REASON_CD = 'CONSUMER_WITHDRAWAL_RETURN' AND STOCK_LEDGER_ID > ?",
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

    // ---------------------------------------------------------------- 재판매 의심 자동 보류 (주문 8-3 A, CM-44 A, 구현 IM-851 B·IM-852 A·IM-853)

    private boolean held(Paid p) {
        return "Y".equals(jdbc.queryForObject("SELECT HOLD_YN FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, p.orderId()));
    }

    @Test
    @DisplayName("재판매 의심: 다른 회원이라도 같은 배송지로 7일 안 같은 상품 10개가 되는 결제는 자동 보류(주문·출고 요청·처리 기록 SYSTEM), 작업 지시가 막히고 담당자가 풀면 진행")
    void resaleSameAddress() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 50 WHERE SKU_ID = 1");
        Paid a = paid(MEMBER, 6, "777동 101호");
        assertThat(held(a)).isFalse();
        assertThat(records(a.orderId())).isEmpty();
        clock.set(NOW.plusMinutes(1));
        Paid b = paid(3, 3, "777동101호");   // 띄어쓰기만 다른 같은 집: 합계 9
        assertThat(held(b)).isFalse();
        clock.set(NOW.plusMinutes(2));
        Paid c = paid(3, 1, "777-101");   // 동·호 대신 줄표로 적은 같은 집 (STB-76): 합계 10 = 기준
        assertThat(held(c)).isTrue();
        assertThat(jdbc.queryForMap("SELECT HOLD_REASON_CD, HELD_AT, ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", c.orderId()))
                .containsEntry("HOLD_REASON_CD", "RESALE_SUSPECTED").containsEntry("HELD_AT", NOW.plusMinutes(2));
        assertThat(request(c.requestId())).containsEntry("ACTIVE_HOLD_CNT", 1).containsEntry("SHIPMENT_HOLD_REASON_CD", "ORDER_HOLD");
        assertThat(request(a.requestId())).containsEntry("ACTIVE_HOLD_CNT", 0);   // 앞서 결제된 주문은 건드리지 않음
        assertThat(records(c.orderId())).hasSize(1).first().satisfies(r -> {
            assertThat(r).containsEntry("ORDER_CHANGE_TYPE_CD", "HOLD").containsEntry("REQUESTER_TYPE_CD", "SYSTEM").containsEntry("REQUEST_CHANNEL_CD", "INTERNAL")
                    .containsEntry("CHANGE_REASON_CD", "RESALE_SUSPECTED");
            assertThat((String) r.get("CHANGE_REASON_CN")).contains("배송지 합계 10개");
        });
        var basis = resale.check(c.orderId()).styles();
        assertThat(basis).hasSize(1).first().satisfies(x -> {
            assertThat(x.memberQty()).isEqualTo(4);
            assertThat(x.addressQty()).isEqualTo(10);
            assertThat(x.orderNos()).containsExactlyInAnyOrder(a.orderNo(), b.orderNo(), c.orderNo());
        });
        assertThat(resale.check(a.orderId()).styles()).isEmpty();   // 그 주문이 결제된 때까지만 셈

        assertThat(asWorker(() -> work.release(c.requestId())).done()).isFalse();
        unhold(c, "REVIEW_CLEARED");
        assertThat(request(c.requestId())).containsEntry("ACTIVE_HOLD_CNT", 0);
        assertThat(asWorker(() -> work.release(c.requestId())).done()).isTrue();
    }

    /** STB-08에서 바꾸기 전의 조회. 바꾼 조회의 결과가 같은지 견주려고 남긴다 */
    private static final String RESALE_BEFORE = """
            SELECT i.STYLE_ID, i.STYLE_NO, o.ORDER_NO, o.PAYMENT_COMPLETED_AT AS PAID_AT,
                   CAST(SUM(d.ORDER_QTY - d.CANCELED_QTY) AS SIGNED) AS QTY, MAX(c.SAME_MEMBER) AS SAME_MEMBER, MAX(c.SAME_ADDRESS) AS SAME_ADDRESS
              FROM (SELECT u.ORDER_ID, MAX(u.SAME_MEMBER) AS SAME_MEMBER, MAX(u.SAME_ADDRESS) AS SAME_ADDRESS
                      FROM (SELECT o2.ORDER_ID, 1 AS SAME_MEMBER, 0 AS SAME_ADDRESS
                              FROM ORD_ORDER me JOIN ORD_ORDER o2 ON o2.MEMBER_ID = me.MEMBER_ID WHERE me.ORDER_ID = :id
                             UNION ALL
                            SELECT d2.ORDER_ID, 0, 1
                              FROM ORD_ORDER_DETAIL md JOIN ORD_ORDER_DETAIL d2 ON d2.DELIVERY_ADDRESS_HASH = md.DELIVERY_ADDRESS_HASH WHERE md.ORDER_ID = :id) u
                     GROUP BY u.ORDER_ID) c
              JOIN ORD_ORDER o ON o.ORDER_ID = c.ORDER_ID
              JOIN ORD_ORDER m ON m.ORDER_ID = :id
              JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID
              JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID
             WHERE o.PAYMENT_COMPLETED_AT <= m.PAYMENT_COMPLETED_AT AND o.PAYMENT_COMPLETED_AT >= m.PAYMENT_COMPLETED_AT - INTERVAL :days DAY
               AND i.STYLE_ID IN (SELECT mi.STYLE_ID FROM ORD_ORDER_ITEM mi WHERE mi.ORDER_ID = :id)
             GROUP BY i.STYLE_ID, i.STYLE_NO, o.ORDER_ID, o.ORDER_NO, o.PAYMENT_COMPLETED_AT
            HAVING QTY > 0
             ORDER BY i.STYLE_ID, o.PAYMENT_COMPLETED_AT, o.ORDER_ID""";

    @Test
    @DisplayName("재판매 의심 조회를 바꾸기 전과 결과가 같다 (STB-08): 7일의 끝 시각, 9개와 10개, 취소, 테스트 계정, 회원과 주소가 겹치는 주문")
    void resaleSameAsBefore() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 50 WHERE SKU_ID = 1");
        String home = "900동 1호";
        Paid first = paid(MEMBER, 4, home);                                   // 꼭 7일 전
        clock.set(NOW.plusNanos(1000));
        Paid justAfter = paid(3, 1, home);                                    // 7일 전에서 100만분의 1초 뒤
        jdbc.update("UPDATE ORD_MEMBER_ORDER_DETAIL SET ORDER_TEST_ACCOUNT_YN = 'Y' WHERE ORDER_ID = ?", justAfter.orderId());
        clock.set(NOW.plusDays(1));
        Paid both = paid(MEMBER, 3, home);                                    // 마지막 주문과 회원도 주소도 같음
        Paid canceled = paid(3, 2, home);
        ActorContext.callAs(Actor.member(3), () -> { cancel.cancelByCustomer(3, canceled.orderNo()); return null; });
        Paid elsewhere = paid(MEMBER, 1, "901동 2호");
        clock.set(NOW.plusDays(7));
        Paid nine = paid(3, 1, home);
        Paid ten = paid(MEMBER, 1, home);
        clock.set(NOW.plusDays(7).plusNanos(1000));
        Paid next = paid(3, 1, home);
        assertThat(jdbc.queryForObject("SELECT PAYMENT_COMPLETED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", LocalDateTime.class, justAfter.orderId())).isEqualTo(NOW.plusNanos(1000));

        assertThat(held(nine)).isFalse();   // 4 + 1 + 3 + 1 = 9
        assertThat(held(ten)).isTrue();     // 꼭 7일 전의 4개까지 10
        assertThat(held(next)).isFalse();   // 첫 주문은 기간 밖: 1 + 3 + 1 + 1 + 1 = 7

        int compared = 0;
        for (Paid p : List.of(first, justAfter, both, canceled, elsewhere, nine, ten, next)) for (int days : new int[]{1, 7, 30}) {
            List<List<Object>> before = new org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate(jdbc).query(RESALE_BEFORE, Map.of("id", p.orderId(), "days", days),
                    (rs, n) -> List.of(rs.getLong("STYLE_ID"), rs.getString("STYLE_NO"), rs.getString("ORDER_NO"), rs.getObject("PAID_AT", LocalDateTime.class), rs.getInt("QTY"),
                            rs.getBoolean("SAME_MEMBER"), rs.getBoolean("SAME_ADDRESS")));
            List<List<Object>> after = orderMapper.findResaleRows(p.orderId(), days).stream()
                    .map(x -> List.<Object>of(x.styleId, x.styleNo, x.orderNo, x.paidAt, x.qty, x.sameMember, x.sameAddress)).toList();
            assertThat(after).as("%s, %d일", p.orderNo(), days).isEqualTo(before);
            compared += before.size();
        }
        assertThat(compared).isGreaterThan(40);   // 빈 결과끼리 견준 것이 아님
        assertThat(orderMapper.findResaleRows(ten.orderId(), 7)).anySatisfy(x -> {
            assertThat(x.orderNo).isEqualTo(both.orderNo());
            assertThat(x.sameMember && x.sameAddress).isTrue();
        }).noneMatch(x -> x.orderNo.equals(canceled.orderNo()));
    }

    @Test
    @DisplayName("재판매 의심: 같은 회원이 배송지를 바꿔도 합산, 취소한 수량과 7일 지난 주문은 빼고, 결제 승인과 재고 할당은 그대로")
    void resaleSameMember() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 50 WHERE SKU_ID = 1");
        Paid a = paid(3, 6, "1동 1호");
        Paid x = paid(3, 3, "2동 2호");
        ActorContext.callAs(Actor.member(3), () -> { cancel.cancelByCustomer(3, x.orderNo()); return null; });
        Paid b = paid(3, 3, "3동 3호");   // 6 + (3 취소) + 3 = 9
        assertThat(held(b)).isFalse();
        clock.set(NOW.plusDays(1));
        Paid c = paid(3, 2, "4동 4호");   // 11
        assertThat(held(c)).isTrue();
        assertThat(orderStatus(c.orderId())).isEqualTo("SHIPMENT_REQUESTED");
        assertThat(jdbc.queryForObject("SELECT STOCK_COMMITMENT_STATUS_CD FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID = ?", String.class, c.orderItemId())).isEqualTo("ALLOCATED");
        clock.set(NOW.plusDays(7).plusMinutes(1));   // a·b는 7일을 지남: 2 + 7
        assertThat(held(paid(3, 7, "5동 5호"))).isFalse();
        // 보류 중에도 고객은 출고 전 취소를 할 수 있다 (IM-389 B)
        ActorContext.callAs(Actor.member(3), () -> { cancel.cancelByCustomer(3, c.orderNo()); return null; });
        assertThat(held(c)).isFalse();
    }

    @Test
    @DisplayName("재판매 의심 보류 알림: 보류 중이면 주문 쓰기 권한 관리자마다 하루 1건(건수·주문번호), 같은 날 두 번째는 건너뜀, 풀면 다음 날 보내지 않음 (IM-853 C)")
    void resaleHoldAlert() {
        String mine = "SELECT * FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'ORD_RESALE_HOLD_ALERT'";
        try {
            clock.set(LocalDateTime.of(2026, 12, 5, 9, 5));
            assertThat(resaleAlerts.monitor().batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(jdbc.queryForList(mine)).isEmpty();   // 보류 주문 없음 (테스트 데이터)
            clock.set(NOW);
            Paid p = paid(1), q = paid(1);
            hold(p, "RESALE_SUSPECTED", "확인 필요");
            hold(q, "ADDRESS_CHECK", null);   // 다른 사유는 세지 않음
            clock.set(LocalDateTime.of(2026, 12, 7, 9, 5));
            assertThat(resaleAlerts.monitor().batchRunStatusCd).isEqualTo("SUCCEEDED");
            List<Long> to = notifications.activeAdminsWithPermission("ORD_ORDER", "WRITE").stream().distinct().toList();
            assertThat(to).isNotEmpty();
            List<Map<String, Object>> sends = jdbc.queryForList(mine);
            assertThat(sends).extracting(r -> l(r.get("ADMIN_USER_ID"))).containsExactlyInAnyOrderElementsOf(to);
            assertThat(sends).allSatisfy(r -> {
                assertThat((String) r.get("SEND_KEY_VAL")).startsWith("ORD_RESALE_HOLD_ALERT:20261207:");
                assertThat(r.get("TEMPLATE_VARIABLE_JSON").toString()).contains("\"보류건수\": \"1\"").contains("\"새보류건수\": \"1\"").contains(p.orderNo()).doesNotContain(q.orderNo());
            });
            assertThat(resaleAlerts.monitor().batchRunStatusCd).isEqualTo("SKIPPED");
            unhold(p, "REVIEW_CLEARED");
            clock.set(LocalDateTime.of(2026, 12, 8, 9, 5));
            assertThat(resaleAlerts.monitor().batchRunStatusCd).isEqualTo("SUCCEEDED");
            assertThat(jdbc.queryForList(mine)).hasSize(to.size());
        } finally {
            jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'ORD_RESALE_HOLD_ALERT'");
            jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = NULL, LOCK_OWNER_INSTANCE_NM = NULL, CURRENT_BATCH_RUN_ID = NULL WHERE JOB_CD = 'ORD_RESALE_HOLD_MONITOR'");
        }
    }

    // ---------------------------------------------------------------- 주문 보류 (주문 7-6 A, OC-74 B, AD-50 A, 구현 IM-400 A~IM-403 A)

    @Test
    @DisplayName("보류: 창고 작업 중 요청에도 ORDER_HOLD를 바로 걸어 출발이 막히고, 해제하면 같은 사유로 풀려 출발된다. 다시 걸기 409, 기타 사유는 메모 필수, 옛 행 버전 409")
    void holdThenRelease() {
        Paid p = paid(1);
        assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        code(() -> asWorker(() -> holds.hold(p.orderNo(), "OTHER", " ", null, orderVer(p.orderId()))), ErrorCode.INVALID_REQUEST);
        code(() -> asWorker(() -> holds.hold(p.orderNo(), "RESALE_SUSPECTED", null, null, orderVer(p.orderId()) - 1)), ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(hold(p, "RESALE_SUSPECTED", "같은 주소 30분 안 8벌").shipmentRequestCnt()).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT HOLD_YN, HOLD_REASON_CD, HELD_AT FROM ORD_ORDER WHERE ORDER_ID = ?", p.orderId()))
                .containsEntry("HOLD_YN", "Y").containsEntry("HOLD_REASON_CD", "RESALE_SUSPECTED").containsEntry("HELD_AT", NOW);
        assertThat(request(p.requestId())).containsEntry("ACTIVE_HOLD_CNT", 1).containsEntry("SHIPMENT_HOLD_REASON_CD", "ORDER_HOLD");
        code(() -> hold(p, "PAYMENT_REVIEW", null), ErrorCode.ORDER_ALREADY_HELD);
        // 출발이 막힘 (출고 예외 REQUEST_HELD)
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(p.requestId())));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(p.requestItemId(), 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isFalse();
        // 해제
        assertThat(unhold(p, "REVIEW_CLEARED").shipmentRequestCnt()).isEqualTo(1);
        assertThat(jdbc.queryForMap("SELECT HOLD_YN, HOLD_RELEASE_REASON_CD, HOLD_RELEASED_BY_ADMIN_USER_ID FROM ORD_ORDER WHERE ORDER_ID = ?", p.orderId()))
                .containsEntry("HOLD_YN", "N").containsEntry("HOLD_RELEASE_REASON_CD", "REVIEW_CLEARED").containsEntry("HOLD_RELEASED_BY_ADMIN_USER_ID", 21L);
        assertThat(request(p.requestId())).containsEntry("ACTIVE_HOLD_CNT", 0).containsEntry("HOLD_RELEASED_AT", NOW);
        Map<String, Object> h = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? AND HISTORY_EVENT_TYPE_CD = 'HOLD_RELEASED'", p.requestId());
        assertThat(h).containsEntry("HOLD_RELEASE_REASON_CD", "REVIEW_CLEARED").containsEntry("CREATED_BY", "21");
        code(() -> unhold(p, "REVIEW_CLEARED"), ErrorCode.ORDER_NOT_HELD);
        // 처리 기록: 보류 행(사유·메모·기본 요청자) → 해제 행(대상 = 보류 행, ADMIN_ACTION) (구현 IM-456 A)
        List<Map<String, Object>> rec = records(p.orderId());
        assertThat(rec).hasSize(2);
        assertThat(rec.get(0)).containsEntry("ORDER_CHANGE_TYPE_CD", "HOLD").containsEntry("CHANGE_REASON_CD", "RESALE_SUSPECTED")
                .containsEntry("CHANGE_REASON_CN", "같은 주소 30분 안 8벌").containsEntry("REQUESTER_TYPE_CD", "ADMIN").containsEntry("REQUEST_CHANNEL_CD", "INTERNAL")
                .containsEntry("SOURCE_PAYMENT_ID", null).containsEntry("PII_RETENTION_REASON_CD", "ORDER_TRANSACTION").containsEntry("RECORDED_AT", NOW);
        assertThat((String) rec.get(0).get("AFTER_VALUE_JSON")).contains("RESALE_SUSPECTED");
        assertThat(rec.get(1)).containsEntry("ORDER_CHANGE_TYPE_CD", "HOLD_RELEASE").containsEntry("CHANGE_REASON_CD", "ADMIN_ACTION")
                .containsEntry("TARGET_ORDER_RECORD_ID", rec.get(0).get("ORDER_RECORD_ID"));
        assertThat((String) rec.get(1).get("AFTER_VALUE_JSON")).contains("REVIEW_CLEARED");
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
        assertThat(jdbc.queryForMap("SELECT ORDER_STATUS_CD, HOLD_YN, HOLD_RELEASE_REASON_CD, HOLD_RELEASED_BY_ADMIN_USER_ID, HOLD_RELEASED_AT FROM ORD_ORDER WHERE ORDER_ID = ?", p.orderId()))
                .containsEntry("ORDER_STATUS_CD", "ALL_CANCELED").containsEntry("HOLD_YN", "N").containsEntry("HOLD_RELEASE_REASON_CD", "ORDER_CLOSED")
                .containsEntry("HOLD_RELEASED_BY_ADMIN_USER_ID", null).containsEntry("HOLD_RELEASED_AT", NOW);
        // 자동 해제 행 (구현 IM-456 A)과 보유 기산일·예정일 (구현 IM-457 A): 주문 상세·결제·처리 기록 모두 오늘 + 5년
        List<Map<String, Object>> rec = records(p.orderId());
        assertThat(rec).hasSize(2);
        assertThat(rec.get(1)).containsEntry("ORDER_CHANGE_TYPE_CD", "HOLD_RELEASE").containsEntry("CHANGE_REASON_CD", "ORDER_CLOSED")
                .containsEntry("REQUESTER_TYPE_CD", "SYSTEM").containsEntry("REQUEST_CHANNEL_CD", "INTERNAL")
                .containsEntry("TARGET_ORDER_RECORD_ID", rec.get(0).get("ORDER_RECORD_ID"));
        LocalDate base = NOW.toLocalDate(), end = base.plusYears(5);
        for (String t : List.of("ORD_ORDER_DETAIL", "PAY_PAYMENT", "ORD_ORDER_RECORD"))
            assertThat(jdbc.queryForList("SELECT DISTINCT CONCAT(PII_RETENTION_BASE_DT, '/', PII_RETENTION_END_DT) FROM " + t + " WHERE ORDER_ID = ?",
                    String.class, p.orderId())).as(t).containsExactly(base + "/" + end);
    }

    // ---------------------------------------------------------------- 배송지 변경 (OC-224 C, AD-50 A, 구현 IM-404 A~IM-406 A)

    @Test
    @DisplayName("배송지 변경: 작업 지시 전이면 주문 상세를 덮어쓰고 해시를 다시 계산, 나중에 만든 출고가 새 주소를 복사. 작업 지시 뒤는 409")
    void changeAddress() {
        Paid p = paid(1);
        byte[] oldHash = jdbc.queryForObject("SELECT DELIVERY_ADDRESS_HASH FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", byte[].class, p.orderId());
        long ver = orderVer(p.orderId());
        OrderHoldService.Done d = asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, ver));
        assertThat(d.changedItems()).contains("RECIPIENT_NM", "RECIPIENT_MOBILE_PHONE_NUMBER_ENC", "ROAD_ADDR", "DETAIL_ADDRESS_ENC", "DELIVERY_PLACE_CD",
                "ENTRANCE_ACCESS_ENC", "DELIVERY_REQUEST_ENC").doesNotContain("REMOTE_AREA_CD");
        Map<String, Object> det = jdbc.queryForMap("SELECT * FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", p.orderId());
        assertThat(det).containsEntry("ROAD_ADDR", "서울특별시 마포구 월드컵로 240").containsEntry("RECIPIENT_NM", "이수령").containsEntry("REMOTE_AREA_CD", "NONE");
        assertThat((byte[]) det.get("DELIVERY_ADDRESS_HASH")).isNotEqualTo(oldHash);
        assertThat(orderVer(p.orderId())).isEqualTo(ver + 1);
        // 처리 기록: 바꾸기 전 배송지는 암호문 한 칸, 변경 이력 ID = 자기 행, 결제 조정 0·도서산간 NONE (구현 IM-456 A)
        Map<String, Object> r1 = records(p.orderId()).get(0);
        assertThat(r1).containsEntry("ORDER_CHANGE_TYPE_CD", "DELIVERY_ADDRESS").containsEntry("ADDRESS_CHANGE_ORDER_RECORD_ID", r1.get("ORDER_RECORD_ID"))
                .containsEntry("PAYMENT_ADJUSTMENT_AMT", java.math.BigDecimal.ZERO).containsEntry("BEFORE_REMOTE_AREA_CD", "NONE").containsEntry("AFTER_REMOTE_AREA_CD", "NONE")
                .containsEntry("SUPERSEDED_ORDER_RECORD_ID", null).containsEntry("REQUESTER_VERIFICATION_METHOD_CD", "ORDER_INFO_MATCH").containsEntry("CHANGE_REASON_CD", "CUSTOMER_REQUEST");
        assertThat(ntfCipher.decryptToString((byte[]) r1.get("BEFORE_PERSONAL_VALUE_ENC"))).contains("김주문", "01012345678", "101동 1001호");
        // 바뀐 것이 없으면 400, 한 번 더 바꾸면 새 행이 앞 행을 대체한 기록으로 가리킨다
        code(() -> asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, orderVer(p.orderId()))), ErrorCode.INVALID_REQUEST);
        code(() -> asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, new OrderHoldService.Requester("ORDERER", "CUSTOMER_SCREEN", "NONE"),
                orderVer(p.orderId()))), ErrorCode.INVALID_REQUEST);
        code(() -> asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, new OrderHoldService.Requester("ORDERER", "PHONE", "VERIFICATION_CODE"),
                orderVer(p.orderId()))), ErrorCode.INVALID_REQUEST);
        code(() -> asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, ver)), ErrorCode.ROW_VERSION_CONFLICT);
        assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(p.requestId())));
        assertThat(jdbc.queryForMap("SELECT RECIPIENT_NM, ROAD_ADDR FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", s.shipmentId))
                .containsEntry("RECIPIENT_NM", "이수령").containsEntry("ROAD_ADDR", "서울특별시 마포구 월드컵로 240");
        code(() -> asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, orderVer(p.orderId()))), ErrorCode.ADDRESS_CHANGE_NOT_ALLOWED);
    }

    // ---------------------------------------------------------------- 면제 배송비 차감 (주문 OC-373 B, 구현 IM-460 A)

    @Test
    @DisplayName("면제 배송비: 반품으로 남은 금액이 기준 아래가 되는 회차에서 기본 배송비를 한 번 빼고, 다음 회차·마지막 회차 보정에서 되돌리지 않는다")
    void waivedFeeDeducted() {
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId());
        assertThat(fee).isPositive();
        long pay = itemPaymentAmt(p.orderItemId());
        ReturnResult r1 = giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
        assertThat(r1.waivedDeliveryFeeDeductedAmt()).isEqualTo(fee);
        assertThat(r1.refundAmt()).isEqualTo(Math.floorDiv(pay, 2L) - fee);
        ReturnResult r2 = giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 30), LocalDate.of(2026, 12, 7));
        assertThat(r2.waivedDeliveryFeeDeductedAmt()).isZero();
        assertThat(r1.refundAmt() + r2.refundAmt()).isEqualTo(pay - fee);
        // 전량 반품 이력 상세 사유는 마지막 회차 문장 (차감 없음)
        assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_REASON_CN FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? AND AFTER_STATUS_CD = 'RETURNED'",
                String.class, p.orderItemId())).doesNotContain("면제 배송비");
    }

    @Test
    @DisplayName("판매자 잘못 반품 (STB-73): 불량이면 면제 배송비를 빼지 않는다. 한 번에 섞여 들어와도 빼지 않는다 (배송비-3 A)")
    void sellerFaultKeepsWaivedFee() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
        LocalDate day = LocalDate.of(2026, 12, 7);
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId()), pay = itemPaymentAmt(p.orderItemId());
        requestReturn(p, 1, "DEFECTIVE");
        ReturnResult r1 = giveBack(p, 1, 0, 1, at, day);
        assertThat(r1.waivedDeliveryFeeDeductedAmt()).isZero();
        assertThat(r1.refundAmt()).isEqualTo(Math.floorDiv(pay, 2L));
        ReturnResult r2 = giveBack(p, 1, 1, 0, at, day);   // 남은 한 벌은 단순 변심. 이미 기준 아래라 빼지 않는다
        assertThat(r1.refundAmt() + r2.refundAmt()).isEqualTo(pay);
        assertThat(r2.deliveryFeeRefundedAmt()).isZero();

        clock.set(NOW);
        Paid q = deliveredTwo();   // 기준을 한 벌 값으로 낮춰 두 번째 한 벌이 기준을 깨게
        makeFreeThreshold(q.orderId());
        jdbc.update("UPDATE ORD_ORDER SET FREE_DELIVERY_THRESHOLD_AMT = FLOOR(FREE_DELIVERY_THRESHOLD_AMT / 2) WHERE ORDER_ID = ?", q.orderId());
        requestReturn(q, 1, "WRONG_DELIVERY");
        requestReturn(q, 1, "SIMPLE_CHANGE_OF_MIND");
        ReturnResult both = giveBack(q, 2, 2, 0, at, day);
        assertThat(both.waivedDeliveryFeeDeductedAmt()).as("오배송이 섞이면 단순 변심 한 벌이 기준을 깨도 빼지 않는다 (배송비-3 A)").isZero();
        assertThat(both.deliveryFeeRefundedAmt()).isZero();
    }

    @Test
    @DisplayName("관리자의 사유 확정 (대기-53): 불량으로 신청한 상품을 단순 변심으로 확정하면 배송비 규칙이 바뀐다. 신청 사유는 남고, 까닭·증빙·확정 전후 환불액·담당자가 이력에 남는다. 까닭 없이 바꾸거나, 일부를 환불한 뒤 바꾸지 못한다")
    void adminDecidesReason() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId()), half = itemPaymentAmt(p.orderItemId()) / 2;
        String no = requestReturn(p, 2, "DEFECTIVE");
        code(() -> decide(p, 1, at, "SIMPLE_CHANGE_OF_MIND", null, "흠 없음"), ErrorCode.WITHDRAWAL_RETURN_INVALID);
        code(() -> decide(p, 1, at, "DELIVERY_DELAY", "x", "y"), ErrorCode.WITHDRAWAL_RETURN_INVALID);
        var v = asWorker(() -> returns.preview(p.orderItemId(), decided(p, 1, at, "SIMPLE_CHANGE_OF_MIND", "검수에서 흠이 없음", "사진 3장 확인")));
        assertThat(v.refundAmt()).isEqualTo(half - fee);
        assertThat(v.refundAmtByRequestedReason()).isEqualTo(half);
        assertThat(claim(no).get("FAULT_CONFIRMED_BY_ADMIN_USER_ID")).as("미리 보기는 아무것도 정하지 않는다").isNull();

        assertThat(decide(p, 1, at, "SIMPLE_CHANGE_OF_MIND", "검수에서 흠이 없음", "사진 3장 확인").refundAmt()).isEqualTo(half - fee);
        Map<String, Object> ci = jdbc.queryForMap("SELECT ci.* FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE c.CLAIM_NO = ?", no);
        assertThat(ci).containsEntry("CUSTOMER_REASON_CD", "DEFECTIVE").containsEntry("CONFIRMED_REASON_CD", "SIMPLE_CHANGE_OF_MIND").containsEntry("APPROVED_QTY", 1);
        assertThat(claim(no)).containsEntry("FAULT_PARTY_CD", "CUSTOMER").containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", null);
        assertThat(claim(no).get("FAULT_CONFIRMED_BY_ADMIN_USER_ID")).isNotNull();
        String why = jdbc.queryForObject("SELECT STATUS_CHANGE_DETAIL_DESC FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ITEM_ID = ? AND STATUS_CHANGE_REASON_CD = 'ITEM_RESULT_CHANGED'", String.class, ci.get("CLAIM_ITEM_ID"));
        assertThat(why).contains("\"from\":\"DEFECTIVE\"", "\"before\":" + half, "\"after\":" + (half - fee), "검수에서 흠이 없음", "사진 3장 확인");
        assertThat(reasonChecks.check("RETURN_REASON_REFUND", 10)).isEmpty();

        code(() -> decide(p, 1, at, "DEFECTIVE", "다시 보니 불량", "사진"), ErrorCode.RETURN_REASON_FIXED);
        assertThat(decide(p, 1, at, "SIMPLE_CHANGE_OF_MIND", "앞과 같음", "사진").returnedQty()).isEqualTo(2);
        assertThat(claim(no)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
    }

    @Autowired com.shop.pickup.mapper.PickupCheckMapper reasonChecks;

    @Test
    @DisplayName("반품 사유 변경 안내 (대기-53 A): 바꿔 확정하면 한 번만 알린다. 앞뒤 사유, 근거, 환불 금액, 뺀 내역이 문구에 모두 들어간다. 사유가 그대로면 알리지 않고, 확인이 거절되면 안내도 없다")
    void reasonChangeNotice() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId());
        requestReturn(p, 2, "DEFECTIVE");
        ReturnRequest stale = decided(p, 1, at, "SIMPLE_CHANGE_OF_MIND", "불량을 찾지 못함", "검수 사진 3장");
        code(() -> asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", at, LocalDate.of(2026, 12, 7), null, stale.rowVersion(), 1L, null, null, null, stale.decision()))), ErrorCode.REFUND_AMOUNT_CHANGED);
        assertThat(notices("CLM_REASON_CHANGED", "CLM_REASON_CHANGED:" + p.orderItemId() + ":1")).as("거절된 확인").isZero();
        ReturnResult r = decide(p, 1, at, "SIMPLE_CHANGE_OF_MIND", "불량을\n찾지 못함", "검수 사진 3장");
        assertThat(r.waivedDeliveryFeeDeductedAmt()).isEqualTo(fee);
        Map<String, Object> n = jdbc.queryForMap("SELECT * FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", "CLM_REASON_CHANGED:" + p.orderItemId() + ":1");
        assertThat(n).containsEntry("NOTIFICATION_CHANNEL_CD", "ALIMTALK").containsEntry("BUSINESS_REF_TYPE_CD", "CLM_CLAIM");
        String vars = String.valueOf(n.get("TEMPLATE_VARIABLE_JSON"));
        assertThat(vars).contains("불량", "단순 변심", "불량을 찾지 못함 (확인한 자료: 검수 사진 3장)", String.format("%,d", r.refundAmt()), "무료로 받은 처음 배송비 " + String.format("%,d", fee) + "원");
        for (String body : jdbc.queryForList("SELECT BODY_CN FROM SYS_NOTIFICATION_TEMPLATE WHERE NOTIFICATION_TYPE_CD = 'CLM_REASON_CHANGED'", String.class))
            assertThat(com.shop.notification.service.TemplateRules.variables(body)).allSatisfy(v -> assertThat(vars).contains("\"" + v + "\""));
        decide(p, 1, at, "SIMPLE_CHANGE_OF_MIND", "앞과 같음", "사진");   // 같은 신청의 남은 수량
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_TYPE_CD = 'CLM_REASON_CHANGED' AND SEND_KEY_VAL LIKE ?", Integer.class, "CLM_REASON_CHANGED:" + p.orderItemId() + ":%")).isEqualTo(1);

        clock.set(NOW);
        Paid q = deliveredTwo();
        requestReturn(q, 1, "DEFECTIVE");
        decide(q, 1, at, "DEFECTIVE", null, null);
        assertThat(notices("CLM_REASON_CHANGED", "CLM_REASON_CHANGED:" + q.orderItemId() + ":1")).as("사유 그대로").isZero();
    }

    private ReturnRequest decided(Paid p, int qty, LocalDateTime at, String reason, String why, String evidence) {
        return new ReturnRequest(qty, qty, 0, "PHONE", at, LocalDate.of(2026, 12, 7), null, l(item(p.orderItemId()).get("ROW_VER")), null, null, null, null,
                new com.shop.claim.service.ReturnRequestService.Decision(reason, why, evidence));
    }

    private ReturnResult decide(Paid p, int qty, LocalDateTime at, String reason, String why, String evidence) {
        ReturnRequest in = decided(p, qty, at, reason, why, evidence);
        return asWorker(() -> returns.confirm(p.orderItemId(), 1L, in));
    }

    @Test
    @DisplayName("판매자 잘못 반품 (STB-73): 주문 전체를 그 사유로 돌려받으면 마지막 반품에 처음 낸 배송비를 한 번 더해 낸 돈을 모두 돌려준다. 단순 변심이 섞이면 더하지 않는다")
    void sellerFaultRefundsPaidFee() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
        LocalDate day = LocalDate.of(2026, 12, 7);
        Paid p = deliveredTwoWithFee();
        long paid = jdbc.queryForObject("SELECT APPROVED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Long.class, p.paymentId());
        long fee = paid - itemPaymentAmt(p.orderItemId());
        assertThat(fee).isPositive();
        requestReturn(p, 1, "DEFECTIVE");
        ReturnResult r1 = giveBack(p, 1, 0, 1, at, day);
        assertThat(r1.deliveryFeeRefundedAmt()).as("아직 한 벌이 남음").isZero();
        requestReturn(p, 1, "MISREPRESENTATION");
        ReturnResult r2 = giveBack(p, 1, 1, 0, at, day);
        assertThat(r2.deliveryFeeRefundedAmt()).isEqualTo(fee);
        assertThat(r1.refundAmt() + r2.refundAmt()).isEqualTo(paid);
        assertThat(jdbc.queryForMap("SELECT PG_CANCELED_AMT, REFUNDABLE_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", p.paymentId()))
                .satisfies(m -> assertThat(l(m.get("PG_CANCELED_AMT"))).isEqualTo(paid)).satisfies(m -> assertThat(l(m.get("REFUNDABLE_AMT"))).isZero());

        clock.set(NOW);
        Paid q = deliveredTwoWithFee();
        requestReturn(q, 1, "SIMPLE_CHANGE_OF_MIND");
        giveBack(q, 1, 1, 0, at, day);
        requestReturn(q, 1, "DEFECTIVE");
        ReturnResult last = giveBack(q, 1, 0, 1, at, day);
        assertThat(last.deliveryFeeRefundedAmt()).isZero();
        assertThat(jdbc.queryForObject("SELECT SUM(REFUND_TOTAL_AMT) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Long.class, q.orderId())).isEqualTo(paid - fee);
    }

    // ---------------------------------------------------------------- 반품과 결품이 섞인 주문의 처음 배송비 (STB-141)

    /** 코트 M(SKU 1)과 L(SKU 2)을 한 벌씩 산 주문. a = M, bItem = L의 출고 요청 상품 */
    private record Mixed(Paid a, long bItem, long fee) {}

    private Mixed mixed(boolean chargeFee) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 " + key().substring(0, 8), "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 1), new OrderCreateRequest.Line(2L, 1));
        long amount;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", lines, 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_CHANGED);
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        long fee = chargeFee ? chargeFee(orderNo) : 0;
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount + fee));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);
        List<Map<String, Object>> its = jdbc.queryForList("SELECT i.ORDER_ITEM_ID, i.ORDER_ITEM_NO, ri.SHIPMENT_REQUEST_ID, ri.SHIPMENT_REQUEST_ITEM_ID FROM ORD_ORDER_ITEM i"
                + " JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ? ORDER BY i.SKU_ID", orderId);
        assertThat(its).hasSize(2);
        long payId = jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", Long.class, orderId);
        Map<String, Object> a = its.get(0);
        return new Mixed(new Paid(orderId, orderNo, l(a.get("ORDER_ITEM_ID")), (String) a.get("ORDER_ITEM_NO"), l(a.get("SHIPMENT_REQUEST_ID")),
                l(a.get("SHIPMENT_REQUEST_ITEM_ID")), payId, amount + fee), l(its.get(1).get("SHIPMENT_REQUEST_ITEM_ID")), fee);
    }

    /** M만 먼저 나가 12-07 10:00에 배송 완료 */
    private void deliverA(Mixed m) {
        long w = ship(m.a(), 1, NOW);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
        assertThat(item(m.a().orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
    }

    private void returnA(Mixed m, String reason) {
        requestReturn(m.a(), 1, reason);
        boolean bad = "DEFECTIVE".equals(reason);
        giveBack(m.a(), 1, bad ? 0 : 1, bad ? 1 : 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
    }

    private WarehouseWorkService.ShortageResult shortB(Mixed m, String notice) { return asWorker(() -> work.reportPickShortage(m.bItem(), 1, notice)); }

    private static String notice() { return "N" + key().replace("-", "").substring(0, 12).toUpperCase(); }

    private long refunded(Mixed m) {
        return refunded(m.a());
    }

    /** 그 주문의 환불 합계. 낸 돈을 넘지 않는지 부를 때마다 본다 */
    private long refunded(Paid p) {
        long sum = jdbc.queryForObject("SELECT COALESCE(SUM(REFUND_TOTAL_AMT), 0) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Long.class, p.orderId());
        assertThat(sum).as("환불 합계는 낸 돈을 넘지 않는다").isLessThanOrEqualTo(p.amount());
        assertThat(jdbc.queryForObject("SELECT PG_CANCELED_AMT + REFUND_PENDING_AMT <= APPROVED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Boolean.class, p.paymentId())).isTrue();
        return sum;
    }

    /** M을 그 사유로 반품하고 L은 결품. 차례만 바꿔 두 번 한 환불 합계 */
    private long[] bothOrders(boolean chargeFee, String reason, long[] paid) {
        Mixed first = mixed(chargeFee);
        deliverA(first);
        returnA(first, reason);
        assertThat(shortB(first, notice()).done()).isTrue();
        Mixed second = mixed(chargeFee);
        assertThat(shortB(second, notice()).done()).isTrue();
        deliverA(second);
        returnA(second, reason);
        paid[0] = first.a().amount();
        paid[1] = first.fee();
        assertThat(second.a().amount()).isEqualTo(paid[0]);
        return new long[]{refunded(first), refunded(second)};
    }

    @Test
    @DisplayName("불량 반품과 결품이 섞인 주문 (STB-141): 반품이 먼저든 결품이 먼저든 환불 합계가 같고, 처음 낸 배송비까지 낸 돈을 모두 돌려준다")
    void mixedSellerFaultRefundsSame() {
        long[] paid = new long[2];
        long[] sum = bothOrders(true, "DEFECTIVE", paid);
        assertThat(paid[1]).isPositive();
        assertThat(sum).as("[반품 → 결품, 결품 → 반품]").containsExactly(paid[0], paid[0]);
    }

    @Test
    @DisplayName("단순 변심 반품과 결품이 섞인 주문 (STB-141): 어느 차례든 처음 낸 배송비는 돌려주지 않는다")
    void mixedChangeOfMindKeepsFee() {
        long[] paid = new long[2];
        long[] sum = bothOrders(true, "SIMPLE_CHANGE_OF_MIND", paid);
        assertThat(paid[1]).isPositive();
        assertThat(sum).as("[반품 → 결품, 결품 → 반품]").containsExactly(paid[0] - paid[1], paid[0] - paid[1]);
    }

    @Test
    @DisplayName("배송비를 내지 않은 주문의 불량 반품과 결품 (STB-141): 어느 차례든 상품 값만 돌려준다")
    void mixedWithoutFee() {
        long[] paid = new long[2];
        long[] sum = bothOrders(false, "DEFECTIVE", paid);
        assertThat(paid[1]).isZero();
        assertThat(sum).as("[반품 → 결품, 결품 → 반품]").containsExactly(paid[0], paid[0]);
    }

    @Test
    @DisplayName("섞인 주문의 배송비는 한 번만 (STB-141): 같은 결품 통지가 다시 와도, 반품과 결품이 동시에 들어와도 환불 합계는 낸 돈과 같다")
    void mixedFeeOnce() throws Exception {
        Mixed again = mixed(true);
        deliverA(again);
        returnA(again, "DEFECTIVE");
        String n = notice();
        assertThat(shortB(again, n).done()).isTrue();
        long once = refunded(again);
        assertThatThrownBy(() -> shortB(again, n)).as("출고 요청이 이미 끝나 거절").isInstanceOf(BusinessException.class);
        assertThat(refunded(again)).as("같은 통지를 다시 보냄").isEqualTo(once);

        Mixed race = mixed(true);
        deliverA(race);
        requestReturn(race.a(), 1, "DEFECTIVE");
        long ver = l(item(race.a().orderItemId()).get("ROW_VER"));
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<?> back = ex.submit(() -> { go.await(); return asWorker(() -> returns.confirm(race.a().orderItemId(), 1L,
                    new ReturnRequest(1, 0, 1, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), null, ver))); });
            Future<?> shortage = ex.submit(() -> { go.await(); return shortB(race, notice()); });
            go.countDown();
            back.get(60, TimeUnit.SECONDS);
            shortage.get(60, TimeUnit.SECONDS);
        } finally {
            ex.shutdownNow();
        }
        assertThat(refunded(race)).as("반품과 결품이 동시에").isEqualTo(race.a().amount());
        assertThat(once).as("반품 뒤 결품").isEqualTo(again.a().amount());
    }

    @Test
    @DisplayName("부분 결품 (STB-141): 3벌 중 1벌이 결품이고 2벌이 불량 반품이면 어느 때 결품이든 낸 돈을 모두, 1벌만 반품하거나 변심이 섞이면 배송비 없이 돌려준다")
    void partialShortageThenReturns() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
        LocalDate day = LocalDate.of(2026, 12, 7);
        for (boolean shortFirst : new boolean[]{true, false}) {
            Paid p = threeWithOneShort(shortFirst);
            long fee = p.amount() - itemPaymentAmt(p.orderItemId());
            assertThat(fee).isPositive();
            requestReturn(p, 1, "DEFECTIVE");
            giveBack(p, 1, 0, 1, at, day);
            assertThat(refunded(p)).as("한 벌이 남아 있으면 배송비는 아직").isLessThan(p.amount() - fee);
            requestReturn(p, 1, "WRONG_DELIVERY");
            assertThat(giveBack(p, 1, 1, 0, at, day).deliveryFeeRefundedAmt()).isEqualTo(fee);
            assertThat(refunded(p)).as("결품이 먼저 " + shortFirst).isEqualTo(p.amount());
        }
        Paid q = threeWithOneShort(true);
        long fee = q.amount() - itemPaymentAmt(q.orderItemId());
        requestReturn(q, 1, "SIMPLE_CHANGE_OF_MIND");
        giveBack(q, 1, 1, 0, at, day);
        requestReturn(q, 1, "DEFECTIVE");
        assertThat(giveBack(q, 1, 0, 1, at, day).deliveryFeeRefundedAmt()).isZero();
        assertThat(refunded(q)).isEqualTo(q.amount() - fee);
    }

    /** 배송비를 낸 3벌 주문에서 1벌 결품, 2벌은 12-07 10:00 배송 완료. shortFirst = 출고 전에 결품, 아니면 2벌이 나간 뒤 */
    private Paid threeWithOneShort(boolean shortFirst) {
        clock.set(NOW);
        chargeDeliveryFee = true;
        Paid p;
        try { p = paid(MEMBER, 3, "201동 " + key().substring(0, 8)); } finally { chargeDeliveryFee = false; }
        if (shortFirst) assertThat(asWorker(() -> work.reportPickShortage(p.requestItemId(), 1, notice())).done()).isTrue();
        long w = ship(p, 2, NOW);
        if (!shortFirst) assertThat(asWorker(() -> work.reportPickShortage(p.requestItemId(), 1, notice())).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
        assertThat(item(p.orderItemId())).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED").containsEntry("CANCELED_QTY", 1);
        return p;
    }

    @Test
    @DisplayName("창고 이동 검수 부족과 못 받은 수량의 환불도 같은 판단 (STB-141): 불량 반품과 섞이면 어느 차례든 배송비까지, 변심 반품과 섞이면 배송비 없이")
    void otherSellerFaultPathsSameRule(@Autowired com.shop.delivery.service.TransferDeliverySupport transfers, @Autowired com.shop.delivery.service.WaybillShortageService shortages) {
        var tx = new org.springframework.transaction.support.TransactionTemplate(txm);
        for (String reason : List.of("DEFECTIVE", "SIMPLE_CHANGE_OF_MIND")) {
            for (boolean returnFirst : new boolean[]{true, false}) {
                Mixed m = mixed(true);
                long expected = m.a().amount() - ("DEFECTIVE".equals(reason) ? 0 : m.fee());
                long b = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, m.bItem());
                Runnable inspection = () -> asWorker(() -> { tx.executeWithoutResult(s -> transfers.inspectionShortage(b, 1, "INSPECT_SHORT:900:", LocalDateTime.now(clock))); return null; });
                if (!returnFirst) inspection.run();
                deliverA(m);
                returnA(m, reason);
                if (returnFirst) inspection.run();
                assertThat(refunded(m)).as("검수 부족, " + reason + ", 반품 먼저 " + returnFirst).isEqualTo(expected);

                Mixed n = mixed(true);
                expected = n.a().amount() - ("DEFECTIVE".equals(reason) ? 0 : n.fee());
                long w = shipBoth(n);
                Runnable missing = () -> {
                    var q = asWorker(() -> shortages.quoteMissingRefund(w, n.bItem(), 1));
                    asWorker(() -> shortages.refundMissing(w, new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(n.bItem(), 1, q.rowVer(), q.refundAmt(), "문의 전화", null), x -> {}));
                };
                asWorker(() -> shortages.confirm(w, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(n.bItem(), 1, "COURIER_PARTIAL_LOSS", 0, null)), "고객 전화"));
                if (!returnFirst) missing.run();
                returnA(n, reason);
                if (returnFirst) missing.run();
                assertThat(refunded(n)).as("못 받음, " + reason + ", 반품 먼저 " + returnFirst).isEqualTo(expected);
            }
        }
    }

    /** 두 상품을 한 박스로 보내 12-07 10:00 배송 완료 */
    private long shipBoth(Mixed m) {
        clock.set(NOW);
        assertThat(asWorker(() -> work.release(m.a().requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(m.a().requestId())));
        long w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(m.a().requestItemId(), 1), new PackLine(m.bItem(), 1)), "MEDIUM")).waybillId();
        asWorker(() -> { work.verifyPack(w, "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
        return w;
    }

    @Test
    @DisplayName("배송비까지 돌려준 주문 (STB-141): 그 뒤의 반품 확인, 새 결품 통지는 거절되고 환불 합계와 결제사 취소가 늘지 않는다")
    void nothingAfterFeeRefunded() {
        for (boolean returnFirst : new boolean[]{true, false}) {
            Mixed m = mixed(true);
            if (!returnFirst) shortB(m, notice());
            deliverA(m);
            returnA(m, "DEFECTIVE");
            if (returnFirst) shortB(m, notice());
            assertThat(refunded(m)).isEqualTo(m.a().amount());
            int requests = refunds(m.a().orderId()).size();
            assertThatThrownBy(() -> shortB(m, notice())).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> giveBack(m.a(), 1, 0, 1, LocalDateTime.of(2026, 12, 7, 11, 30), LocalDate.of(2026, 12, 7))).isInstanceOf(BusinessException.class);
            assertThat(refunds(m.a().orderId())).hasSize(requests);
            assertThat(jdbc.queryForMap("SELECT PG_CANCELED_AMT, REFUNDABLE_AMT, REFUND_PENDING_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", m.a().paymentId()))
                    .satisfies(x -> assertThat(List.of(l(x.get("PG_CANCELED_AMT")), l(x.get("REFUNDABLE_AMT")), l(x.get("REFUND_PENDING_AMT")))).containsExactly(m.a().amount(), 0L, 0L));
        }
    }

    @Test
    @DisplayName("결제사 취소가 한 번 실패한 뒤 다시 보냄 (STB-141): 배송비가 든 마지막 환불은 같은 취소번호로 한 번만 끝나고 합계는 낸 돈과 같다")
    void feeRefundRetriedOnce(@Autowired com.shop.payment.pg.FakePgClient pg, @Autowired com.shop.payment.service.RefundProcessor processor) {
        Mixed m = mixed(true);
        deliverA(m);
        returnA(m, "DEFECTIVE");
        String cno = jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", String.class, m.a().paymentId()) + "-C002";
        pg.prepareCancel(cno, r -> {
            if (r.call() == 1) throw new com.shop.payment.pg.PgDeclinedException("PROVIDER_ERROR", "잠시 뒤 다시 시도");
            return com.shop.payment.pg.FakePgClient.doneCancel(r, java.time.OffsetDateTime.now());
        });
        assertThat(shortB(m, notice()).done()).isTrue();
        assertThat(refunded(m)).isEqualTo(m.a().amount());
        assertThat(jdbc.queryForObject("SELECT PAYMENT_REFUND_PROCESS_STATUS_CD FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", String.class, cno)).isEqualTo("FAILED");
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT = ? WHERE CANCEL_NO = ?", LocalDateTime.now(clock).minusSeconds(1), cno);
        long id = jdbc.queryForObject("SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", Long.class, cno);
        assertThat(processor.retryCancel(id)).isEqualTo(com.shop.payment.service.RefundProcessor.Result.COMPLETED);
        processor.retryCancel(id);
        assertThat(pg.cancelCalls(cno)).isEqualTo(2);
        assertThat(refunded(m)).isEqualTo(m.a().amount());
        assertThat(jdbc.queryForObject("SELECT PG_CANCELED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Long.class, m.a().paymentId())).isEqualTo(m.a().amount());
    }

    // ---------------------------------------------------------------- 면제 배송비와 결품이 섞인 주문 (배송비-2 B)

    /** 무료배송 기준을 딱 채워 배송비를 면제받은 주문. 상품마다 한 줄이고 SKU 순이다 */
    private List<Paid> waivedOrder(OrderCreateRequest.Line... lines) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "301동 " + key().substring(0, 8), "DOOR", null, null, null, null);
        long amount;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", List.of(lines), 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_CHANGED);
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", List.of(lines), amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);
        assertThat(makeFreeThreshold(orderId)).isEqualTo(3000);
        long payId = jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", Long.class, orderId);
        return jdbc.queryForList("SELECT i.ORDER_ITEM_ID, i.ORDER_ITEM_NO, ri.SHIPMENT_REQUEST_ID, ri.SHIPMENT_REQUEST_ITEM_ID FROM ORD_ORDER_ITEM i"
                + " JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ? ORDER BY i.SKU_ID", orderId).stream()
                .map(x -> new Paid(orderId, orderNo, l(x.get("ORDER_ITEM_ID")), (String) x.get("ORDER_ITEM_NO"), l(x.get("SHIPMENT_REQUEST_ID")), l(x.get("SHIPMENT_REQUEST_ITEM_ID")), payId, amount)).toList();
    }

    private static OrderCreateRequest.Line line(long sku, int qty) { return new OrderCreateRequest.Line(sku, qty); }

    private WarehouseWorkService.ShortageResult shortOf(Paid p, int qty) { return asWorker(() -> work.reportPickShortage(p.requestItemId(), qty, notice())); }

    /** 고른 상품을 한 벌씩 한 박스로 보내 12-07 10:00 배송 완료. first = 이 주문의 첫 출고 */
    private void deliverOnes(boolean first, Paid... ps) {
        clock.set(NOW);
        if (first) assertThat(asWorker(() -> work.release(ps[0].requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(ps[0].requestId())));
        long w = asWorker(() -> work.issueWaybill(s.shipmentId, java.util.Arrays.stream(ps).map(p -> new PackLine(p.requestItemId(), 1)).toList(), "MEDIUM")).waybillId();
        asWorker(() -> { work.verifyPack(w, "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
    }

    private ReturnResult changeOfMind(Paid p) {
        requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND");
        return giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
    }

    private void explained(Paid p) {
        assertThat(breakdown.ofOrder(p.orderId())).isNotEmpty().allSatisfy(x -> assertThat(x.consistent()).as(x.toString()).isTrue());
        assertThat(breakdown.violations()).isEmpty();
    }

    @Test
    @DisplayName("면제 배송비와 결품 (배송비-2 B): 결품이 먼저면 변심 반품에서 빼지 않고, 반품에서 먼저 뺐으면 결품이 확정될 때 돌려준다. 두 차례의 합계가 낸 돈과 같다. 상품이 남아도 같다")
    void waivedFeeWithShortageSameEitherOrder() {
        for (boolean keepOne : new boolean[]{false, true}) {
            OrderCreateRequest.Line[] lines = keepOne ? new OrderCreateRequest.Line[]{line(1, 1), line(2, 1), line(3, 1)} : new OrderCreateRequest.Line[]{line(1, 1), line(2, 1)};
            List<Paid> f = waivedOrder(lines);
            long kept = keepOne ? itemPaymentAmt(f.get(2).orderItemId()) : 0;
            if (keepOne) deliverOnes(true, f.get(0), f.get(2)); else deliverOnes(true, f.get(0));
            assertThat(changeOfMind(f.get(0)).waivedDeliveryFeeDeductedAmt()).as("결품이 생기기 전에는 지금까지처럼 뺀다").isEqualTo(3000);
            explained(f.get(0));
            shortOf(f.get(1), 1);
            assertThat(refunded(f.get(0))).as("반품 먼저, 남는 상품 " + keepOne).isEqualTo(f.get(0).amount() - kept);
            assertThat(breakdown.ofOrder(f.get(0).orderId())).singleElement()
                    .extracting("waivedDeliveryFeeDeductedAmt", "waivedDeliveryFeeReturnedAmt", "deliveryFeeRefundedAmt").containsExactly(3000L, 3000L, 0L);
            explained(f.get(0));

            List<Paid> g = waivedOrder(lines);
            shortOf(g.get(1), 1);
            if (keepOne) deliverOnes(true, g.get(0), g.get(2)); else deliverOnes(true, g.get(0));
            assertThat(changeOfMind(g.get(0)).waivedDeliveryFeeDeductedAmt()).isZero();
            assertThat(refunded(g.get(0))).as("결품 먼저, 남는 상품 " + keepOne).isEqualTo(g.get(0).amount() - kept);
            explained(g.get(0));
        }
    }

    @Test
    @DisplayName("면제 배송비, 일부만 결품 (배송비-2 B): 한 상품 3벌이 한 벌씩 두 번 결품이고 남은 한 벌을 반품해도 3,000원은 한 번만 돌아가고, 그 금액이 상품 값에서 빠지지 않는다")
    void waivedFeeReturnedOnceWithPartialShortages() {
        List<Paid> o = waivedOrder(line(1, 1), line(2, 3));
        Paid a = o.get(0), b = o.get(1);
        long bPay = itemPaymentAmt(b.orderItemId()), one = Math.floorDiv(bPay, 3L);
        deliverOnes(true, a);
        changeOfMind(a);
        long afterReturn = refunded(a);
        assertThat(afterReturn).isEqualTo(itemPaymentAmt(a.orderItemId()) - 3000);
        shortOf(b, 1);
        assertThat(refunded(a)).as("첫 결품: 한 벌 값 + 뺐던 3,000원").isEqualTo(afterReturn + one + 3000);
        shortOf(b, 1);
        assertThat(refunded(a)).as("두 번째 결품: 한 벌 값만").isEqualTo(afterReturn + 2 * one + 3000);
        explained(a);
        deliverOnes(false, b);
        ReturnResult last = changeOfMind(b);
        assertThat(last.waivedDeliveryFeeDeductedAmt()).isZero();
        assertThat(last.deliveryFeeRefundedAmt()).isZero();
        assertThat(last.refundAmt()).as("끝수까지 남은 상품 값").isEqualTo(bPay - 2 * one);
        assertThat(refunded(a)).isEqualTo(a.amount());
        explained(a);
    }

    @Test
    @DisplayName("면제 배송비의 동시 처리와 재시도 (배송비-2 B): 변심 반품과 결품이 동시에 와도, 결제사 취소가 실패해 다시 보내도 합계는 낸 돈과 같고 같은 통지는 돈을 더 내보내지 않는다")
    void waivedFeeConcurrentAndRetry(@Autowired com.shop.payment.pg.FakePgClient pg, @Autowired com.shop.payment.service.RefundProcessor processor) throws Exception {
        for (int round = 0; round < 3; round++) {
            List<Paid> o = waivedOrder(line(1, 1), line(2, 1));
            deliverOnes(true, o.get(0));
            requestReturn(o.get(0), 1, "SIMPLE_CHANGE_OF_MIND");
            long ver = l(item(o.get(0).orderItemId()).get("ROW_VER"));
            ExecutorService ex = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            try {
                Future<?> back = ex.submit(() -> { go.await(); return asWorker(() -> returns.confirm(o.get(0).orderItemId(), 1L,
                        new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), null, ver))); });
                Future<?> shortage = ex.submit(() -> { go.await(); return shortOf(o.get(1), 1); });
                go.countDown();
                back.get(60, TimeUnit.SECONDS);
                shortage.get(60, TimeUnit.SECONDS);
            } finally {
                ex.shutdownNow();
            }
            assertThat(refunded(o.get(0))).isEqualTo(o.get(0).amount());
            explained(o.get(0));
        }

        List<Paid> o = waivedOrder(line(1, 1), line(2, 2));
        Paid a = o.get(0), b = o.get(1);
        deliverOnes(true, a);
        changeOfMind(a);
        String cno = jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", String.class, a.paymentId()) + "-C002";
        pg.prepareCancel(cno, r -> {
            if (r.call() == 1) throw new com.shop.payment.pg.PgDeclinedException("PROVIDER_ERROR", "잠시 뒤 다시 시도");
            return com.shop.payment.pg.FakePgClient.doneCancel(r, java.time.OffsetDateTime.now());
        });
        String n = notice();
        assertThat(asWorker(() -> work.reportPickShortage(b.requestItemId(), 1, n)).done()).isTrue();
        long once = refunded(a);
        assertThat(asWorker(() -> work.reportPickShortage(b.requestItemId(), 1, n))).extracting("done", "blockedReasonCd").containsExactly(false, "ALREADY_PROCESSED");
        assertThat(refunded(a)).isEqualTo(once);
        long id = jdbc.queryForObject("SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", Long.class, cno);
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT = ? WHERE CANCEL_NO = ?", LocalDateTime.now(clock).minusSeconds(1), cno);
        assertThat(processor.retryCancel(id)).isEqualTo(com.shop.payment.service.RefundProcessor.Result.COMPLETED);
        assertThat(pg.cancelCalls(cno)).isEqualTo(2);
        shortOf(b, 1);
        assertThat(refunded(a)).isEqualTo(a.amount());
        assertThat(jdbc.queryForObject("SELECT PG_CANCELED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Long.class, a.paymentId())).isEqualTo(a.amount());
    }

    @Test
    @DisplayName("면제 배송비 검증 (배송비-2 B): 결품이 섞였는데 돌려주지 않았거나, 뺀 적 없이 돌려줬거나, 두 번 돌려준 주문을 잡는다")
    void waivedFeeCheckFindsWrongReturns() {
        List<Paid> f = waivedOrder(line(1, 1), line(2, 1));
        deliverOnes(true, f.get(0));
        changeOfMind(f.get(0));
        shortOf(f.get(1), 1);
        explained(f.get(0));
        String oos = "UPDATE PAY_REFUND_REQUEST SET REFUND_TOTAL_AMT = REFUND_TOTAL_AMT + ?, PAYMENT_REFUND_AMT = PAYMENT_REFUND_AMT + ?, PAYMENT_REFUND_COMPLETED_AMT = PAYMENT_REFUND_COMPLETED_AMT + ? WHERE ORDER_ID = ? AND REFUND_REQUEST_KEY_VAL LIKE 'OOS:%'";
        for (int delta : new int[]{-3000, 3000}) {
            jdbc.update(oos, delta, delta, delta, f.get(0).orderId());
            assertThat(breakdown.violations()).as("반품 먼저 " + delta).hasSize(1);
            jdbc.update(oos, -delta, -delta, -delta, f.get(0).orderId());
        }
        explained(f.get(0));
        List<Paid> g = waivedOrder(line(1, 1), line(2, 1));
        shortOf(g.get(1), 1);
        deliverOnes(true, g.get(0));
        changeOfMind(g.get(0));
        explained(g.get(0));
        jdbc.update(oos, 3000, 3000, 3000, g.get(0).orderId());
        assertThat(breakdown.violations()).as("뺀 적 없이 돌려줌").hasSize(1);
    }

    // ---------------------------------------------------------------- 면제 배송비와 판매자 잘못 (배송비-3 A)

    private ReturnResult defective(Paid p) {
        requestReturn(p, 1, "DEFECTIVE");
        return giveBack(p, 1, 0, 1, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
    }

    /** 배송 완료된 상자에서 한 벌을 못 받은 것으로 확정하고 다시 보내지 않고 환불 */
    private void missingRefund(com.shop.delivery.service.WaybillShortageService shortages, Paid p) {
        long w = jdbc.queryForObject("SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, p.requestItemId());
        asWorker(() -> shortages.confirm(w, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(p.requestItemId(), 1, "COURIER_PARTIAL_LOSS", 0, null)), "고객 전화"));
        var q = asWorker(() -> shortages.quoteMissingRefund(w, p.requestItemId(), 1));
        asWorker(() -> shortages.refundMissing(w, new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(p.requestItemId(), 1, q.rowVer(), q.refundAmt(), "문의 전화", null), x -> {}));
    }

    /** 한 시험에서 여러 주문을 만들어도 재판매 의심(7일 10벌)과 재고 부족에 걸리지 않게 한다. 재고는 restore가 되돌린다 */
    private void roomForManyOrders() {
        jdbc.update("UPDATE ORD_ORDER SET PAYMENT_COMPLETED_AT = PAYMENT_COMPLETED_AT - INTERVAL 20 DAY WHERE ORDER_ID > ? AND PAYMENT_COMPLETED_AT > ?", maxOrderId, NOW.minusDays(10));
        jdbc.update("UPDATE INV_STOCK s JOIN SCM_WAREHOUSE w ON w.WAREHOUSE_ID = s.WAREHOUSE_ID SET s.NORMAL_QTY = 60, s.SOLD_OUT_AT = NULL WHERE s.SKU_ID IN (1, 2, 3) AND w.WAREHOUSE_ROLE_CD = 'FULFILLMENT'");
    }

    private static List<List<String>> permutations(List<String> xs) {
        if (xs.isEmpty()) return List.of(List.of());
        List<List<String>> out = new java.util.ArrayList<>();
        for (String x : xs) {
            List<String> rest = new java.util.ArrayList<>(xs);
            rest.remove(x);
            for (List<String> p : permutations(rest)) { List<String> q = new java.util.ArrayList<>(List.of(x)); q.addAll(p); out.add(q); }
        }
        return out;
    }

    @Test
    @DisplayName("면제 배송비와 세 가지 판매자 잘못 (배송비-3 A): 변심 반품, 결품, 못 받음, 불량 반품이 한 주문에 섞이면 가능한 모든 차례에서 낸 돈을 모두 돌려주고, 뺀 배송비는 처음 확정된 잘못에서 한 번만 돌아간다")
    void waivedFeeAllSellerFaultsAnyOrder(@Autowired com.shop.delivery.service.WaybillShortageService shortages) {
        int tried = 0;
        for (List<String> seq : permutations(List.of("변심", "결품", "못받음", "불량"))) {
            if (seq.indexOf("불량") < seq.indexOf("결품")) continue;   // 한 벌이 아직 안 나간 상품은 배송 완료가 아니라 반품을 받지 않는다
            roomForManyOrders();
            List<Paid> o = waivedOrder(line(1, 1), line(2, 2), line(3, 1));
            Paid a = o.get(0), b = o.get(1), c = o.get(2);
            deliverOnes(true, a, b, c);
            boolean fault = false, deducted = false;
            long product = 0;
            for (String e : seq) {
                switch (e) {
                    case "변심" -> { deducted = changeOfMind(a).waivedDeliveryFeeDeductedAmt() == 3000; assertThat(deducted).as(seq + " 앞에 잘못이 있으면 빼지 않음").isEqualTo(!fault); product += itemPaymentAmt(a.orderItemId()); }
                    case "결품" -> { shortOf(b, 1); product += Math.floorDiv(itemPaymentAmt(b.orderItemId()), 2L); fault = true; }
                    case "못받음" -> { missingRefund(shortages, c); product += itemPaymentAmt(c.orderItemId()); fault = true; }
                    default -> { defective(b); product += itemPaymentAmt(b.orderItemId()) - Math.floorDiv(itemPaymentAmt(b.orderItemId()), 2L); fault = true; }
                }
                assertThat(refunded(a)).as(seq + " " + e + "까지").isEqualTo(product - (deducted && !fault ? 3000 : 0));
                if (!"결품".equals(seq.getFirst()) || !e.equals(seq.getFirst())) assertThat(breakdown.ofOrder(a.orderId())).as(seq + " " + e).allMatch(com.shop.order.service.ReturnRefundBreakdown.Line::consistent);
            }
            assertThat(refunded(a)).isEqualTo(a.amount());
            explained(a);
            tried++;
        }
        assertThat(tried).isEqualTo(12);
    }

    @Test
    @DisplayName("한 상품 두 벌의 변심과 불량 (배송비-3 A): 어느 차례든 상품 값을 모두 돌려주고, 두 벌이 한 번에 와도 같다. 끝수가 있어도 맞다")
    void waivedFeeSameItemMixed() {
        for (int k = 0; k < 3; k++) {
            roomForManyOrders();
            List<Paid> o = waivedOrder(line(1, 1), line(2, 2));   // 코트 M 한 벌은 고객이 가진다
            Paid b = o.get(1);
            clock.set(NOW);
            assertThat(asWorker(() -> work.release(b.requestId())).done()).isTrue();
            ShipmentRow s = asWorker(() -> work.createShipment(List.of(b.requestId())));
            long w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(o.get(0).requestItemId(), 1), new PackLine(b.requestItemId(), 2)), "MEDIUM")).waybillId();
            asWorker(() -> { work.verifyPack(w, "BARCODE_SCAN"); return null; });
            assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
            clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
            asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
            if (k == 0) {
                assertThat(changeOfMind(b).waivedDeliveryFeeDeductedAmt()).isEqualTo(3000);
                assertThat(defective(b).deliveryFeeRefundedAmt()).isEqualTo(3000);
            } else if (k == 1) {
                defective(b);
                assertThat(changeOfMind(b).waivedDeliveryFeeDeductedAmt()).isZero();
            } else {
                requestReturn(b, 1, "SIMPLE_CHANGE_OF_MIND");
                requestReturn(b, 1, "DEFECTIVE");
                giveBack(b, 2, 1, 1, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
            }
            assertThat(refunded(b)).isEqualTo(itemPaymentAmt(b.orderItemId()));
            explained(b);
        }
    }

    @Test
    @DisplayName("확정되지 않은 판매자 잘못 (배송비-3 A): 불량 반품을 신청만 했거나, 고객이 철회했거나, 오지 않아 닫힌 신청은 뺀 배송비를 돌려주지 않는다")
    void waivedFeeUnconfirmedFault() {
        roomForManyOrders();
        List<Paid> o = waivedOrder(line(1, 1), line(2, 1), line(3, 1));
        deliverOnes(true, o.get(0), o.get(1), o.get(2));
        String asked = requestReturn(o.get(1), 1, "DEFECTIVE");
        assertThat(changeOfMind(o.get(0)).waivedDeliveryFeeDeductedAmt()).as("신청만 한 불량은 아직 잘못으로 세지 않는다").isEqualTo(3000);
        long after = refunded(o.get(0));
        explained(o.get(0));
        ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, o.get(1).orderNo(), asked));
        assertThat(refunded(o.get(0))).as("철회").isEqualTo(after);
        String closed = requestReturn(o.get(1), 1, "WRONG_DELIVERY");
        jdbc.update("UPDATE CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID SET ci.REJECTED_QTY = ci.REQUESTED_QTY, ci.CONFIRMED_REASON_CD = ci.CUSTOMER_REASON_CD, ci.ITEM_RESULT_CD = 'REJECTED' WHERE c.CLAIM_NO = ?", closed);
        assertThat(changeOfMind(o.get(2)).deliveryFeeRefundedAmt()).as("닫힌 신청").isZero();
        assertThat(refunded(o.get(0))).isEqualTo(after + itemPaymentAmt(o.get(2).orderItemId()));
        explained(o.get(0));
    }

    @Test
    @DisplayName("동시성 (배송비-3 A): 변심 반품과 불량 반품, 변심 반품과 못 받은 수량의 환불이 동시에 와도 합계는 낸 돈과 같다")
    void waivedFeeSellerFaultConcurrent(@Autowired com.shop.delivery.service.WaybillShortageService shortages) throws Exception {
        for (int round = 0; round < 6; round++) {
            boolean missing = round % 2 == 1;
            roomForManyOrders();
            List<Paid> o = waivedOrder(line(1, 1), line(2, 1));
            Paid a = o.get(0), b = o.get(1);
            deliverOnes(true, a, b);
            requestReturn(a, 1, "SIMPLE_CHANGE_OF_MIND");
            if (!missing) requestReturn(b, 1, "DEFECTIVE");
            LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
            long va = l(item(a.orderItemId()).get("ROW_VER")), vb = l(item(b.orderItemId()).get("ROW_VER"));
            ExecutorService ex = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            try {
                Future<?> change = ex.submit(() -> { go.await(); return asWorker(() -> returns.confirm(a.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", at, at.toLocalDate(), null, va))); });
                Future<?> fault = ex.submit(() -> { go.await();
                    if (!missing) return asWorker(() -> returns.confirm(b.orderItemId(), 1L, new ReturnRequest(1, 0, 1, "PHONE", at, at.toLocalDate(), null, vb)));
                    for (int tries = 0; ; tries++) {   // 미리 본 금액이 그 사이 바뀌면 다시 보고 저장한다
                        try { missingOnce(shortages, b); return null; } catch (BusinessException e) { if (e.code() != ErrorCode.REFUND_AMOUNT_CHANGED || tries > 5) throw e; }
                    }
                });
                go.countDown();
                change.get(60, TimeUnit.SECONDS);
                fault.get(60, TimeUnit.SECONDS);
            } finally {
                ex.shutdownNow();
            }
            assertThat(refunded(a)).as("못 받음 " + missing).isEqualTo(a.amount());
            explained(a);
        }
    }

    /** 이미 확정했으면 확정은 건너뛰고 환불만 다시 */
    private void missingOnce(com.shop.delivery.service.WaybillShortageService shortages, Paid p) {
        Integer confirmed = jdbc.queryForObject("SELECT CONFIRMED_SHORTAGE_QTY FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Integer.class, p.requestItemId());
        if (confirmed == 0) { missingRefund(shortages, p); return; }
        long w = jdbc.queryForObject("SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, p.requestItemId());
        var q = asWorker(() -> shortages.quoteMissingRefund(w, p.requestItemId(), 1));
        asWorker(() -> shortages.refundMissing(w, new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(p.requestItemId(), 1, q.rowVer(), q.refundAmt(), "문의 전화", null), x -> {}));
    }

    // ---------------------------------------------------------------- 재발송과 면제 배송비 (배송비-4 A)

    private long waybillOf(long requestItemId) { return jdbc.queryForObject("SELECT SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", Long.class, requestItemId); }

    private void missing(com.shop.delivery.service.WaybillShortageService shortages, long requestItemId, int qty, String cause) {
        asWorker(() -> shortages.confirm(waybillOf(requestItemId), List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(requestItemId, qty, cause, 0, null)), "고객 전화"));
    }

    /** 못 받은 수량을 고객 요청으로 환불 */
    private void refundMissing(com.shop.delivery.service.WaybillShortageService shortages, long requestItemId, int qty) {
        var q = asWorker(() -> shortages.quoteMissingRefund(waybillOf(requestItemId), requestItemId, qty));
        var asked = new com.shop.delivery.service.WaybillShortageService.CustomerRequest("PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), "더 기다리지 않음");
        asWorker(() -> shortages.refundMissing(waybillOf(requestItemId), new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(requestItemId, qty, q.rowVer(), q.refundAmt(), "문의 전화", asked), x -> {}));
    }

    @Test
    @DisplayName("재발송과 면제 배송비 (배송비-4 A): 두 벌을 못 받아 재발송한다. 받은 것이 확인되면 변심 반품은 보통대로 배송비를 빼고, 재발송이 품절로 끝나 환불하거나, 한 벌만 받거나, 재발송 없이 환불하면 빼지 않는다. 변심이 확정 전, 재발송 중, 끝난 뒤 언제 와도 마지막 합계가 같다")
    void waivedFeeAndReship(@Autowired com.shop.delivery.service.WaybillShortageService shortages) {
        for (String outcome : List.of("모두 받음", "재발송 품절", "한 벌만 받음", "재발송 없이 환불"))
            for (String when : List.of("확정 전", "재발송 중", "끝난 뒤")) {
                String c = outcome + ", 변심은 " + when;
                roomForManyOrders();
                List<Paid> o = waivedOrder(line(1, 1), line(2, 2));
                Paid a = o.get(0), b = o.get(1);
                clock.set(NOW);
                assertThat(asWorker(() -> work.release(a.requestId())).done()).isTrue();
                ShipmentRow s = asWorker(() -> work.createShipment(List.of(a.requestId())));
                long w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(a.requestItemId(), 1), new PackLine(b.requestItemId(), 2)), "MEDIUM")).waybillId();
                asWorker(() -> { work.verifyPack(w, "BARCODE_SCAN"); return null; });
                assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
                clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
                asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
                long pa = itemPaymentAmt(a.orderItemId()), pb = itemPaymentAmt(b.orderItemId());

                if (when.equals("확정 전")) assertThat(changeOfMind(a).waivedDeliveryFeeDeductedAmt()).as(c).isEqualTo(3000);
                missing(shortages, b.requestItemId(), 2, "WAREHOUSE_OMISSION");
                boolean reships = !outcome.equals("재발송 없이 환불");
                var rs = reships ? asWorker(() -> shortages.requestMissingReship(w, List.of(new com.shop.delivery.service.WaybillShortageService.ReshipInput(b.requestItemId(), 2)))) : null;
                if (when.equals("재발송 중")) assertThat(changeOfMind(a).waivedDeliveryFeeDeductedAmt()).as(c + ": 아직 판매자 잘못으로 끝나지 않음").isEqualTo(3000);
                if (!when.equals("끝난 뒤")) {
                    assertThat(refunded(a)).as(c).isEqualTo(pa - 3000);
                    explained(a);
                }

                long back = 0;   // 못 받아 돌려주는 상품 값
                if (!reships) { refundMissing(shortages, b.requestItemId(), 2); back = pb; }
                else {
                    long item = rs.shipmentRequestItemIds().getFirst(), req = rs.shipmentRequestId();
                    if (outcome.equals("재발송 품절")) {
                        assertThat(asWorker(() -> work.reportPickShortage(item, 2, notice())).done()).isTrue();
                        assertThat(refunded(a)).as(c + ": 재발송이 닫힌 것만으로는 돌려주지 않음").isEqualTo(when.equals("끝난 뒤") ? 0 : pa - 3000);
                        refundMissing(shortages, b.requestItemId(), 2);
                        back = pb;
                    } else {
                        clock.set(LocalDateTime.of(2026, 12, 8, 9, 0));
                        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
                        ShipmentRow rsh = asWorker(() -> work.createShipment(List.of(req)));
                        long rw = asWorker(() -> work.issueWaybill(rsh.shipmentId, List.of(new PackLine(item, 2)), "SMALL")).waybillId();
                        asWorker(() -> { work.verifyPack(rw, "BARCODE_SCAN"); return null; });
                        assertThat(asWorker(() -> work.dispatch(rsh.shipmentId)).done()).isTrue();
                        clock.set(LocalDateTime.of(2026, 12, 9, 12, 0));
                        asWorker(() -> completion.markDelivered(rw, LocalDateTime.of(2026, 12, 9, 10, 0), "택배사 조회 화면 문 앞 배달"));
                        if (outcome.equals("한 벌만 받음")) {
                            missing(shortages, item, 1, "COURIER_PARTIAL_LOSS");
                            refundMissing(shortages, item, 1);
                            back = Math.floorDiv(pb, 2L);
                        }
                    }
                }
                long fee = back == 0 ? 3000 : 0;
                if (when.equals("끝난 뒤")) assertThat(changeOfMind(a).waivedDeliveryFeeDeductedAmt()).as(c).isEqualTo(fee);
                assertThat(refunded(a)).as(c).isEqualTo(pa + back - fee);
                explained(a);
            }
    }

    @Test
    @DisplayName("관리자가 대신 접수한 판매자 잘못 반품은 배송 완료 뒤 3개월까지, 단순 변심과 고객 화면은 7일 그대로 (결정 대기 35번 A)")
    void sellerFaultWithinThreeMonths() {
        Paid p = deliveredTwo();   // 12-07 배송 완료
        LocalDateTime last = LocalDateTime.of(2027, 3, 7, 23, 0);
        clock.set(last);
        code(() -> proxyReturn(p, 1, "SIMPLE_CHANGE_OF_MIND", last), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
        code(() -> requestReturn(p, 1, "DEFECTIVE"), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
        code(() -> giveBack(p, 1, 0, 1, last, last.toLocalDate()), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);   // 신청 없이 도착 확인만 하면 단순 변심으로 본다
        String no = proxyReturn(p, 1, "DEFECTIVE", last);
        assertThat(jdbc.queryForObject("SELECT ci.REQUEST_DEADLINE_AT FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE c.CLAIM_NO = ?",
                LocalDateTime.class, no)).isEqualTo(LocalDateTime.of(2027, 3, 8, 0, 0));
        code(() -> giveBack(p, 2, 1, 1, last, last.toLocalDate()), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);   // 한 벌은 신청이 없음
        assertThat(giveBack(p, 1, 0, 1, last, last.toLocalDate()).returnedQty()).isEqualTo(1);
        assertThat(claim(no)).containsEntry("CLAIM_STATUS_CD", "COMPLETED").containsEntry("FAULT_PARTY_CD", "SELLER");
        LocalDateTime late = LocalDateTime.of(2027, 3, 8, 0, 0);
        clock.set(late);
        code(() -> proxyReturn(p, 1, "DEFECTIVE", late), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
    }

    @Test
    @DisplayName("반품 확인 미리 보기 (IM-980): 저장할 때와 금액이 같고 아무것도 바꾸지 않는다. 화면에서 본 금액과 다르면 거절하고 재고·환불·주문 상품이 그대로다")
    void previewMatchesConfirm() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
        LocalDate day = LocalDate.of(2026, 12, 7);
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId()), pay = itemPaymentAmt(p.orderItemId());
        Map<String, Object> before = item(p.orderItemId());
        long ver = l(before.get("ROW_VER"));
        var v = asWorker(() -> returns.preview(p.orderItemId(), new ReturnRequest(1, 1, 0, "PHONE", at, day, null, ver)));
        assertThat(v.productRefundAmt()).isEqualTo(pay / 2);
        assertThat(v.waivedDeliveryFeeDeductedAmt()).isEqualTo(fee);
        assertThat(v.refundAmt()).isEqualTo(pay / 2 - fee);
        assertThat(v.remainAfterQty()).isEqualTo(1);
        assertThat(v.refundableLeftAmt()).isEqualTo(v.paidAmt() - v.refundAmt());
        code(() -> asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", at, day, null, ver, v.refundAmt() + 1))), ErrorCode.REFUND_AMOUNT_CHANGED);
        assertThat(item(p.orderItemId())).isEqualTo(before);
        assertThat(refunds(p.orderId())).isEmpty();
        assertThat(asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", at, day, null, ver, v.refundAmt()))).refundAmt()).isEqualTo(v.refundAmt());
    }

    @Test
    @DisplayName("뺀 배송비 검증 (STB-53): 두 번 나눈 반품은 처음 회차에만 뺀 것으로 나오고 위반이 없다. 환불액이 달라지거나 배송비를 두 번 빼면 잡는다")
    void returnRefundBreakdown() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, 0);
        LocalDate day = LocalDate.of(2026, 12, 7);
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId());
        long r1 = giveBack(p, 1, 1, 0, at, day).refundRequestId(), r2 = giveBack(p, 1, 1, 0, at, day).refundRequestId();
        assertThat(breakdown.ofOrder(p.orderId())).extracting("seq", "waivedDeliveryFeeDeductedAmt", "consistent")
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, fee, true), org.assertj.core.groups.Tuple.tuple(2, 0L, true));
        assertThat(breakdown.violations()).doesNotContain("PAY_REFUND_REQUEST:" + r1, "PAY_REFUND_REQUEST:" + r2);
        String set = "UPDATE PAY_REFUND_REQUEST SET REFUND_TOTAL_AMT = REFUND_TOTAL_AMT - ?, PAYMENT_REFUND_AMT = PAYMENT_REFUND_AMT - ?, PAYMENT_REFUND_COMPLETED_AMT = PAYMENT_REFUND_COMPLETED_AMT - ? WHERE REFUND_REQUEST_ID = ?";
        jdbc.update(set, 1, 1, 1, r1);
        assertThat(breakdown.violations()).as("뺀 금액이 배송비와 다름").contains("PAY_REFUND_REQUEST:" + r1).doesNotContain("PAY_REFUND_REQUEST:" + r2);
        jdbc.update(set, -1, -1, -1, r1);
        jdbc.update(set, fee, fee, fee, r2);
        assertThat(breakdown.violations()).as("배송비를 두 번 뺌").contains("PAY_REFUND_REQUEST:" + r1, "PAY_REFUND_REQUEST:" + r2);
    }

    /** 상품 판매 집계의 계산 프로시저가 그날의 SKU에 준 값: 판매 수량·금액, 취소 수량·금액, 반품 수량·금액 */
    private List<Long> sold(LocalDate day, long sku) {
        return new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.support.JdbcTransactionManager(jdbc.getDataSource())).execute(st -> {
            jdbc.execute("CALL PRD_SALES_CALC('" + day.minusDays(7) + "', '" + day + "', '2027-01-01 00:00:00', 0)");
            return jdbc.query("SELECT ORDER_QTY, ORDER_AMT, CANCELED_QTY, CANCELED_AMT, RETURNED_QTY, RETURNED_AMT FROM tmp_prd_sales WHERE SALES_DT = ? AND SKU_ID = ?",
                    (rs, i) -> List.of(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5), rs.getLong(6)), day, sku).stream().findFirst().orElse(List.of(0L, 0L, 0L, 0L, 0L, 0L));
        });
    }

    private static List<Long> plus(List<Long> b, long cq, long ca, long rq, long ra) {
        return List.of(b.get(0), b.get(1), b.get(2) + cq, b.get(3) + ca, b.get(4) + rq, b.get(5) + ra);
    }

    @Test
    @DisplayName("판매 집계의 반품 (STB-111): 4벌 가운데 3벌을 나눠 반품하면 환불이 끝난 날의 반품에만 들고, 환불이 하루 늦게 끝나면 그날에 든다. 남은 1벌의 못 받은 환불은 취소에만 들어 두 번 빠지지 않는다")
    void returnsInSalesStat(@Autowired com.shop.delivery.service.WaybillShortageService shortages, @Autowired com.shop.payment.pg.FakePgClient pg,
                            @Autowired com.shop.payment.service.RefundProcessor processor) {
        Paid p = paid(4);
        long w = ship(p, 4, NOW);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "택배사 조회 화면 문 앞 배달"));
        long sku = jdbc.queryForObject("SELECT SKU_ID FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, p.orderItemId());
        long unit = jdbc.queryForObject("SELECT UNIT_PRICE_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, p.orderItemId());
        LocalDate paidDt = jdbc.queryForObject("SELECT DATE(PAYMENT_COMPLETED_AT) FROM ORD_ORDER WHERE ORDER_ID = ?", LocalDate.class, p.orderId());
        LocalDate d1 = LocalDate.of(2026, 12, 8), d2 = d1.plusDays(1), d3 = d1.plusDays(2), d4 = d1.plusDays(3);
        List<Long> b0 = sold(paidDt, sku), b1 = sold(d1, sku), b2 = sold(d2, sku), b3 = sold(d3, sku), b4 = sold(d4, sku);

        clock.set(d1.atTime(11, 0));
        giveBack(p, 1, 0, 1, LocalDateTime.of(2026, 12, 7, 11, 0), d1);   // 불량으로 받은 것도 반품 수량
        assertThat(sold(d1, sku)).isEqualTo(plus(b1, 0, 0, 1, unit));

        String cno = jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", String.class, p.orderId()) + "-C002";
        pg.prepareCancel(cno, x -> { throw new com.shop.payment.pg.PgUnknownResultException("read timeout"); });
        clock.set(d2.atTime(11, 0));
        ReturnResult r = giveBack(p, 2, 2, 0, LocalDateTime.of(2026, 12, 7, 11, 0), d2);
        assertThat(sold(d2, sku)).as("환불 결과를 모르는 동안은 순매출에서도 빠지지 않는다").isEqualTo(b2);
        clock.set(d3.atTime(9, 0));
        pg.prepareCancelInquiry(cno, x -> com.shop.payment.pg.FakePgClient.doneCancel(new com.shop.payment.pg.FakePgClient.CancelRequest(x.pgCd(), x.paymentKey(), cno, r.refundAmt(), 0, null, 1),
                java.time.OffsetDateTime.now()));
        processor.inquireCancel(jdbc.queryForObject("SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", Long.class, cno));
        assertThat(sold(d2, sku)).isEqualTo(b2);
        assertThat(sold(d3, sku)).as("환불이 끝난 날, 이번 수량 2").isEqualTo(plus(b3, 0, 0, 2, 2 * unit));

        clock.set(d4.atTime(9, 0));
        long it = p.requestItemId();
        asWorker(() -> shortages.confirm(w, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(it, 1, "COURIER_PARTIAL_LOSS", 0, null)), "고객 전화"));
        var q = asWorker(() -> shortages.quoteMissingRefund(w, it, 1));
        asWorker(() -> shortages.refundMissing(w, new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(it, 1, q.rowVer(), q.refundAmt(), "문의 전화", null), x -> {}));
        assertThat(sold(d4, sku)).isEqualTo(plus(b4, 1, unit, 0, 0));
        assertThat(sold(d1, sku)).isEqualTo(plus(b1, 0, 0, 1, unit));
        assertThat(sold(d3, sku)).isEqualTo(plus(b3, 0, 0, 2, 2 * unit));
        assertThat(sold(paidDt, sku)).as("처음 판매한 날의 수량과 금액은 그대로").isEqualTo(b0);
    }

    @Test
    @DisplayName("한 벌은 반품하고 한 벌은 못 받음 (IM-979): 반품 완료로 끝나고, 못 받은 것은 판매자 잘못이라 앞 반품에서 뺀 면제 배송비를 돌려준다 (배송비-3 A)")
    void returnThenMissingRefund(@Autowired com.shop.delivery.service.WaybillShortageService shortages) {
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId()), pay = itemPaymentAmt(p.orderItemId());
        ReturnResult r1 = giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
        assertThat(r1.waivedDeliveryFeeDeductedAmt()).isEqualTo(fee);
        Map<String, Object> wi = jdbc.queryForMap("SELECT wi.SHIPMENT_WAYBILL_ID, wi.SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_WAYBILL_ITEM wi"
                + " JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID WHERE ri.ORDER_ITEM_ID = ?", p.orderItemId());
        long w = l(wi.get("SHIPMENT_WAYBILL_ID")), it = l(wi.get("SHIPMENT_REQUEST_ITEM_ID"));
        asWorker(() -> shortages.confirm(w, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(it, 1, "WAREHOUSE_OMISSION", 0, null)), "고객 전화"));
        long sku = jdbc.queryForObject("SELECT SKU_ID FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, p.orderItemId());
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY, SOLD_OUT_AT = CASE WHEN FIRST_GENERAL_ORDERABLE_AT IS NOT NULL THEN COALESCE(SOLD_OUT_AT, '2026-12-06 12:00:00') END WHERE SKU_ID = ?", sku);
        var q = asWorker(() -> shortages.quoteMissingRefund(w, it, 1));
        var r2 = asWorker(() -> shortages.refundMissing(w, new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(it, 1, q.rowVer(), q.refundAmt(), "재고 없음", null), r -> {}));
        assertThat(r2.orderItemStatusCd()).isEqualTo("RETURNED");
        assertThat(r1.refundAmt() + r2.refundAmt()).isEqualTo(pay);
        assertThat(r2.deliveryFeeAmt()).isEqualTo(fee);
        explained(p);
    }

    @Test
    @DisplayName("면제 배송비: 등급 무료배송 주문은 빼지 않는다")
    void gradeFreeNotDeducted() {
        Paid p = deliveredTwo();
        assertThat(giveBack(p, 2, 2, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7)).waivedDeliveryFeeDeductedAmt()).isZero();
    }

    @Test
    @DisplayName("동시성: 같은 주문의 반품 두 건이 동시에 들어와도 면제 배송비는 한 번만 빠진다 (주문 행 잠금)")
    void waivedFeeOnceConcurrent() throws Exception {
        Paid p = deliveredTwo();
        long fee = makeFreeThreshold(p.orderId());
        long ver = l(item(p.orderItemId()).get("ROW_VER"));
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Long>> fs = new java.util.ArrayList<>();
        for (int k = 0; k < 2; k++) {
            LocalDateTime at = LocalDateTime.of(2026, 12, 7, 11, k);
            fs.add(ex.submit(() -> { go.await();
                for (int tries = 0; ; tries++) {
                    try {
                        long v = l(item(p.orderItemId()).get("ROW_VER"));
                        return asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", at, LocalDate.of(2026, 12, 7), null, v)))
                                .waivedDeliveryFeeDeductedAmt();
                    } catch (BusinessException e) {
                        if (e.code() != ErrorCode.ROW_VERSION_CONFLICT || tries > 5) throw e;
                    }
                }
            }));
        }
        go.countDown();
        long total = 0;
        for (Future<Long> f : fs) total += f.get(60, TimeUnit.SECONDS);
        ex.shutdown();
        assertThat(total).isEqualTo(fee);
        assertThat(ver).isPositive();
        assertThat(jdbc.queryForObject("SELECT SUM(REFUND_TOTAL_AMT) FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_KEY_VAL LIKE ?", Long.class,
                "WITHDRAW:" + p.orderItemId() + ":%")).isEqualTo(itemPaymentAmt(p.orderItemId()) - fee);
    }

    @Test
    @DisplayName("동시성: 보류와 배송지 변경이 같은 행 버전으로 겹치면 하나만 되고, 처리 기록은 된 쪽 1행만 남는다 (주문 행 잠금, 구현 IM-461 A)")
    void holdVersusAddressRecords() throws Exception {
        Paid p = paid(1);
        long ver = orderVer(p.orderId());
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<String> h = ex.submit(() -> { go.await(); try { asWorker(() -> holds.hold(p.orderNo(), "RESALE_SUSPECTED", null, null, ver)); return "OK"; }
                catch (BusinessException e) { return e.code().name(); } });
        Future<String> a = ex.submit(() -> { go.await(); try { asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, ver)); return "OK"; }
                catch (BusinessException e) { return e.code().name(); } });
        go.countDown();
        List<String> outs = List.of(h.get(60, TimeUnit.SECONDS), a.get(60, TimeUnit.SECONDS));
        ex.shutdown();
        assertThat(outs).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
        assertThat(records(p.orderId())).hasSize(1);
        assertThat(orderVer(p.orderId())).isEqualTo(ver + 1);
    }

    // ---------------------------------------------------------------- 개인정보 파기 (배치 BT-67 A, 구현 IM-459 A)

    @Test
    @DisplayName("개인정보 파기: 파기 예정일이 지난 주문의 정해진 칸만 NULL, 도로명 주소·금액은 남김. 출고는 예정일이 지났을 때만, 정의서 파기 칸과 프로시저 목록 대조")
    void piiPurge() {
        Paid p = paid(1);
        asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, orderVer(p.orderId())));
        long w = ship(p, 1, NOW);
        long shipmentId = jdbc.queryForObject("SELECT SHIPMENT_ID FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_WAYBILL_ID = ?", Long.class, w);
        // 다른 테스트 데이터 행은 건드리지 않게 이번 실행 동안 예정일을 미룬다
        List<Map<String, Object>> others = jdbc.queryForList("SELECT ORDER_ID, PII_RETENTION_END_DT FROM ORD_ORDER_DETAIL"
                + " WHERE PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL AND ORDER_ID <> ?", p.orderId());
        List<Map<String, Object>> otherShips = jdbc.queryForList("SELECT SHIPMENT_ID, PII_RETENTION_END_DT FROM DLV_SHIPMENT"
                + " WHERE PII_RETENTION_END_DT < CURDATE() AND PII_PURGED_AT IS NULL AND SHIPMENT_ID <> ?", shipmentId);
        others.forEach(o -> jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_END_DT = '9999-12-31' WHERE ORDER_ID = ?", o.get("ORDER_ID")));
        otherShips.forEach(o -> jdbc.update("UPDATE DLV_SHIPMENT SET PII_RETENTION_END_DT = '9999-12-31' WHERE SHIPMENT_ID = ?", o.get("SHIPMENT_ID")));
        try {
            jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_BASE_DT = '2020-01-01', PII_RETENTION_END_DT = '2025-01-01' WHERE ORDER_ID = ?", p.orderId());
            jdbc.execute("CALL ORD_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            Map<String, Object> d = jdbc.queryForMap("SELECT * FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", p.orderId());
            for (String c : List.of("RECIPIENT_NM", "RECIPIENT_MOBILE_PHONE_NUMBER_ENC", "RECIPIENT_MOBILE_PHONE_NUMBER_HASH", "DETAIL_ADDRESS_ENC",
                    "ENTRANCE_ACCESS_ENC", "DELIVERY_REQUEST_ENC", "DELIVERY_ADDRESS_HASH")) assertThat(d.get(c)).as(c).isNull();
            assertThat(d.get("ROAD_ADDR")).isEqualTo("서울특별시 마포구 월드컵로 240");
            assertThat(d.get("PII_PURGED_AT")).isNotNull();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_RECORD WHERE ORDER_ID = ? AND PII_PURGED_AT IS NOT NULL AND BEFORE_PERSONAL_VALUE_ENC IS NULL",
                    Integer.class, p.orderId())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT PII_PURGED_AT IS NOT NULL FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Integer.class, p.paymentId())).isEqualTo(1);
            // 출고는 아직 예정일이 없어(주문이 끝나지 않음) 남는다
            assertThat(jdbc.queryForObject("SELECT RECIPIENT_NM FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", String.class, shipmentId)).isEqualTo("이수령");
            jdbc.update("UPDATE DLV_SHIPMENT SET PII_RETENTION_BASE_DT = '2020-01-01', PII_RETENTION_END_DT = '2025-01-01' WHERE SHIPMENT_ID = ?", shipmentId);
            jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);   // 하루 한 번 작업이라 앞 실행 행을 지우고 다시 돌린다
            jdbc.execute("CALL ORD_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
            Map<String, Object> s2 = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT WHERE SHIPMENT_ID = ?", shipmentId);
            for (String c : List.of("RECIPIENT_NM", "RECIPIENT_MOBILE_PHONE_NUMBER_ENC", "DETAIL_ADDRESS_ENC", "DELIVERY_REQUEST_ENC")) assertThat(s2.get(c)).as(c).isNull();
            assertThat(s2.get("ROAD_ADDR")).isNotNull();
        } finally {
            others.forEach(o -> jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_END_DT = ? WHERE ORDER_ID = ?", o.get("PII_RETENTION_END_DT"), o.get("ORDER_ID")));
            otherShips.forEach(o -> jdbc.update("UPDATE DLV_SHIPMENT SET PII_RETENTION_END_DT = ? WHERE SHIPMENT_ID = ?", o.get("PII_RETENTION_END_DT"), o.get("SHIPMENT_ID")));
        }
        // 정의서가 파기 대상으로 적은 칸과 프로시저가 비우는 칸이 같은지 (구현 IM-459 A): 개인정보 칸 중 파기 뒤 남기는 칸은 도로명·지번·우편번호뿐
        String proc = jdbc.queryForObject("SELECT ROUTINE_DEFINITION FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA = DATABASE() AND ROUTINE_NAME = 'ORD_PII_PURGE_RUN'",
                String.class);
        List<String> pii = jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'ORD_ORDER_DETAIL'"
                + " AND (COLUMN_NAME LIKE '%\\_ENC' OR COLUMN_NAME LIKE '%\\_HASH' OR COLUMN_NAME = 'RECIPIENT_NM')", String.class);
        assertThat(pii).isNotEmpty().allSatisfy(c -> assertThat(proc).contains(c + " = NULL"));
    }

    // ---------------------------------------------------------------- 동시성 (구현 IM-410 A)

    @Test
    @DisplayName("동시성: 보류와 작업 지시가 겹쳐도 요청에는 ORDER_HOLD 보류 1건이 남는다 (주문 행 → 출고 요청 잠금)")
    void holdVersusRelease() throws Exception {
        Paid p = paid(1);
        long ver = orderVer(p.orderId());
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<String> h = ex.submit(() -> { go.await(); try { asWorker(() -> holds.hold(p.orderNo(), "RESALE_SUSPECTED", null, null, ver)); return "OK"; }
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
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ? AND HISTORY_EVENT_TYPE_CD = 'HOLD_APPLIED'",
                Integer.class, p.requestId())).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 같은 주문 행 버전으로 배송지 변경 두 번 → 하나만 되고 하나는 409 (IM-409 A)")
    void doubleAddressChange() throws Exception {
        Paid p = paid(1);
        long ver = orderVer(p.orderId());
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<String> task = () -> { go.await(); try { asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, ver)); return "OK"; }
                catch (BusinessException e) { return e.code().name(); } };
        Future<String> a = ex.submit(task);
        Future<String> b = ex.submit(task);
        go.countDown();
        List<String> out = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        assertThat(out).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
        assertThat(orderVer(p.orderId())).isEqualTo(ver + 1);
    }

    @Test
    @DisplayName("공동현관 출입·배송 요청은 모두 구매 확정될 때 지움 (5-8 B): 배송 완료까지는 남고, 합포장 출고의 배송 요청은 묶인 주문이 모두 끝날 때, 배송지 변경 기록에는 애초에 넣지 않음, 취소도 바로 지움")
    void earlyPurgeOnClose() {
        Paid a = paid(1), b = paid(1), c = paid(1);
        for (Paid p : List.of(a, b, c)) asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, orderVer(p.orderId())));
        // 두 번째 변경 행의 "바꾸기 전"에는 비밀번호·배송 요청이 있던 주소가 들어가지만 그 두 값은 넣지 않는다 (OC-202 C)
        asWorker(() -> holds.changeAddress(c.orderNo(), new OrderCreateRequest.Address("박수령", "010-1111-2222", "03925", "서울특별시 마포구 월드컵로 240", null,
                "3층", "DOOR", "PASSWORD", "9999#", "벨 누르지 마세요", "1144012700"), null, PHONE_ORDERER, orderVer(c.orderId())));
        assertThat(ntfCipher.decryptToString((byte[]) records(c.orderId()).get(1).get("BEFORE_PERSONAL_VALUE_ENC"))).contains("이수령", "2층 사무실").doesNotContain("1234#", "경비실에");
        cancelAsMember(c.orderNo());
        assertThat(detail(c.orderId())).containsEntry("ENTRANCE_ACCESS_ENC", null).containsEntry("DELIVERY_REQUEST_ENC", null).containsEntry("RECIPIENT_NM", "박수령");

        for (Paid p : List.of(a, b)) assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(a.requestId(), b.requestId())));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(a.requestItemId(), 1), new PackLine(b.requestItemId(), 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "경비실 전달"));
        assertThat(detail(a.orderId()).get("ENTRANCE_ACCESS_ENC")).isNotNull();   // 반품 회수까지는 필요할 수 있어 배송 완료로는 지우지 않음
        confirmItem(MEMBER, a);
        assertThat(detail(a.orderId())).containsEntry("ENTRANCE_ACCESS_ENC", null).containsEntry("DELIVERY_REQUEST_ENC", null)
                .containsEntry("ENTRANCE_ACCESS_METHOD_CD", "PASSWORD").containsEntry("RECIPIENT_NM", "이수령");
        assertThat(detail(b.orderId()).get("ENTRANCE_ACCESS_ENC")).isNotNull();
        assertThat(shipmentOf(w.waybillId()).get("DELIVERY_REQUEST_ENC")).isNotNull();   // b가 아직 끝나지 않음
        confirmItem(MEMBER, b);
        assertThat(shipmentOf(w.waybillId())).containsEntry("DELIVERY_REQUEST_ENC", null).containsEntry("RECIPIENT_NM", "이수령");
    }

    // ---------------------------------------------------------------- 탈퇴 회원 주문 분리 보관 (구현 IM-859 A~IM-865 A)

    /** 회원 3을 본뜬 새 회원 (이름·연락처는 실제 암호문) */
    private long copyMember(String name) {
        long id = copyRow("MBR_MEMBER", "MEMBER_ID", 3, Map.of("MEMBER_NO", "M9" + (100000000 + new Random().nextInt(899999999)), "MEMBER_NM", name,
                "ANALYTICS_IDENTIFIER_VAL", UUID.randomUUID().toString(), "CI_HASH", hash()), null);
        copyRow("MBR_MEMBER_DETAIL", null, 3, Map.of("EMAIL_ENC", ntfCipher.encrypt("gone@example.com"), "EMAIL_HASH", hash(),
                "MOBILE_PHONE_NUMBER_ENC", ntfCipher.encrypt("01077770000"), "MOBILE_PHONE_NUMBER_HASH", hash()), id);
        return id;
    }

    private static byte[] hash() {
        byte[] b = new byte[32];
        new Random().nextBytes(b);
        return b;
    }

    private long copyRow(String table, String autoCol, long fromMember, Map<String, Object> over, Long memberId) {
        Map<String, Object> row = new LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM " + table + " WHERE MEMBER_ID = ?", fromMember));
        jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND GENERATION_EXPRESSION <> ''",
                String.class, table).forEach(row::remove);
        if (autoCol != null) row.remove(autoCol); else row.put("MEMBER_ID", memberId);
        if (row.containsKey("DEFAULT_DELIVERY_ADDRESS_ID")) row.put("DEFAULT_DELIVERY_ADDRESS_ID", null);
        row.putAll(over);
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", row.keySet()) + ") VALUES (" + String.join(", ", Collections.nCopies(row.size(), "?")) + ")",
                row.values().toArray());
        return jdbc.queryForObject("SELECT MAX(MEMBER_ID) FROM " + table, Long.class);
    }

    private void requestWithdrawal(long memberId, LocalDateTime scheduled) {
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ?"
                + " WHERE MEMBER_ID = ?", scheduled.minusDays(7), scheduled, memberId);
    }

    private void confirmItem(long member, Paid p) {
        ActorContext.callAs(Actor.member(member), () -> { confirm.confirmByCustomer(member, p.orderNo(), p.orderItemNo()); return null; });
    }

    private Map<String, Object> detail(long orderId) {
        return jdbc.queryForMap("SELECT * FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", orderId);
    }

    private Map<String, Object> shipmentOf(long waybillId) {
        return jdbc.queryForMap("SELECT s.* FROM DLV_SHIPMENT s JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_ID = s.SHIPMENT_ID WHERE w.SHIPMENT_WAYBILL_ID = ?", waybillId);
    }

    /** 다른 테스트 데이터 유예 회원이 이번 배치에서 확정되지 않게 비켜 둔 채로 돌린다 */
    private void runWithdrawalBatch() {
        Map<String, Object> m4 = jdbc.queryForMap("SELECT WITHDRAWAL_SCHEDULED_AT FROM MBR_MEMBER WHERE MEMBER_ID = 4");
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = '2099-01-01' WHERE MEMBER_ID = 4");
        try {
            BatchRunRow r = withdrawal.confirmWithdrawals();
            assertThat(r.failedItemJson).isNull();
            assertThat(r.batchRunStatusCd).as(r.errorSummaryCn).isEqualTo("SUCCEEDED");
        } finally {
            jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = 4", m4.get("WITHDRAWAL_SCHEDULED_AT"));
        }
    }

    @Test
    @DisplayName("탈퇴 회원 분리 보관: 이름·연락처는 확정 때, 주문은 청약철회 기간이 지난 뒤 옮기고 원래 칸을 비움, 최고 관리자만 열람, 파기 예정일에 보관 행 삭제와 파기 일시")
    void archiveWithdrawnOrder() {
        long m = copyMember("한탈퇴");
        long none = copyMember("무주문");   // 결제된 주문이 없는 회원은 보관 없이 바로 파기 (IM-862 A)
        Paid p = paid(m, 2, "901동 902호");
        asWorker(() -> holds.changeAddress(p.orderNo(), newAddress(), null, PHONE_ORDERER, orderVer(p.orderId())));
        long w = ship(p, 2, NOW);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        confirmItem(m, p);
        requestWithdrawal(m, LocalDateTime.of(2026, 12, 10, 0, 0));
        requestWithdrawal(none, LocalDateTime.of(2026, 12, 10, 0, 0));
        jdbc.update("UPDATE PAY_PAYMENT_METHOD_DETAIL SET DEPOSITOR_NM = '한입금' WHERE PAYMENT_ID = ?", p.paymentId());

        // 12-14: 회원은 확정, 주문은 배송 완료(12-07) + 7일이 오늘이라 아직
        clock.set(LocalDateTime.of(2026, 12, 14, 3, 0));
        runWithdrawalBatch();
        assertThat(piiArchive.payload(piiArchive.find("MBR_MEMBER", m))).containsEntry("MEMBER_NM", "한탈퇴");
        assertThat(piiArchive.payload(piiArchive.find("MBR_MEMBER_DETAIL", m))).containsEntry("MOBILE_PHONE_NUMBER", "01077770000").containsEntry("EMAIL", "gone@example.com");
        assertThat(piiArchive.find("MBR_MEMBER", m).piiRetentionEndDt).isEqualTo(LocalDate.of(2031, 12, 7));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ARCHIVE WHERE MEMBER_ID = ?", Integer.class, none)).isZero();
        assertThat(detail(p.orderId()).get("RECIPIENT_NM")).isEqualTo("이수령");

        // 12-15: 옮김
        clock.set(LocalDateTime.of(2026, 12, 15, 3, 0));
        runWithdrawalBatch();
        Map<String, Object> d = detail(p.orderId());
        for (String c : List.of("RECIPIENT_NM", "RECIPIENT_MOBILE_PHONE_NUMBER_ENC", "RECIPIENT_MOBILE_PHONE_NUMBER_HASH", "DETAIL_ADDRESS_ENC",
                "ENTRANCE_ACCESS_ENC", "DELIVERY_REQUEST_ENC", "DELIVERY_ADDRESS_HASH", "PII_PURGED_AT")) assertThat(d.get(c)).as(c).isNull();
        assertThat(d.get("ROAD_ADDR")).isEqualTo("서울특별시 마포구 월드컵로 240");
        var row = piiArchive.find("ORD_ORDER_DETAIL", p.orderId());
        assertThat(row.piiRetentionEndDt).isEqualTo(LocalDate.of(2031, 12, 7));
        assertThat(piiArchive.payload(row)).containsOnly(Map.entry("RECIPIENT_NM", "이수령"), Map.entry("RECIPIENT_MOBILE_PHONE_NUMBER", "01098765432"),
                Map.entry("DETAIL_ADDRESS", "2층 사무실"));
        long recordId = l(records(p.orderId()).getFirst().get("ORDER_RECORD_ID"));
        assertThat(records(p.orderId()).getFirst().get("BEFORE_PERSONAL_VALUE_ENC")).isNull();
        assertThat(piiArchive.payload(piiArchive.find("ORD_ORDER_RECORD", recordId)).get("BEFORE_PERSONAL_VALUE")).contains("901동 902호").doesNotContain("공동현관출입\"").doesNotContain("배송요청");
        assertThat(piiArchive.payload(piiArchive.find("PAY_PAYMENT_METHOD_DETAIL", p.paymentId()))).containsEntry("DEPOSITOR_NM", "한입금");
        assertThat(jdbc.queryForObject("SELECT DEPOSITOR_NM FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID = ?", String.class, p.paymentId())).isNull();
        assertThat(shipmentOf(w)).containsEntry("RECIPIENT_NM", null).containsEntry("DETAIL_ADDRESS_ENC", null);
        assertThat(jdbc.queryForList("SELECT DISTINCT ARCHIVE_REASON_CD FROM SYS_PII_ARCHIVE WHERE MEMBER_ID = ?", String.class, m))
                .containsExactlyInAnyOrder("WITHDRAWN_TRANSACTION", "WITHDRAWN_ORDER", "WITHDRAWN_PAYMENT");
        assertThat(orderChecks.check("RECIPIENT_REQUIRED", 100)).doesNotContain("ORD_ORDER:" + p.orderId(), "ORD_ORDER_DETAIL:" + p.orderId());

        // 조회 (IM-864 B): 상세에는 보관 중 표시만, 원문은 최고 관리자만
        @SuppressWarnings("unchecked")
        Map<String, Object> view = (Map<String, Object>) adminQueries.order(p.orderNo()).body().get("order");
        assertThat(view).containsEntry("PII_ARCHIVED_YN", "Y").containsEntry("PII_ARCHIVE_END_DT", LocalDate.of(2031, 12, 7));
        assertThat(view.get("RECIPIENT_NM")).isNull();
        List<String> all = List.of("RECIPIENT_CONTACT", "DELIVERY_ADDRESS", "ORDERER");
        code(() -> adminQueries.unmaskOrder(p.orderNo(), all, 7), ErrorCode.ADMIN_PERMISSION_DENIED);
        code(() -> adminQueries.unmaskShipment(p.requestId(), List.of("RECIPIENT_CONTACT"), 21), ErrorCode.ADMIN_PERMISSION_DENIED);
        long root = jdbc.queryForObject("SELECT MIN(u.ADMIN_USER_ID) FROM SYS_ADMIN_USER_ROLE u JOIN SYS_ADMIN_ROLE r ON r.ADMIN_ROLE_ID = u.ADMIN_ROLE_ID"
                + " WHERE r.ROLE_CD = 'SUPER_ADMIN'", Long.class);
        assertThat(adminQueries.unmaskOrder(p.orderNo(), all, root).body().toString()).contains("이수령", "01098765432", "2층 사무실", "한탈퇴", "01077770000", "gone@example.com");

        // 파기: 예정일이 지나면 보관 행 삭제 + 원래 행 파기 일시
        jdbc.update("UPDATE SYS_PII_ARCHIVE SET PII_RETENTION_BASE_DT = '2020-01-01', PII_RETENTION_END_DT = '2025-01-01' WHERE MEMBER_ID = ?", m);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_BASE_DT = '2020-01-01', PII_RETENTION_END_DT = '2025-01-01' WHERE ORDER_ID = ?", p.orderId());
        jdbc.execute("CALL SYS_RETENTION_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        jdbc.execute("CALL ORD_PII_PURGE_RUN('SCHEDULED', NULL, CURDATE(), NULL)");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_PII_ARCHIVE WHERE MEMBER_ID = ?", Integer.class, m)).isZero();
        assertThat(detail(p.orderId()).get("PII_PURGED_AT")).isNotNull();
    }

    @Test
    @DisplayName("분리 보관 대상: 끝나지 않은 주문과 환불이 남은 주문은 남고, 합포장 출고는 묶인 주문이 모두 옮겨진 뒤 지움, 늦게 확인한 반품은 보관 기한도 함께 옮김, 누락은 매일 검증")
    void archiveTargets() {
        long a = copyMember("가회원"), b = copyMember("나회원");
        Paid pa = paid(a, 1, "303동 304호"), pb = paid(b, 1, "303동 304호"), open = paid(a, 1, "505동 506호");
        clock.set(NOW);
        for (Paid p : List.of(pa, pb)) assertThat(asWorker(() -> work.release(p.requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(pa.requestId(), pb.requestId())));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(pa.requestItemId(), 1), new PackLine(pb.requestItemId(), 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        confirmItem(a, pa);
        confirmItem(b, pb);
        requestWithdrawal(a, LocalDateTime.of(2026, 12, 10, 0, 0));
        LocalDateTime now = LocalDateTime.of(2026, 12, 15, 3, 0);
        clock.set(now);
        LocalDate today = now.toLocalDate();
        withdrawn(a);

        assertThat(archives.targets(maxOrderId, 100, today)).containsExactly(pa.orderId());   // open은 안 끝남, pb는 회원이 탈퇴하지 않음
        jdbc.update("INSERT INTO PAY_REFUND_REQUEST (ORDER_ID, TARGET_PAYMENT_ID, PAYMENT_REFUND_REASON_CD, REFUND_REQUEST_KEY_VAL, REFUND_REQUEST_STATUS_CD, REFUND_TOTAL_AMT,"
                + " PAYMENT_REFUND_AMT, NEXT_PROCESS_AT, REFUND_BASE_DT, REFUND_DUE_DT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, ?, 'CUSTOMER_WITHDRAWAL_REFUND', ?, 'REQUESTED', 1000, 1000, ?,"
                + " '2026-12-14', '2026-12-17', 'SYSTEM', 'test')", pa.orderId(), pa.paymentId(), "TEST:" + pa.orderId(), now);
        assertThat(archives.targets(maxOrderId, 100, today)).isEmpty();
        assertThat(archives.archive(pa.orderId(), now)).isFalse();
        // 근거: V322 FK·V340 — 시나리오 중 환불 부모 정리에도 같은 자식 우선 순서를 쓴다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?) ORDER BY CORRECTION_SN DESC", pa.orderId());
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", pa.orderId());

        // 매일 검증: 옮기지 않고 며칠 지나면 누락으로 잡힌다 (DB 날짜 기준이라 날짜를 과거로)
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT = NOW(6) - INTERVAL 30 DAY, WITHDRAWAL_SCHEDULED_AT = NOW(6) - INTERVAL 20 DAY, WITHDRAWN_AT = NOW(6) - INTERVAL 20 DAY"
                + " WHERE MEMBER_ID = ?", a);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_BASE_DT = CURDATE() - INTERVAL 20 DAY WHERE ORDER_ID = ?", pa.orderId());
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET DELIVERED_AT = FIRST_SHIPPED_AT WHERE ORDER_ITEM_ID = ?", pa.orderItemId());   // 12-06: DB 날짜로 8일이 지난 값
        assertThat(orderChecks.check("WITHDRAWN_ORDER_PII", 100)).contains("ORD_ORDER:" + pa.orderId());

        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET DELIVERED_AT = '2026-12-07 10:00:00' WHERE ORDER_ITEM_ID = ?", pa.orderItemId());
        assertThat(archives.archive(pa.orderId(), now)).isTrue();
        assertThat(archives.archive(pa.orderId(), now)).isFalse();   // 두 번 옮기지 않음
        assertThat(orderChecks.check("WITHDRAWN_ORDER_PII", 100)).doesNotContain("ORD_ORDER:" + pa.orderId());
        assertThat(shipmentOf(w.waybillId()).get("RECIPIENT_NM")).isEqualTo("김주문");   // pb가 아직 있어 남김
        requestWithdrawal(b, LocalDateTime.of(2026, 12, 10, 0, 0));
        withdrawn(b);
        assertThat(archives.archive(pb.orderId(), now)).isTrue();
        assertThat(shipmentOf(w.waybillId()).get("RECIPIENT_NM")).isNull();

        // 기한 안에 접수된 반품을 옮긴 뒤에 확인: 주문 보유 기한이 새로 정해지면 보관 행도 같은 날
        clock.set(LocalDateTime.of(2026, 12, 16, 10, 0));
        giveBack(pa, 1, 1, 0, LocalDateTime.of(2026, 12, 14, 18, 0), LocalDate.of(2026, 12, 16));
        assertThat(detail(pa.orderId()).get("PII_RETENTION_END_DT").toString()).isEqualTo("2031-12-16");
        assertThat(piiArchive.find("ORD_ORDER_DETAIL", pa.orderId()).piiRetentionEndDt).isEqualTo(LocalDate.of(2031, 12, 16));
        assertThat(piiArchive.find("ORD_ORDER_DETAIL", pb.orderId()).piiRetentionEndDt).isEqualTo(LocalDate.of(2031, 12, 7));
    }

    private void withdrawn(long memberId) {
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWN', WITHDRAWN_AT = WITHDRAWAL_SCHEDULED_AT, CI_HASH = NULL, MEMBER_NM = NULL, BIRTH_DT = NULL,"
                + " ANALYTICS_IDENTIFIER_VAL = NULL, ANALYTICS_DATA_DELETION_STATUS_CD = 'NOT_TRANSFERRED', REJOIN_BENEFIT_RESTRICTION_END_DT = '2027-06-10' WHERE MEMBER_ID = ?", memberId);
    }

    @Test
    @DisplayName("동시성: 옮기는 중에 늦은 반품 확인이 겹쳐도(주문 행 잠금) 개인정보는 한 곳에만 있고 보관 기한은 주문과 같다")
    void archiveVersusReturn() throws Exception {
        long m = copyMember("동시탈퇴");
        Paid p = paid(m, 1, "707동 708호");
        long w = ship(p, 1, NOW);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        confirmItem(m, p);
        requestWithdrawal(m, LocalDateTime.of(2026, 12, 10, 0, 0));
        withdrawn(m);
        LocalDateTime now = LocalDateTime.of(2026, 12, 16, 3, 0);
        clock.set(now);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Future<Boolean> x = ex.submit(() -> { go.await(); return archives.archive(p.orderId(), now); });
        Future<ReturnResult> y = ex.submit(() -> { go.await(); return giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 14, 9, 0), LocalDate.of(2026, 12, 16)); });
        go.countDown();
        boolean moved = x.get(30, TimeUnit.SECONDS);
        assertThat(y.get(30, TimeUnit.SECONDS).orderItemStatusCd()).isEqualTo("RETURNED");
        ex.shutdown();
        assertThat(detail(p.orderId()).get("RECIPIENT_NM") == null).isEqualTo(moved);
        assertThat(piiArchive.find("ORD_ORDER_DETAIL", p.orderId()) != null).isEqualTo(moved);
        if (moved) assertThat(piiArchive.find("ORD_ORDER_DETAIL", p.orderId()).piiRetentionEndDt).isEqualTo(LocalDate.of(2031, 12, 16));
    }

    // ---------------------------------------------------------------- 1차 고객 반품 신청 (클레임 CL-107~CL-116, 2026-12-20)

    private String requestReturn(Paid p, int qty, String reason) {
        return requestReturn(MEMBER, p, qty, reason);
    }

    private String requestReturn(long member, Paid p, int qty, String reason) {
        return ActorContext.callAs(Actor.member(member), () -> claims.requestByMember(member, p.orderNo(),
                List.of(new com.shop.claim.service.ReturnRequestService.Line(p.orderItemNo(), qty, reason)), "사이즈가 커요"));
    }

    /** 12-07 배송 완료, 구매 확정까지 마친 한 벌 */
    private Paid confirmedOne(long member, String address) {
        clock.set(NOW);   // 앞 주문의 배송 완료 뒤 시각에서 되돌린다
        Paid p = paid(member, 1, address);
        long w = ship(p, 1, NOW);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w, LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        confirmItem(member, p);
        return p;
    }

    private String memberStatus(long id) {
        return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, id);
    }

    @Test
    @DisplayName("구매 확정 뒤 신청한 반품이 끝나지 않으면 탈퇴 확정과 분리 보관을 미루고, 철회·거절·도착 확인으로 끝나면 다음 실행에서 확정하고 옮긴다 (주문 10-11 A, 회원 C-297 A, STB-92)")
    void withdrawalWaitsForReturn() {
        long a = copyMember("철회할회원"), b = copyMember("보낼회원"), c = copyMember("거절될회원");
        Paid pa = confirmedOne(a, "101동 101호"), pb = confirmedOne(b, "102동 102호"), pc = confirmedOne(c, "103동 103호");
        for (long m : List.of(a, b, c)) assertThat(accounts.pendingTransactions(m)).as("구매 확정만 하면 끝난 거래").isZero();
        clock.set(LocalDateTime.of(2026, 12, 8, 10, 0));
        String ca = requestReturn(a, pa, 1, "SIMPLE_CHANGE_OF_MIND"), cb = requestReturn(b, pb, 1, "SIMPLE_CHANGE_OF_MIND"), cc = requestReturn(c, pc, 1, "SIMPLE_CHANGE_OF_MIND");
        for (long m : List.of(a, b, c)) assertThat(accounts.pendingTransactions(m)).as("진행 중인 반품 1건").isEqualTo(1);
        for (long m : List.of(a, b, c)) requestWithdrawal(m, LocalDateTime.of(2026, 12, 10, 0, 0));

        clock.set(LocalDateTime.of(2026, 12, 16, 3, 0));   // 유예와 청약철회 기간이 모두 지남, 환불 요청은 아직 없음
        runWithdrawalBatch();
        for (long m : List.of(a, b, c)) assertThat(memberStatus(m)).isEqualTo("WITHDRAWAL_PENDING");
        assertThat(detail(pa.orderId()).get("RECIPIENT_NM")).isNotNull();

        ActorContext.runAs(Actor.member(a), () -> claims.withdrawByMember(a, pa.orderNo(), ca));
        assertThat(jdbc.update("UPDATE CLM_CLAIM SET CLAIM_STATUS_CD = 'REJECTED', REJECTION_REASON_CD = 'CUSTOMER_DAMAGE', REJECTION_DETAIL_DESC = '사용 흔적', REJECTED_BY_ADMIN_USER_ID = 1,"
                + " COMPLETED_AT = ? WHERE CLAIM_NO = ?", LocalDateTime.of(2026, 12, 16, 9, 0), cc)).isEqualTo(1);   // 1차에는 거절 화면이 없어 상태만 만든다
        // 실제로 닫는 기능은 같은 트랜잭션에서 이것을 부른다. 끝난 날로 보존 기산일을 다시 잡아야 옮길 수 있다 (주문 10-9 B, STB-144)
        ActorContext.runAs(Actor.admin(1), () -> new org.springframework.transaction.support.TransactionTemplate(txManager).executeWithoutResult(st -> orderSummary.claimChanged(pc.orderId(), LocalDateTime.of(2026, 12, 16, 9, 0))));
        clock.set(LocalDateTime.of(2026, 12, 16, 10, 0));
        giveBack(pb, 1, 1, 0, LocalDateTime.of(2026, 12, 8, 10, 0), LocalDate.of(2026, 12, 16));
        assertThat(claim(cb)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
        assertThat(jdbc.queryForObject("SELECT REFUND_REQUEST_STATUS_CD FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", String.class, pb.orderId())).isEqualTo("COMPLETED");
        for (long m : List.of(a, b, c)) assertThat(accounts.pendingTransactions(m)).as("끝난 반품은 세지 않음").isZero();

        clock.set(LocalDateTime.of(2026, 12, 17, 3, 0));
        runWithdrawalBatch();
        for (long m : List.of(a, b, c)) assertThat(memberStatus(m)).isEqualTo("WITHDRAWN");
        for (Paid p : List.of(pa, pb, pc)) {
            assertThat(detail(p.orderId()).get("RECIPIENT_NM")).isNull();
            assertThat(piiArchive.find("ORD_ORDER_DETAIL", p.orderId())).isNotNull();
        }
    }

    @Test
    @DisplayName("이미 탈퇴가 확정된 회원이라도 반품이 진행 중인 주문은 분리 보관으로 옮기지 않고, 매일 검증도 누락으로 보지 않는다 (STB-92)")
    void archiveWaitsForReturn() {
        long m = copyMember("먼저탈퇴");
        Paid p = confirmedOne(m, "104동 104호");
        clock.set(LocalDateTime.of(2026, 12, 8, 10, 0));
        String no = requestReturn(m, p, 1, "SIMPLE_CHANGE_OF_MIND");
        requestWithdrawal(m, LocalDateTime.of(2026, 12, 10, 0, 0));
        withdrawn(m);
        LocalDateTime now = LocalDateTime.of(2026, 12, 16, 3, 0);
        clock.set(now);
        assertThat(archives.targets(maxOrderId, 100, now.toLocalDate())).isEmpty();
        assertThat(archives.archive(p.orderId(), now)).isFalse();
        // 매일 검증은 DB 날짜 기준이라 날짜를 과거로
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_REQUESTED_AT = NOW(6) - INTERVAL 30 DAY, WITHDRAWAL_SCHEDULED_AT = NOW(6) - INTERVAL 20 DAY, WITHDRAWN_AT = NOW(6) - INTERVAL 20 DAY WHERE MEMBER_ID = ?", m);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET PII_RETENTION_BASE_DT = CURDATE() - INTERVAL 20 DAY WHERE ORDER_ID = ?", p.orderId());
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET DELIVERED_AT = FIRST_SHIPPED_AT WHERE ORDER_ITEM_ID = ?", p.orderItemId());
        assertThat(orderChecks.check("WITHDRAWN_ORDER_PII", 100)).doesNotContain("ORD_ORDER:" + p.orderId());

        ActorContext.runAs(Actor.member(m), () -> claims.withdrawByMember(m, p.orderNo(), no));
        jdbc.update("UPDATE CLM_CLAIM SET COMPLETED_AT = NOW(6) - INTERVAL 3 DAY WHERE CLAIM_NO = ?", no);
        assertThat(orderChecks.check("WITHDRAWN_ORDER_PII", 100)).as("반품이 끝나고 며칠 지나도 남아 있으면 누락").contains("ORD_ORDER:" + p.orderId());
        assertThat(archives.archive(p.orderId(), now)).isTrue();
    }

    private Map<String, Object> claim(String claimNo) {
        return jdbc.queryForMap("SELECT * FROM CLM_CLAIM WHERE CLAIM_NO = ?", claimNo);
    }

    @Test
    @DisplayName("반품 신청: 접수 → 자동 승인(이력 2행)·귀책 고객, 남은 수량 초과 409, 철회 뒤 다시 신청, 도착 확인이 신청 상품을 채우고 클레임 완료 (CL-109 A·CL-111 A·CL-113 A·CL-115 A)")
    void returnRequestFlow() {
        Paid p = deliveredTwo();
        String c1 = requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND");
        assertThat(claim(c1)).containsEntry("CLAIM_STATUS_CD", "APPROVED").containsEntry("AUTO_APPROVAL_YN", "Y").containsEntry("APPLICANT_TYPE_CD", "MEMBER")
                .containsEntry("FAULT_PARTY_CD", "CUSTOMER").containsEntry("PICKUP_METHOD_CD", "CUSTOMER_SEND");
        assertThat(jdbc.queryForList("SELECT AFTER_STATUS_CD FROM CLM_CLAIM_STATUS_HIST WHERE CLAIM_ID = ? ORDER BY CLAIM_ROW_VER", String.class, claim(c1).get("CLAIM_ID")))
                .containsExactly("REQUESTED", "APPROVED");
        code(() -> requestReturn(p, 2, "SIMPLE_CHANGE_OF_MIND"), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);   // 진행 중 1벌 + 2벌 > 2벌
        ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, p.orderNo(), c1));
        assertThat(claim(c1)).containsEntry("CLAIM_STATUS_CD", "WITHDRAWN").containsEntry("WITHDRAWAL_ACTOR_TYPE_CD", "MEMBER");
        String c2 = requestReturn(p, 2, "DEFECTIVE");
        assertThat(claim(c2)).containsEntry("FAULT_PARTY_CD", "SELLER").containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", "SELLER_FAULT");
        giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
        assertThat(claim(c2)).containsEntry("CLAIM_STATUS_CD", "APPROVED");
        code(() -> ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, p.orderNo(), c2)), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
        giveBack(p, 1, 0, 1, LocalDateTime.of(2026, 12, 7, 11, 30), LocalDate.of(2026, 12, 7));
        assertThat(claim(c2)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
        assertThat(jdbc.queryForMap("SELECT APPROVED_QTY, ITEM_RESULT_CD, CONFIRMED_REASON_CD FROM CLM_CLAIM_ITEM WHERE CLAIM_ID = ?", claim(c2).get("CLAIM_ID")))
                .containsEntry("APPROVED_QTY", 2).containsEntry("ITEM_RESULT_CD", "APPROVED").containsEntry("CONFIRMED_REASON_CD", "DEFECTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_CLAIM WHERE ORDER_ID = ? AND APPLICANT_TYPE_CD = 'ADMIN_PROXY'", Integer.class, p.orderId())).isZero();
        assertThat(claims.viewForMember(MEMBER, p.orderNo()).claims()).hasSize(2);
        assertThat(claims.viewForMember(MEMBER, p.orderNo()).candidates()).isEmpty();
    }

    @Test
    @DisplayName("반품 사유 8개: 사이즈·색상·기타는 고객 귀책(7일), 불량·오배송·설명과 다름은 판매자 귀책, 배송 지연은 안 받음 (CL-110 A)")
    void returnReasons() {
        Paid p = deliveredTwo();
        Map<String, String> fault = Map.of("SIMPLE_CHANGE_OF_MIND", "CUSTOMER", "SIZE_TOO_SMALL", "CUSTOMER", "SIZE_TOO_LARGE", "CUSTOMER", "COLOR_DESIGN_DIFFERENT", "CUSTOMER",
                "OTHER", "CUSTOMER", "DEFECTIVE", "SELLER", "WRONG_DELIVERY", "SELLER", "MISREPRESENTATION", "SELLER");
        fault.forEach((reason, party) -> {
            String no = requestReturn(p, 1, reason);
            assertThat(claim(no)).containsEntry("FAULT_PARTY_CD", party);
            assertThat(jdbc.queryForMap("SELECT CUSTOMER_REASON_CD, WITHDRAWAL_BASIS_CD FROM CLM_CLAIM_ITEM WHERE CLAIM_ID = ?", claim(no).get("CLAIM_ID")))
                    .containsEntry("CUSTOMER_REASON_CD", reason).containsEntry("WITHDRAWAL_BASIS_CD", "SELLER".equals(party) ? "MISREPRESENTATION_3M" : "SIMPLE_CHANGE_7D");
            ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, p.orderNo(), no));
        });
        code(() -> requestReturn(p, 1, "DELIVERY_DELAY"), ErrorCode.WITHDRAWAL_RETURN_INVALID);
    }

    @Autowired com.shop.claim.service.ReturnListService returnList;

    private com.shop.claim.service.ReturnListService.Page returnPage(String status, String orderNo, boolean late, List<Long> scopes, LocalDate from, LocalDate to) {
        return returnList.list(new com.shop.claim.service.ReturnListService.Search(status, null, null, from, to, orderNo, null, late, false, scopes), 1, 50);
    }

    @Test
    @DisplayName("관리자 반품 목록: 도착 대기 → 7일 넘김 → 일부 받음 → 완료, 담당 창고만, 요약 건수 = 목록 건수, 철회 (IM-958 A)")
    void returnListForAdmin() {
        Paid p = deliveredTwo();
        String c1 = requestReturn(p, 1, "OTHER");
        ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, p.orderNo(), c1));
        String c2 = requestReturn(p, 2, "DEFECTIVE");
        var w = returnPage("WAITING", p.orderNo(), false, null, null, null);
        assertThat(w.totalCnt()).isEqualTo(1);
        long wh = ((Number) w.items().get(0).get("warehouseId")).longValue();
        assertThat(w.items().get(0)).containsEntry("claimNo", c2).containsEntry("statusCd", "WAITING").containsEntry("faultPartyCd", "SELLER")
                .containsEntry("requestedQty", 2).containsEntry("receivedQty", 0);
        assertThat(w.summary().waitingCnt()).isEqualTo(returnPage("WAITING", null, false, null, null, null).totalCnt()).isEqualTo(returnList.waitingCount(null));
        assertThat(returnPage("WAITING", p.orderNo(), false, List.of(wh), null, null).totalCnt()).isEqualTo(1);
        assertThat(returnPage("WAITING", p.orderNo(), false, List.of(wh + 1), null, null).totalCnt()).isZero();
        assertThat(returnPage(null, null, false, List.of(), null, null).totalCnt()).isZero();
        assertThat(returnPage("WITHDRAWN", p.orderNo(), false, null, null, null).items().get(0)).containsEntry("claimNo", c1).containsEntry("statusCd", "WITHDRAWN");
        // 12-07 신청: 12-14(7일째)는 아직 아니고 12-15(8일째)부터 늦음
        clock.set(LocalDateTime.of(2026, 12, 14, 23, 0));
        assertThat(returnPage(null, p.orderNo(), true, null, null, null).totalCnt()).isZero();
        clock.set(LocalDateTime.of(2026, 12, 15, 9, 0));
        assertThat(returnPage(null, p.orderNo(), true, null, null, null).totalCnt()).isEqualTo(1);
        giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 15));
        assertThat(returnPage("WAITING", p.orderNo(), false, null, null, null).items().get(0)).containsEntry("receivedQty", 1);
        giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 15));
        assertThat(returnPage("WAITING", p.orderNo(), false, null, null, null).totalCnt()).isZero();
        LocalDate d1 = LocalDate.of(2026, 12, 1), d2 = LocalDate.of(2026, 12, 15);
        assertThat(returnPage("COMPLETED", p.orderNo(), false, null, d2, d2).items().get(0)).containsEntry("statusCd", "COMPLETED");
        var done = returnPage("COMPLETED", null, false, null, d1, d2);
        assertThat(done.summary().monthCompletedCnt()).isEqualTo(done.totalCnt());
    }

    @Test
    @DisplayName("신청 없이 반품 확인하면 관리자 대리 신청을 만들어 완료 (CL-114 A), 배송 완료 + 8일째 신청은 409")
    void proxyAndDeadline() {
        Paid p = deliveredTwo();
        giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7));
        Map<String, Object> c = jdbc.queryForMap("SELECT * FROM CLM_CLAIM WHERE ORDER_ID = ?", p.orderId());
        assertThat(c).containsEntry("APPLICANT_TYPE_CD", "ADMIN_PROXY").containsEntry("CLAIM_STATUS_CD", "COMPLETED").containsEntry("REQUESTED_AT", LocalDateTime.of(2026, 12, 7, 11, 0));
        clock.set(LocalDateTime.of(2026, 12, 15, 9, 0));
        code(() -> requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND"), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
    }

    @Test
    @DisplayName("동시성: 같은 상품 2벌을 두 번 동시에 신청 → 하나만 되고 하나는 409 (주문 상품 상세 잠금)")
    void doubleRequest() throws Exception {
        Paid p = deliveredTwo();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<String> task = () -> { go.await(); try { requestReturn(p, 2, "SIMPLE_CHANGE_OF_MIND"); return "OK"; } catch (BusinessException e) { return e.code().name(); } };
        Future<String> a = ex.submit(task);
        Future<String> b = ex.submit(task);
        go.countDown();
        List<String> out = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
        ex.shutdown();
        assertThat(out).containsExactlyInAnyOrder("OK", "WITHDRAWAL_RETURN_NOT_ALLOWED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_CLAIM WHERE ORDER_ID = ?", Integer.class, p.orderId())).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 신청 없는 반품 확인이 재고 행을 잡고 반품 신청 행을 넣는 순간 같은 회원이 같은 상품을 새로 주문해도 교착 없이 둘 다 성공 (회원 → 재고 순서, STB-43)")
    void returnVersusNewOrderOfSameMember() throws Exception {
        for (int i = 0; i < 2; i++) {
            clock.set(NOW);
            Paid p = deliveredTwo();
            long ver = l(item(p.orderItemId()).get("ROW_VER"));
            OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                    "101동 1001호", "DOOR", null, null, null, null);
            List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 1));
            long amount = orders.quote(MEMBER, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
            com.shop.NotificationInsertHook.Race r = com.shop.NotificationInsertHook.race(com.shop.NotificationInsertHook.CLAIM, com.shop.NotificationInsertHook.Mode.PAUSE_BEFORE,
                    () -> asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0),
                            LocalDate.of(2026, 12, 7), "단순 변심", ver))),
                    () -> orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo());
            System.out.println("[STB-43] " + (i + 1) + "회차 반품=" + r.holder() + " 주문=" + r.intruder() + " 재시도=" + r.retries());
            assertThat(r.holder().error()).as("반품 확인").isNull();
            assertThat(r.intruder().error()).as("새 주문").isNull();
            assertThat(r.retries()).as("교착 재시도 없이").isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_CLAIM WHERE ORDER_ID = ?", Integer.class, p.orderId())).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("도서산간 (IM-993): 결제한 주문의 배송지를 제주로 바꾸면 409이고 주소가 그대로다. 막기 전에 제주로 결제된 주문은 출고되고, 서울로 바꿀 수도 있다")
    void remoteAreaAddress() {
        Paid p = paid(1);
        var jeju = new OrderCreateRequest.Address("이수령", "010-9876-5432", "63309", "제주특별자치도 제주시 첨단로 242", null, "2층", "DOOR", null, null, null, "5011010100");
        String before = jdbc.queryForObject("SELECT POSTAL_CODE_VAL FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", String.class, p.orderId());
        assertThatThrownBy(() -> asWorker(() -> holds.changeAddress(p.orderNo(), jeju, null, PHONE_ORDERER, orderVer(p.orderId()))))
                .isInstanceOfSatisfying(com.shop.common.web.BusinessException.class, e -> assertThat(e.code()).isEqualTo(com.shop.common.web.ErrorCode.DELIVERY_AREA_NOT_SUPPORTED));
        assertThat(jdbc.queryForObject("SELECT POSTAL_CODE_VAL FROM ORD_ORDER_DETAIL WHERE ORDER_ID = ?", String.class, p.orderId())).isEqualTo(before);
        jdbc.update("UPDATE ORD_ORDER_DETAIL SET POSTAL_CODE_VAL = '63309', ROAD_ADDR = '제주특별자치도 제주시 첨단로 242' WHERE ORDER_ID = ?", p.orderId());
        long w = ship(p, 1, NOW);
        assertThat(jdbc.queryForObject("SELECT s.POSTAL_CODE_VAL FROM DLV_SHIPMENT_WAYBILL w JOIN DLV_SHIPMENT s ON s.SHIPMENT_ID = w.SHIPMENT_ID WHERE w.SHIPMENT_WAYBILL_ID = ?", String.class, w)).isEqualTo("63309");
    }

    // ---------------------------------------------------------------- 반품 신청 중 자동 구매 확정 보류 (STB-59)

    private String status(Paid p) { return (String) item(p.orderItemId()).get("ORDER_ITEM_STATUS_CD"); }

    @Test
    @DisplayName("반품 신청 중인 상품은 자동 구매 확정하지 않는다: 신청하지 않은 주문은 확정하고, 고객이 철회하면 다음 배치에서 확정한다 (STB-59)")
    void autoConfirmWaitsForClaim() {
        Paid p = deliveredTwo();
        clock.set(NOW);
        Paid other = deliveredTwo();
        clock.set(LocalDateTime.of(2026, 12, 13, 9, 0));
        String no = requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND");
        clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
        assertThat(confirm.autoConfirm().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(status(p)).isEqualTo("DELIVERED");
        assertThat(status(other)).isEqualTo("PURCHASE_CONFIRMED");
        clock.set(LocalDateTime.of(2026, 12, 15, 12, 0));
        ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, p.orderNo(), no));
        clock.set(LocalDateTime.of(2026, 12, 16, 2, 0));
        confirm.autoConfirm();
        assertThat(status(p)).isEqualTo("PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("교환이 진행 중이면 자동 구매 확정하지 않는다: 예정일이 있는 상품도, 기준을 몰라 31일을 기다린 옛 상품도. 신청이 끝나면 확정한다 (OC-397 A)")
    void autoConfirmWaitsForExchange() {
        Paid p = deliveredTwo();
        clock.set(NOW);
        Paid old = deliveredTwo();
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = '2027-01-07', AUTO_PURCHASE_CONFIRM_BASIS_CD = 'MAX_PERIOD_EXCEPTION' WHERE ORDER_ITEM_ID = ?", old.orderItemId());
        clock.set(LocalDateTime.of(2026, 12, 13, 9, 0));
        requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND");
        requestReturn(old, 1, "SIMPLE_CHANGE_OF_MIND");
        // 교환 신청 화면은 2차라, 반품 신청으로 만든 행을 교환으로 바꿔 본다. 배치는 유형을 가리지 않는다
        assertThat(jdbc.update("UPDATE CLM_CLAIM SET CLAIM_TYPE_CD = 'EXCHANGE' WHERE ORDER_ID IN (?, ?) AND CLAIM_TYPE_CD = 'RETURN'", p.orderId(), old.orderId())).isEqualTo(2);
        clock.set(LocalDateTime.of(2027, 1, 20, 2, 0));
        confirm.autoConfirm();
        assertThat(status(p)).isEqualTo("DELIVERED");
        assertThat(status(old)).isEqualTo("DELIVERED");
        jdbc.update("UPDATE CLM_CLAIM SET CLAIM_TYPE_CD = 'RETURN' WHERE ORDER_ID IN (?, ?)", p.orderId(), old.orderId());
        for (Paid x : List.of(p, old)) {
            String no = jdbc.queryForObject("SELECT CLAIM_NO FROM CLM_CLAIM WHERE ORDER_ID = ?", String.class, x.orderId());
            ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, x.orderNo(), no));
        }
        clock.set(LocalDateTime.of(2027, 1, 21, 2, 0));
        confirm.autoConfirm();
        assertThat(status(p)).isEqualTo("PURCHASE_CONFIRMED");
        assertThat(status(old)).isEqualTo("PURCHASE_CONFIRMED");
    }

    /** 코트 M 2벌과 L 1벌을 한 주문으로 결제한 뒤. items는 SKU 순 출고 요청 상품 */
    record TwoLines(String orderNo, long orderId, long req, List<Map<String, Object>> items) {}

    private TwoLines paidTwoLines() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 2), new OrderCreateRequest.Line(2L, 1));
        long amount = orders.quote(MEMBER, SalesChannel.APP, new OrderCreateService.QuoteRequest("BUY_NOW", lines)).paymentAmt();
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
        List<Map<String, Object>> ris = jdbc.queryForList("SELECT ri.SHIPMENT_REQUEST_ITEM_ID, ri.ORDER_ITEM_ID, i.ORDER_ITEM_NO, i.ORDER_QTY FROM DLV_SHIPMENT_REQUEST_ITEM ri JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = ri.ORDER_ITEM_ID"
                + " WHERE ri.SHIPMENT_REQUEST_ID = ? ORDER BY i.SKU_ID", req);
        return new TwoLines(orderNo, orderId, req, ris);
    }

    @Test
    @DisplayName("나눠 배송: 먼저 도착한 상품만 보류 날수만큼 미뤄지고, 뒤에 도착한 상품은 도착한 날부터 새로 센다. 앞의 보류 날수는 붙지 않는다 (OC-400 A)")
    void holdOnSplitDelivery() {
        TwoLines o = paidTwoLines();
        long first = l(o.items().get(0).get("ORDER_ITEM_ID")), second = l(o.items().get(1).get("ORDER_ITEM_ID"));
        assertThat(asWorker(() -> work.release(o.req())).done()).isTrue();
        boxAndSend(o, 0);
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        deliverLast(o, LocalDateTime.of(2026, 12, 7, 10, 0));
        assertThat(item(first)).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        assertThat(item(second)).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPMENT_REQUESTED").containsEntry("AUTO_PURCHASE_CONFIRM_DUE_DT", null);
        clock.set(LocalDateTime.of(2026, 12, 8, 9, 0));
        asWorker(() -> holds.hold(o.orderNo(), "CUSTOMER_REQUEST", null, null, orderVer(o.orderId())));   // 출고 전 상품이 남아 실제 보류 화면으로 걸 수 있다
        clock.set(LocalDateTime.of(2026, 12, 12, 9, 0));
        asWorker(() -> holds.release(o.orderNo(), "REVIEW_CLEARED", null, null, orderVer(o.orderId()), 21));
        assertThat(String.valueOf(item(first).get("AUTO_PURCHASE_CONFIRM_DUE_DT"))).as("12-15 + 4일").isEqualTo("2026-12-19");
        assertThat(item(second)).containsEntry("AUTO_PURCHASE_CONFIRM_DUE_DT", null);
        boxAndSend(o, 1);
        clock.set(LocalDateTime.of(2026, 12, 14, 12, 0));
        deliverLast(o, LocalDateTime.of(2026, 12, 14, 10, 0));
        assertThat(String.valueOf(item(second).get("AUTO_PURCHASE_CONFIRM_DUE_DT"))).isEqualTo("2026-12-22");
        assertThat(item(second)).containsEntry("AUTO_PURCHASE_CONFIRM_BASIS_CD", "POLICY_AT_DELIVERY");
        assertThat(String.valueOf(item(first).get("AUTO_PURCHASE_CONFIRM_DUE_DT"))).isEqualTo("2026-12-19");
    }

    /** 한 줄만 담아 출발시킨다 */
    private void boxAndSend(TwoLines o, int line) {
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(o.req())));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(l(o.items().get(line).get("SHIPMENT_REQUEST_ITEM_ID")), ((Number) o.items().get(line).get("ORDER_QTY")).intValue())), "LARGE"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
    }

    private void deliverLast(TwoLines o, LocalDateTime at) {
        long w = jdbc.queryForObject("SELECT MAX(wi.SHIPMENT_WAYBILL_ID) FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID WHERE ri.SHIPMENT_REQUEST_ID = ?", Long.class, o.req());
        asWorker(() -> completion.markDelivered(w, at, "문 앞 배달"));
    }

    @Test
    @DisplayName("한 주문의 두 줄 가운데 한 줄만 반품 신청하면 다른 줄은 확정되고, 1개 반품이 끝나면 남은 것도 다음 배치에서 확정된다 (STB-59)")
    void autoConfirmPerItem() {
        TwoLines o = paidTwoLines();
        String orderNo = o.orderNo();
        long req = o.req();
        List<Map<String, Object>> ris = o.items();
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, ris.stream().map(r -> new PackLine(l(r.get("SHIPMENT_REQUEST_ITEM_ID")), ((Number) r.get("ORDER_QTY")).intValue())).toList(), "LARGE"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        long first = l(ris.get(0).get("ORDER_ITEM_ID")), second = l(ris.get(1).get("ORDER_ITEM_ID"));
        clock.set(LocalDateTime.of(2026, 12, 13, 9, 0));
        ActorContext.callAs(Actor.member(MEMBER), () -> claims.requestByMember(MEMBER, orderNo,
                List.of(new com.shop.claim.service.ReturnRequestService.Line((String) ris.get(0).get("ORDER_ITEM_NO"), 1, "SIMPLE_CHANGE_OF_MIND")), null));
        clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
        confirm.autoConfirm();
        assertThat(item(first)).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        assertThat(item(second)).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED");
        clock.set(LocalDateTime.of(2026, 12, 16, 10, 0));
        asWorker(() -> returns.confirm(first, 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 13, 9, 0), LocalDate.of(2026, 12, 16), "단순 변심", l(item(first).get("ROW_VER")))));
        clock.set(LocalDateTime.of(2026, 12, 17, 2, 0));
        confirm.autoConfirm();
        assertThat(item(first)).containsEntry("ORDER_ITEM_STATUS_CD", "PURCHASE_CONFIRMED").containsEntry("RETURNED_QTY", 1);
    }

    @Test
    @DisplayName("동시성: 배치가 대상을 고른 뒤 반품 신청이 저장돼도, 상품을 잠그고 다시 읽어 확정하지 않는다 (STB-59)")
    void autoConfirmVersusRequest() throws Exception {
        Paid p = deliveredTwo();
        clock.set(LocalDateTime.of(2026, 12, 14, 23, 59));
        ExecutorService ex = Executors.newFixedThreadPool(1);
        try {
            Future<BatchRunRow> run = new org.springframework.transaction.support.TransactionTemplate(txm).execute(t -> {
                requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND");   // 아직 저장이 끝나지 않아 배치의 첫 조회에는 보이지 않는다
                clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
                Future<BatchRunRow> f = ex.submit(() -> confirm.autoConfirm());
                boolean waited = false;
                for (int i = 0; i < 100 && !(waited = waiting() > 0); i++) sleep(150);
                assertThat(waited).as("배치가 주문 행을 기다림").isTrue();
                return f;
            });
            BatchRunRow r = run.get(60, TimeUnit.SECONDS);
            assertThat(r.failureCnt).isZero();
            assertThat(status(p)).isEqualTo("DELIVERED");
        } finally {
            ex.shutdown();
        }
    }

    /** 배송이 끝난 주문을 보류된 모습으로 만든다. 보류 화면은 출고 전 상품이 남은 주문만 받으므로 주문 칸만 채운다. 푸는 것은 실제 화면의 처리로 한다 */
    private void heldSince(Paid p, String at) {
        jdbc.update("UPDATE ORD_ORDER SET HELD_AT = ?, HOLD_REASON_CD = 'CUSTOMER_REQUEST', HOLD_RELEASED_AT = NULL, HOLD_RELEASE_REASON_CD = NULL, HOLD_RELEASED_BY_ADMIN_USER_ID = NULL WHERE ORDER_ID = ?", at, p.orderId());
    }

    private String dueAndBasis(Paid p) {
        return jdbc.queryForObject("SELECT CONCAT(AUTO_PURCHASE_CONFIRM_DUE_DT, ' ', AUTO_PURCHASE_CONFIRM_BASIS_CD) FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", String.class, p.orderItemId());
    }

    @Test
    @DisplayName("보류를 풀면 보류됐던 날수만큼 예정일이 미뤄진다: 두 번 보류하면 두 구간만 더하고, 같은 날 풀면 그대로, 보류 중에 도착했으면 도착한 날부터. 푼 다음 날 바로 확정되지 않고 반품 기한은 그대로 (OC-400 A)")
    void holdExtendsDue() {
        Paid p = deliveredTwo();   // 12-07 도착
        assertThat(dueAndBasis(p)).isEqualTo("2026-12-15 POLICY_AT_DELIVERY");
        heldSince(p, "2026-12-09 23:00:00");
        clock.set(LocalDateTime.of(2026, 12, 9, 23, 30));
        unhold(p, "REVIEW_CLEARED");
        assertThat(dueAndBasis(p)).as("같은 날").isEqualTo("2026-12-15 POLICY_AT_DELIVERY");
        heldSince(p, "2026-12-10 09:00:00");
        clock.set(LocalDateTime.of(2026, 12, 12, 9, 0));
        unhold(p, "REVIEW_CLEARED");
        assertThat(dueAndBasis(p)).isEqualTo("2026-12-17 HOLD_EXTENDED");
        code(() -> unhold(p, "REVIEW_CLEARED"), ErrorCode.ORDER_NOT_HELD);
        assertThat(dueAndBasis(p)).as("두 번 눌러도 한 번").isEqualTo("2026-12-17 HOLD_EXTENDED");
        heldSince(p, "2026-12-12 10:00:00");
        clock.set(LocalDateTime.of(2026, 12, 22, 9, 0));
        unhold(p, "REVIEW_CLEARED");
        assertThat(dueAndBasis(p)).as("2일 + 10일").isEqualTo("2026-12-27 HOLD_EXTENDED");
        clock.set(LocalDateTime.of(2026, 12, 23, 2, 0));
        confirm.autoConfirm();
        assertThat(status(p)).as("푼 다음 날 새벽").isEqualTo("DELIVERED");
        code(() -> requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND"), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);   // 도착 12-07 + 7일이 지남
        clock.set(LocalDateTime.of(2026, 12, 27, 2, 0));
        confirm.autoConfirm();
        assertThat(status(p)).isEqualTo("PURCHASE_CONFIRMED");

        clock.set(NOW);
        Paid q = deliveredTwo();
        heldSince(q, "2026-12-03 09:00:00");   // 도착보다 먼저 걸린 보류
        clock.set(LocalDateTime.of(2026, 12, 10, 9, 0));
        unhold(q, "REVIEW_CLEARED");
        assertThat(dueAndBasis(q)).as("12-07부터 3일").isEqualTo("2026-12-18 HOLD_EXTENDED");

        clock.set(NOW);
        Paid x = deliveredTwo();
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET AUTO_PURCHASE_CONFIRM_DUE_DT = '2027-01-07', AUTO_PURCHASE_CONFIRM_BASIS_CD = 'MAX_PERIOD_EXCEPTION' WHERE ORDER_ITEM_ID = ?", x.orderItemId());
        heldSince(x, "2026-12-10 09:00:00");
        clock.set(LocalDateTime.of(2026, 12, 12, 9, 0));
        unhold(x, "REVIEW_CLEARED");
        assertThat(dueAndBasis(x)).as("기준을 몰라 채운 상품은 미뤄져도 근거가 남는다").isEqualTo("2027-01-09 MAX_PERIOD_EXCEPTION");
        clock.set(LocalDateTime.of(2027, 1, 9, 2, 0));
        confirm.autoConfirm();
        assertThat(jdbc.queryForObject("SELECT STATUS_CHANGE_REASON_CN FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? AND AFTER_STATUS_CD = 'PURCHASE_CONFIRMED'", String.class, x.orderItemId())).contains("OC-397 A");
        confirm.autoConfirm();
        clock.set(LocalDateTime.of(2027, 1, 10, 2, 0));
        confirm.autoConfirm();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID = ? AND AFTER_STATUS_CD = 'PURCHASE_CONFIRMED'", Integer.class, x.orderItemId())).as("같은 날 두 번, 다음 날 또 돌려도 확정은 한 번").isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 두 관리자가 같은 보류를 동시에 풀어도 예정일은 한 번만 미뤄진다 (OC-400 A)")
    void concurrentRelease() throws Exception {
        Paid p = deliveredTwo();
        heldSince(p, "2026-12-08 09:00:00");
        clock.set(LocalDateTime.of(2026, 12, 13, 9, 0));
        long ver = orderVer(p.orderId());
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> f = java.util.stream.IntStream.range(0, 2).mapToObj(n -> ex.submit(() -> {
                go.await();
                try { asWorker(() -> holds.release(p.orderNo(), "REVIEW_CLEARED", null, null, ver, 21)); return "OK"; } catch (BusinessException e) { return e.code().name(); }
            })).toList();
            go.countDown();
            assertThat(List.of(f.get(0).get(60, TimeUnit.SECONDS), f.get(1).get(60, TimeUnit.SECONDS))).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
        } finally {
            ex.shutdown();
        }
        assertThat(dueAndBasis(p)).isEqualTo("2026-12-20 HOLD_EXTENDED");
    }

    @Test
    @DisplayName("동시성: 배치가 대상을 고른 뒤 주문 보류가 저장돼도, 주문을 잠그고 다시 읽어 확정하지 않는다 (OC-399 A)")
    void autoConfirmVersusHold() throws Exception {
        Paid p = deliveredTwo();
        clock.set(LocalDateTime.of(2026, 12, 15, 2, 0));
        ExecutorService ex = Executors.newFixedThreadPool(1);
        try {
            Future<BatchRunRow> run = new org.springframework.transaction.support.TransactionTemplate(txm).execute(t -> {
                // 보류 화면은 출고 전 상품이 남은 주문만 받는다. 같은 주문 행을 잠그고 같은 칸을 바꾸는 것만 흉내 낸다
                jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", p.orderId());
                jdbc.update("UPDATE ORD_ORDER SET HELD_AT = '2026-12-15 01:59:59', HOLD_REASON_CD = 'CUSTOMER_REQUEST', HOLD_RELEASED_AT = NULL, HOLD_RELEASE_REASON_CD = NULL WHERE ORDER_ID = ?", p.orderId());
                Future<BatchRunRow> f = ex.submit(() -> confirm.autoConfirm());
                boolean waited = false;
                for (int i = 0; i < 100 && !(waited = waiting() > 0); i++) sleep(150);
                assertThat(waited).as("배치가 주문 행을 기다림").isTrue();
                return f;
            });
            assertThat(run.get(60, TimeUnit.SECONDS).failureCnt).isZero();
            assertThat(status(p)).isEqualTo("DELIVERED");
        } finally {
            ex.shutdown();
        }
    }

    @Test
    @DisplayName("동시성: 구매 확정이 먼저 저장되는 동안 들어온 반품 신청은 기다렸다가 확정된 상품의 신청으로 저장된다. 둘 다 잃지 않는다 (OC-372 A)")
    void requestWaitsForConfirm() throws Exception {
        Paid p = deliveredTwo();
        clock.set(LocalDateTime.of(2026, 12, 14, 10, 0));
        ExecutorService ex = Executors.newFixedThreadPool(1);
        try {
            Future<String> req = new org.springframework.transaction.support.TransactionTemplate(txm).execute(t -> {
                jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_ID = ? FOR UPDATE", p.orderId());
                jdbc.queryForList("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ? FOR UPDATE", p.orderItemId());
                Future<String> f = ex.submit(() -> requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND"));
                boolean waited = false;
                for (int i = 0; i < 100 && !(waited = waiting() > 0); i++) sleep(150);
                assertThat(waited).as("신청이 확정이 잠근 행을 기다림").isTrue();
                ActorContext.runAs(Actor.member(MEMBER), () -> confirm.confirmByCustomer(MEMBER, p.orderNo(), p.orderItemNo()));
                return f;
            });
            req.get(60, TimeUnit.SECONDS);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_CLAIM WHERE ORDER_ID = ?", Integer.class, p.orderId())).isEqualTo(1);
            assertThat(status(p)).isEqualTo("PURCHASE_CONFIRMED");
        } finally {
            ex.shutdown();
        }
    }

    private int waiting() {
        try (java.sql.Connection c = java.sql.DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword());
             java.sql.ResultSet rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM information_schema.INNODB_TRX WHERE trx_state = 'LOCK WAIT'")) {
            rs.next();
            return rs.getInt(1);
        } catch (java.sql.SQLException e) { throw new IllegalStateException(e); }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); }
    }

    // ---------------------------------------------------------------- 오지 않는 반품 닫기 (STB-103)

    private static final String EVIDENCE = "12-22 고객과 통화: 보내지 않고 계속 입기로 함";

    private com.shop.claim.service.NotArrivedReturnService.Result checkNotArrived(Paid p, String claimNo, com.shop.claim.service.NotArrivedReturnService.Cause cause, String evidence) {
        long ver = notArrived.listByOrderNo(p.orderNo()).stream().filter(c -> c.claim().claimNo().equals(claimNo)).findFirst().orElseThrow().rowVersion();
        return asWorker(() -> notArrived.check(p.orderNo(), claimNo, cause, evidence, ver, "127.0.0.1"));
    }

    @Test
    @DisplayName("오지 않는 반품: 14일 전에는 못 닫고, 택배사·회사 탓이거나 모르면 확인만 남기며, 고객이 보내지 않은 것이 확인되면 닫는다. 돈과 재고는 그대로고 다음 배치에서 확정된다 (STB-103)")
    void closeNotArrived() {
        var customer = com.shop.claim.service.NotArrivedReturnService.Cause.CUSTOMER;
        Paid p = deliveredTwo();
        String no = requestReturn(p, 1, "DEFECTIVE");   // 12-07 신청
        clock.set(LocalDateTime.of(2026, 12, 21, 23, 0));
        code(() -> checkNotArrived(p, no, customer, EVIDENCE), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
        clock.set(LocalDateTime.of(2026, 12, 22, 9, 0));
        code(() -> checkNotArrived(p, no, customer, "          "), ErrorCode.WITHDRAWAL_RETURN_INVALID);
        code(() -> checkNotArrived(p, no, null, EVIDENCE), ErrorCode.WITHDRAWAL_RETURN_INVALID);
        var before = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY FROM INV_STOCK ORDER BY STOCK_ID");
        for (var cause : List.of(com.shop.claim.service.NotArrivedReturnService.Cause.CARRIER, com.shop.claim.service.NotArrivedReturnService.Cause.SELLER, com.shop.claim.service.NotArrivedReturnService.Cause.UNKNOWN)) {
            clock.set(clock.instant().atZone(KST).toLocalDateTime().plusMinutes(1));
            assertThat(checkNotArrived(p, no, cause, "택배사에 물어 찾는 중이라고 들음").closed()).isFalse();
        }
        assertThat(notArrived.listByOrderNo(p.orderNo())).singleElement().satisfies(c -> {
            assertThat(c.claim().claimStatusCd()).isEqualTo("APPROVED");
            assertThat(c.closeBlocked()).isNull();
            assertThat(c.checks()).extracting(x -> x.get("causeCd")).containsExactly("CARRIER", "SELLER", "UNKNOWN");
            assertThat(c.checks()).allSatisfy(x -> assertThat(x).containsEntry("resultCd", "KEPT").containsKeys("adminNm", "loggedAt"));
        });
        clock.set(LocalDateTime.of(2026, 12, 22, 10, 0));
        var r = checkNotArrived(p, no, customer, EVIDENCE);
        assertThat(r.closed()).isTrue();
        assertThat(r.claims()).singleElement().satisfies(c -> {
            assertThat(c.claim().claimStatusCd()).isEqualTo("REJECTED");
            assertThat(c.claim().rejectionReasonCd()).isEqualTo("NOT_ARRIVED");
            assertThat(c.claim().requestedAt()).isEqualTo(LocalDateTime.of(2026, 12, 7, 12, 0));
            assertThat(c.rejectionDetail()).isEqualTo(EVIDENCE);
            assertThat(c.closeBlocked()).isNotNull();
        });
        assertThat(jdbc.queryForMap("SELECT h.* FROM CLM_CLAIM_STATUS_HIST h JOIN CLM_CLAIM c ON c.CLAIM_ID = h.CLAIM_ID WHERE c.CLAIM_NO = ? ORDER BY h.CLAIM_ROW_VER DESC LIMIT 1", no))
                .containsEntry("AFTER_STATUS_CD", "REJECTED").containsEntry("STATUS_CHANGE_REASON_CD", "ADMIN_REJECTED").containsEntry("CREATED_BY", "21");
        assertThat(jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY FROM INV_STOCK ORDER BY STOCK_ID")).isEqualTo(before);
        assertThat(refunds(p.orderId())).isEmpty();
        code(() -> checkNotArrived(p, no, customer, EVIDENCE), ErrorCode.WITHDRAWAL_RETURN_NOT_ALLOWED);
        clock.set(LocalDateTime.of(2026, 12, 23, 2, 0));
        confirm.autoConfirm();
        assertThat(status(p)).isEqualTo("PURCHASE_CONFIRMED");
    }

    @Test
    @DisplayName("닫은 뒤 물건이 오면 바로 확인하지 못하고 처음 신청한 번호와 일시를 알려 준다. 그 일시로 대신 접수하면 7일이 지났어도 받고, 불량이면 불량으로 처리된다 (STB-103)")
    void arrivesAfterClosed() {
        Paid p = deliveredTwo();
        String no = requestReturn(p, 1, "DEFECTIVE");
        clock.set(LocalDateTime.of(2026, 12, 22, 10, 0));
        checkNotArrived(p, no, com.shop.claim.service.NotArrivedReturnService.Cause.CUSTOMER, EVIDENCE);
        clock.set(LocalDateTime.of(2026, 12, 24, 10, 0));
        LocalDateTime first = LocalDateTime.of(2026, 12, 7, 12, 0);
        assertThatThrownBy(() -> giveBack(p, 1, 0, 1, first, LocalDate.of(2026, 12, 24)))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getMessage()).contains(no, "2026-12-07 12:00"));
        assertThat(item(p.orderItemId())).containsEntry("RETURNED_QTY", 0);
        String again = proxyReturn(p, 1, "DEFECTIVE", first);
        giveBack(p, 1, 0, 1, first, LocalDate.of(2026, 12, 24));
        assertThat(item(p.orderItemId())).containsEntry("RETURNED_QTY", 1);
        assertThat(notArrived.listByOrderNo(p.orderNo())).extracting(c -> c.claim().claimNo() + c.claim().claimStatusCd()).containsExactlyInAnyOrder(no + "REJECTED", again + "COMPLETED");
        assertThat(refunds(p.orderId())).hasSize(1);
    }

    @Test
    @DisplayName("2개 가운데 1개만 온 신청은 오지 않은 1개만 닫아 완료로 끝난다. 철회 기간이 남은 고객은 닫은 뒤에도 다시 신청할 수 있다 (STB-103)")
    void closePartlyArrived() {
        Paid p = deliveredTwo();
        String no = requestReturn(p, 2, "SIMPLE_CHANGE_OF_MIND");
        clock.set(LocalDateTime.of(2026, 12, 10, 10, 0));
        giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 12, 0), LocalDate.of(2026, 12, 10));
        clock.set(LocalDateTime.of(2026, 12, 22, 10, 0));
        assertThat(checkNotArrived(p, no, com.shop.claim.service.NotArrivedReturnService.Cause.CUSTOMER, EVIDENCE).claims()).singleElement()
                .satisfies(c -> assertThat(c.claim().claimStatusCd()).isEqualTo("COMPLETED"));
        assertThat(jdbc.queryForMap("SELECT i.* FROM CLM_CLAIM_ITEM i JOIN CLM_CLAIM c ON c.CLAIM_ID = i.CLAIM_ID WHERE c.CLAIM_NO = ?", no))
                .containsEntry("APPROVED_QTY", 1).containsEntry("REJECTED_QTY", 1).containsEntry("ITEM_RESULT_CD", "PARTIALLY_APPROVED");
        // 배송 완료를 늦춰 철회 기간이 남은 모양으로 만든다
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET DELIVERED_AT = '2026-12-20 10:00:00', AUTO_PURCHASE_CONFIRM_DUE_DT = '2026-12-28' WHERE ORDER_ITEM_ID = ?", p.orderItemId());
        assertThat(requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND")).startsWith("C");
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET DELIVERED_AT = '2026-12-07 10:00:00' WHERE ORDER_ITEM_ID = ?", p.orderItemId());
    }

    @Test
    @DisplayName("동시성: 닫기와 도착 확인, 닫기와 고객 철회가 겹치면 하나만 된다 (STB-103)")
    void closeRaces() throws Exception {
        for (int i = 0; i < 4; i++) {
            clock.set(NOW);
            Paid p = deliveredTwo();
            String no = requestReturn(p, 1, "SIMPLE_CHANGE_OF_MIND");
            clock.set(LocalDateTime.of(2026, 12, 22, 10, 0));
            long ver = notArrived.listByOrderNo(p.orderNo()).getFirst().rowVersion(), itemVer = l(item(p.orderItemId()).get("ROW_VER"));
            boolean arrival = i % 2 == 0;
            ExecutorService ex = Executors.newFixedThreadPool(2);
            CountDownLatch go = new CountDownLatch(1);
            Future<String> a = ex.submit(() -> { go.await(); try { asWorker(() -> notArrived.check(p.orderNo(), no, com.shop.claim.service.NotArrivedReturnService.Cause.CUSTOMER, EVIDENCE, ver, "127.0.0.1")); return "OK"; }
                    catch (BusinessException e) { return e.code().name(); } });
            Future<String> b = ex.submit(() -> { go.await(); try {
                if (arrival) asWorker(() -> returns.confirm(p.orderItemId(), 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 12, 0), LocalDate.of(2026, 12, 22), "단순 변심", itemVer)));
                else ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, p.orderNo(), no));
                return "OK"; } catch (BusinessException e) { return e.code().name(); } });
            go.countDown();
            List<String> out = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
            ex.shutdown();
            assertThat(out).as((arrival ? "도착 " : "철회 ") + out).containsOnlyOnce("OK");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_CLAIM_STATUS_HIST h JOIN CLM_CLAIM c ON c.CLAIM_ID = h.CLAIM_ID WHERE c.CLAIM_NO = ?", Integer.class, no)).isEqualTo(3);
        }
    }

    /** 규칙마다 상태, 위반 수, 표본. 다른 시험 자료가 걸려도 앞뒤를 견준다 */
    private Map<String, Object> sums(Runnable between, String ruleCd) {
        Map<String, Object> m = com.shop.batch.SumCheckProbe.run(sumChecks, com.shop.batch.SumCheckProbe.ALL.stream().filter(r -> r.code().equals(ruleCd)).findFirst().orElseThrow(),
                clock.instant().atZone(KST).toLocalDateTime(), between);
        return Map.of("status", m.get("status"), "violations", m.get("violations"), "rows", m.getOrDefault("rows", List.of()));
    }

    @Test
    @DisplayName("합계 검증이 앞 구간을 읽은 뒤 고객이 주문을 취소해 환불까지 끝나도 거짓 위반이 없고, 다음 검증에서도 맞다 (STB-52)")
    void sumChecksWhileCanceling() {
        for (String rule : List.of("STOCK_LEDGER_SUM", "PAYMENT_CANCELED_SUM", "REFUND_PENDING_SUM")) {
            Paid p = paid(1);
            Map<String, Object> before = sums(null, rule);
            assertThat(sums(() -> cancelAsMember(p.orderNo()), rule)).as(rule).isEqualTo(before);
            assertThat(orderStatus(p.orderId())).isEqualTo("ALL_CANCELED");
            assertThat(refunds(p.orderId())).hasSize(1);
            for (var r : com.shop.batch.SumCheckProbe.ALL) assertThat(sums(null, r.code()).get("rows").toString()).as(r.code()).doesNotContain("PAY_PAYMENT:" + p.paymentId(), "ORD_ORDER_ITEM:" + p.orderItemId());
            assertThat(sums(null, rule)).as(rule + " 다음 검증").isEqualTo(before);
        }
    }

    @Test
    @DisplayName("합계 검증이 앞 구간을 읽은 뒤 반품이 도착해 재고, 주문, 환불이 함께 바뀌어도 거짓 위반이 없고, 다음 검증에서도 맞다 (STB-52)")
    void sumChecksWhileReturning() {
        Paid p = deliveredTwo();
        for (int i = 0; i < 2; i++) {
            String rule = List.of("RETURN_THREE_WAY", "STOCK_LEDGER_SUM").get(i);
            int minute = i * 10;
            Map<String, Object> before = sums(null, rule);
            assertThat(sums(() -> giveBack(p, 1, 1, 0, LocalDateTime.of(2026, 12, 7, 11, minute), LocalDate.of(2026, 12, 7)), rule)).as(rule).isEqualTo(before);
            assertThat(item(p.orderItemId())).containsEntry("RETURNED_QTY", i + 1);
            for (var r : com.shop.batch.SumCheckProbe.ALL)
                assertThat(sums(null, r.code()).get("rows").toString()).as(r.code()).doesNotContain("ORD_ORDER_ITEM:" + p.orderItemId());
            assertThat(sums(null, rule)).as(rule + " 다음 검증").isEqualTo(before);
        }
    }
}
