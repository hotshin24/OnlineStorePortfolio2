package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService.CompletionResult;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.discount.DiscountResolver.Unused;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService.Quote;
import com.shop.order.service.OrderCreateService.QuoteRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderHoldService;
import com.shop.order.service.OrderPaymentSupport;
import com.shop.order.service.PurchaseConfirmService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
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
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 주문·결제·취소·반품에 연결한 할인 (PM-192 A, OC-391 A). 사용자가 정한 시험: 적용 순서, 원 단위 계산, 부분 반품, 전체 취소, 쿠폰 복원, 할인 총액 일치, 동시 주문.
 * 회원 1 PLATINUM(등급 할인 2%, 무료배송), 회원 3 SILVER(할인 없음). SKU 1 코트 359,000원, 4 니트 109,000원, 7 파자마 상의 39,000원.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, OrderDiscountIndependentTest.Clocks.class})
class OrderDiscountIndependentTest {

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
    @Autowired ConsumerWithdrawalReturnService returns;
    @Autowired OrderHoldService holds;
    @Autowired com.shop.order.service.ResaleCheckService resale;
    @Autowired com.shop.order.service.ResaleHoldAlertService resaleAlerts;
    @Autowired com.shop.claim.service.ReturnRequestService claims;
    @Autowired com.shop.notification.service.NotificationService notifications;

    @Autowired OrderPaymentSupport paymentSupport;
    @Autowired TransactionTemplate tx;
    @Autowired com.shop.order.mapper.OrderCheckMapper checks;

    long maxPolicy;
    long maxCoupon;
    long maxMemberId;
    long maxOrderId;
    long maxShipmentId;
    long maxExceptionId;
    long maxLedgerId;
    long maxRunId;
    Map<String, Object> savedColor;
    List<Map<String, Object>> savedStock;
    List<Map<String, Object>> savedJobs;

    @BeforeEach
    void save() {
        maxPolicy = jdbc.queryForObject("SELECT MAX(DISCOUNT_POLICY_ID) FROM PRM_DISCOUNT_POLICY", Long.class);
        maxCoupon = jdbc.queryForObject("SELECT MAX(MEMBER_COUPON_ID) FROM PRM_MEMBER_COUPON", Long.class);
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
        // 니트는 테스트 데이터에서 예약 판매 중이고 파자마 낱개는 안전 재고뿐이라, 이 시험 동안만 바로 살 수 있게 한다
        savedColor = jdbc.queryForMap("SELECT * FROM PRD_STYLE_COLOR WHERE STYLE_COLOR_ID = 3");
        jdbc.update("UPDATE PRD_STYLE_COLOR SET PREORDER_YN = 'N', PREORDER_SUSPENDED_AT = NULL, PREORDER_SUSPENSION_REASON_CD = NULL WHERE STYLE_COLOR_ID = 3");
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 50, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID IN (4, 7, 8) AND WAREHOUSE_ID = 1", NOW);
    }

    @AfterEach
    void restore() {
        clock.set(NOW);
        jdbc.update("DELETE FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = 'AVAILABLE', RESERVED_ORDER_ID = NULL, RESERVED_AT = NULL, USED_ORDER_ID = NULL, USED_AT = NULL WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("UPDATE PRD_STYLE_COLOR SET PREORDER_YN = ?, PREORDER_SUSPENDED_AT = ?, PREORDER_SUSPENSION_REASON_CD = ? WHERE STYLE_COLOR_ID = 3",
                savedColor.get("PREORDER_YN"), savedColor.get("PREORDER_SUSPENDED_AT"), savedColor.get("PREORDER_SUSPENSION_REASON_CD"));
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET COUPON_EXCLUDED_YN = 'N' WHERE STYLE_ID = 2");
        jdbc.update("DELETE FROM MBR_SANCTION WHERE SANCTION_REASON_CD = 'DISCTEST'");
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
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ? ORDER BY ORDER_RECORD_ID DESC", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
        jdbc.update("DELETE FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("DELETE FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID > ? ORDER BY DISCOUNT_POLICY_BUDGET_LEDGER_ID DESC", maxPolicy);
        for (String t : List.of("PRM_DISCOUNT_POLICY_TARGET", "PRM_DISCOUNT_POLICY_RULE", "PRM_DISCOUNT_POLICY"))
            jdbc.update("DELETE FROM " + t + " WHERE DISCOUNT_POLICY_ID > ?", maxPolicy);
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

    // ---------------------------------------------------------------- 할인과 주문을 만드는 도우미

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

    private Map<String, Object> item(long orderItemId) {
        return jdbc.queryForMap("SELECT * FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItemId);
    }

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

    private long insert(String table, String keyCol, Object from, Map<String, Object> over) {
        Map<String, Object> row = new LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM " + table + " WHERE " + keyCol + " = ? LIMIT 1", from));
        jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND (GENERATION_EXPRESSION <> '' OR EXTRA LIKE '%auto_increment%')",
                String.class, table).forEach(row::remove);
        row.putAll(over);
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", row.keySet()) + ") VALUES (" + String.join(", ", Collections.nCopies(row.size(), "?")) + ")", row.values().toArray());
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 테스트 데이터의 정책을 본뜬다. 101 상품 쿠폰, 102 장바구니 쿠폰, 103 배송비 쿠폰, 104 즉시 할인 @param styles 대상 상품, 비면 전체 상품 */
    private long policy(long from, Integer amt, String rate, long min, String gradeStackable, long... styles) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("DISCOUNT_POLICY_NO", "PRM2699" + String.format("%04d", new Random().nextInt(10000)));
        o.put("BENEFIT_METHOD_CD", amt != null ? "FIXED_AMOUNT" : rate != null ? "RATE" : "FREE_SHIPPING");
        o.put("DISCOUNT_AMT", amt);
        o.put("DISCOUNT_RT", rate);
        o.put("MIN_PURCHASE_AMT", min);
        o.put("GRADE_DISCOUNT_STACKABLE_YN", gradeStackable);
        o.put("POLICY_START_AT", NOW.minusDays(1));
        o.put("POLICY_END_AT", NOW.plusDays(20));
        return tx.execute(x -> {
            long id = insert("PRM_DISCOUNT_POLICY", "DISCOUNT_POLICY_ID", from, o);
            Map<String, Object> rule = new LinkedHashMap<>(Map.of("DISCOUNT_POLICY_ID", id));
            if (from == 102) rule.put("PUBLIC_COUPON_CD", "T" + id);
            insert("PRM_DISCOUNT_POLICY_RULE", "DISCOUNT_POLICY_ID", from, rule);
            for (long style : styles) insert("PRM_DISCOUNT_POLICY_TARGET", "DISCOUNT_POLICY_TARGET_ID", 1L, Map.of("DISCOUNT_POLICY_ID", id, "STYLE_ID", style, "TARGET_APPLY_START_AT", NOW.minusDays(1)));
            return id;
        });
    }

    private long coupon(long member, long policyId) {
        String type = jdbc.queryForObject("SELECT DISCOUNT_POLICY_TYPE_CD FROM PRM_DISCOUNT_POLICY WHERE DISCOUNT_POLICY_ID = ?", String.class, policyId);
        return tx.execute(x -> insert("PRM_MEMBER_COUPON", "MEMBER_COUPON_ID", 8802L, Map.of("DISCOUNT_POLICY_ID", policyId, "DISCOUNT_POLICY_TYPE_CD", type, "MEMBER_ID", member,
                "ISSUE_KEY_VAL", "T:" + key(), "USAGE_START_AT", NOW.minusDays(1), "EXPIRES_AT", NOW.plusDays(15))));
    }

    private String state(long couponId) {
        return jdbc.queryForObject("SELECT COUPON_STATUS_CD FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", String.class, couponId);
    }

    private static OrderCreateRequest.Line line(long sku, int qty, Long coupon) { return new OrderCreateRequest.Line(sku, qty, coupon); }

    private Quote quote(long member, List<OrderCreateRequest.Line> lines, Long cart, Long fee) {
        return orders.quote(member, SalesChannel.APP, new QuoteRequest("CART", lines, null, cart, fee));
    }

    private long order(long member, List<OrderCreateRequest.Line> lines, Long cart, Long fee, long amount) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "호수 " + key().substring(0, 8), "DOOR", null, null, null, null);
        String no = orders.create(member, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11", null, null, null, cart, fee)).orderNo();
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
    }

    private String no(long orderId) { return jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId); }

    private void pay(long member, long orderId) {
        long amount = l(row(orderId).get("PAYMENT_AMT"));
        String p = payments.start(member, no(orderId), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(member, p, new PaymentConfirmRequest("pk-" + key(), amount));
    }

    private Map<String, Object> row(long orderId) { return jdbc.queryForMap("SELECT * FROM ORD_ORDER WHERE ORDER_ID = ?", orderId); }

    private long sum(long orderId, String col) {
        return jdbc.queryForObject("SELECT SUM(" + col + ") FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ?", Long.class, orderId);
    }

    private long refunded(long orderId) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(PAYMENT_REFUND_AMT), 0) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
    }

    private void cancelOrder(long member, long orderId) {
        ActorContext.callAs(Actor.member(member), () -> { cancel.cancelByCustomer(member, no(orderId)); return null; });
    }

    /** 주문 행의 할인 합계 = 상품 행의 합, 낼 금액 = 상품 금액 − 할인 + 배송비 */
    private void balanced(long orderId) {
        Map<String, Object> o = row(orderId);
        assertThat(l(o.get("PROMOTION_DISCOUNT_AMT"))).isEqualTo(sum(orderId, "d.ITEM_PROMOTION_DISCOUNT_AMT"));
        assertThat(l(o.get("COUPON_DISCOUNT_AMT"))).isEqualTo(sum(orderId, "d.ITEM_PRODUCT_COUPON_DISCOUNT_AMT + d.ITEM_CART_COUPON_DISCOUNT_AMT"));
        assertThat(l(o.get("GRADE_DISCOUNT_AMT"))).isEqualTo(sum(orderId, "d.ITEM_GRADE_DISCOUNT_AMT"));
        assertThat(l(o.get("PAYMENT_AMT"))).isEqualTo(sum(orderId, "i.ITEM_PAYMENT_AMT") + l(o.get("BASE_DELIVERY_FEE_AMT")) - l(o.get("DELIVERY_FEE_DISCOUNT_AMT")));
    }

    private static void refused(Runnable r, Long couponId, Unused why) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.code()).isEqualTo(ErrorCode.COUPON_NOT_USABLE);
            if (why != null) assertThat(e.properties().get("unusedCoupons")).isEqualTo(Map.of(couponId, why));
        });
    }

    // ---------------------------------------------------------------- 23번의 시험

    record Used(long policy, long amt) {}

    /** 주문 행과 쿠폰에서 직접 다시 뽑은 정책별 할인. 원장이나 규칙 행은 보지 않는다 */
    private List<Used> discounts(long orderId) {
        List<Used> out = new ArrayList<>();
        for (Map<String, Object> r : jdbc.queryForList("SELECT d.*, (SELECT DISCOUNT_POLICY_ID FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = d.PRODUCT_MEMBER_COUPON_ID) PP,"
                + " (SELECT DISCOUNT_POLICY_ID FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = d.CART_MEMBER_COUPON_ID) CP"
                + " FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ?", orderId)) {
            if (r.get("PRODUCT_DISCOUNT_POLICY_ID") != null) out.add(new Used(l(r.get("PRODUCT_DISCOUNT_POLICY_ID")), l(r.get("ITEM_PROMOTION_DISCOUNT_AMT"))));
            if (r.get("PP") != null) out.add(new Used(l(r.get("PP")), l(r.get("ITEM_PRODUCT_COUPON_DISCOUNT_AMT"))));
            if (r.get("CP") != null) out.add(new Used(l(r.get("CP")), l(r.get("ITEM_CART_COUPON_DISCOUNT_AMT"))));
        }
        return out;
    }

    @Test
    @DisplayName("[23] 주문·결제·만료·취소를 400번 아무렇게나 해도: 정책의 예약·사용 금액 = 살아 있는 주문의 할인 합, 쿠폰 상태 = 그 주문의 상태, 환불 = 낸 금액, 예산을 넘지 않음")
    void randomOrders() {
        Random rnd = new Random(2316);
        long[] member = {1, 3, copyMember("무작위하나"), copyMember("무작위둘")};
        long sale = policy(104, 7_000, null, 0, "Y", 2), prod = policy(101, null, "7.0", 0, "Y", 2), cart = policy(102, 4_999, null, 30_000, "Y"), fee = policy(103, null, null, 0, "Y");
        Map<Long, Long> budget = new LinkedHashMap<>(Map.of(sale, 40_000L, prod, 30_000L, cart, 25_000L));
        budget.forEach((p, b) -> jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_RESERVED_AMT = 0, BUDGET_USED_AMT = 0, BUDGET_AMT = ? WHERE DISCOUNT_POLICY_ID = ?", b, p));
        Map<Long, List<Long>> wallet = new HashMap<>();
        Map<Long, Long> policyOf = new HashMap<>();
        for (long m : member) for (long p : new long[]{prod, prod, cart, cart, fee}) {
            long c = coupon(m, p);
            wallet.computeIfAbsent(m, x -> new ArrayList<>()).add(c);
            policyOf.put(c, p);
        }
        Map<Long, String> st = new LinkedHashMap<>();
        Map<Long, Long> owner = new HashMap<>();
        Map<Long, List<Long>> couponsOf = new HashMap<>();
        Map<String, Integer> tally = new TreeMap<>();
        for (int step = 0; step < 400; step++) {
            int op = rnd.nextInt(10);
            if (op < 5) {
                long m = member[rnd.nextInt(4)];
                List<Long> mine = wallet.get(m);
                Long pc = rnd.nextInt(2) == 0 ? mine.get(rnd.nextInt(2)) : null, cc = rnd.nextInt(2) == 0 ? mine.get(2 + rnd.nextInt(2)) : null, fc = rnd.nextInt(3) == 0 ? mine.get(4) : null;
                List<OrderCreateRequest.Line> lines = new ArrayList<>(List.of(line(4, 1 + rnd.nextInt(2), pc)));
                if (rnd.nextBoolean()) lines.add(line(rnd.nextBoolean() ? 7 : 8, 1, null));
                try {
                    Quote q = quote(m, lines, cc, fc);
                    if (!q.unusedCoupons().isEmpty()) {
                        tally.merge("쿠폰 거절 " + new TreeSet<>(q.unusedCoupons().values()), 1, Integer::sum);
                        refused(() -> order(m, lines, cc, fc, q.paymentAmt()), null, null);
                    } else {
                        long id = order(m, lines, cc, fc, q.paymentAmt());
                        balanced(id);
                        st.put(id, "PENDING");
                        owner.put(id, m);
                        couponsOf.put(id, java.util.stream.Stream.of(pc, cc, fc).filter(Objects::nonNull).toList());
                        tally.merge("주문", 1, Integer::sum);
                    }
                } catch (BusinessException e) {
                    tally.merge(e.code().name(), 1, Integer::sum);
                }
            } else {
                String from = op < 7 ? "PENDING" : op < 8 ? "PENDING" : "PAID";
                List<Long> able = st.entrySet().stream().filter(e -> e.getValue().equals(from)).map(Map.Entry::getKey).toList();
                if (able.isEmpty()) continue;
                long id = able.get(rnd.nextInt(able.size()));
                if (op < 7) { pay(owner.get(id), id); st.put(id, "PAID"); }
                else if (op < 8) { tx.executeWithoutResult(x -> paymentSupport.expire(paymentSupport.lockById(id), rnd.nextBoolean() ? "PAYMENT_TIMEOUT" : "PAYMENT_FAILED", null, NOW)); st.put(id, "EXPIRED"); }
                else {
                    cancelOrder(owner.get(id), id);
                    assertThat(refunded(id)).as("환불 " + id).isEqualTo(l(row(id).get("PAYMENT_AMT")));
                    st.put(id, "CANCELED");
                }
                tally.merge(st.get(id), 1, Integer::sum);
            }
            if (step % 10 != 9) continue;
            Map<Long, long[]> want = new HashMap<>();
            st.forEach((id, x) -> {
                if (x.equals("PENDING") || x.equals("PAID")) for (Used u : discounts(id)) want.computeIfAbsent(u.policy, k -> new long[2])[x.equals("PAID") ? 1 : 0] += u.amt;
            });
            budget.forEach((p, b) -> {
                long[] w = want.getOrDefault(p, new long[2]);
                assertThat(money(p)).as("정책 " + p + " 예산").containsExactly(w[0], w[1]);
                assertThat(w[0] + w[1]).isLessThanOrEqualTo(b);
            });
            Map<Long, String> coupons = new HashMap<>();
            st.forEach((id, x) -> { if (x.equals("PENDING") || x.equals("PAID")) couponsOf.get(id).forEach(c -> assertThat(coupons.put(c, x.equals("PAID") ? "USED" : "RESERVED")).as("한 쿠폰이 두 주문에 " + c).isNull()); });
            wallet.values().forEach(cs -> cs.forEach(c -> assertThat(state(c)).as("쿠폰 " + c).isEqualTo(coupons.getOrDefault(c, "AVAILABLE"))));
        }
        for (String rule : List.of("DISCOUNT_SUM", "COUPON_STATE")) assertThat(checks.countCheck(rule)).as(rule).isZero();
        System.out.println("[23] 할인 주문 " + tally);
        assertThat(tally.get("주문")).isGreaterThan(40);
    }

    @Test
    @DisplayName("[23] 예산이 있는 같은 행사의 쿠폰으로 네 손님이 함께 결제하기를 8번: 모두 결제되고 잠금 충돌로 다시 한 일이 없다")
    void payTogether() throws Exception {
        long[] member = {1, 3, copyMember("결제하나"), copyMember("결제둘")};
        long before = com.shop.common.persistence.LockConflictRetry.retryCount();
        for (int round = 0; round < 8; round++) {
            long p = policy(102, 3_000, null, 0, "Y");
            jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 1000000 WHERE DISCOUNT_POLICY_ID = ?", p);
            long[] id = new long[4];
            String[] no = new String[4];
            long[] amount = new long[4];
            for (int k = 0; k < 4; k++) {
                long c = coupon(member[k], p);
                List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null));
                amount[k] = quote(member[k], lines, c, null).paymentAmt();
                id[k] = order(member[k], lines, c, null, amount[k]);
                no[k] = payments.start(member[k], no(id[k]), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
            }
            List<String> r = together(4, k -> { payments.confirm(member[k], no[k], new PaymentConfirmRequest("pk-" + key(), amount[k])); return id[k]; });
            assertThat(r).allMatch(x -> Character.isDigit(x.charAt(0)));
            assertThat(money(p)).containsExactly(0L, 12_000L);
            for (int k = 0; k < 4; k++) cancelOrder(member[k], id[k]);
            assertThat(money(p)).containsExactly(0L, 0L);
        }
        assertThat(com.shop.common.persistence.LockConflictRetry.retryCount() - before).as("교착으로 다시 한 횟수").isZero();
    }

    /** 결제한 주문을 배송 완료까지. 주문 상품 하나짜리 */
    private long delivered(long id) {
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        asWorker(() -> work.release(req));
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        clock.set(NOW);
        return jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, id);
    }

    @Test
    @DisplayName("[23] 예산이 있는 같은 행사의 쿠폰을 쓴 네 주문을 함께 반품하기를 5번: 모두 되고, 잠금 충돌이 없고, 쿠폰과 예산이 돌아온다")
    void returnTogether() throws Exception {
        long[] member = {1, 3, copyMember("반품하나"), copyMember("반품둘")};
        long before = com.shop.common.persistence.LockConflictRetry.retryCount();
        for (int round = 0; round < 5; round++) {
            long p = policy(102, 3_000, null, 0, "Y");
            jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 1000000 WHERE DISCOUNT_POLICY_ID = ?", p);
            long[] item = new long[4], ver = new long[4], c = new long[4], id = new long[4];
            for (int k = 0; k < 4; k++) {
                c[k] = coupon(member[k], p);
                List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null));
                id[k] = order(member[k], lines, c[k], null, quote(member[k], lines, c[k], null).paymentAmt());
                pay(member[k], id[k]);
                item[k] = delivered(id[k]);
                ver[k] = l(item(item[k]).get("ROW_VER"));
            }
            assertThat(money(p)).containsExactly(0L, 12_000L);
            clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
            List<String> r = together(4, k -> {
                try {
                    asWorker(() -> returns.confirm(item[k], 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), "단순 변심", ver[k])));
                    return 1;
                } catch (org.springframework.dao.PessimisticLockingFailureException e) {
                    return -1;
                }
            });
            assertThat(r).as("교착 " + round).containsOnly("1");
            assertThat(money(p)).containsExactly(0L, 0L);
            for (long x : c) assertThat(state(x)).isEqualTo("AVAILABLE");
            clock.set(NOW);
        }
        assertThat(com.shop.common.persistence.LockConflictRetry.retryCount() - before).isZero();
    }

    /** 정책의 예약 금액과 사용 금액 */
    private List<Long> money(long policyId) {
        Map<String, Object> m = jdbc.queryForMap("SELECT BUDGET_RESERVED_AMT, BUDGET_USED_AMT FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID = ?", policyId);
        return List.of(l(m.get("BUDGET_RESERVED_AMT")), l(m.get("BUDGET_USED_AMT")));
    }

    private static long made(List<String> results) {
        return results.stream().filter(x -> Character.isDigit(x.charAt(0))).mapToLong(Long::parseLong).findFirst().orElseThrow();
    }

    /** n개를 동시에. 주문 번호(ID)나 오류 코드를 돌려준다 */
    private static List<String> together(int n, java.util.function.IntToLongFunction work) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<String>> f = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) {
                int at = i;
                f.add(ex.submit(() -> {
                    go.await();
                    try { return "" + work.applyAsLong(at); } catch (BusinessException e) { return e.code().name(); }
                }));
            }
            go.countDown();
            List<String> out = new java.util.ArrayList<>();
            for (Future<String> x : f) out.add(x.get(30, TimeUnit.SECONDS));
            return out;
        } finally {
            ex.shutdownNow();
        }
    }
}
