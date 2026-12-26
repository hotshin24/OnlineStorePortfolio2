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
@SpringBootTest(properties = {"shop.order.point-use-enabled=true", "shop.order.point-earn-enabled=true"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, PurchaseClawbackIndependentTest.Clocks.class})
class PurchaseClawbackIndependentTest {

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

    @Autowired com.shop.payment.point.PointLedgerService points;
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
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
        clock.set(NOW);
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE MEMBER_ID > ? OR ORDER_ID > ? ORDER BY POINT_LEDGER_ID DESC", maxMemberId, maxOrderId);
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
            for (String c : List.of("BUDGET_AMT", "BUDGET_EXHAUSTION_BASE_AMT", "BUDGET_EXHAUSTED_AT", "BUDGET_STATUS_CHANGED_AT", "BUDGET_ARCHIVED_LEDGER_ID", "BUDGET_ARCHIVED_AT")) rule.put(c, null);
            for (String c : List.of("BUDGET_RESERVED_AMT", "BUDGET_USED_AMT", "BUDGET_ARCHIVED_USED_AMT")) rule.put(c, 0);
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

    // ---------------------------------------------------------------- 시험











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


    /** 할인이 셋 겹친 주문을 하나씩 결품·반품한다. 나눠 적은 할인은 처음 그대로이고, 환불 합계는 낸 금액에서 면제 배송비 한 번을 뺀 금액이다 (PM-197 A) */

    // ---------------------------------------------------------------- 적립금

    /** 적립금이 있는 새 회원. SILVER라 등급 할인이 없다. 구매 적립은 먼저, 그 밖의 것은 나중에 끝난다 */
    private long rich(long purchase, long other) {
        long m = copyMember("김적립");
        if (purchase > 0) tx.execute(x -> points.grant(new com.shop.payment.point.PointLedgerService.Accrual(m, "T:" + key(), "PURCHASE", "PURCHASE", purchase, "시험 적립", 1L, 1L, null, null), LocalDate.of(2027, 6, 30)));
        if (other > 0) tx.execute(x -> points.grantByAdmin(new com.shop.payment.point.PointLedgerService.AdminGrant(m, "T:" + key(), other, LocalDate.of(2027, 12, 31), "시험", "시험 적립", 7, 1L, null)));
        return m;
    }

    private Quote pointQuote(long member, List<OrderCreateRequest.Line> lines, long use) {
        return orders.quote(member, SalesChannel.APP, new QuoteRequest("CART", lines, null, null, null, use));
    }

    private long pointOrder(long member, List<OrderCreateRequest.Line> lines, long use, long amount) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김적립", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "호수 " + key().substring(0, 8), "DOOR", null, null, null, null);
        String no = orders.create(member, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11", null, null, null, null, null, use)).orderNo();
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
    }

    private String useState(long orderId) { return jdbc.queryForObject("SELECT POINT_LEDGER_STATUS_CD FROM PAY_POINT_LEDGER WHERE LEDGER_KEY_VAL = CONCAT('USE:', ?)", String.class, orderId); }

    private List<Long> restored(long orderId) { return jdbc.queryForList("SELECT POINT_RESTORE_COMPLETED_AMT FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? ORDER BY REFUND_REQUEST_ID", Long.class, orderId); }

    private void pointChecks() {
        for (String rule : List.of("ITEM_PAYMENT_AMT", "ORDER_POINT_USE", "ORDER_POINT_RESTORE")) assertThat(checks.countCheck(rule)).as(rule).isZero();
    }

    /** 함께 시작해 모두 끝날 때까지 기다린다. 예상한 업무 오류는 그 이름으로 돌려준다 */
    private List<String> together(List<Callable<String>> jobs) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(jobs.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<String>> f = jobs.stream().map(j -> ex.submit(() -> {
                go.await();
                try { return j.call(); } catch (BusinessException e) { return e.code().name(); }
            })).toList();
            go.countDown();
            List<String> out = new ArrayList<>();
            for (Future<String> x : f) out.add(x.get(60, TimeUnit.SECONDS));
            return out;
        } finally {
            ex.shutdownNow();
        }
    }







    // ---------------------------------------------------------------- 구매 적립

    @Autowired com.shop.order.service.ReturnRefundBreakdown breakdown;

    private Map<String, Object> earn(long itemId) {
        return jdbc.queryForMap("SELECT POINT_LEDGER_STATUS_CD, POINT_AMT FROM PAY_POINT_LEDGER WHERE ORDER_ITEM_ID = ? AND POINT_TRANSACTION_TYPE_CD = 'ACCRUAL' AND POINT_LEDGER_STATUS_CD <> 'CANCELED'", itemId);
    }

    private long itemOf(long orderId) { return jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, orderId); }

    /** 결제한 주문을 보내고 배송 완료로 한다. @param shortage 보내기 전에 결품 처리할 수량 */
    private void deliver(long orderId, int qty, int shortage) {
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, orderId);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, orderId);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        if (shortage > 0) asWorker(() -> work.reportPickShortage(reqItem, shortage, "NT" + key().substring(0, 8).toUpperCase()));
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, qty - shortage)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
    }

    private void confirmPurchase(long member, long orderId) {
        String itemNo = jdbc.queryForObject("SELECT ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", String.class, orderId);
        ActorContext.callAs(Actor.member(member), () -> { confirm.confirmByCustomer(member, no(orderId), itemNo); return null; });
    }

    private ReturnRequest one(long itemId) {
        return new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), "단순 변심", l(item(itemId).get("ROW_VER")));
    }

    // ---------------------------------------------------------------- 23번 독립 시험 (PYC-256 B, 구매 적립)

    @Autowired com.shop.delivery.service.WaybillShortageService shortages;

    private void give(long m, long amt) {
        tx.execute(x -> points.grantByAdmin(new com.shop.payment.point.PointLedgerService.AdminGrant(m, "T:" + key(), amt, LocalDate.of(2028, 12, 31), "시험", "시험 적립", 7, 1L, null)));
    }

    private void books(long m) {
        Map<String, Object> r = jdbc.queryForMap("SELECT COALESCE(SUM(IF(POINT_LEDGER_STATUS_CD = 'CANCELED', 0, POINT_AMT)), 0) AS S, COALESCE(SUM(REMAINING_AMT), 0) AS R FROM PAY_POINT_LEDGER WHERE MEMBER_ID = ?", m);
        assertThat(l(r.get("S"))).as("원장 합계 = 남은 금액").isEqualTo(l(r.get("R")));
    }

    @Test
    @DisplayName("[23] 4벌의 구매 적립을 쓰고, 다른 적립을 받고, 사라지고, 한 벌씩 반품하기를 아무 차례로. 회차마다 환불에서 뺀 금액과 남은 적립금이 따로 셈한 값과 같다")
    void returnsInAnyOrder() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 300 WHERE SKU_ID = 4 AND WAREHOUSE_ID = 1");
        for (int seed = 0; seed < 14; seed++) {
            Random rnd = new Random(seed);
            clock.set(NOW);
            long m = rich(0, 0), id = order(m, List.of(line(4, 4, null)), null, null, 436_000), it = itemOf(id);
            pay(m, id);
            deliver(id, 4, 0);
            confirmPurchase(m, id);
            long all = l(item(it).get("EXPECTED_POINT_EARN_AMT")), own = all, others = 0, lapsed = 0, clawed = 0, deducted = 0;
            boolean dead = false;
            int returned = 0, spent = 0;
            StringBuilder did = new StringBuilder("차례 " + seed + " 적립 " + all);
            for (int step = 0; returned < 4; step++) {
                switch (step > 14 ? 3 : rnd.nextInt(4)) {
                    case 0 -> {
                        long can = (dead ? 0 : own) + others, amt = can == 0 ? 0 : 1 + rnd.nextInt((int) can);
                        if (amt == 0 || spent++ >= 3) continue;
                        pointOrder(m, List.of(line(4, 1, null)), amt, 109_000 - amt);
                        long mine = dead ? 0 : Math.min(own, amt);
                        own -= mine;
                        others -= amt - mine;
                        did.append(" 씀").append(amt);
                    }
                    case 1 -> { long amt = 1 + rnd.nextInt((int) all); give(m, amt); others += amt; did.append(" 받음").append(amt); }
                    case 2 -> {
                        if (dead || rnd.nextInt(2) == 0) continue;
                        jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = '2026-12-06' WHERE ORDER_ITEM_ID = ? AND POINT_TRANSACTION_TYPE_CD = 'ACCRUAL'", it);
                        dead = true;
                        lapsed = own;
                        boolean ran = rnd.nextBoolean();
                        if (ran) { tx.execute(x -> points.expire(m)); own = 0; }
                        did.append(" 사라짐").append(lapsed).append(ran ? "(작업)" : "(작업 전)");
                    }
                    default -> {
                        returned++;
                        long due = all - all * (4 - returned) / 4, want = Math.max(0, due - lapsed - clawed - deducted), got = Math.min(want, (dead ? 0 : own) + others), mine = dead ? 0 : Math.min(own, got);
                        own -= mine;
                        others -= got - mine;
                        clawed += got;
                        var seen = asWorker(() -> returns.preview(it, one(it)));
                        ReturnResult r = asWorker(() -> returns.confirm(it, 1L, one(it)));
                        did.append(" 반품(거둠").append(got).append(",뺌").append(want - got).append(")");
                        assertThat(seen.pointShortageDeductedAmt()).as("미리 보기: " + did).isEqualTo(want - got);
                        assertThat(r.pointShortageDeductedAmt()).as(did.toString()).isEqualTo(want - got);
                        deducted += want - got;
                    }
                }
                assertThat(points.balance(m)).as(did.toString()).isEqualTo((dead ? 0 : own) + others);
                books(m);
            }
            assertThat(clawed + deducted + lapsed).as("받은 적립 = 거둔 것 + 환불에서 뺀 것 + 사라진 것: " + did).isEqualTo(Math.max(all, lapsed));
            assertThat(refunded(id)).as(did.toString()).isEqualTo(436_000 - 3_000 - deducted);
            System.out.println("[23] 구매 적립 " + did);
        }
        assertThat(breakdown.violations()).isEmpty();
        assertThat(checks.countCheck("ORDER_POINT_EARN")).isZero();
    }

    @Test
    @DisplayName("[23] 고객이 받지 못한 1벌의 적립은 거두지 못해도 환불에서 빼지 않는다. 그 뒤 고객이 다른 1벌을 반품할 때도 그 1벌의 몫만 빼고, 받지 못한 1벌의 몫을 얹어 빼지 않는다")
    void missingThenReturn() {
        long m = rich(0, 0), id = order(m, List.of(line(4, 3, null)), null, null, 327_000), it = itemOf(id);
        pay(m, id);
        deliver(id, 3, 0);
        confirmPurchase(m, id);
        long all = points.balance(m);
        pointOrder(m, List.of(line(4, 1, null)), all, 109_000 - all);
        assertThat(points.balance(m)).isZero();
        Map<String, Object> w = jdbc.queryForMap("SELECT wi.SHIPMENT_WAYBILL_ID AS W, wi.SHIPMENT_REQUEST_ITEM_ID AS I FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID WHERE ri.ORDER_ITEM_ID = ?", it);
        long wb = l(w.get("W")), ri = l(w.get("I"));
        asWorker(() -> shortages.confirm(wb, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(ri, 1, "WAREHOUSE_OMISSION", 0, null)), "고객 전화"));
        var q = asWorker(() -> shortages.quoteMissingRefund(wb, ri, 1));
        assertThat(q.refundAmt()).as("받지 못한 1벌은 그대로 환불").isEqualTo(109_000);
        asWorker(() -> shortages.refundMissing(wb, new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(ri, 1, q.rowVer(), q.refundAmt(), "문의 전화 12-07", new com.shop.delivery.service.WaybillShortageService.CustomerRequest("PHONE", LocalDateTime.of(2026, 12, 7, 11, 30), "다시 받지 않고 환불을 원함")), r -> {}));
        ReturnResult r = asWorker(() -> returns.confirm(it, 1L, one(it)));
        long second = (all - all / 3) - (all - all * 2 / 3);
        System.out.println("[23] 못 받은 1벌 뒤 반품 1벌: 적립 " + all + ", 환불에서 뺀 것 " + r.pointShortageDeductedAmt() + ", 그 1벌의 몫 " + second);
        assertThat(r.pointShortageDeductedAmt()).isEqualTo(second);
    }

    @Test
    @DisplayName("[23] 반품 두 상품이 함께 도착하고 그사이 회원이 적립금을 쓴다. 어느 차례든 거둔 것과 환불에서 뺀 것의 합이 받은 적립과 같고 교착이 없다")
    void twoItemsAndUseTogether() throws Exception {
        Map<String, Integer> seen = new TreeMap<>();
        for (int n = 0; n < 6; n++) {
            clock.set(NOW);
            long m = rich(0, 0), a = order(m, List.of(line(4, 1, null)), null, null, 109_000), ia = itemOf(a);
            pay(m, a);
            deliver(a, 1, 0);
            confirmPurchase(m, a);
            clock.set(NOW);
            long b = order(m, List.of(line(4, 1, null)), null, null, 109_000), ib = itemOf(b);
            pay(m, b);
            deliver(b, 1, 0);
            confirmPurchase(m, b);
            long all = points.balance(m), use = all / 2;
            long[] cut = new long[2];
            List<String> r = together(List.of(
                    () -> { cut[0] = asWorker(() -> returns.confirm(ia, 1L, one(ia))).pointShortageDeductedAmt(); return "OK"; },
                    () -> { cut[1] = asWorker(() -> returns.confirm(ib, 1L, one(ib))).pointShortageDeductedAmt(); return "OK"; },
                    () -> { pointOrder(m, List.of(line(4, 1, null)), use, 109_000 - use); return "OK"; }));
            assertThat(r).as("잠금 오류 없음 " + r).allMatch(x -> List.of("OK", "REFUND_AMOUNT_CHANGED", "POINT_NOT_ENOUGH", "ORDER_AMOUNT_CHANGED").contains(x));
            for (long i : new long[] {ia, ib}) if (l(item(i).get("RETURNED_QTY")) == 0) cut[i == ia ? 0 : 1] = asWorker(() -> returns.confirm(i, 1L, one(i))).pointShortageDeductedAmt();
            long used = r.get(2).equals("OK") ? use : 0;
            assertThat(points.balance(m)).as(r.toString()).isZero();
            assertThat(cut[0] + cut[1]).as(r + " 환불에서 뺀 것 = 쓴 것").isEqualTo(used);
            books(m);
            seen.merge(r + " 뺀 것 " + (cut[0] + cut[1]), 1, Integer::sum);
        }
        System.out.println("[23] 두 상품과 쓰기: " + seen);
        assertThat(breakdown.violations()).isEmpty();
    }
}
