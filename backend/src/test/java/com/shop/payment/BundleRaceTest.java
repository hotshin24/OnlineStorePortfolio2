package com.shop.payment;

import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.common.crypto.FieldCipher;
import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.delivery.service.WarehouseWorkService.ShortageResult;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.payment.service.RefundProcessor;
import com.shop.payment.service.RefundProcessor.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 결품·환불·PG 취소 (IM-81 A~IM-96 A). 회원 1(PLATINUM)이 코트 블랙 M(SKU 1)을 카드로 결제한 뒤 창고 작업자(관리자 7)가 피킹 결품을 알린다.
 * 같은 트랜잭션에서 배송·재고·주문·환불 요청이 바뀌고, 커밋 뒤 환불 처리기가 가짜 PG(FakePgClient)에 취소를 보낸다.
 * 시각은 2026-12-06(일) 12:00 KST 고정이라 정책값 시각이 지나야 하는 조회·재시도는 테스트가 예정 일시를 SQL로 당긴다.
 * 모두 커밋되므로 테스트가 끝나면 이번에 만든 행을 지우고 현재고·작업 행을 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, BundleRaceTest.FixedClock.class})
class BundleRaceTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final long MEMBER = 1;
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
    @Autowired RefundProcessor refunds;
    @Autowired FakePgClient pg;

    long maxOrderId;
    long maxShipmentId;
    long maxExceptionId;
    long maxLedgerId;
    long maxRunId;
    List<Map<String, Object>> savedStock;
    List<Map<String, Object>> savedJobs;

    @BeforeEach
    void save() {
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        maxShipmentId = jdbc.queryForObject("SELECT COALESCE(MAX(SHIPMENT_ID), 0) FROM DLV_SHIPMENT", Long.class);
        maxExceptionId = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_EXCEPTION_ID), 0) FROM INV_STOCK_EXCEPTION", Long.class);
        maxLedgerId = jdbc.queryForObject("SELECT COALESCE(MAX(STOCK_LEDGER_ID), 0) FROM INV_STOCK_LEDGER", Long.class);
        maxRunId = jdbc.queryForObject("SELECT COALESCE(MAX(BATCH_RUN_ID), 0) FROM SYS_BATCH_RUN", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
        savedJobs = jdbc.queryForList("SELECT * FROM SYS_BATCH_JOB WHERE JOB_CD IN ('PAY_REFUND_PROCESS', 'PAY_CANCEL_INQUIRY')");
    }

    @AfterEach
    void restore() {
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedgerId);   // 판매 출고·피킹 결품 실사 조정 (예외 FK보다 먼저)
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExceptionId);
        jdbc.update("DELETE wi FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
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
            jdbc.update("UPDATE SYS_BATCH_JOB SET LOCK_EXPIRES_AT = ?, LOCK_OWNER_INSTANCE_NM = ?, CURRENT_BATCH_RUN_ID = ?, UPDATED_BY_TYPE_CD = ?,"
                            + " UPDATED_BY = ?, UPDATED_AT = ? WHERE BATCH_JOB_ID = ?",
                    j.get("LOCK_EXPIRES_AT"), j.get("LOCK_OWNER_INSTANCE_NM"), j.get("CURRENT_BATCH_RUN_ID"), j.get("UPDATED_BY_TYPE_CD"),
                    j.get("UPDATED_BY"), j.get("UPDATED_AT"), j.get("BATCH_JOB_ID"));
    }

    // ---------------------------------------------------------------- 도우미

    record Paid(long orderId, String orderNo, String paymentNo, long paymentId) {
        String cancelNo(int sn) {
            return paymentNo + "-C" + String.format("%03d", sn);
        }
    }

    /** 회원 1이 (SKU, 수량) 줄로 주문하고 카드로 결제한다. 화면 금액은 서버가 계산한 금액으로 다시 보낸다 (IM-50 A) */
    private Paid paidOrder(long... skuQty) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("시험주문", "010-0000-0000", "06236", "서울특별시 강남구 시험로 1", null,
                "시험동", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = new ArrayList<>();
        for (int i = 0; i < skuQty.length; i += 2) lines.add(new OrderCreateRequest.Line(skuQty[i], (int) skuQty[i + 1]));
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
        return new Paid(jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo), orderNo, paymentNo,
                jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", Long.class, paymentNo));
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static String notice() {
        return "N" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
    }

    /** 주문의 출고 요청 상품 ID (주문 상품 순) */
    private List<Long> requestItems(long orderId) {
        return jdbc.queryForList("SELECT ri.SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM ri JOIN DLV_SHIPMENT_REQUEST r"
                + " ON r.SHIPMENT_REQUEST_ID = ri.SHIPMENT_REQUEST_ID WHERE r.ORDER_ID = ? ORDER BY ri.ORDER_ITEM_ID", Long.class, orderId);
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

    private ShortageResult shortage(long itemId, int qty, String noticeNo) {
        return asWorker(() -> work.reportPickShortage(itemId, qty, noticeNo));
    }

    private Map<String, Object> refundOf(long itemId) {
        return jdbc.queryForMap("SELECT * FROM PAY_REFUND_REQUEST WHERE SOURCE_SHIPMENT_REQUEST_ITEM_ID = ? ORDER BY REFUND_REQUEST_ID DESC LIMIT 1", itemId);
    }

    private Map<String, Object> cancel(String cancelNo) {
        return jdbc.queryForMap("SELECT c.*, d.PG_RESULT_CODE_RAW_VAL, d.MANUAL_CHECK_REQUIRED_YN, d.REFUND_MANUAL_CHECK_REASON_CD, d.REFUND_BASE_DT AS D_BASE_DT,"
                + " d.REFUND_DUE_DT AS D_DUE_DT, d.REFUND_FULFILLED_AT FROM PAY_PAYMENT_REFUND c JOIN PAY_PAYMENT_REFUND_DETAIL d"
                + " ON d.PAYMENT_REFUND_ID = c.PAYMENT_REFUND_ID WHERE c.CANCEL_NO = ?", cancelNo);
    }

    private long cancelId(String cancelNo) {
        return jdbc.queryForObject("SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", Long.class, cancelNo);
    }

    private Map<String, Object> payment(long paymentId) {
        return jdbc.queryForMap("SELECT * FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", paymentId);
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Autowired com.shop.order.service.OrderCancelService customer;

    @Test
    void customerCancelDuringDispatch() throws Exception {
        Paid p = paidOrder(1, 1);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, p.orderId());
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID=?", Long.class, p.orderId());
        long item = requestItems(p.orderId()).getFirst();
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow shipment = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(shipment.shipmentId, List.of(new PackLine(item, 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });

        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var ship = pool.submit(() -> {
                start.await(15, java.util.concurrent.TimeUnit.SECONDS);
                return asWorker(() -> work.dispatch(shipment.shipmentId)).done();
            });
            var cancel = pool.submit(() -> {
                start.await(15, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    ActorContext.callAs(Actor.member(MEMBER), () -> { customer.cancelByCustomer(MEMBER, p.orderNo()); return null; });
                    return null;
                } catch (BusinessException e) { return e.code(); }
            });
            assertThat(ship.get(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(cancel.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(ErrorCode.ORDER_NOT_CANCELABLE);
        }
        assertThat(jdbc.queryForMap("SELECT d.ORDER_ITEM_STATUS_CD,d.CANCELED_QTY FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i USING(ORDER_ITEM_ID) WHERE i.ORDER_ID=?", p.orderId()))
                .containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("CANCELED_QTY", 0);
        assertThat(count("SELECT SHIPPED_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID=?", item)).isOne();
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID=?", shipment.shipmentId)).isOne();
        assertThat(count("SELECT NORMAL_DELTA_QTY FROM INV_STOCK_LEDGER WHERE SHIPMENT_ID=?", shipment.shipmentId)).isEqualTo(-1);
        assertThat(count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID=?", p.orderId())).isZero();
        assertThat(l(payment(p.paymentId()).get("PG_CANCELED_AMT"))).isZero();
    }

    @Test
    void automaticRetryOverlapsInquiryBatch() throws Exception {
        Paid p = paidOrder(1, 2);
        String cno = p.cancelNo(1), ref = notice();
        long item = requestItems(p.orderId()).getFirst();
        pg.prepareCancel(cno, r -> { throw new PgDeclinedException("NOT_CANCELABLE_AMOUNT", "시험 거절"); });
        shortage(item, 1, ref);
        long amount = l(refundOf(item).get("REFUND_TOTAL_AMT"));
        assertThat(amount).isPositive();
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isEqualTo(amount);
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT=? WHERE CANCEL_NO=?", NOW.minusSeconds(1), cno);
        CountDownLatch sent = new CountDownLatch(1), release = new CountDownLatch(1);
        var response = new java.util.concurrent.atomic.AtomicReference<com.shop.payment.pg.PgCancel>();
        pg.prepareCancel(cno, r -> {
            response.set(FakePgClient.doneCancel(r, OffsetDateTime.now()));
            sent.countDown();
            try {
                if (!release.await(30, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("조회 대기 초과");
            } catch (InterruptedException e) { throw new IllegalStateException(e); }
            return response.get();
        });
        pg.prepareCancelInquiry(cno, q -> response.get());
        long id = cancelId(cno);
        try (var pool = Executors.newSingleThreadExecutor()) {
            Future<Result> retry = pool.submit(() -> refunds.retryCancel(id));
            try {
                assertThat(sent.await(15, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_INQUIRY_AT=? WHERE CANCEL_NO=?", NOW.minusSeconds(1), cno);
                assertThat(refunds.inquireAndRetryCancels().batchRunStatusCd).isEqualTo("SUCCEEDED");
                assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "COMPLETED").containsEntry("INQUIRY_CNT", 1);
                assertThat(l(payment(p.paymentId()).get("PG_CANCELED_AMT"))).isEqualTo(amount);
            } finally { release.countDown(); }
            retry.get(15, java.util.concurrent.TimeUnit.SECONDS);
        }
        assertThat(pg.cancelCalls(cno)).isEqualTo(2);
        assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "COMPLETED").containsEntry("RETRY_CNT", 1);
        assertThat(count("SELECT COUNT(*) FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID=?", p.paymentId())).isOne();
        assertThat(refundOf(item)).containsEntry("REFUND_REQUEST_STATUS_CD", "COMPLETED");
        assertThat(l(payment(p.paymentId()).get("PG_CANCELED_AMT"))).isEqualTo(amount);
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isZero();
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE ?", "DLV_PICK:" + item + ":" + ref + ":%")).isOne();
    }
}
