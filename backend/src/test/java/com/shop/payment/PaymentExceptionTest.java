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
import com.shop.payment.service.PaymentExceptionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * 관리자 결제·환불 예외 처리 (구현 IM-495 A~IM-503 A). 회원 1이 코트 블랙 M(SKU 1)을 카드로 결제하고 창고 작업자(관리자 7)가 피킹 결품을 알려
 * 결품 환불의 PG 취소를 만든 뒤, 가짜 PG로 실패·결과 불명을 일으켜 예외에 넘기고 운영자(관리자 1) 처리를 시험한다.
 * 시각은 2026-12-06(일) 12:00 KST 고정. 모두 커밋되므로 테스트가 끝나면 이번 행을 지우고 현재고·작업 행·관리자 행을 되돌린다.
 */
@SpringBootTest
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PaymentExceptionTest.FixedClock.class})
class PaymentExceptionTest {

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
    @Autowired com.shop.payment.service.PaymentExceptionService exceptions;
    @Autowired org.springframework.test.web.servlet.MockMvc mvc;
    @Autowired com.shop.admin.query.AdminPaymentQueryService paymentQueries;
    @Autowired com.shop.notification.vendor.FakeNotificationVendorClient sms;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;

    static final String PW = "Shop!Pass2026";
    static final long ROOT = 1, KIM = 7, ICH = 21;
    long maxActionLog, maxAccessLog, maxSession, maxCode, maxSend, maxUserRole;
    List<Map<String, Object>> savedAdmins;

    long maxOrderId;
    long maxShipmentId;
    long maxExceptionId;
    long maxLedgerId;
    long maxRunId;
    List<Map<String, Object>> savedStock;
    List<Map<String, Object>> savedJobs;

    @BeforeEach
    void save() {
        maxActionLog = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_ACTION_LOG_ID), 0) FROM SYS_ADMIN_ACTION_LOG", Long.class);
        maxAccessLog = jdbc.queryForObject("SELECT COALESCE(MAX(PII_ACCESS_LOG_ID), 0) FROM SYS_PII_ACCESS_LOG", Long.class);
        maxSession = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_SESSION_ID), 0) FROM SYS_ADMIN_SESSION", Long.class);
        maxCode = jdbc.queryForObject("SELECT COALESCE(MAX(VERIFICATION_CODE_ID), 0) FROM SYS_VERIFICATION_CODE", Long.class);
        maxSend = jdbc.queryForObject("SELECT COALESCE(MAX(NOTIFICATION_SEND_ID), 0) FROM SYS_NOTIFICATION_SEND", Long.class);
        savedAdmins = jdbc.queryForList("SELECT ADMIN_USER_ID, PASSWORD_HASH, MOBILE_PHONE_NUMBER_ENC, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT, LAST_LOGIN_AT, LAST_AUTHENTICATION_FAILED_AT"
                + " FROM SYS_ADMIN_USER WHERE ADMIN_USER_ID IN (1, 7, 21)");
        maxUserRole = jdbc.queryForObject("SELECT COALESCE(MAX(ADMIN_USER_ROLE_ID), 0) FROM SYS_ADMIN_USER_ROLE", Long.class);
        String hash = passwords.encode(PW);
        for (long id : new long[]{ROOT, KIM, ICH})
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = 0 WHERE ADMIN_USER_ID = ?",
                    hash, ntfCipher.encrypt(phone(id)), id);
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
        jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_ID > ? ORDER BY NOTIFICATION_SEND_ID DESC", maxSend);
        jdbc.update("DELETE FROM SYS_VERIFICATION_CODE WHERE VERIFICATION_CODE_ID > ?", maxCode);
        jdbc.update("DELETE FROM SYS_ADMIN_SESSION WHERE ADMIN_SESSION_ID > ?", maxSession);
        jdbc.update("DELETE FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ?", maxAccessLog);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ?", maxActionLog);
        jdbc.update("DELETE FROM SYS_ADMIN_USER_ROLE WHERE ADMIN_USER_ROLE_ID > ?", maxUserRole);
        for (Map<String, Object> a : savedAdmins)
            jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_HASH = ?, MOBILE_PHONE_NUMBER_ENC = ?, CONSECUTIVE_AUTHENTICATION_FAILURE_CNT = ?, LAST_LOGIN_AT = ?,"
                            + " LAST_AUTHENTICATION_FAILED_AT = ? WHERE ADMIN_USER_ID = ?", a.get("PASSWORD_HASH"), a.get("MOBILE_PHONE_NUMBER_ENC"),
                    a.get("CONSECUTIVE_AUTHENTICATION_FAILURE_CNT"), a.get("LAST_LOGIN_AT"), a.get("LAST_AUTHENTICATION_FAILED_AT"), a.get("ADMIN_USER_ID"));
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

    // ---------------------------------------------------------------- 취소 행 예외 처리 (IM-498 A, IM-499 A)

    /** 재시도 한도까지 실패시켜 예외로 넘긴 취소 (요청 보류 EXECUTION_UNKNOWN) */
    private String failedException(Paid p, long item) {
        String cno = p.cancelNo(1);
        pg.prepareCancel(cno, r -> { throw new PgDeclinedException("PROVIDER_ERROR", "카드사 일시 오류"); });
        shortage(item, 1, notice());
        for (int i = 1; i <= 3; i++) {
            jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);
            refunds.retryCancel(cancelId(cno));
        }
        assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "FAILED").containsEntry("MANUAL_CHECK_REQUIRED_YN", "Y");
        assertThat(refundOf(item)).containsEntry("REFUND_REQUEST_STATUS_CD", "ON_HOLD").containsEntry("REFUND_HOLD_REASON_CD", "EXECUTION_UNKNOWN");
        return cno;
    }

    /** 조회 한도까지 결과 불명인 취소 (요청 보류 EXECUTION_UNKNOWN) */
    private String unknownException(Paid p, long item) {
        String cno = p.cancelNo(1);
        pg.prepareCancel(cno, r -> { throw new PgUnknownResultException("timeout"); });
        pg.prepareCancelInquiry(cno, r -> new PgCancel("IN_PROGRESS", null, 0, null, 0, 0, 0, null, null));
        shortage(item, 1, notice());
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET INQUIRY_CNT = 9, NEXT_INQUIRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);
        assertThat(refunds.inquireCancel(cancelId(cno))).isEqualTo(Result.INQUIRY_LIMIT);
        assertThat(refundOf(item)).containsEntry("REFUND_REQUEST_STATUS_CD", "ON_HOLD").containsEntry("REFUND_HOLD_REASON_CD", "EXECUTION_UNKNOWN");
        return cno;
    }

    private Map<String, Object> detail(String cno) {
        return jdbc.queryForMap("SELECT d.* FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID"
                + " WHERE c.CANCEL_NO = ?", cno);
    }

    private ErrorCode code(Runnable r) {
        try {
            r.run();
        } catch (BusinessException e) {
            return e.code();
        }
        return null;
    }

    @Test
    @DisplayName("재전송: 잔액 부족 409(부족 금액) → 다시 실패하면 예외 재개·요청 보류 → 다시 재전송해 완료, 요청 완료 (PYC-166 A·PYC-169 A·PYC-171 A)")
    void resend() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = failedException(p, item);
        long id = cancelId(cno);
        long amt = l(cancel(cno).get("REFUND_AMT"));

        jdbc.update("UPDATE PAY_PAYMENT SET REFUND_PENDING_AMT = APPROVED_AMT WHERE PAYMENT_ID = ?", p.paymentId());
        try {
            refunds.resend(id, ROOT, "FAILED");
            throw new AssertionError("잔액 부족인데 보냄");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.PAYMENT_BALANCE_SHORT);
            assertThat(e.properties().get("shortageAmt")).isEqualTo(amt);
        }
        jdbc.update("UPDATE PAY_PAYMENT SET REFUND_PENDING_AMT = 0 WHERE PAYMENT_ID = ?", p.paymentId());
        assertThat(pg.cancelCalls(cno)).isEqualTo(4);

        RefundProcessor.ManualResult r1 = refunds.resend(id, ROOT, "FAILED");   // 아직 실패하는 PG
        assertThat(r1.sent()).isEqualTo(Result.FAILED_LIMIT);
        assertThat(detail(cno)).containsEntry("MANUAL_CHECK_RESOLVED_AT", null).containsEntry("REFUND_MANUAL_CHECK_REASON_CD", "RETRY_LIMIT_EXCEEDED");
        assertThat(refundOf(item)).containsEntry("REFUND_REQUEST_STATUS_CD", "ON_HOLD");
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isZero();

        pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));
        RefundProcessor.ManualResult r2 = refunds.resend(id, ROOT, "FAILED");
        assertThat(r2.sent()).isEqualTo(Result.COMPLETED);
        assertThat(pg.cancelCalls(cno)).isEqualTo(6);
        assertThat(cancel(cno).get("PAYMENT_REFUND_PROCESS_STATUS_CD")).isEqualTo("COMPLETED");
        assertThat(detail(cno).get("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID")).isEqualTo(ROOT);
        assertThat(refundOf(item)).containsEntry("REFUND_REQUEST_STATUS_CD", "COMPLETED").containsEntry("REFUND_HOLD_REASON_CD", null);
        assertThat(l(payment(p.paymentId()).get("PG_CANCELED_AMT"))).isEqualTo(amt);
        assertThat(code(() -> refunds.resend(id, ROOT, null))).isEqualTo(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN);
    }

    @Test
    @DisplayName("결과 불명 예외: PG 조회로 취소가 확인될 때만 완료 확정, 확인되지 않으면 완료도 실패도 409, 재전송은 받지 않음 (IM-498 A, 대기-27 A)")
    void confirmCompleted() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = unknownException(p, item);
        long id = cancelId(cno);
        long amt = l(cancel(cno).get("REFUND_AMT"));
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isEqualTo(amt);   // 결과를 모르므로 잡아 둔다
        assertThat(code(() -> refunds.resend(id, ROOT, null))).isEqualTo(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN);   // 결과 불명은 바로 재전송 안 함
        assertThat(code(() -> refunds.confirmCompleted(id, ROOT, "FAILED"))).isEqualTo(ErrorCode.PAYMENT_STATE_CHANGED);
        // PG의 답이 없거나, 끝나지 않았거나, 금액이 다르거나, 그 취소가 없으면 완료로 정하지 못한다 (대기-27 A)
        List<FakePgClient.CancelOutcome> noEvidence = List.of(
                x -> { throw new PgUnknownResultException("timeout"); },
                x -> new PgCancel("IN_PROGRESS", null, amt, null, 0, 0, 0, null, null),
                x -> new PgCancel("DONE", "tx-other", amt - 1, null, 0, 0, 0, null, null),
                x -> { throw new com.shop.payment.pg.PgNotFoundException("none"); });
        for (FakePgClient.CancelOutcome o : noEvidence) {
            pg.prepareCancelInquiry(cno, o);
            assertThat(code(() -> refunds.confirmCompleted(id, ROOT, "UNKNOWN"))).isEqualTo(ErrorCode.PAYMENT_EVIDENCE_REQUIRED);
        }
        // PG에서 취소됐거나 모르면 실패로도 정하지 못한다: 새 취소번호가 나가 환불이 두 번 되는 것을 막는다
        pg.prepareCancelInquiry(cno, noEvidence.get(0));
        assertThat(code(() -> refunds.confirmFailed(id, ROOT, "UNKNOWN"))).isEqualTo(ErrorCode.PAYMENT_EVIDENCE_REQUIRED);
        pg.prepareCancelInquiry(cno, x -> new PgCancel("DONE", "tx-cancel-001", amt, null, 0, 0, 0, null, null));
        assertThat(code(() -> refunds.confirmFailed(id, ROOT, "UNKNOWN"))).isEqualTo(ErrorCode.PAYMENT_EVIDENCE_REQUIRED);
        assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "UNKNOWN");
        assertAmounts(p, amt, 0);
        assertThat(count("SELECT COUNT(*) FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ?", p.paymentId())).isEqualTo(1);

        RefundProcessor.ManualResult r = refunds.confirmCompleted(id, ROOT, "UNKNOWN");
        assertThat(r.refund().refundRequestStatusCd()).isEqualTo("COMPLETED");
        assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "COMPLETED").containsEntry("PG_CANCEL_TRANSACTION_NO", "tx-cancel-001");
        assertThat(detail(cno).get("MANUAL_CHECK_RESOLVED_AT")).isNotNull();
        Map<String, Object> pay = payment(p.paymentId());
        assertThat(l(pay.get("REFUND_PENDING_AMT"))).isZero();
        assertThat(l(pay.get("PG_CANCELED_AMT"))).isEqualTo(amt);
    }

    @Test
    @DisplayName("결과 불명 예외: 실패 확정 → 처리 중 금액 해제·요청 다시 판정 = 요청 → 처리기가 새 취소번호로 보내 완료 (PYC-170 A)")
    void confirmFailedThenNewCancel() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = unknownException(p, item);
        long refundId = l(refundOf(item).get("REFUND_REQUEST_ID"));
        pg.prepareCancelInquiry(cno, x -> { throw new com.shop.payment.pg.PgNotFoundException("none"); });
        RefundProcessor.ManualResult r = refunds.confirmFailed(cancelId(cno), ROOT, "UNKNOWN");
        assertThat(r.refund().refundRequestStatusCd()).isEqualTo("REQUESTED");
        assertThat(cancel(cno).get("PAYMENT_REFUND_PROCESS_STATUS_CD")).isEqualTo("FAILED");
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isZero();
        assertThat(refundOf(item).get("NEXT_PROCESS_AT")).isEqualTo(NOW);

        assertThat(refunds.process(refundId)).isEqualTo(Result.COMPLETED);
        assertThat(cancel(p.cancelNo(2)).get("PAYMENT_REFUND_PROCESS_STATUS_CD")).isEqualTo("COMPLETED");
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("금액 대사 필요 보류 다시 판정: 잔액이 모자라면 보류 유지·부족 금액, 잔액이 돌아오면 요청, 보류가 아니면 409 (IM-500 A)")
    void rejudge() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        jdbc.update("UPDATE PAY_PAYMENT SET REFUND_PENDING_AMT = APPROVED_AMT WHERE PAYMENT_ID = ?", p.paymentId());   // 다른 취소가 잔액을 잡은 것처럼
        shortage(item, 1, notice());
        Map<String, Object> rr = refundOf(item);
        assertThat(rr).containsEntry("REFUND_REQUEST_STATUS_CD", "ON_HOLD").containsEntry("REFUND_HOLD_REASON_CD", "RECONCILIATION_REQUIRED");
        long id = l(rr.get("REFUND_REQUEST_ID"));

        RefundProcessor.Rejudged still = refunds.rejudge(id, "ON_HOLD");
        assertThat(still.refundRequestStatusCd()).isEqualTo("ON_HOLD");
        assertThat(still.shortageAmt()).isEqualTo(l(rr.get("PAYMENT_REFUND_AMT")));

        jdbc.update("UPDATE PAY_PAYMENT SET REFUND_PENDING_AMT = 0 WHERE PAYMENT_ID = ?", p.paymentId());
        RefundProcessor.Rejudged ok = refunds.rejudge(id, "ON_HOLD");
        assertThat(ok.refundRequestStatusCd()).isEqualTo("REQUESTED");
        assertThat(refundOf(item)).containsEntry("REFUND_HOLD_REASON_CD", null).containsEntry("NEXT_PROCESS_AT", NOW);
        assertThat(code(() -> refunds.rejudge(id, null))).isEqualTo(ErrorCode.REFUND_NOT_REJUDGEABLE);
    }

    // ---------------------------------------------------------------- 결제 행 수동 확정·PG 재조회 (IM-497 A)

    /** 승인 응답 없이 결과 불명이 되고 조회 한도로 예외에 올라간 결제 */
    private String unknownPayment(String pk) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, 1));
        long amount;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        pg.prepare(pk, r -> { throw new PgUnknownResultException("timeout"); });
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest(pk, amount));
        assertThat(jdbc.queryForObject("SELECT PAYMENT_STATUS_CD FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", String.class, paymentNo)).isEqualTo("UNKNOWN");
        jdbc.update("UPDATE PAY_PAYMENT SET NEXT_INQUIRY_AT = NULL, INQUIRY_CNT = 10, APPROVAL_REQUESTED_AT = ? WHERE PAYMENT_NO = ?", NOW.minusMinutes(20), paymentNo);
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID SET pr.MANUAL_CHECK_REQUIRED_YN = 'Y',"
                + " pr.MANUAL_CHECK_REASON_CD = 'INQUIRY_LIMIT_EXCEEDED' WHERE p.PAYMENT_NO = ?", paymentNo);
        return paymentNo;
    }

    private Map<String, Object> processing(String paymentNo) {
        return jdbc.queryForMap("SELECT pr.*, p.PAYMENT_STATUS_CD, p.PAYMENT_FAILURE_REASON_CD, p.RESULT_CONFIRM_ROUTE_CD, p.APPROVED_AMT, o.ORDER_STATUS_CD"
                + " FROM PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID JOIN ORD_ORDER o ON o.ORDER_ID = p.ORDER_ID"
                + " WHERE p.PAYMENT_NO = ?", paymentNo);
    }

    private static PaymentExceptionService.ManualConfirm close(String result, String memo) {
        return new PaymentExceptionService.ManualConfirm(result, memo, null);
    }

    @Test
    @DisplayName("결과를 모르는 결제: 관리자가 승인·실패를 고르거나 모르는 채로 닫으면 409, 결제·주문·재고·예외는 그대로. PG에 거래가 없다는 답을 받으면 실패로 닫힘 (대기-27 A)")
    void unknownNeedsEvidence() {
        String pk = "pk-" + key();
        String a = unknownPayment(pk);
        Map<String, Object> before = processing(a);
        for (String result : List.of("APPROVED", "FAILED", "NONE"))
            assertThat(code(() -> exceptions.manualConfirm(ROOT, a, close(result, "PG 화면에서 봤다고 함")))).as(result).isEqualTo(ErrorCode.PAYMENT_EVIDENCE_REQUIRED);
        assertThat(processing(a)).isEqualTo(before);
        // PG가 처리 중이라고만 답해도 닫히지 않는다
        pg.prepareInquiry(pk, r -> new PgPayment("IN_PROGRESS", pk, null, null, null, 0L, 0L, null, null, null, null, null, r.orderId()));
        assertThat(exceptions.inquire(ROOT, a).resolved()).isFalse();
        assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN").containsEntry("MANUAL_CHECK_RESOLVED_AT", null).containsEntry("ORDER_STATUS_CD", "PAYMENT_PENDING");
        // 다른 결제의 승인 거래는 증거가 아니다
        pg.prepareInquiry(pk, r -> FakePgClient.cardApproval(new FakePgClient.Request(r.pgCd(), pk, "20260101-AAAAAA001", 1000), OffsetDateTime.now()));
        PaymentExceptionService.Done other = exceptions.inquire(ROOT, a);
        assertThat(other.resolved()).isFalse();
        assertThat(other.note()).contains("이 결제의 것이 아닙니다");
        assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", "UNKNOWN").containsEntry("ORDER_STATUS_CD", "PAYMENT_PENDING");
        // 거래 없음도 PG의 답이다
        pg.prepareInquiry(pk, r -> { throw new com.shop.payment.pg.PgNotFoundException("no payment"); });
        assertThat(exceptions.inquire(ROOT, a).resolved()).isTrue();
        assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", "FAILED").containsEntry("RESULT_CONFIRM_ROUTE_CD", "PG_INQUIRY")
                .containsEntry("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID", ROOT);
        assertThat(code(() -> exceptions.manualConfirm(ROOT, a, close("NONE", "다시")))).isEqualTo(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN);
    }

    @Test
    @DisplayName("이미 실패로 정해진 결제에 남은 예외는 메모를 적고 닫는다. 결제 상태는 그대로, 메모가 없으면 400")
    void closeDecided() {
        String pk = "pk-" + key();
        String a = unknownPayment(pk);
        pg.prepareInquiry(pk, r -> { throw new com.shop.payment.pg.PgNotFoundException("no payment"); });
        exceptions.inquire(ROOT, a);
        reopen(a);
        assertThat(code(() -> exceptions.manualConfirm(ROOT, a, close("NONE", " ")))).isEqualTo(ErrorCode.PAYMENT_MANUAL_INPUT_INVALID);
        assertThat(exceptions.manualConfirm(ROOT, a, close("NONE", "고객에게 안내함")).resolved()).isTrue();
        assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", "FAILED").containsEntry("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID", ROOT);
    }

    @Test
    @DisplayName("동시성: 관리자 두 명이 동시에 PG에 다시 조회 → 승인은 한 번만 반영되고 출고 요청·결제 완료 알림도 한 번 (대기-27 A)")
    void concurrentInquire() throws Exception {
        String pk = "pk-" + key();
        String a = unknownPayment(pk);
        long amt = jdbc.queryForObject("SELECT REQUEST_AMT FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", Long.class, a);
        pg.prepareInquiry(pk, r -> FakePgClient.cardApproval(new FakePgClient.Request(r.pgCd(), pk, r.orderId(), amt), OffsetDateTime.now()));
        java.util.concurrent.atomic.AtomicInteger resolved = new java.util.concurrent.atomic.AtomicInteger();
        Callable<?> c = () -> {
            if (exceptions.inquire(ROOT, a).resolved()) resolved.incrementAndGet();
            return null;
        };
        assertThat(race(c, c)).allMatch(x -> x.equals("OK") || x.equals("PAYMENT_EXCEPTION_NOT_OPEN"));
        assertThat(resolved).hasValue(1);
        assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", "APPROVED").containsEntry("ORDER_STATUS_CD", "SHIPMENT_REQUESTED");
        long orderId = jdbc.queryForObject("SELECT ORDER_ID FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", Long.class, a);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Integer.class, orderId)).isEqualTo(1);
    }

    @Test
    @DisplayName("자동 취소 조회: PG가 다른 금액으로 취소됐다고 하거나 빈 응답이면 완료로 적지 않고 다시 묻다가 한도에서 예외로 (STB-105)")
    void cancelMismatchIsNotCompleted() {
        for (boolean empty : new boolean[]{false, true}) {
            Paid p = paidOrder(1, 2);
            long item = requestItems(p.orderId()).get(0);
            String cno = p.cancelNo(1);
            pg.prepareCancel(cno, r -> new PgCancel("DONE", "tx-wrong", r.amount() - 1, null, 0, 0, 0, null, null));
            pg.prepareCancelInquiry(cno, r -> empty ? null : new PgCancel("DONE", "tx-wrong", 1, null, 0, 0, 0, null, null));
            shortage(item, 1, notice());
            long id = cancelId(cno), amt = l(cancel(cno).get("REFUND_AMT"));
            assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "UNKNOWN").containsEntry("PG_RESULT_CODE_RAW_VAL", "CANCEL_MISMATCH");
            due(cno);
            assertThat(refunds.inquireCancel(id)).isEqualTo(Result.STILL_UNKNOWN);
            jdbc.update("UPDATE PAY_PAYMENT_REFUND SET INQUIRY_CNT = 9 WHERE CANCEL_NO = ?", cno);
            due(cno);
            assertThat(refunds.inquireCancel(id)).isEqualTo(Result.INQUIRY_LIMIT);
            assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "UNKNOWN").containsEntry("MANUAL_CHECK_REQUIRED_YN", "Y");
            assertAmounts(p, amt, 0);
        }
    }

    /** 승인 요청이 PG에서 멈춰 있는 동안 관리자가 다시 조회해 "거래 없음"을 받고, 그 뒤 승인이 성공으로 돌아온다 */
    private String approvalArrivesAfterNotFound(boolean longAgo, String statusAfterInquiry) throws Exception {
        String pk = "pk-" + key();
        String a = unknownPayment(pk);   // 금액과 주문을 만드는 데만 쓰고, 아래에서 승인 요청 전으로 되돌려 다시 보낸다
        long amt = jdbc.queryForObject("SELECT REQUEST_AMT FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", Long.class, a);
        jdbc.update("UPDATE PAY_PAYMENT SET PAYMENT_STATUS_CD = 'AUTHENTICATED', APPROVAL_REQUESTED_AT = NULL, UNKNOWN_OCCURRED_AT = NULL, INQUIRY_CNT = 0 WHERE PAYMENT_NO = ?", a);
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID SET pr.MANUAL_CHECK_REQUIRED_YN = 'N', pr.MANUAL_CHECK_REASON_CD = NULL WHERE p.PAYMENT_NO = ?", a);
        CountDownLatch inPg = new CountDownLatch(1), release = new CountDownLatch(1);
        pg.prepare(pk, r -> {
            inPg.countDown();
            try {
                release.await(20, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return FakePgClient.cardApproval(r, OffsetDateTime.now());
        });
        pg.prepareInquiry(pk, r -> { throw new com.shop.payment.pg.PgNotFoundException("아직 닿지 않음"); });
        ExecutorService ex = Executors.newFixedThreadPool(1);
        try {
            Future<?> f = ex.submit(() -> payments.confirm(MEMBER, a, new PaymentConfirmRequest(pk, amt)));
            assertThat(inPg.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            if (longAgo) jdbc.update("UPDATE PAY_PAYMENT SET APPROVAL_REQUESTED_AT = ? WHERE PAYMENT_NO = ?", NOW.minusMinutes(3), a);
            exceptions.inquire(ROOT, a);
            assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", statusAfterInquiry);
            release.countDown();
            f.get(20, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            release.countDown();
            ex.shutdown();
        }
        return a;
    }

    private int abnormalRefunds(String paymentNo) {
        return count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST r JOIN PAY_PAYMENT p ON p.PAYMENT_ID = r.TARGET_PAYMENT_ID WHERE p.PAYMENT_NO = ?"
                + " AND r.PAYMENT_REFUND_REASON_CD = 'ABNORMAL_APPROVAL_AUTO_CANCEL'", paymentNo);
    }

    @Test
    @DisplayName("승인 요청이 가는 중에 PG가 거래 없음으로 답해도 실패로 정하지 않고, 바로 뒤 승인이 오면 정상 결제 (STB-105)")
    void notFoundWhileApprovalInFlight() throws Exception {
        String a = approvalArrivesAfterNotFound(false, "AUTHENTICATED");
        assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", "APPROVED").containsEntry("ORDER_STATUS_CD", "SHIPMENT_REQUESTED");
        assertThat(abnormalRefunds(a)).isZero();
    }

    @Test
    @DisplayName("거래 없음으로 실패가 된 뒤에 승인이 성공으로 돌아오면 버리지 않고 늦은 승인으로 받아 전액 자동 취소, 주문은 결제 대기 그대로 (STB-105)")
    void approvalAfterFailedByNotFound() throws Exception {
        String a = approvalArrivesAfterNotFound(true, "FAILED");
        assertThat(processing(a)).containsEntry("PAYMENT_STATUS_CD", "APPROVED").containsEntry("ORDER_STATUS_CD", "PAYMENT_PENDING");
        assertThat(jdbc.queryForObject("SELECT ABNORMAL_APPROVAL_YN FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", String.class, a)).isEqualTo("Y");
        assertThat(abnormalRefunds(a)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST r JOIN PAY_PAYMENT p ON p.ORDER_ID = r.ORDER_ID WHERE p.PAYMENT_NO = ?", a)).isZero();
    }

    private void reopen(String paymentNo) {
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID SET pr.MANUAL_CHECK_RESOLVED_AT = NULL,"
                + " pr.MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID = NULL WHERE p.PAYMENT_NO = ?", paymentNo);
    }

    @Test
    @DisplayName("PG 재조회: 승인이면 같은 적용으로 결제 완료되고 예외 완료(처리자 = 조회한 관리자), PG 무응답이면 그대로")
    void inquire() {
        String pk = "pk-" + key();
        String a = unknownPayment(pk);
        pg.prepareInquiry(pk, r -> { throw new PgUnknownResultException("timeout"); });
        PaymentExceptionService.Done none = exceptions.inquire(ROOT, a);
        assertThat(none.paymentStatusCd()).isEqualTo("UNKNOWN");
        assertThat(none.resolved()).isFalse();
        long amt = jdbc.queryForObject("SELECT REQUEST_AMT FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", Long.class, a);
        pg.prepareInquiry(pk, r -> FakePgClient.cardApproval(new FakePgClient.Request(r.pgCd(), pk, r.orderId(), amt), OffsetDateTime.now()));
        PaymentExceptionService.Done d = exceptions.inquire(ROOT, a);
        assertThat(d.paymentStatusCd()).isEqualTo("APPROVED");
        assertThat(d.resolved()).isTrue();
        assertThat(processing(a)).containsEntry("RESULT_CONFIRM_ROUTE_CD", "PG_INQUIRY").containsEntry("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID", ROOT)
                .containsEntry("ORDER_STATUS_CD", "SHIPMENT_REQUESTED");
        assertThat(code(() -> exceptions.inquire(ROOT, a))).isEqualTo(ErrorCode.PAYMENT_EXCEPTION_NOT_OPEN);
    }

    @Test
    @DisplayName("앞 예외를 확정 없이 끝낸 결제가 뒤에 승인됐는데 카드사 코드에 대응이 없으면 새 예외로 다시 나온다 (PYC-185 A)")
    void unmappedCardAfterResolved() {
        String pk = "pk-" + key();
        String no = unknownPayment(pk);
        // 앞 예외가 끝난 상태를 만든다. 지금은 화면으로 이렇게 닫을 수 없지만(대기-27 A) 그 전에 닫힌 행이 남아 있을 수 있다
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID SET pr.MANUAL_CHECK_RESOLVED_AT = ?,"
                + " pr.MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID = ? WHERE p.PAYMENT_NO = ?", NOW, ROOT, no);
        long amt = jdbc.queryForObject("SELECT REQUEST_AMT FROM PAY_PAYMENT WHERE PAYMENT_NO = ?", Long.class, no);
        pg.prepareInquiry(pk, r -> {
            PgPayment a = FakePgClient.cardApproval(new FakePgClient.Request(r.pgCd(), pk, r.orderId(), amt), OffsetDateTime.now());
            PgPayment.Card c = a.card();
            return new PgPayment(a.status(), a.paymentKey(), a.lastTransactionKey(), a.method(), a.approvedAt(), a.totalAmount(), a.balanceAmount(), a.discountAmount(), a.isPartialCancelable(),
                    new PgPayment.Card(c.amount(), "ZZ", c.acquirerCode(), c.number(), c.installmentPlanMonths(), c.isInterestFree(), c.interestPayer(), c.approveNo(), c.useCardPoint(), c.cardType(), c.ownerType(), c.authMethod()),
                    a.easyPay(), a.receiptUrl(), a.orderId());
        });
        assertThat(exceptions.inquire(ROOT, no).resolved()).isFalse();
        assertThat(processing(no)).containsEntry("PAYMENT_STATUS_CD", "APPROVED").containsEntry("MANUAL_CHECK_REASON_CD", "PG_CODE_UNMAPPED").containsEntry("MANUAL_CHECK_RESOLVED_AT", null);
    }

    // ---------------------------------------------------------------- 동시성

    private List<String> race(Callable<?> x, Callable<?> y) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> fs = new ArrayList<>();
        for (Callable<?> c : List.of(x, y))
            fs.add(ex.submit(() -> {
                go.await();
                try {
                    Object o = c.call();
                    return o instanceof Result r ? r.name() : "OK";
                } catch (BusinessException e) {
                    return e.code().name();
                }
            }));
        go.countDown();
        List<String> out = new ArrayList<>();
        for (Future<String> f : fs) out.add(f.get(60, java.util.concurrent.TimeUnit.SECONDS));
        ex.shutdown();
        return out;
    }

    @Test
    @DisplayName("동시성: 같은 취소를 운영자 둘이 동시에 재전송 → 한 명만 선점해 PG 1회, 다른 쪽은 409 (PYC-169 A)")
    void concurrentResend() throws Exception {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = failedException(p, item);
        pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));
        long id = cancelId(cno);
        List<String> outs = race(() -> refunds.resend(id, ROOT, null), () -> refunds.resend(id, KIM, null));
        assertThat(outs).containsExactlyInAnyOrder("OK", "PAYMENT_EXCEPTION_NOT_OPEN");
        assertThat(pg.cancelCalls(cno)).isEqualTo(5);
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
        assertThat(l(payment(p.paymentId()).get("REFUND_PENDING_AMT"))).isZero();
    }

    @Test
    @DisplayName("동시성: 운영자 재전송과 자동 재시도 배치가 같은 취소를 → PG 1회, 재시도는 건너뜀 (PYC-123 A)")
    void resendVersusRetry() throws Exception {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = failedException(p, item);
        pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));
        long id = cancelId(cno);
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);   // 배치가 집을 수 있게 보이도록
        jdbc.update("UPDATE PAY_PAYMENT SET REFUND_PENDING_AMT = ? WHERE PAYMENT_ID = ?", cancel(cno).get("REFUND_AMT"), p.paymentId());   // 재시도를 기다리는 실패는 금액을 잡고 있다
        List<String> outs = race(() -> refunds.resend(id, ROOT, null), () -> refunds.retryCancel(id));
        assertThat(outs).contains("SKIPPED");
        assertThat(pg.cancelCalls(cno)).isEqualTo(5);
        assertThat(cancel(cno).get("PAYMENT_REFUND_PROCESS_STATUS_CD")).isEqualTo("COMPLETED");
        assertAmounts(p, 0, l(cancel(cno).get("REFUND_AMT")));
    }

    // ---------------------------------------------------------------- 재전송 뒤 PG에 거래가 없을 때 (5-9 A, PYC-172 A)

    private void due(String cno) {
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_INQUIRY_AT = ? WHERE CANCEL_NO = ?", NOW.minusSeconds(1), cno);
    }

    private void assertAmounts(Paid p, long pending, long canceled) {
        Map<String, Object> pay = payment(p.paymentId());
        assertThat(l(pay.get("REFUND_PENDING_AMT"))).isEqualTo(pending);
        assertThat(l(pay.get("PG_CANCELED_AMT"))).isEqualTo(canceled);
    }

    /** 재전송했으나 응답을 받지 못한 취소 (PG에도 거래 없음) */
    private String resentButLost(Paid p, long item) {
        String cno = failedException(p, item);
        pg.prepareCancel(cno, r -> { throw new PgUnknownResultException("timeout"); });
        assertThat(refunds.resend(cancelId(cno), ROOT, "FAILED").sent()).isEqualTo(Result.UNKNOWN);
        assertThat(detail(cno)).containsEntry("MANUAL_CHECK_REQUIRED_YN", "Y").containsEntry("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID", ROOT);
        return cno;
    }

    @ParameterizedTest(name = "멈춘 상태 {0}")
    @ValueSource(strings = {"UNKNOWN", "REQUESTED"})
    @DisplayName("재전송 → 응답 없음(UNKNOWN) 또는 PG를 부르기 전 서버 중단(REQUESTED) → 조회에서 거래 없음 → 같은 취소번호로 다시 보내 완료, 금액은 한 번")
    void resendLostThenSentAgain(String stopped) {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = resentButLost(p, item);
        long amt = l(cancel(cno).get("REFUND_AMT"));
        assertAmounts(p, amt, 0);
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET PAYMENT_REFUND_PROCESS_STATUS_CD = ? WHERE CANCEL_NO = ?", stopped, cno);
        pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));
        due(cno);

        assertThat(refunds.inquireCancel(cancelId(cno))).isEqualTo(Result.COMPLETED);
        assertThat(pg.cancelCalls(cno)).isEqualTo(6);   // 처음 1 + 재시도 3 + 재전송 1 + 이번 1
        assertThat(pg.cancelCalls(p.cancelNo(2))).isZero();
        assertThat(cancel(cno).get("PAYMENT_REFUND_PROCESS_STATUS_CD")).isEqualTo("COMPLETED");
        assertThat(refundOf(item)).containsEntry("REFUND_REQUEST_STATUS_CD", "COMPLETED");
        assertAmounts(p, 0, amt);
    }

    @Test
    @DisplayName("거래 없음이 되풀이되면 조회 한도에서 멈추고 예외를 다시 연다 → 화면에서 실패 확정 → 새 취소번호로 한 번만 환불")
    void notFoundRepeatsUntilLimit() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = resentButLost(p, item);
        long id = cancelId(cno), amt = l(cancel(cno).get("REFUND_AMT"));
        assertThat(l(cancel(cno).get("INQUIRY_CNT"))).isZero();
        for (int i = 1; i <= 9; i++) {
            due(cno);
            assertThat(refunds.inquireCancel(id)).as("%d번째 조회", i).isEqualTo(Result.UNKNOWN);
        }
        due(cno);
        assertThat(refunds.inquireCancel(id)).isEqualTo(Result.INQUIRY_LIMIT);
        assertThat(pg.cancelCalls(cno)).isEqualTo(14);   // 앞의 5 + 다시 보내기 9, 한도에서는 보내지 않음
        assertThat(detail(cno)).containsEntry("MANUAL_CHECK_RESOLVED_AT", null).containsEntry("MANUAL_CHECK_RESOLVED_BY_ADMIN_USER_ID", null)
                .containsEntry("REFUND_MANUAL_CHECK_REASON_CD", "OTHER");
        assertThat(String.valueOf(detail(cno).get("PG_RESULT_MESSAGE_CN"))).contains("거래 없음");
        assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "UNKNOWN").containsEntry("NEXT_INQUIRY_AT", null);
        assertThat(refundOf(item)).containsEntry("REFUND_REQUEST_STATUS_CD", "ON_HOLD").containsEntry("REFUND_HOLD_REASON_CD", "EXECUTION_UNKNOWN");
        assertAmounts(p, amt, 0);   // 결과를 모르므로 잡아 둔다
        assertThat(refunds.inquireCancel(id)).isEqualTo(Result.SKIPPED);

        long refundId = l(refundOf(item).get("REFUND_REQUEST_ID"));
        assertThat(refunds.confirmFailed(id, ROOT, "UNKNOWN").refund().refundRequestStatusCd()).isEqualTo("REQUESTED");
        assertAmounts(p, 0, 0);
        assertThat(refunds.process(refundId)).isEqualTo(Result.COMPLETED);
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
        assertAmounts(p, 0, amt);
    }

    @Test
    @DisplayName("취소 조회: PG는 취소됐다는데 우리 쪽 반영이 거듭 실패하면 금액은 그대로 두고 한도에서 예외로 → 완료 확정으로 한 번만 반영")
    void cancelApplyErrorReachesLimit() {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = resentButLost(p, item);
        long id = cancelId(cno), amt = l(cancel(cno).get("REFUND_AMT"));
        pg.prepareCancelInquiry(cno, r -> new PgCancel("DONE", "tx-late", amt, null, -1, 0, 0, null, null));   // 음수 할인이라 CHECK에 걸린다
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET INQUIRY_CNT = 8 WHERE CANCEL_NO = ?", cno);
        due(cno);
        assertThat(refunds.inquireCancel(id)).isEqualTo(Result.STILL_UNKNOWN);
        assertAmounts(p, amt, 0);
        due(cno);
        assertThat(refunds.inquireCancel(id)).isEqualTo(Result.INQUIRY_LIMIT);
        assertThat(detail(cno)).containsEntry("MANUAL_CHECK_RESOLVED_AT", null);
        assertAmounts(p, amt, 0);
        assertThat(refunds.confirmCompleted(id, ROOT, "UNKNOWN").refund().refundRequestStatusCd()).isEqualTo("COMPLETED");
        assertAmounts(p, 0, amt);
    }

    @Test
    @DisplayName("동시성: 재전송이 응답 없이 끝난 취소를 조회 두 건이 동시에 → 한 건만 다시 보내고 금액은 한 번")
    void concurrentInquiryAfterResend() throws Exception {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = resentButLost(p, item);
        long id = cancelId(cno), amt = l(cancel(cno).get("REFUND_AMT"));
        pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));
        due(cno);
        assertThat(race(() -> refunds.inquireCancel(id), () -> refunds.inquireCancel(id))).containsExactlyInAnyOrder("COMPLETED", "SKIPPED");
        assertThat(pg.cancelCalls(cno)).isEqualTo(6);
        assertAmounts(p, 0, amt);
    }

    @Test
    @DisplayName("동시성: 재전송이 PG 답을 기다리는 동안 조회 배치가 거래 없음을 받아 다시 보냄 → 같은 취소번호라 PG 취소 한 건, 늦은 답은 건너뛰고 금액은 한 번")
    void inquiryWhileResendWaits() throws Exception {
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = failedException(p, item);
        long id = cancelId(cno), amt = l(cancel(cno).get("REFUND_AMT"));
        CountDownLatch waiting = new CountDownLatch(1), release = new CountDownLatch(1);
        pg.prepareCancel(cno, r -> {
            if (r.call() == 5) {   // 운영자 재전송의 PG 호출
                waiting.countDown();
                try {
                    if (!release.await(30, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("풀어 주지 않음");
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            return FakePgClient.doneCancel(r, OffsetDateTime.now());
        });
        ExecutorService ex = Executors.newSingleThreadExecutor();
        try {
            Future<RefundProcessor.ManualResult> resend = ex.submit(() -> refunds.resend(id, ROOT, null));
            assertThat(waiting.await(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            due(cno);   // 응답 대기 한도가 지남
            assertThat(refunds.inquireCancel(id)).isEqualTo(Result.COMPLETED);
            release.countDown();
            assertThat(resend.get(30, java.util.concurrent.TimeUnit.SECONDS).sent()).isEqualTo(Result.SKIPPED);
        } finally {
            release.countDown();
            ex.shutdown();
        }
        assertThat(pg.cancelCalls(cno)).isEqualTo(6);
        assertThat(count("SELECT COUNT(*) FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ?", p.paymentId())).isEqualTo(1);
        assertAmounts(p, 0, amt);
        assertThat(refundOf(item).get("REFUND_REQUEST_STATUS_CD")).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("자동 재시도를 기다리던 실패에 예외가 걸림(매일 검증): 재전송은 처리 중 금액을 두 번 잡지 않고, 실패 확정은 재시도를 멈추고 금액을 푼다")
    void exceptionOnRetryPending() {
        for (boolean resend : new boolean[]{true, false}) {
            Paid p = paidOrder(1, 2);
            long item = requestItems(p.orderId()).get(0);
            String cno = p.cancelNo(1);
            pg.prepareCancel(cno, r -> { throw new PgDeclinedException("PROVIDER_ERROR", "카드사 일시 오류"); });
            shortage(item, 1, notice());
            long id = cancelId(cno), amt = l(cancel(cno).get("REFUND_AMT"));
            assertThat(cancel(cno).get("NEXT_RETRY_AT")).isNotNull();
            assertAmounts(p, amt, 0);
            jdbc.update("UPDATE PAY_PAYMENT_REFUND_DETAIL SET MANUAL_CHECK_REQUIRED_YN = 'Y', REFUND_MANUAL_CHECK_REASON_CD = 'OTHER' WHERE PAYMENT_REFUND_ID = ?", id);
            pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));
            if (resend) {
                assertThat(refunds.resend(id, ROOT, "FAILED").sent()).isEqualTo(Result.COMPLETED);
                assertAmounts(p, 0, amt);
            } else {
                refunds.confirmFailed(id, ROOT, "FAILED");
                assertThat(cancel(cno)).containsEntry("PAYMENT_REFUND_PROCESS_STATUS_CD", "FAILED").containsEntry("NEXT_RETRY_AT", null);
                assertAmounts(p, 0, 0);
                assertThat(refunds.retryCancel(id)).isEqualTo(Result.SKIPPED);
            }
        }
    }

    // ---------------------------------------------------------------- HTTP

    record Login(jakarta.servlet.http.Cookie session, jakarta.servlet.http.Cookie csrf) {
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder with(
                org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b) {
            return b.cookie(session, csrf).header("X-CSRF-Token", csrf.getValue());
        }
    }

    private Login login(String loginId, long adminId) throws Exception {
        var r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/auth/login")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"" + loginId + "\", \"password\": \"" + PW + "\"}")).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Login l = new Login(r.getResponse().getCookie("SHOP_ADMIN_SESSION"), r.getResponse().getCookie("SHOP_ADMIN_CSRF"));
        mvc.perform(l.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/auth/mfa"))
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content("{\"code\": \"" + sms.lastCode(phone(adminId)) + "\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        return l;
    }

    private static String phone(long id) {
        return String.format("0109000%04d", id);
    }

    @Test
    @DisplayName("HTTP: 고객 응대(물류 + 고객 응대 역할)는 결제 상세 200(사유 머리글, 접속 기록 VIEW)·재전송 403, 최고 관리자는 예외 처리함 200·사유 없는 목록 400·재전송 200과 작업 로그")
    void http() throws Exception {
        var M = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.class;
        Paid p = paidOrder(1, 2);
        long item = requestItems(p.orderId()).get(0);
        String cno = failedException(p, item);
        pg.prepareCancel(cno, r -> FakePgClient.doneCancel(r, OffsetDateTime.now()));

        // 고객 응대 역할만으로 보려고 물류 담당 wh.ich에게 고객 응대 역할을 더한다 (관리자 7은 결제 운영 역할도 있어 처리 권한이 있음)
        jdbc.update("INSERT INTO SYS_ADMIN_USER_ROLE (ADMIN_USER_ID, ADMIN_ROLE_ID, VALID_FROM_AT, GRANTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY, CREATED_AT)"
                + " VALUES (?, (SELECT ADMIN_ROLE_ID FROM SYS_ADMIN_ROLE WHERE ROLE_CD = 'CUSTOMER_SERVICE'), '2026-12-01 00:00:00', 1, 'SYSTEM', 'TEST', NOW(6))", ICH);
        Login kim = login("wh.ich", ICH);
        mvc.perform(kim.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/payments/" + p.paymentNo()))
                        .header("X-Access-Reason", "CUSTOMER_INQUIRY"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.cancels[0].CANCEL_NO").value(cno));
        Map<String, Object> log = jdbc.queryForMap("SELECT * FROM SYS_PII_ACCESS_LOG WHERE PII_ACCESS_LOG_ID > ? ORDER BY PII_ACCESS_LOG_ID DESC LIMIT 1", maxAccessLog);
        assertThat(log).containsEntry("ACCESS_TYPE_CD", "VIEW").containsEntry("SCREEN_FUNCTION_CD", "PAY_PAYMENT").containsEntry("ACCESS_REASON_CD", "CUSTOMER_INQUIRY")
                .containsEntry("QUERY_CONDITION_CN", "order=" + p.orderNo());   // 결제 화면도 주문번호 (주문 OC-382 A)
        mvc.perform(kim.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/payment-cancels/" + cno + "/resend"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"memo\": \"재전송\", \"seenStatusCd\": \"FAILED\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());

        Login root = login("admin.root", ROOT);
        mvc.perform(root.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/payment-exceptions")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.cancels[?(@.CANCEL_NO == '" + cno + "')]").exists());
        mvc.perform(root.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/admin/payments")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        mvc.perform(root.with(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/payment-cancels/" + cno + "/resend"))
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"memo\": \"카드사 복구 확인 뒤 재전송\", \"seenStatusCd\": \"FAILED\"}"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.refund.refundRequestStatusCd").value("COMPLETED"));
        Map<String, Object> act = jdbc.queryForMap("SELECT * FROM SYS_ADMIN_ACTION_LOG WHERE ADMIN_ACTION_LOG_ID > ? ORDER BY ADMIN_ACTION_LOG_ID DESC LIMIT 1", maxActionLog);
        assertThat(act).containsEntry("ACTION_TYPE_CD", "STATUS_CHANGE").containsEntry("TARGET_TABLE_NM", "PAY_PAYMENT_REFUND");
        assertThat(act.get("REFERENCE_JSON").toString()).contains("운영자 재전송").contains("카드사 복구");
    }

    @Test
    @DisplayName("결제 목록 조건 (관리자 03, IM-562 A): 회원번호·수단·용도·실패 사유·예외 미처리·이상 승인이 SQL로 센 건수와 같다")
    void paymentListFilters() {
        Paid p = paidOrder(1, 1);
        jdbc.update("UPDATE PAY_PAYMENT_PROCESSING SET MANUAL_CHECK_REQUIRED_YN = 'Y', MANUAL_CHECK_REASON_CD = 'OTHER' WHERE PAYMENT_ID = ?", p.paymentId());
        java.time.LocalDate to = NOW.toLocalDate(), from = to.minusDays(30);
        String base = " FROM PAY_PAYMENT p JOIN PAY_PAYMENT_PROCESSING pr ON pr.PAYMENT_ID = p.PAYMENT_ID WHERE p.CREATED_AT >= ? AND p.CREATED_AT < ?";
        java.util.function.BiFunction<String, Object[], Long> sql = (w, a) -> {
            Object[] args = new Object[a.length + 2];
            args[0] = from.atStartOfDay();
            args[1] = to.plusDays(1).atStartOfDay();
            System.arraycopy(a, 0, args, 2, a.length);
            return jdbc.queryForObject("SELECT COUNT(*)" + base + w, Long.class, args);
        };
        String memberNo = jdbc.queryForObject("SELECT m.MEMBER_NO FROM PAY_PAYMENT p JOIN MBR_MEMBER m ON m.MEMBER_ID = p.MEMBER_ID WHERE p.PAYMENT_ID = ?", String.class, p.paymentId());
        var all = paymentQueries.payments(new com.shop.admin.query.AdminPaymentQueryService.PaymentSearch(from, to, null, null, null), new com.shop.admin.query.AdminQueryService.Paging(1, 50));
        assertThat(all.totalCnt()).isEqualTo(sql.apply("", new Object[0]));
        var byMember = paymentQueries.payments(new com.shop.admin.query.AdminPaymentQueryService.PaymentSearch(from, to, null, null, null,
                memberNo, "CARD", "ORDER", null, false, false), new com.shop.admin.query.AdminQueryService.Paging(1, 50));
        assertThat(byMember.totalCnt()).isPositive().isEqualTo(sql.apply(" AND p.MEMBER_ID = (SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?)"
                + " AND p.PAYMENT_METHOD_CD = 'CARD' AND p.PAYMENT_PURPOSE_CD = 'ORDER'", new Object[]{memberNo}));
        assertThat(byMember.condition()).contains("회원번호=" + memberNo).contains("수단=CARD").contains("용도=ORDER");
        var open = paymentQueries.payments(new com.shop.admin.query.AdminPaymentQueryService.PaymentSearch(from, to, null, null, null,
                null, null, null, null, true, false), new com.shop.admin.query.AdminQueryService.Paging(1, 50));
        assertThat(open.totalCnt()).isPositive().isEqualTo(sql.apply(" AND pr.MANUAL_CHECK_REQUIRED_YN = 'Y' AND pr.MANUAL_CHECK_RESOLVED_AT IS NULL", new Object[0]));
        assertThat(open.items()).anySatisfy(r -> assertThat(r.get("PAYMENT_NO")).isEqualTo(p.paymentNo()));
        var abnormal = paymentQueries.payments(new com.shop.admin.query.AdminPaymentQueryService.PaymentSearch(from, to, null, null, null,
                null, null, null, "PG_DECLINED", false, true), new com.shop.admin.query.AdminQueryService.Paging(1, 50));
        assertThat(abnormal.totalCnt()).isEqualTo(sql.apply(" AND p.PAYMENT_FAILURE_REASON_CD = 'PG_DECLINED' AND p.ABNORMAL_APPROVAL_YN = 'Y'", new Object[0]));
        assertThat(abnormal.condition()).contains("이상 승인만").contains("실패 사유=PG_DECLINED");
        // 결제 상태(표시, 취소 포함)와 승인 결과는 따로 거름 (관리자 32 IM-949 B)
        var paid = paymentQueries.payments(new com.shop.admin.query.AdminPaymentQueryService.PaymentSearch(from, to, "APPROVED", null, null,
                null, null, null, null, false, false, "PAID"), new com.shop.admin.query.AdminQueryService.Paging(1, 50));
        assertThat(paid.totalCnt()).isPositive().isEqualTo(sql.apply(" AND p.PAYMENT_STATUS_CD = 'APPROVED' AND p.PAYMENT_DISPLAY_STATUS_CD = 'PAID'", new Object[0]));
        assertThat(paid.condition()).contains("결제 상태=PAID").contains("승인 결과=APPROVED");
        // 환불 요청 목록 회원번호 (관리자 32 IM-950 A): 회원번호만 주면 기간은 그대로
        var refunds = paymentQueries.refunds(new com.shop.admin.query.AdminPaymentQueryService.RefundSearch(from, to, null, null, null, null, memberNo),
                new com.shop.admin.query.AdminQueryService.Paging(1, 50));
        assertThat(refunds.totalCnt()).isEqualTo(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID"
                + " WHERE r.REQUESTED_AT >= ? AND r.REQUESTED_AT < ? AND o.MEMBER_ID = (SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_NO = ?)", Long.class,
                from.atStartOfDay(), to.plusDays(1).atStartOfDay(), memberNo));
        assertThat(refunds.condition()).contains("회원번호=" + memberNo);
    }
}
