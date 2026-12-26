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
import com.shop.delivery.service.WarehouseWorkService.WorkResult;
import com.shop.order.domain.OrderView;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderQueryService;
import com.shop.payment.domain.CancelBalance;
import com.shop.payment.domain.TaxSplit;
import com.shop.payment.domain.TaxUsed;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgCancel;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.pg.PgPayment;
import com.shop.payment.pg.PgUnknownResultException;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.payment.service.RefundProcessor;
import com.shop.payment.service.RefundProcessor.Result;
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
import java.time.OffsetDateTime;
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
 * 결품·환불·PG 취소 (IM-81 A~IM-96 A). 회원 1(PLATINUM)이 코트 블랙 M(SKU 1)을 카드로 결제한 뒤 창고 작업자(관리자 7)가 피킹 결품을 알린다.
 * 같은 트랜잭션에서 배송·재고·주문·환불 요청이 바뀌고, 커밋 뒤 환불 처리기가 가짜 PG(FakePgClient)에 취소를 보낸다.
 * 시각은 2026-12-06(일) 12:00 KST 고정이라 정책값 시각이 지나야 하는 조회·재시도는 테스트가 예정 일시를 SQL로 당긴다.
 * 모두 커밋되므로 테스트가 끝나면 이번에 만든 행을 지우고 현재고·작업 행을 되돌린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, RefundTest.FixedClock.class})
class RefundTest {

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
    @Autowired OrderQueryService orderQuery;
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
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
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
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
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

    private long itemPaymentAmt(long orderId, int sn) {
        return jdbc.queryForObject("SELECT ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ID = ? ORDER BY ORDER_ITEM_SN LIMIT 1 OFFSET " + (sn - 1),
                Long.class, orderId);
    }

    private static java.sql.Date day(int d) {
        return java.sql.Date.valueOf(LocalDate.of(2026, 12, d));
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    // ---------------------------------------------------------------- 결품 한 번

    @Test
    @DisplayName("일부 결품: 요청 상품 결품 수량·횟수, 재고 확보 해제 + 현장 발견 예외, 주문 취소 수량·공급 곤란 사유, 환불 요청 → PG 취소 완료")
    void oneShortage() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        long stock1Allocated = jdbc.queryForObject("SELECT ALLOCATED_QTY FROM INV_STOCK WHERE STOCK_ID = 1", Long.class);
        long stock1Normal = jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_STOCK WHERE STOCK_ID = 1", Long.class);
        long stock1Orderable = jdbc.queryForObject("SELECT GENERAL_ORDERABLE_QTY FROM INV_STOCK WHERE STOCK_ID = 1", Long.class);
        String no = notice();
        ShortageResult r = shortage(item, 1, no);
        String key = "DLV_PICK:" + item + ":" + no;

        assertThat(r.done()).isTrue();
        assertThat(r.shortageKey()).isEqualTo(key);
        assertThat(r.requestStatusCd()).isEqualTo("READY");   // 남은 1벌이 있어 요청 상태 그대로
        assertThat(jdbc.queryForMap("SELECT OUT_OF_STOCK_QTY, OUT_OF_STOCK_EVENT_CNT, LAST_OUT_OF_STOCK_REASON_CD, LAST_OUT_OF_STOCK_CONFIRMED_AT, ROW_VER"
                + " FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", item))
                .containsEntry("OUT_OF_STOCK_QTY", 1).containsEntry("OUT_OF_STOCK_EVENT_CNT", 1)
                .containsEntry("LAST_OUT_OF_STOCK_REASON_CD", "PICKING_SHORTAGE").containsEntry("LAST_OUT_OF_STOCK_CONFIRMED_AT", NOW);
        // 재고: 할당 확보 1 해제(사유 결품, 같은 키) + 정상 −1 실사 조정 원장(피킹 결품) + 현장 발견 예외, 일반 주문 가능 그대로 (IC-518 B, IM-84 A를 바꿈)
        assertThat(jdbc.queryForObject("SELECT CONCAT(e.RELEASE_REASON_CD, ':', e.BEFORE_STATUS_CD, ':', e.EVENT_QTY) FROM INV_STOCK_COMMITMENT_EVENT e"
                + " WHERE e.EVENT_KEY_VAL = ?", String.class, key)).isEqualTo("OUT_OF_STOCK:ALLOCATED:1");
        assertThat(jdbc.queryForObject("SELECT ALLOCATED_QTY FROM INV_STOCK WHERE STOCK_ID = 1", Long.class)).isEqualTo(stock1Allocated - 1);
        assertThat(jdbc.queryForObject("SELECT NORMAL_QTY FROM INV_STOCK WHERE STOCK_ID = 1", Long.class)).isEqualTo(stock1Normal - 1);
        assertThat(jdbc.queryForObject("SELECT GENERAL_ORDERABLE_QTY FROM INV_STOCK WHERE STOCK_ID = 1", Long.class)).isEqualTo(stock1Orderable);
        long exId = jdbc.queryForObject("SELECT STOCK_EXCEPTION_ID FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", Long.class, maxExceptionId);
        assertThat(jdbc.queryForMap("SELECT * FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL = ?", key + ":1"))
                .containsEntry("STOCK_ID", 1L).containsEntry("STOCK_LEDGER_REASON_CD", "STOCKTAKE_ADJUSTMENT")
                .containsEntry("ADJUSTMENT_DETAIL_REASON_CD", "PICK_SHORTAGE").containsEntry("NORMAL_DELTA_QTY", -1)
                .containsEntry("STOCK_EXCEPTION_ID", exId).containsEntry("REQUESTED_BY_ADMIN_USER_ID", 7L).containsEntry("APPROVAL_THRESHOLD_QTY", 10)
                .containsEntry("BUSINESS_DT", day(6)).containsEntry("CREATED_BY_TYPE_CD", "ADMIN");
        assertThat(jdbc.queryForMap("SELECT APPROVED_BY_ADMIN_USER_ID FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL = ?", key + ":1").get("APPROVED_BY_ADMIN_USER_ID")).isNull();
        assertThat(jdbc.queryForMap("SELECT STOCK_EXCEPTION_TYPE_CD, STOCK_EXCEPTION_STATUS_CD, STOCK_ID, HANDLING_CN FROM INV_STOCK_EXCEPTION"
                + " WHERE STOCK_EXCEPTION_ID > ?", maxExceptionId))
                .containsEntry("STOCK_EXCEPTION_TYPE_CD", "FIELD_DISCOVERY").containsEntry("STOCK_EXCEPTION_STATUS_CD", "CHECKING")
                .containsEntry("STOCK_ID", 1L).containsEntry("HANDLING_CN", "결품 1개 (" + key + ")");
        // 주문: 취소 1, 공급 곤란 사유만(통지 일시는 비움), 상태 그대로라 이력 없음 (IM-88 A, OC-168 A)
        Map<String, Object> d = jdbc.queryForMap("SELECT d.* FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID"
                + " WHERE i.ORDER_ID = ?", p.orderId());
        assertThat(d).containsEntry("CANCELED_QTY", 1).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPMENT_REQUESTED")
                .containsEntry("SUPPLY_DIFFICULTY_REASON_CD", "OUT_OF_STOCK");
        assertThat(d.get("SUPPLY_DIFFICULTY_NOTIFIED_AT")).isNull();
        assertThat(count("SELECT COUNT(*) FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = h.ORDER_ITEM_ID"
                + " WHERE i.ORDER_ID = ? AND h.STATUS_CHANGE_REASON_CD = 'OUT_OF_STOCK_CANCELED'", p.orderId())).isZero();
        // 환불: 분담액 × 1 ÷ 2 버림, 기산일 = 결제 완료일 12-06(일), 기한 = 3영업일 12-09(수), 커밋 뒤 PG 취소 완료
        long amt = Math.floorDiv(itemPaymentAmt(p.orderId(), 1), 2);
        Map<String, Object> rr = refundOf(item);
        assertThat(rr).containsEntry("REFUND_REQUEST_KEY_VAL", "OOS:" + item + ":1").containsEntry("PAYMENT_REFUND_REASON_CD", "OUT_OF_STOCK_REFUND")
                .containsEntry("OUT_OF_STOCK_PROCESS_KEY_VAL", key).containsEntry("REFUND_REQUEST_STATUS_CD", "COMPLETED")
                .containsEntry("REFUND_BASE_DT", day(6)).containsEntry("REFUND_DUE_DT", day(9))
                .containsEntry("TARGET_PAYMENT_ID", p.paymentId());
        assertThat(l(rr.get("REFUND_TOTAL_AMT"))).isEqualTo(amt);
        assertThat(l(rr.get("PAYMENT_REFUND_COMPLETED_AMT"))).isEqualTo(amt);
        Map<String, Object> c = cancel(p.cancelNo(1));
        assertThat(c).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "COMPLETED").containsEntry("REFUND_EXECUTION_REASON_CD", "OUT_OF_STOCK_REFUND")
                .containsEntry("REFUND_METHOD_CD", "PG_CANCEL").containsEntry("PG_RESULT_CODE_RAW_VAL", "DONE").containsEntry("REFUND_FULFILLED_AT", NOW)
                .containsEntry("D_DUE_DT", day(9)).containsEntry("PG_CANCEL_TRANSACTION_NO", "txcl_" + p.cancelNo(1));
        assertThat(c.get("NEXT_INQUIRY_AT")).isNull();
        assertThat(l(c.get("REFUND_AMT"))).isEqualTo(amt);
        long supply = Math.round(amt / 1.1);   // 과세 상품 (IM-91 B)
        assertThat(l(c.get("TAXABLE_SUPPLY_AMT"))).isEqualTo(supply);
        assertThat(l(c.get("VAT_AMT"))).isEqualTo(amt - supply);
        assertThat(l(c.get("TAX_EXEMPT_AMT"))).isZero();
        Map<String, Object> pay = payment(p.paymentId());
        assertThat(l(pay.get("PG_CANCELED_AMT"))).isEqualTo(amt);
        assertThat(l(pay.get("REFUND_PENDING_AMT"))).isZero();
        assertThat(pay.get("PAYMENT_REFUND_STATUS_CD")).isEqualTo("PARTIAL");
        assertThat(pg.cancelCalls(p.cancelNo(1))).isEqualTo(1);
        // 결품 환불이 완료되면 환불 완료 안내 1건 (알림 NT-60 A, 구현 IM-407 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class,
                "PAY_REFUND_COMPLETED:" + rr.get("REFUND_REQUEST_ID"))).isEqualTo(1);
    }

    @Test
    @DisplayName("전량 결품: 주문 상품 결품 취소·이력, 주문 전체 취소, 출고 요청 취소(사유 결품)·이력 원인, 환불 = 분담액 + 순 배송비, 마지막 취소가 남은 과세 값 전부")
    void fullShortageCancelsAll() {
        Paid p = paidOrder(1, 1);
        long item = requestItems(p.orderId()).get(0);
        String no = notice();
        String key = "DLV_PICK:" + item + ":" + no;
        ShortageResult r = shortage(item, 1, no);

        assertThat(r.requestStatusCd()).isEqualTo("CANCELED");
        assertThat(count("SELECT NORMAL_DELTA_QTY FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL = ?", key + ":1")).isEqualTo(-1);
        Map<String, Object> req = jdbc.queryForMap("SELECT * FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", p.orderId());
        assertThat(req).containsEntry("SHIPMENT_REQUEST_CANCEL_REASON_CD", "OUT_OF_STOCK").containsEntry("CANCELED_AT", NOW);
        assertThat(jdbc.queryForObject("SELECT CONCAT(HISTORY_EVENT_TYPE_CD, ':', BEFORE_STATUS_CD, '>', AFTER_STATUS_CD, ':', STATUS_CHANGE_REASON_CD, ':',"
                        + " SOURCE_SHIPMENT_REQUEST_ITEM_ID, ':', OUT_OF_STOCK_PROCESS_KEY_VAL) FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID = ?"
                        + " ORDER BY SHIPMENT_STATUS_HIST_ID DESC LIMIT 1", String.class, req.get("SHIPMENT_REQUEST_ID")))
                .isEqualTo("STATUS_CHANGED:READY>CANCELED:OUT_OF_STOCK:" + item + ":" + key);
        assertThat(jdbc.queryForObject("SELECT CONCAT(h.BEFORE_STATUS_CD, '>', h.AFTER_STATUS_CD, ':', h.SOURCE_SHIPMENT_REQUEST_ITEM_ID, ':', h.CHANGE_CANCELED_QTY, ':',"
                        + " h.OUT_OF_STOCK_PROCESS_KEY_VAL) FROM ORD_ORDER_ITEM_STATUS_HIST h JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = h.ORDER_ITEM_ID"
                        + " WHERE i.ORDER_ID = ? AND h.STATUS_CHANGE_REASON_CD = 'OUT_OF_STOCK_CANCELED'", String.class, p.orderId()))
                .isEqualTo("SHIPMENT_REQUESTED>CANCELED:" + item + ":1:" + key);
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, p.orderId())).isEqualTo("ALL_CANCELED");
        Map<String, Object> o = jdbc.queryForMap("SELECT * FROM ORD_ORDER WHERE ORDER_ID = ?", p.orderId());
        long fee = l(o.get("BASE_DELIVERY_FEE_AMT")) + l(o.get("REMOTE_AREA_DELIVERY_FEE_AMT")) - l(o.get("DELIVERY_FEE_DISCOUNT_AMT"));
        Map<String, Object> rr = refundOf(item);
        assertThat(l(rr.get("REFUND_TOTAL_AMT"))).isEqualTo(itemPaymentAmt(p.orderId(), 1) + fee);
        assertThat(rr.get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
        // 결제 전액이 취소되면 남은 공급가액·부가세를 모두 가져간다 (6-8 A)
        Map<String, Object> pay = payment(p.paymentId());
        assertThat(pay.get("PAYMENT_REFUND_STATUS_CD")).isEqualTo("FULL");
        Map<String, Object> c = cancel(p.cancelNo(1));
        assertThat(l(c.get("TAXABLE_SUPPLY_AMT"))).isEqualTo(l(pay.get("TAXABLE_SUPPLY_AMT")));
        assertThat(l(c.get("VAT_AMT"))).isEqualTo(l(pay.get("VAT_AMT")));
    }

    @Test
    @DisplayName("결품 거절: 받을 수 있는 수량 초과(409, 남은 수량), 통지 번호 형식, 관리자 아님, 이미 취소된 요청, 같은 통지 번호 다시는 이미 처리됨")
    void shortageRejected() {
        Paid p = paidOrder(1, 1);
        long item = requestItems(p.orderId()).get(0);
        assertThatThrownBy(() -> shortage(item, 2, notice()))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.code()).isEqualTo(ErrorCode.SHORTAGE_QTY_EXCEEDED);
                    assertThat(e.properties()).containsEntry("availableQty", 1);
                });
        assertThatThrownBy(() -> shortage(item, 1, "bad-no")).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.SHORTAGE_NOTICE_NO_INVALID));
        assertThatThrownBy(() -> work.reportPickShortage(item, 1, notice())).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_ACTOR_REQUIRED));
        assertThat(count("SELECT OUT_OF_STOCK_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", item)).isZero();

        String no = notice();
        assertThat(shortage(item, 1, no).done()).isTrue();
        // 같은 통지 다시: 재고 해제 이력 UK에서 되돌아감 (IM-82 A). 요청은 이미 취소라 상태 검사가 먼저 걸리지 않게 주문 2벌짜리로 따로 본다
        assertThatThrownBy(() -> shortage(item, 1, notice())).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.SHORTAGE_QTY_EXCEEDED));

        Paid p2 = paidOrder(1, 2);
        long item2 = requestItems(p2.orderId()).get(0);
        String same = notice();
        assertThat(shortage(item2, 1, same).done()).isTrue();
        ShortageResult again = shortage(item2, 1, same);
        assertThat(again.done()).isFalse();
        assertThat(again.blockedReasonCd()).isEqualTo("ALREADY_PROCESSED");
        assertThat(count("SELECT OUT_OF_STOCK_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", item2)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE SOURCE_SHIPMENT_REQUEST_ITEM_ID = ?", item2)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL = ?", "DLV_PICK:" + item2 + ":" + same + ":1")).isEqualTo(1);
        // 같은 현재고 1에 확인 중 현장 발견 예외가 이미 있어 두 결품이 한 예외에 덧붙고 원장 둘 다 그 예외를 가리킴 (UK_INV_STOCK_EXCEPTION_CHECKING)
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExceptionId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(DISTINCT STOCK_EXCEPTION_ID) FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ? AND ADJUSTMENT_DETAIL_REASON_CD = 'PICK_SHORTAGE'",
                maxLedgerId)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- PG 취소 결과

    @Test
    @DisplayName("취소 응답 없음: 결과 불명·처리 중 금액 유지 → 조회 예정이 지나 PG 조회로 DONE 확인 → 완료")
    void cancelNoResponseThenInquiry() {
        Paid p = paidOrder(1, 2);
        String cno = p.cancelNo(1);
        pg.prepareCancel(cno, r -> { throw new PgUnknownResultException("read timeout"); });
        long item = requestItems(p.orderId()).get(0);
        shortage(item, 1, notice());
        long amt = l(refundOf(item).get("REFUND_TOTAL_AMT"));

        Map<String, Object> c = cancel(cno);
        assertThat(c).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "UNKNOWN").containsEntry("PG_RESULT_CODE_RAW_VAL", "PG_NO_RESPONSE")
                .containsEntry("NEXT_INQUIRY_AT", NOW.plusMinutes(1));
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("PROCESSING");
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isEqualTo(amt);

        // 아직 조회 예정 전이면 건너뜀
        assertThat(refunds.inquireCancel(cancelId(cno))).isEqualTo(Result.SKIPPED);
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_INQUIRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);
        pg.prepareCancelInquiry(cno, r -> FakePgClient.doneCancel(new FakePgClient.CancelRequest(r.pgCd(), r.paymentKey(), cno, amt, 0, null, 1),
                OffsetDateTime.now()));
        assertThat(refunds.inquireCancel(cancelId(cno))).isEqualTo(Result.COMPLETED);
        c = cancel(cno);
        assertThat(c).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "COMPLETED").containsEntry("INQUIRY_CNT", 1).containsEntry("LAST_INQUIRY_AT", NOW);
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
        Map<String, Object> pay = payment(p.paymentId());
        assertThat(l(pay.get("REFUND_PENDING_AMT"))).isZero();
        assertThat(l(pay.get("PG_CANCELED_AMT"))).isEqualTo(amt);
        assertThat(pg.cancelCalls(cno)).isEqualTo(1);
    }

    @Test
    @DisplayName("DONE이 아닌 취소 상태: 결과 불명 → 조회에서 거래 없음이면 같은 취소번호로 다시 보내 완료 (PYC-175 A, 5-9 A)")
    void notDoneThenResend() {
        Paid p = paidOrder(1, 2);
        String cno = p.cancelNo(1);
        pg.prepareCancel(cno, r -> r.call() == 1
                ? new PgCancel("IN_PROGRESS", null, r.amount(), null, 0, 0, 0, null, null)
                : FakePgClient.doneCancel(r, OffsetDateTime.now()));
        long item = requestItems(p.orderId()).get(0);
        shortage(item, 1, notice());
        assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "UNKNOWN").containsEntry("PG_RESULT_CODE_RAW_VAL", "IN_PROGRESS");

        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_INQUIRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);
        assertThat(refunds.inquireCancel(cancelId(cno))).isEqualTo(Result.COMPLETED);   // 가짜 PG 조회: DONE된 취소가 없어 거래 없음 → 다시 보냄
        assertThat(pg.cancelCalls(cno)).isEqualTo(2);
        assertThat(cancel(cno).get("PAYMENT_REFUND_PROCESS_STATUS_CD")).isEqualTo("COMPLETED");
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("명확한 실패: 처리 중 금액을 잡아 둔 채 재시도 3번 → 한도 초과면 예외 수동 처리·처리 중 금액 해제·환불 요청 보류 EXECUTION_UNKNOWN (IM-499 A)")
    void clearFailureRetryThenLimit() {
        Paid p = paidOrder(1, 2);
        String cno = p.cancelNo(1);
        pg.prepareCancel(cno, r -> { throw new PgDeclinedException("NOT_CANCELABLE_AMOUNT", "취소할 수 없는 금액"); });
        long item = requestItems(p.orderId()).get(0);
        shortage(item, 1, notice());
        long amt = l(refundOf(item).get("REFUND_TOTAL_AMT"));
        Map<String, Object> c = cancel(cno);
        assertThat(c).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "FAILED").containsEntry("RETRY_CNT", 0).containsEntry("PG_RESULT_CODE_RAW_VAL", "NOT_CANCELABLE_AMOUNT")
                .containsEntry("NEXT_RETRY_AT", NOW.plusMinutes(5));
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isEqualTo(amt);   // PYC-161 B

        for (int i = 1; i <= 3; i++) {
            jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);
            assertThat(refunds.retryCancel(cancelId(cno))).isEqualTo(i < 3 ? Result.FAILED_RETRY : Result.FAILED_LIMIT);
            assertThat(cancel(cno).get("RETRY_CNT")).isEqualTo(i);
        }
        c = cancel(cno);
        assertThat(c).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "FAILED").containsEntry("MANUAL_CHECK_REQUIRED_YN", "Y")
                .containsEntry("REFUND_MANUAL_CHECK_REASON_CD", "RETRY_LIMIT_EXCEEDED");
        assertThat(c.get("NEXT_RETRY_AT")).isNull();
        assertThat(pg.cancelCalls(cno)).isEqualTo(4);
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isZero();
        Map<String, Object> rr = refundOf(item);
        assertThat(rr.get("REFUND_REQUEST_STATUS_CD")).isEqualTo("ON_HOLD");   // 설계 PYC-167 A: 운영자 처리를 기다리는 보류
        assertThat(rr.get("REFUND_HOLD_REASON_CD")).isEqualTo("EXECUTION_UNKNOWN");
        assertThat(rr.get("NEXT_PROCESS_AT")).isNull();
        // 예외로 넘긴 행은 재시도 대상이 아니다
        assertThat(refunds.retryCancel(cancelId(cno))).isEqualTo(Result.SKIPPED);
    }

    @Test
    @DisplayName("배치: 커밋 뒤 처리가 멈춘 환불 요청을 환불 요청 처리 배치가 집고, 결과 불명 취소를 취소 조회 배치가 끝낸다")
    void batchesPickUp() {
        Paid p = paidOrder(1, 2);
        String cno = p.cancelNo(1);
        long item = requestItems(p.orderId()).get(0);
        // 커밋 뒤 처리기가 PG를 부르기 전에 멈춘 것처럼: 첫 호출은 응답 없음
        pg.prepareCancel(cno, r -> { throw new PgUnknownResultException("connection reset"); });
        shortage(item, 1, notice());
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_INQUIRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);
        pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));
        assertThat(refunds.inquireAndRetryCancels().batchRunStatusCd).isEqualTo("SUCCEEDED");
        assertThat(cancel(cno).get("PAYMENT_REFUND_PROCESS_STATUS_CD")).isEqualTo("COMPLETED");   // 조회: 거래 없음 → 같은 번호로 다시 보냄
        // 환불 요청은 처리 중 다시 집기 기한이 지나면 배치가 남은 금액 0을 보고 다음 처리 예정을 비운다
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
        assertThat(refunds.processDueRefunds().batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    // ---------------------------------------------------------------- 이상 승인 자동 취소

    @Test
    @DisplayName("승인 금액 불일치: 이상 승인 + 같은 트랜잭션 자동 전액 취소 환불 요청(예외 수동 처리 표시 없음), 커밋 뒤 PG 취소, 주문은 결제 대기 그대로")
    void amountMismatchAutoCancel() {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        long amount = 351_820;
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("BUY_NOW", "IOS", List.of(new OrderCreateRequest.Line(1L, 1)), amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        String pk = "pk-" + key();
        pg.prepare(pk, r -> {   // PG가 1,000원 적게 승인
            PgPayment ok = FakePgClient.cardApproval(r, OffsetDateTime.now());
            return new PgPayment(ok.status(), ok.paymentKey(), ok.lastTransactionKey(), ok.method(), ok.approvedAt(), amount - 1000, amount - 1000,
                    null, true, ok.card(), null, ok.receiptUrl(), ok.orderId());
        });
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest(pk, amount));

        Map<String, Object> pay = jdbc.queryForMap("SELECT p.*, pr.MANUAL_CHECK_REQUIRED_YN FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING pr"
                + " ON pr.PAYMENT_ID = p.PAYMENT_ID WHERE p.PAYMENT_NO = ?", paymentNo);
        assertThat(pay).containsEntry("PAYMENT_STATUS_CD", "APPROVED").containsEntry("ABNORMAL_APPROVAL_YN", "Y")
                .containsEntry("PAYMENT_FAILURE_REASON_CD", "AMOUNT_MISMATCH").containsEntry("MANUAL_CHECK_REQUIRED_YN", "N");
        long approved = l(pay.get("APPROVED_AMT"));
        Map<String, Object> rr = jdbc.queryForMap("SELECT * FROM PAY_REFUND_REQUEST WHERE TARGET_PAYMENT_ID = ?", pay.get("PAYMENT_ID"));
        assertThat(rr).containsEntry("REFUND_REQUEST_KEY_VAL", "AMOUNT_MISMATCH:" + pay.get("PAYMENT_ID"))
                .containsEntry("PAYMENT_REFUND_REASON_CD", "AMOUNT_MISMATCH_AUTO_CANCEL").containsEntry("REFUND_REQUEST_STATUS_CD", "COMPLETED")
                .containsEntry("REFUND_BASE_DT", java.sql.Date.valueOf(((LocalDateTime) pay.get("APPROVED_AT")).toLocalDate()));   // 기산일 = PG 승인 일자
        assertThat(l(rr.get("REFUND_TOTAL_AMT"))).isEqualTo(approved);
        assertThat(cancel(paymentNo + "-C001").get("REFUND_EXECUTION_REASON_CD")).isEqualTo("AMOUNT_MISMATCH_AUTO_CANCEL");
        assertThat(l(payment(l(pay.get("PAYMENT_ID"))).get("PG_CANCELED_AMT"))).isEqualTo(approved);
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, orderNo)).isEqualTo("PAYMENT_PENDING");
        // 승인 금액 불일치 자동 취소도 같은 종류로 1건 (구현 IM-261 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class,
                "PAY_ABNORMAL_APPROVAL_CANCELED:" + pay.get("PAYMENT_ID"))).isEqualTo(1);
        // 자동 취소는 이미 안내해 환불 완료 안내는 보내지 않는다 (구현 IM-407 A)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class,
                "PAY_REFUND_COMPLETED:" + rr.get("REFUND_REQUEST_ID"))).isZero();
    }

    // ---------------------------------------------------------------- 과세 나누기·고객 응답

    @Test
    @DisplayName("과세 나누기: 과세 몫 공급가액 = round(T ÷ 1.1), 면세 몫은 남은 면세까지, 마지막 취소는 남은 부가세·면세 전부 (IM-91 B, 6-8 A)")
    void taxSplit() {
        CancelBalance b = new CancelBalance();
        b.approvedAmt = 120_000;
        b.refundableAmt = 120_000;
        b.taxableSupplyAmt = 90_909;
        b.vatAmt = 9_091;
        b.taxExemptAmt = 20_000;
        TaxUsed none = new TaxUsed();
        assertThat(RefundProcessor.split(b, 55_000, 0, none)).isEqualTo(new TaxSplit(50_000, 5_000, 0));
        assertThat(RefundProcessor.split(b, 30_000, 20_000, none)).isEqualTo(new TaxSplit(9_091, 909, 20_000));
        assertThat(RefundProcessor.split(b, 30_000, 25_000, none).taxFree()).isEqualTo(20_000);   // 남은 면세까지만
        // 앞 취소가 공급가액 50,000·부가세 5,000을 썼고 이번이 남은 잔액 전부
        TaxUsed used = new TaxUsed();
        used.taxable = 50_000;
        used.vat = 5_000;
        b.refundableAmt = 65_000;
        TaxSplit last = RefundProcessor.split(b, 65_000, 0, used);
        assertThat(last).isEqualTo(new TaxSplit(40_909, 4_091, 20_000));
        assertThat(last.total()).isEqualTo(65_000);
    }

    @Test
    @DisplayName("고객 주문 상세: 상품 줄 취소 수량·사유, 환불 목록(금액·고객 상태 진행 중/완료/지연) (IM-95 A)")
    void orderDetailShowsRefunds() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        shortage(item, 1, notice());
        OrderView v = orderQuery.detail(MEMBER, p.orderNo());
        assertThat(v.items.get(0).canceledQty).isEqualTo(1);
        assertThat(v.items.get(0).cancelReasonCd).isEqualTo("OUT_OF_STOCK");
        assertThat(v.refunds).hasSize(1);
        assertThat(v.refunds.get(0).customerStatusCd).isEqualTo("COMPLETED");
        assertThat(v.refunds.get(0).refundAmt).isEqualTo(l(refundOf(item).get("REFUND_TOTAL_AMT")));
        assertThat(v.refunds.get(0).completedAt).isEqualTo(NOW);

        // 두 번째 결품은 PG 응답이 없어 진행 중, 기한이 지난 것으로 두면 지연
        pg.prepareCancel(p.cancelNo(2), r -> { throw new PgUnknownResultException("timeout"); });
        shortage(item, 1, notice());
        v = orderQuery.detail(MEMBER, p.orderNo());
        assertThat(v.refunds).extracting(x -> x.customerStatusCd).containsExactly("COMPLETED", "IN_PROGRESS");
        jdbc.update("UPDATE PAY_REFUND_REQUEST SET REFUND_BASE_DT = ?, REFUND_DUE_DT = ? WHERE REFUND_REQUEST_KEY_VAL = ?",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5), "OOS:" + item + ":2");
        assertThat(orderQuery.detail(MEMBER, p.orderNo()).refunds.get(1).customerStatusCd).isEqualTo("DELAYED");
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    @DisplayName("동시성: 같은 결품 통지가 동시에 두 번 오면 하나만 반영되고 하나는 이미 처리됨")
    void concurrentSameNotice() throws Exception {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String no = notice();
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            List<Future<ShortageResult>> fs = new ArrayList<>();
            for (int i = 0; i < 2; i++) fs.add(ex.submit(() -> { go.await(); return shortage(item, 1, no); }));
            go.countDown();
            List<ShortageResult> rs = new ArrayList<>();
            for (Future<ShortageResult> f : fs) rs.add(f.get());
            assertThat(rs).extracting(ShortageResult::done).containsExactlyInAnyOrder(true, false);
        } finally {
            ex.shutdownNow();
        }
        assertThat(count("SELECT OUT_OF_STOCK_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", item)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE SOURCE_SHIPMENT_REQUEST_ITEM_ID = ?", item)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_COMMITMENT_EVENT WHERE EVENT_KEY_VAL = ?", "DLV_PICK:" + item + ":" + no)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE ?", "DLV_PICK:" + item + ":" + no + ":%")).isEqualTo(1);
    }

    @Test
    @DisplayName("동시성: 결품과 출발 확정이 같은 요청에 동시에 와도 잠금 순서(주문 → 요청)로 둘 다 반영되고 요청은 출고 완료")
    void concurrentShortageAndDispatch() throws Exception {
        Paid p = paidOrder(1, 2);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, p.orderId());   // 알림 발송·결과 조회로 교부 (IM-235 A)
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, p.orderId());
        long item = requestItems(p.orderId()).get(0);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(item, 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });

        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        try {
            Future<WorkResult> dispatch = ex.submit(() -> { go.await(); return asWorker(() -> work.dispatch(s.shipmentId)); });
            Future<ShortageResult> shortage = ex.submit(() -> { go.await(); return shortage(item, 1, notice()); });
            go.countDown();
            assertThat(dispatch.get().done()).isTrue();
            assertThat(shortage.get().done()).isTrue();
        } finally {
            ex.shutdownNow();
        }
        assertThat(jdbc.queryForMap("SELECT SHIPPED_QTY, OUT_OF_STOCK_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ITEM_ID = ?", item))
                .containsEntry("SHIPPED_QTY", 1).containsEntry("OUT_OF_STOCK_QTY", 1);
        assertThat(jdbc.queryForObject("SELECT SHIPMENT_REQUEST_STATUS_CD FROM DLV_SHIPMENT_REQUEST WHERE SHIPMENT_REQUEST_ID = ?", String.class, req))
                .isEqualTo("SHIPPED");
        assertThat(jdbc.queryForMap("SELECT d.ORDER_ITEM_STATUS_CD, d.CANCELED_QTY FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i"
                + " ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID WHERE i.ORDER_ID = ?", p.orderId()))
                .containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED").containsEntry("CANCELED_QTY", 1);
    }

    @Test
    @DisplayName("동시성: 한 결제에 환불 요청 두 건을 동시에 처리하면 결제 행 잠금으로 취소 가능 잔액 안에서만 보내고 넘는 쪽은 보류(대사 필요)")
    void concurrentRefundsStayWithinBalance() throws Exception {
        Paid p = paidOrder(1, 1);
        long approved = l(payment(p.paymentId()).get("APPROVED_AMT"));
        long part = approved * 6 / 10;
        long[] ids = new long[2];
        for (int i = 0; i < 2; i++) {
            jdbc.update("INSERT INTO PAY_REFUND_REQUEST (ORDER_ID, REFUND_REQUEST_KEY_VAL, TARGET_PAYMENT_ID, PAYMENT_REFUND_REASON_CD, REFUND_TOTAL_AMT,"
                    + " PAYMENT_REFUND_AMT, REFUND_REQUEST_STATUS_CD, REFUND_REQUEST_STATUS_CHANGED_AT, REQUESTED_AT, NEXT_PROCESS_AT, REFUND_BASE_DT, REFUND_DUE_DT,"
                    + " CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT) VALUES (?, ?, ?, 'ABNORMAL_APPROVAL_AUTO_CANCEL', ?, ?, 'REQUESTED', ?, ?, ?, ?, ?,"
                    + " 'SYSTEM', 'test', ?)", p.orderId(), "TEST:" + p.paymentId() + ":" + i, p.paymentId(), part, part, NOW, NOW, NOW,
                    LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 9), NOW);
            ids[i] = jdbc.queryForObject("SELECT REFUND_REQUEST_ID FROM PAY_REFUND_REQUEST WHERE REFUND_REQUEST_KEY_VAL = ?", Long.class,
                    "TEST:" + p.paymentId() + ":" + i);
        }
        // 먼저 보낸 취소가 PG에서 결과를 기다리는 동안 다른 요청이 잔액을 본다
        for (int sn = 1; sn <= 2; sn++)
            pg.prepareCancel(p.cancelNo(sn), r -> { sleep(400); return FakePgClient.doneCancel(r, OffsetDateTime.now()); });
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService ex = Executors.newFixedThreadPool(2);
        List<Result> rs = new ArrayList<>();
        try {
            List<Future<Result>> fs = new ArrayList<>();
            for (long id : ids) fs.add(ex.submit(() -> { go.await(); return refunds.process(id); }));
            go.countDown();
            for (Future<Result> f : fs) rs.add(f.get());
        } finally {
            ex.shutdownNow();
        }
        assertThat(rs).containsExactlyInAnyOrder(Result.COMPLETED, Result.HELD);
        Map<String, Object> pay = payment(p.paymentId());
        assertThat(l(pay.get("PG_CANCELED_AMT"))).isEqualTo(part);
        assertThat(l(pay.get("REFUND_PENDING_AMT"))).isZero();
        assertThat(l(pay.get("REFUNDABLE_AMT"))).isEqualTo(approved - part);
        assertThat(jdbc.queryForList("SELECT CONCAT(REFUND_REQUEST_STATUS_CD, ':', COALESCE(REFUND_HOLD_REASON_CD, '-')) FROM PAY_REFUND_REQUEST"
                + " WHERE REFUND_REQUEST_ID IN (?, ?)", String.class, ids[0], ids[1])).containsExactlyInAnyOrder("COMPLETED:-", "ON_HOLD:RECONCILIATION_REQUIRED");
        assertThat(count("SELECT COUNT(*) FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ?", p.paymentId())).isEqualTo(1);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
