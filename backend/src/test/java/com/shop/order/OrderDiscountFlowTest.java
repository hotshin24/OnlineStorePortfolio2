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
@SpringBootTest(properties = {"shop.order.point-use-enabled=true", "shop.order.point-earn-enabled=true", "shop.order.employee-discount-enabled=true",
        "shop.order.payment-method-discount-enabled=true"})
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, OrderDiscountFlowTest.Clocks.class})
class OrderDiscountFlowTest {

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
    @Autowired com.shop.payment.pg.FakePgClient pg;
    @Autowired com.shop.payment.service.PaymentBatchService paymentBatch;
    @Autowired com.shop.payment.service.RefundProcessor refunds;
    @Autowired com.shop.order.service.OrderQueryService orderQuery;
    long maxPolicy;
    long maxCoupon;
    long maxMemberId;
    long maxOrderId;
    long maxShipmentId;
    long maxExceptionId;
    long maxLedgerId;
    long maxRunId;
    Map<String, Object> savedColor;
    Map<String, Object> savedEmployee;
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
        // 시험 자료의 회원 3은 임직원이다. 임직원 할인을 켠 시험이라 다른 할인의 금액이 달라지므로 이 시험 동안만 임직원이 아니게 한다. 임직원 할인은 새로 만든 회원으로 시험한다
        savedEmployee = jdbc.queryForMap("SELECT EMPLOYEE_YN, EMPLOYEE_COMPANY_EMAIL_HASH FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID = 3");
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_YN = 'N', EMPLOYEE_COMPANY_EMAIL_HASH = NULL WHERE MEMBER_ID = 3");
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
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_YN = ?, EMPLOYEE_COMPANY_EMAIL_HASH = ? WHERE MEMBER_ID = 3", savedEmployee.get("EMPLOYEE_YN"), savedEmployee.get("EMPLOYEE_COMPANY_EMAIL_HASH"));
        jdbc.update("DELETE FROM PAY_POINT_LEDGER WHERE MEMBER_ID > ? OR ORDER_ID > ? ORDER BY POINT_LEDGER_ID DESC", maxMemberId, maxOrderId);
        jdbc.update("DELETE FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID > ?", maxCoupon);
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = 'AVAILABLE', RESERVED_ORDER_ID = NULL, RESERVED_AT = NULL, USED_ORDER_ID = NULL, USED_AT = NULL, REVOCATION_REASON_CD = NULL WHERE MEMBER_COUPON_ID > ?", maxCoupon);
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
        jdbc.update("DELETE FROM ORD_ORDER_SUPPLEMENT WHERE ORDER_ID > ?", maxOrderId);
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
        jdbc.update("DELETE FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID > ? ORDER BY MERGED_INTO_DISCOUNT_LIMIT_ID DESC", maxMemberId);
        jdbc.update("DELETE FROM MBR_MEMBER_ELIGIBILITY WHERE MEMBER_ID > ?", maxMemberId);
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
        assertThat(l(o.get("PROMOTION_DISCOUNT_AMT"))).isEqualTo(sum(orderId, "d.ITEM_PROMOTION_DISCOUNT_AMT + d.ITEM_PAYMENT_METHOD_DISCOUNT_AMT"));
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

    @Test
    @DisplayName("즉시 할인 → 상품 쿠폰 → 장바구니 쿠폰 순서로 깎고, 미리 보기와 주문과 상품 행의 합이 1원까지 같다. 전체 취소하면 모두 환불하고 쿠폰을 돌려준다")
    void stackedDiscountsAndFullCancel() {
        long sale = policy(104, null, "10.0", 0, "Y", 1);
        long pc = coupon(MEMBER, policy(101, 20_000, null, 200_000, "Y", 1)), cc = coupon(MEMBER, policy(102, 5_000, null, 50_000, "Y"));
        List<OrderCreateRequest.Line> lines = List.of(line(1, 1, pc), line(4, 2, null));
        Quote q = quote(MEMBER, lines, cc, null);
        // 코트 359,000: 등급 7,180, 즉시 10% 35,900, 상품 쿠폰 20,000 → 295,920. 니트 218,000: 등급 4,360 → 213,640
        // 장바구니 5,000원을 할인 전 금액 359,000 : 218,000으로 → 3,110 + 1,889, 남은 1원은 큰 쪽
        assertThat(q.unusedCoupons()).isEmpty();
        assertThat(q.lines()).extracting(i -> i.promotionDiscountAmt()).containsExactly(35_900L, 0L);
        assertThat(q.lines()).extracting(i -> i.productCouponDiscountAmt()).containsExactly(20_000L, 0L);
        assertThat(q.lines()).extracting(i -> i.cartCouponDiscountAmt()).containsExactly(3_111L, 1_889L);
        assertThat(q.lines()).extracting(i -> i.itemPaymentAmt()).containsExactly(292_809L, 211_751L);
        assertThat(q.lines().getFirst().promotionNm()).isEqualTo("코트 20% 즉시 할인");   // 본뜬 정책의 이름
        assertThat(q.paymentAmt()).isEqualTo(504_560);
        assertThat(state(pc) + state(cc)).isEqualTo("AVAILABLEAVAILABLE");   // 미리 보기는 쿠폰을 잡지 않는다

        long id = order(MEMBER, lines, cc, null, q.paymentAmt());
        balanced(id);
        for (String rule : List.of("DISCOUNT_SUM", "COUPON_STATE")) assertThat(checks.countCheck(rule)).as(rule).isZero();
        assertThat(jdbc.queryForList("SELECT d.PRODUCT_DISCOUNT_POLICY_ID FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ? AND d.PRODUCT_MEMBER_COUPON_ID = ?",
                Long.class, id, pc)).containsExactly(sale);
        assertThat(state(pc) + state(cc)).isEqualTo("RESERVEDRESERVED");
        pay(MEMBER, id);
        assertThat(state(pc) + state(cc)).isEqualTo("USEDUSED");
        cancelOrder(MEMBER, id);
        assertThat(state(pc) + state(cc)).isEqualTo("AVAILABLEAVAILABLE");
        assertThat(refunded(id)).isEqualTo(504_560);
        assertThat(checks.countCheck("COUPON_STATE")).isZero();
        assertThat(quote(MEMBER, lines, cc, null).paymentAmt()).isEqualTo(504_560);   // 돌려받은 쿠폰을 다시 쓸 수 있다
    }

    @Test
    @DisplayName("일부만 반품하면 쿠폰은 돌려주지 않고 할인을 나눈 만큼만 환불한다. 나머지까지 반품하면 쿠폰을 돌려주고 환불 합계가 낸 금액과 같다")
    void partialReturn() {
        long cc = coupon(MEMBER, policy(102, 4_999, null, 0, "Y"));
        List<OrderCreateRequest.Line> lines = List.of(line(4, 2, null));
        long id = order(MEMBER, lines, cc, null, 208_641);   // 218,000 − 4,360 − 4,999
        pay(MEMBER, id);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long itemId = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, id);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, 2)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        for (int n = 1; n <= 2; n++) {
            long ver = l(item(itemId).get("ROW_VER"));
            asWorker(() -> returns.confirm(itemId, 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), "단순 변심", ver)));
            assertThat(refunded(id)).isEqualTo(n == 1 ? 104_320 : 208_641);
            assertThat(state(cc)).isEqualTo(n == 1 ? "USED" : "AVAILABLE");
        }
    }

    @Autowired com.shop.delivery.service.WaybillShortageService shortages;

    /** 쿠폰을 쓴 두 벌을 보냈는데 둘 다 오지 않은 주문. 예산이 있는 5,000원 쿠폰 */
    private record Lost(long policyId, long couponId, long orderId, long paid, long waybillId, long requestItemId) {}

    private Lost lostBoth(long member, boolean confirmed) {
        clock.set(NOW);   // 앞 주문의 배송이 시계를 이튿날로 옮긴다
        long p = policy(102, 5_000, null, 0, "Y");
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 15000 WHERE DISCOUNT_POLICY_ID = ?", p);
        long cc = coupon(member, p);
        List<OrderCreateRequest.Line> lines = List.of(line(4, 2, null));
        long amount = quote(member, lines, cc, null).paymentAmt(), id = order(member, lines, cc, null, amount);
        pay(member, id);
        deliver(id, 2, 0);
        if (confirmed) confirmPurchase(member, id);
        Map<String, Object> box = jdbc.queryForMap("SELECT i.SHIPMENT_WAYBILL_ID, i.SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_WAYBILL_ITEM i JOIN DLV_SHIPMENT_REQUEST_ITEM q ON q.SHIPMENT_REQUEST_ITEM_ID = i.SHIPMENT_REQUEST_ITEM_ID"
                + " JOIN DLV_SHIPMENT_REQUEST r ON r.SHIPMENT_REQUEST_ID = q.SHIPMENT_REQUEST_ID WHERE r.ORDER_ID = ?", id);
        long w = l(box.get("SHIPMENT_WAYBILL_ID")), it = l(box.get("SHIPMENT_REQUEST_ITEM_ID"));
        asWorker(() -> shortages.confirm(w, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(it, 2, "COURIER_PARTIAL_LOSS", 0, null)), "고객 전화: 상자가 비어 있음"));
        assertThat(state(cc)).isEqualTo("USED");
        assertThat(money(p)).containsExactly(0L, 5_000L);
        return new Lost(p, cc, id, amount, w, it);
    }

    private com.shop.delivery.service.WaybillShortageService.MissingRefundInput missing(Lost x, int qty) {
        var q = asWorker(() -> shortages.quoteMissingRefund(x.waybillId(), x.requestItemId(), qty));
        return new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(x.requestItemId(), qty, q.rowVer(), q.refundAmt(), "문의 전화 12-07",
                new com.shop.delivery.service.WaybillShortageService.CustomerRequest("PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), "다시 받지 않고 환불"));
    }

    private void refundMissing(Lost x, com.shop.delivery.service.WaybillShortageService.MissingRefundInput in) {
        asWorker(() -> shortages.refundMissing(x.waybillId(), in, r -> {}));
    }

    /** 쿠폰의 이력에 남은 사건의 수 */
    private int events(long couponId, String event) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND COUPON_EVENT_TYPE_CD = ?", Integer.class, couponId, event);
    }

    /** 끝난 주문: 환불 합계 = 낸 금액, 예산은 모두 돌아옴 */
    private void allBack(Lost x, String couponState, int restored) {
        assertThat(refunded(x.orderId())).isEqualTo(x.paid());
        assertThat(money(x.policyId())).as("예산").containsExactly(0L, 0L);
        assertThat(state(x.couponId())).isEqualTo(couponState);
        assertThat(events(x.couponId(), "RESTORED")).as("복원 이력").isEqualTo(restored);
        assertThat(checks.countCheck("COUPON_STATE")).isZero();
    }

    @Test
    @DisplayName("보낸 두 벌을 모두 못 받아 한 벌씩 환불: 첫 벌에는 할인 예산만 절반 돌아오고, 둘째 벌에 쿠폰과 나머지 예산이 돌아온다. 환불 합계는 낸 금액과 같다")
    void missingRefundInTwo() {
        Lost x = lostBoth(MEMBER, false);
        refundMissing(x, missing(x, 1));
        assertThat(state(x.couponId())).as("한 벌은 아직 올 수 있다").isEqualTo("USED");
        assertThat(events(x.couponId(), "RESTORED")).isZero();
        assertThat(money(x.policyId())).containsExactly(0L, 2_500L);
        refundMissing(x, missing(x, 1));
        allBack(x, "AVAILABLE", 1);
    }

    @Test
    @DisplayName("모두 못 받은 두 벌을 한 번에 환불: 같은 요청을 다시 보내거나 두 사람이 함께 눌러도 환불, 쿠폰, 예산이 한 번만 돌아온다")
    void missingRefundOnce() throws Exception {
        Lost x = lostBoth(MEMBER, false);
        var in = missing(x, 2);
        List<String> got = together(3, n -> { refundMissing(x, in); return n; });
        assertThat(got).filteredOn(r -> Character.isDigit(r.charAt(0))).as("%s", got).hasSize(1);
        allBack(x, "AVAILABLE", 1);
        assertThatThrownBy(() -> refundMissing(x, in)).isInstanceOf(BusinessException.class);
        allBack(x, "AVAILABLE", 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, x.orderId())).isEqualTo(1);
    }

    @Test
    @DisplayName("미수령 환불과 쓸 수 없는 쿠폰: 기한이 지났으면 쓴 상태 그대로, 정책이 끝났어도 쿠폰 기한이 남았으면 돌려주고, 회수한 정책이면 회수된다. 예산은 언제나 돌아온다 (PM-13 A)")
    void missingRefundDeadCoupon() {
        Lost expired = lostBoth(MEMBER, false);
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET EXPIRES_AT = ? WHERE MEMBER_COUPON_ID = ?", LocalDateTime.now(clock), expired.couponId());   // 이 순간 끝남
        refundMissing(expired, missing(expired, 2));
        allBack(expired, "USED", 0);

        Lost ended = lostBoth(MEMBER, false);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET USE_YN = 'N', STOP_REASON_CD = 'PLANNED_END', STOPPED_AT = ? WHERE DISCOUNT_POLICY_ID = ?", NOW, ended.policyId());
        refundMissing(ended, missing(ended, 2));
        allBack(ended, "AVAILABLE", 1);

        Lost revoked = lostBoth(MEMBER, false);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET USE_YN = 'N', STOP_REASON_CD = 'INPUT_ERROR', STOPPED_AT = ?, ISSUED_COUPON_REVOKED_YN = 'Y' WHERE DISCOUNT_POLICY_ID = ?", NOW, revoked.policyId());
        refundMissing(revoked, missing(revoked, 2));
        allBack(revoked, "REVOKED", 1);
        assertThat(events(revoked.couponId(), "REVOKED")).isEqualTo(1);
    }

    @Test
    @DisplayName("미수령 환불과 탈퇴: 구매 확정 뒤 탈퇴한 회원의 주문을 환불해도 쿠폰은 살아나지 않고, 돈과 예산은 돌아온다. 탈퇴 유예는 철회할 수 있으므로 돌려준다")
    void missingRefundWithdrawn() {
        for (boolean gone : new boolean[]{true, false}) {
            long m = copyMember("김탈퇴");
            Lost x = lostBoth(m, true);
            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', MEMBER_STATUS_CHANGED_AT = ?, WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = ?",
                    NOW, NOW.minusDays(8), NOW.minusDays(1), m);
            if (gone) jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWN', WITHDRAWN_AT = ?, CI_HASH = NULL, MEMBER_NM = NULL, BIRTH_DT = NULL, LAST_ACTIVITY_AT = NULL, REJOIN_BENEFIT_RESTRICTION_END_DT = ?,"
                    + " ANALYTICS_DATA_DELETION_STATUS_CD = 'NOT_TRANSFERRED', ANALYTICS_IDENTIFIER_VAL = NULL WHERE MEMBER_ID = ?", NOW, NOW.toLocalDate().plusDays(30), m);
            refundMissing(x, missing(x, 2));
            allBack(x, gone ? "USED" : "AVAILABLE", gone ? 0 : 1);
        }
    }

    @Test
    @DisplayName("결제 기한이 지난 주문은 예약한 쿠폰을 돌려주고, 한 쿠폰으로 동시에 주문하면 하나만 된다")
    void reserveReleaseAndRace() throws Exception {
        long cc = coupon(MEMBER, policy(102, 5_000, null, 0, "Y"));
        List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null));
        long amount = quote(MEMBER, lines, cc, null).paymentAmt();
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<String> one = () -> {
                go.await();
                try { return "" + order(MEMBER, lines, cc, null, amount); } catch (BusinessException e) { return e.code().name(); }
            };
            Future<String> a = ex.submit(one), b = ex.submit(one);
            go.countDown();
            List<String> r = List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
            assertThat(r).filteredOn("COUPON_NOT_USABLE"::equals).hasSize(1);
            long id = r.stream().filter(x -> !x.startsWith("C")).mapToLong(Long::parseLong).findFirst().orElseThrow();
            assertThat(state(cc)).isEqualTo("RESERVED");
            LocalDateTime late = NOW.plusDays(2);
            clock.set(late);
            tx.executeWithoutResult(x -> paymentSupport.expire(paymentSupport.lockById(id), "PAYMENT_TIMEOUT", null, late));
            assertThat(state(cc)).isEqualTo("AVAILABLE");
        } finally {
            ex.shutdownNow();
        }
    }

    @Test
    @DisplayName("쓸 수 없는 쿠폰이 하나라도 있으면 주문을 만들지 않고 까닭을 알려 준다")
    void unusable() {
        long orders0 = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class);
        long coat = policy(101, 20_000, null, 0, "Y", 1), min = policy(102, 5_000, null, 200_000, "Y"), noStack = policy(101, 1_000, null, 0, "N", 2);
        long others = coupon(3, coat), wrong = coupon(MEMBER, coat), small = coupon(MEMBER, min), weak = coupon(MEMBER, noStack), knit = coupon(MEMBER, policy(101, 9_000, null, 0, "N", 2));
        long expired = coupon(MEMBER, coat);
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET EXPIRES_AT = ? WHERE MEMBER_COUPON_ID = ?", NOW, expired);
        refused(() -> order(MEMBER, List.of(line(1, 1, others)), null, null, 1), others, Unused.NOT_USABLE);
        refused(() -> order(MEMBER, List.of(line(1, 1, expired)), null, null, 1), expired, Unused.NOT_USABLE);   // 끝나는 시각부터 못 쓴다
        refused(() -> order(MEMBER, List.of(line(4, 1, wrong)), null, null, 1), wrong, Unused.NOT_TARGET);
        refused(() -> order(MEMBER, List.of(line(4, 1, null)), small, null, 1), small, Unused.MIN_PURCHASE);
        refused(() -> order(MEMBER, List.of(line(4, 1, null)), wrong, null, 1), wrong, Unused.NOT_USABLE);   // 상품 쿠폰을 장바구니 쿠폰 자리에
        refused(() -> order(MEMBER, List.of(line(4, 1, weak)), null, null, 1), weak, Unused.BETTER_GRADE_DISCOUNT);   // 등급 2,180원이 1,000원보다 크다
        // 등급 할인과 함께 못 쓰는 9,000원 쿠폰은 등급 할인 대신 걸린다
        Quote q = quote(MEMBER, List.of(line(4, 1, knit)), null, null);
        assertThat(q.lines().getFirst().gradeDiscountAmt()).isZero();
        assertThat(q.paymentAmt()).isEqualTo(100_000);
        long id = order(MEMBER, List.of(line(4, 1, knit), line(1, 1, null)), null, null, 100_000 + 359_000 - 7_180);
        balanced(id);
        assertThat(jdbc.queryForMap("SELECT * FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID = ?", id)).containsEntry("GRADE_DISCOUNT_RESULT_CD", "PARTIALLY_EXCLUDED")
                .satisfies(m -> assertThat(l(m.get("GRADE_DISCOUNT_BASE_AMT"))).isEqualTo(359_000));
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET COUPON_EXCLUDED_YN = 'Y' WHERE STYLE_ID = 2");
        long any = coupon(MEMBER, policy(102, 5_000, null, 0, "Y"));
        assertThat(quote(MEMBER, List.of(line(4, 1, null)), any, null).unusedCoupons()).isEqualTo(Map.of(any, Unused.NOT_TARGET));
        jdbc.update("INSERT INTO MBR_SANCTION (MEMBER_ID, RESTRICTION_TYPE_CD, SANCTION_SOURCE_CD, SANCTION_REASON_CD, SANCTION_STATUS_CD, STATUS_CHANGED_AT, SANCTION_START_AT, SANCTION_END_AT,"
                + " REQUESTED_BY_ADMIN_USER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (1, 'COUPON_POINT', 'ADMIN', 'DISCTEST', 'ACTIVE', ?, ?, ?, 1, 'ADMIN', '1')", NOW, NOW, NOW.plusDays(9));
        assertThat(quote(MEMBER, List.of(line(1, 1, null)), any, null).unusedCoupons()).isEqualTo(Map.of(any, Unused.NOT_USABLE));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class)).isEqualTo(orders0 + 1);
        assertThat(state(others) + state(wrong) + state(small) + state(weak)).isEqualTo("AVAILABLE".repeat(4));
    }

    @Test
    @DisplayName("배송비 쿠폰: 기본 배송비를 깎고 전체 취소에서만 돌려준다. 이미 무료배송인 주문에는 쓰지 못한다")
    void deliveryFeeCoupon() {
        long free = policy(103, null, null, 0, "Y");
        long mine = coupon(3, free), platinum = coupon(MEMBER, free);
        List<OrderCreateRequest.Line> lines = List.of(line(7, 1, null));
        assertThat(quote(3, lines, null, null).paymentAmt()).isEqualTo(42_000);
        long id = order(3, lines, null, mine, 39_000);
        balanced(id);
        assertThat(row(id)).containsEntry("DELIVERY_FEE_DISCOUNT_REASON_CD", "COUPON").containsEntry("DELIVERY_FEE_MEMBER_COUPON_ID", mine);
        pay(3, id);
        assertThat(state(mine)).isEqualTo("USED");
        cancelOrder(3, id);
        assertThat(state(mine)).isEqualTo("AVAILABLE");
        assertThat(refunded(id)).isEqualTo(39_000);
        assertThat(quote(MEMBER, lines, null, platinum).unusedCoupons()).isEqualTo(Map.of(platinum, Unused.ALREADY_FREE));
    }

    @Test
    @DisplayName("첫 구매 할인은 살아 있는 주문 하나에만. 동시에 두 건을 주문해도 하나만 되고, 전체 취소하면 다시 받을 수 있다. 확정한 상품이 있으면 받지 못한다")
    void firstPurchaseOnlyOnce() throws Exception {
        long p = policy(104, 3_000, null, 0, "Y", 4);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET FIRST_PURCHASE_ONLY_YN = 'Y' WHERE DISCOUNT_POLICY_ID = ?", p);
        long fresh = copyMember("첫구매");
        List<OrderCreateRequest.Line> lines = List.of(line(7, 1, null));
        assertThat(quote(MEMBER, lines, null, null).promotionDiscountAmt()).isZero();   // 회원 1은 구매 확정한 상품이 있다
        long amount = quote(fresh, lines, null, null).paymentAmt();
        assertThat(amount).isEqualTo(39_000);   // 39,000 − 3,000 + 배송비 3,000
        List<String> r = together(2, n -> order(fresh, lines, null, null, amount));
        assertThat(r).filteredOn("ORDER_AMOUNT_CHANGED"::equals).hasSize(1);
        long id = made(r);
        assertThat(quote(fresh, lines, null, null).promotionDiscountAmt()).isZero();
        pay(fresh, id);
        assertThat(quote(fresh, lines, null, null).promotionDiscountAmt()).isZero();
        cancelOrder(fresh, id);
        assertThat(quote(fresh, lines, null, null).promotionDiscountAmt()).isEqualTo(3_000);
    }

    @Test
    @DisplayName("첫 구매 쿠폰을 세 장 받아도 한 주문에만 쓴다. 세 주문을 동시에 해도 하나만 되고 나머지 쿠폰은 남는다 (PM-195 A)")
    void firstPurchaseCoupons() throws Exception {
        long p = policy(102, 5_000, null, 0, "Y");
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET FIRST_PURCHASE_ONLY_YN = 'Y' WHERE DISCOUNT_POLICY_ID = ?", p);
        long fresh = copyMember("첫쿠폰");
        long[] c = {coupon(fresh, p), coupon(fresh, p), coupon(fresh, p)};
        List<OrderCreateRequest.Line> lines = List.of(line(7, 1, null));
        long amount = quote(fresh, lines, c[0], null).paymentAmt();
        assertThat(amount).isEqualTo(37_000);
        List<String> r = together(3, n -> order(fresh, lines, c[n], null, amount));
        assertThat(r).filteredOn("COUPON_NOT_USABLE"::equals).hasSize(2);
        assertThat(List.of(state(c[0]), state(c[1]), state(c[2]))).containsExactlyInAnyOrder("RESERVED", "AVAILABLE", "AVAILABLE");
        long id = made(r);
        pay(fresh, id);
        cancelOrder(fresh, id);
        assertThat(List.of(state(c[0]), state(c[1]), state(c[2]))).containsOnly("AVAILABLE");
        assertThat(quote(fresh, lines, c[2], null).unusedCoupons()).isEmpty();
    }

    @Test
    @DisplayName("예산: 주문하면 예약, 결제하면 사용, 취소하면 돌려놓는다. 모자라면 그 할인만 빼고, 마지막 예산을 두 주문이 다투면 하나만 할인된다")
    void budget() throws Exception {
        long p = policy(104, 10_000, null, 0, "Y", 2);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 15000 WHERE DISCOUNT_POLICY_ID = ?", p);
        List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null));
        long amount = quote(MEMBER, lines, null, null).paymentAmt(), third = quote(3, lines, null, null).paymentAmt();
        assertThat(amount).isEqualTo(109_000 - 2_180 - 10_000);
        List<String> r = together(2, n -> n == 0 ? order(MEMBER, lines, null, null, amount) : order(3, lines, null, null, third));
        assertThat(r).filteredOn("ORDER_AMOUNT_CHANGED"::equals).hasSize(1);
        assertThat(money(p)).containsExactly(10_000L, 0L);
        assertThat(quote(MEMBER, lines, null, null).promotionDiscountAmt()).isZero();   // 5,000원 남아 할인 없이 보인다
        long id = made(r), who = r.get(0).startsWith("O") ? 3 : MEMBER;
        pay(who, id);
        assertThat(money(p)).containsExactly(0L, 10_000L);
        cancelOrder(who, id);
        assertThat(money(p)).containsExactly(0L, 0L);
        // 쿠폰의 예산이 모자라면 쓸 수 없는 까닭을 알려 준다
        long cp = policy(102, 9_000, null, 0, "Y"), cc = coupon(MEMBER, cp);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 8000 WHERE DISCOUNT_POLICY_ID = ?", cp);
        assertThat(quote(MEMBER, lines, cc, null).unusedCoupons()).isEqualTo(Map.of(cc, Unused.BUDGET_EXHAUSTED));
    }

    @Test
    @DisplayName("예산이 있는 같은 행사의 쿠폰을 쓴 두 주문을 동시에 결제하고 동시에 취소해도 서로 막히지 않고, 예약과 사용 금액이 0으로 돌아온다 (D23-26)")
    void samePolicyOrdersDoNotDeadlock() throws Exception {
        long p = policy(102, 5_000, null, 0, "Y");
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 1000000 WHERE DISCOUNT_POLICY_ID = ?", p);
        long[] who = {MEMBER, 3};
        List<OrderCreateRequest.Line> lines = List.of(line(7, 1, null));
        long before = com.shop.common.persistence.LockConflictRetry.retryCount();
        for (int round = 0; round < 6; round++) {
            long[] id = new long[2];
            for (int n = 0; n < 2; n++) {
                long c = coupon(who[n], p);
                id[n] = order(who[n], lines, c, null, quote(who[n], lines, c, null).paymentAmt());
            }
            assertThat(money(p)).containsExactly(10_000L, 0L);
            assertThat(together(2, n -> { pay(who[n], id[n]); return n; })).containsExactly("0", "1");
            assertThat(money(p)).containsExactly(0L, 10_000L);
            assertThat(together(2, n -> { cancelOrder(who[n], id[n]); return n; })).containsExactly("0", "1");
            assertThat(money(p)).containsExactly(0L, 0L);
        }
        assertThat(com.shop.common.persistence.LockConflictRetry.retryCount()).isEqualTo(before);   // 다시 하기가 교착을 가리지 않았다
    }

    @Test
    @DisplayName("쓸 수 있는 쿠폰: 걸리는 상품과 함께 나오고, 다른 회원의 쿠폰과 끝난 쿠폰, 이 상품에 걸리지 않는 쿠폰은 나오지 않는다")
    void availableCoupons() {
        long p = policy(102, 5_000, null, 0, "Y"), only4 = policy(102, 5_000, null, 0, "Y", 2);
        long mine = coupon(MEMBER, p), knit = coupon(MEMBER, only4), others = coupon(3, p), old = coupon(MEMBER, p);
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET USAGE_START_AT = ?, EXPIRES_AT = ? WHERE MEMBER_COUPON_ID = ?", NOW.minusDays(3), NOW.minusDays(1), old);
        List<OrderCreateRequest.Line> both = List.of(line(4, 1, null), line(7, 1, null));
        var got = quote(MEMBER, both, null, null).availableCoupons();
        assertThat(got).filteredOn(c -> c.memberCouponId() == mine).singleElement().satisfies(c -> assertThat(c.skuIds()).containsExactlyInAnyOrder(4L, 7L));
        assertThat(got).filteredOn(c -> c.memberCouponId() == knit).singleElement().satisfies(c -> assertThat(c.skuIds()).containsExactly(4L));
        assertThat(got).noneMatch(c -> c.memberCouponId() == others || c.memberCouponId() == old);
        assertThat(quote(MEMBER, List.of(line(7, 1, null)), null, null).availableCoupons()).noneMatch(c -> c.memberCouponId() == knit);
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

    @Test
    @DisplayName("함께 구매: 파자마 상의와 하의를 함께 사면 10,000원을 두 상품에 나눠 적고, 상의만 사면 할인이 없다")
    void bundle() {
        List<OrderCreateRequest.Line> both = List.of(line(7, 2, null), line(8, 1, null));   // 테스트 데이터의 정책 105
        Quote q = quote(3, both, null, null);
        assertThat(q.promotionDiscountAmt()).isEqualTo(10_000);
        assertThat(q.lines()).extracting(i -> i.promotionDiscountAmt()).containsExactly(5_736L, 4_264L);   // 39,000 : 29,000, 짝을 이룬 한 벌씩만
        assertThat(q.lines().getFirst().promotionNm()).isEqualTo("파자마 상하의 함께 사면 10,000원 할인");
        long id = order(3, both, null, null, 97_000);
        balanced(id);
        assertThat(quote(3, List.of(line(7, 2, null)), null, null).promotionDiscountAmt()).isZero();
    }

    /** 할인이 셋 겹친 주문을 하나씩 결품·반품한다. 나눠 적은 할인은 처음 그대로이고, 결품이 섞인 주문의 환불 합계는 낸 금액이다 (PM-197 A, 배송비-2 B) */
    @Test
    @DisplayName("할인이 겹친 주문을 결품 1벌, 반품 4번으로 나눠 돌려받아도 나눠 적은 할인은 바뀌지 않고 환불 합계가 낸 금액과 원까지 맞는다. 쿠폰은 마지막에만 돌아온다")
    void allocationStaysThroughPartialRefunds() {
        long cc = coupon(3, policy(102, 4_999, null, 0, "Y"));
        List<OrderCreateRequest.Line> lines = List.of(line(7, 3, null), line(8, 2, null));   // 117,000 + 58,000
        Quote q = quote(3, lines, cc, null);
        assertThat(q.promotionDiscountAmt()).isEqualTo(20_000);   // 짝 두 벌
        assertThat(q.paymentAmt()).isEqualTo(150_001);
        long id = order(3, lines, cc, null, 150_001);
        pay(3, id);
        balanced(id);
        String basis = "SELECT i.ORDER_ITEM_ID, i.ITEM_PAYMENT_AMT, d.ITEM_PROMOTION_DISCOUNT_AMT, d.ITEM_CART_COUPON_DISCOUNT_AMT, d.ITEM_PRODUCT_COUPON_DISCOUNT_AMT, d.ITEM_GRADE_DISCOUNT_AMT"
                + " FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = " + id + " ORDER BY i.ORDER_ITEM_ID";
        List<Map<String, Object>> first = jdbc.queryForList(basis);
        long top = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ? AND SKU_ID = 7", Long.class, id);
        long bottom = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ? AND SKU_ID = 8", Long.class, id);
        long topPay = l(first.stream().filter(r -> l(r.get("ORDER_ITEM_ID")) == top).findFirst().orElseThrow().get("ITEM_PAYMENT_AMT"));
        long bottomPay = l(first.stream().filter(r -> l(r.get("ORDER_ITEM_ID")) == bottom).findFirst().orElseThrow().get("ITEM_PAYMENT_AMT"));
        assertThat(topPay + bottomPay).isEqualTo(150_001);

        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        String reqItem = "SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ? AND ORDER_ITEM_ID = ?";
        long topReq = jdbc.queryForObject(reqItem, Long.class, req, top), bottomReq = jdbc.queryForObject(reqItem, Long.class, req, bottom);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        asWorker(() -> work.reportPickShortage(topReq, 1, "NT" + key().substring(0, 8).toUpperCase()));
        long expected = topPay / 3;
        assertThat(refunded(id)).isEqualTo(expected);
        assertThat(state(cc)).isEqualTo("USED");

        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(topReq, 2), new PackLine(bottomReq, 2)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));

        long[] items = {top, bottom, bottom, top};
        // docs/db/2-4차구현/01_승인묶음.md:1519~1522, 배송비-2 B: 결품이 섞이면 기준 아래여도 면제 배송비를 빼지 않는다.
        long[] amounts = {topPay / 3, bottomPay / 2, bottomPay - bottomPay / 2, topPay - topPay / 3 * 2};
        for (int n = 0; n < 4; n++) {
            long item = items[n], ver = l(item(item).get("ROW_VER"));
            asWorker(() -> returns.confirm(item, 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), "단순 변심", ver)));
            expected += amounts[n];
            assertThat(refunded(id)).as("%d번째 반품", n + 1).isEqualTo(expected);
            assertThat(state(cc)).isEqualTo(n < 3 ? "USED" : "AVAILABLE");
            assertThat(jdbc.queryForList(basis)).isEqualTo(first);
        }
        assertThat(expected).isEqualTo(150_001);
    }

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

    @Test
    @DisplayName("적립금: 상품 금액에 비례해 나눠 쓰고 미리 보기, 주문, 상품 행, 원장의 합이 같다. 결제하면 확정되고 전체 취소하면 결제 금액과 적립금을 모두 돌려준다")
    void pointsPayAndCancel() {
        long m = rich(3_000, 10_000);
        List<OrderCreateRequest.Line> lines = List.of(line(1, 1, null), line(4, 2, null));
        Quote q = pointQuote(m, lines, 10_001);
        // 359,000 : 218,000으로 나누면 6,222 + 3,778, 남은 1원은 큰 쪽
        assertThat(q.lines()).extracting(i -> i.pointUsedAmt()).containsExactly(6_223L, 3_778L);
        assertThat(q.paymentAmt()).isEqualTo(577_000 - 10_001);
        assertThat(q.maxPointUseAmt()).isEqualTo(13_000);
        assertThat(points.balance(m)).isEqualTo(13_000);   // 미리 보기는 잡지 않는다

        long id = pointOrder(m, lines, 10_001, q.paymentAmt());
        assertThat(useState(id)).isEqualTo("SCHEDULED");
        assertThat(points.balance(m)).isEqualTo(2_999);
        assertThat(sum(id, "d.ITEM_PURCHASE_POINT_USED_AMT")).isEqualTo(3_000);
        assertThat(sum(id, "d.ITEM_OTHER_POINT_USED_AMT")).isEqualTo(7_001);
        assertThat(sum(id, "i.ITEM_PAYMENT_AMT")).isEqualTo(q.paymentAmt());
        pointChecks();
        pay(m, id);
        assertThat(useState(id)).isEqualTo("CONFIRMED");
        pointChecks();
        cancelOrder(m, id);
        assertThat(refunded(id)).isEqualTo(q.paymentAmt());
        assertThat(restored(id)).containsExactly(10_001L);
        assertThat(points.balance(m)).isEqualTo(13_000);
        assertThat(jdbc.queryForObject("SELECT REFUND_REQUEST_STATUS_CD FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", String.class, id)).isEqualTo("COMPLETED");
        pointChecks();
    }

    @Test
    @DisplayName("적립금: 하나씩 결품과 반품이 섞여도 되돌린 합이 쓴 금액과 1원까지 같고, 결품이 섞이면 면제 배송비를 빼지 않는다")
    void pointsPartial() {
        long m = rich(2_000, 9_000);
        long id = pointOrder(m, List.of(line(4, 4, null)), 10_001, 436_000 - 10_001);
        pay(m, id);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long itemId = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, id);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        asWorker(() -> work.reportPickShortage(reqItem, 1, "NT" + key().substring(0, 8).toUpperCase()));
        pointChecks();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, 3)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        for (int n = 1; n <= 3; n++) {
            long ver = l(item(itemId).get("ROW_VER"));
            asWorker(() -> returns.confirm(itemId, 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), "단순 변심", ver)));
            pointChecks();
        }
        // 구매분 2,000은 500씩, 그 밖의 8,001은 누계 2,000 · 4,000 · 6,000 · 8,001
        assertThat(restored(id)).containsExactly(2_500L, 2_500L, 2_500L, 2_501L);
        assertThat(points.balance(m)).isEqualTo(11_000);
        // docs/db/2-4차구현/01_승인묶음.md 배송비-2 B, 1519~1522: 결품이 섞인 주문은 면제 배송비를 빼지 않는다.
        assertThat(refunded(id)).isEqualTo(436_000 - 10_001);
    }

    @Test
    @DisplayName("적립금: 같은 잔액으로 동시에 주문하면 하나만 된다. 만료하면 되돌리고, 만료와 결제가 겹쳐도 한 번만 되돌린다")
    void pointsRaceAndExpiry() throws Exception {
        long m = rich(0, 10_000);
        List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null));
        Callable<String> one = () -> "" + pointOrder(m, lines, 6_000, 103_000);
        List<String> r = together(List.of(one, one));
        assertThat(r).filteredOn("POINT_NOT_ENOUGH"::equals).hasSize(1);
        long id = r.stream().filter(x -> !x.startsWith("P")).mapToLong(Long::parseLong).findFirst().orElseThrow();
        assertThat(points.balance(m)).isEqualTo(4_000);
        String p = payments.start(m, no(id), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        LocalDateTime late = NOW.plusHours(2);
        clock.set(late);
        together(List.of(() -> { payments.confirm(m, p, new PaymentConfirmRequest("pk-" + key(), 103_000L)); return "OK"; },
                () -> tx.execute(x -> {
                    var o = paymentSupport.lockById(id);
                    if ("PAYMENT_PENDING".equals(o.orderStatusCd)) paymentSupport.expire(o, "PAYMENT_TIMEOUT", null, late);
                    return "OK";
                })));
        assertThat(row(id).get("ORDER_STATUS_CD")).isEqualTo("PAYMENT_EXPIRED");
        assertThat(useState(id)).isEqualTo("CANCELED");
        assertThat(points.balance(m)).isEqualTo(10_000);
        pointChecks();
    }

    @Test
    @DisplayName("적립금: 같은 회원의 결제 승인, 전체 취소, 새 주문이 겹쳐도 서로를 막지 않고 원장이 맞는다. 같은 주문을 두 번 취소해도 한 번만 되돌린다")
    void pointsConcurrentFlows() throws Exception {
        long m = rich(20_000, 30_000);
        List<OrderCreateRequest.Line> knit = List.of(line(4, 1, null)), top = List.of(line(7, 2, null));
        long retries = com.shop.common.persistence.LockConflictRetry.retryCount();
        for (int round = 0; round < 4; round++) {
            long a = pointOrder(m, knit, 3_000, 106_000), b = pointOrder(m, top, 5_000, 73_000);
            pay(m, b);
            assertThat(together(List.of(
                    () -> { pay(m, a); return "OK"; },
                    () -> { cancelOrder(m, b); return "OK"; },
                    () -> { cancelOrder(m, b); return "OK"; },
                    () -> { pointOrder(m, knit, 1_000, 108_000); return "OK"; }))).containsOnly("OK");
            assertThat(useState(a)).isEqualTo("CONFIRMED");
            assertThat(restored(b)).containsExactly(5_000L);
            pointChecks();
        }
        assertThat(points.balance(m)).isEqualTo(50_000 - 4 * 4_000);
        assertThat(com.shop.common.persistence.LockConflictRetry.retryCount()).as("교착으로 다시 한 횟수").isEqualTo(retries);
    }

    @Test
    @DisplayName("적립금: 상품 금액보다 많이, 최소 결제 금액이 남지 않게, 잔액보다 많이 쓸 수 없다. 꺼져 있으면 0원만 받는다")
    void pointsLimits() {
        long m = rich(0, 200_000);
        List<OrderCreateRequest.Line> top = List.of(line(7, 1, null));   // 39,000 + 배송비 3,000
        long max = pointQuote(m, top, 0).maxPointUseAmt();
        assertThat(max).isEqualTo(39_000);
        assertThat(pointQuote(m, top, max).paymentAmt()).isEqualTo(3_000);
        assertThatThrownBy(() -> pointQuote(m, top, 39_001)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.POINT_USE_LIMIT));
        List<OrderCreateRequest.Line> knit = List.of(line(4, 1, null));   // 109,000, 무료배송
        assertThat(pointQuote(m, knit, 0).maxPointUseAmt()).isEqualTo(108_000);
        assertThatThrownBy(() -> pointQuote(m, knit, 108_001)).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_BELOW_MIN));
        // 상품값을 모두 적립금으로 낸 주문을 취소하면 배송비만 결제 수단으로, 나머지는 적립금으로
        long id = pointOrder(m, top, 39_000, 3_000);
        pay(m, id);
        cancelOrder(m, id);
        assertThat(refunded(id)).isEqualTo(3_000);
        assertThat(points.balance(m)).isEqualTo(200_000);
        var off = new com.shop.order.discount.OrderPoints(points, false);
        assertThat(off.share(null, new long[]{10}, new long[]{10})).containsExactly(0);
        assertThat(off.max(m, 10_000, 10_000, 1_000)).isZero();
        assertThatThrownBy(() -> off.share(1L, new long[]{10}, new long[]{10})).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.POINT_USE_DISABLED));
    }

    @Test
    @DisplayName("적립금: 상품값을 모두 적립금으로 낸 주문의 반품은 PG를 부르지 않고 그 자리에서 끝난다")
    void pointsOnlyRefund() {
        long m = rich(0, 39_000);
        long id = pointOrder(m, List.of(line(7, 1, null)), 39_000, 3_000);
        pay(m, id);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        long itemId = jdbc.queryForObject("SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", Long.class, id);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        long ver = l(item(itemId).get("ROW_VER"));
        ReturnResult done = asWorker(() -> returns.confirm(itemId, 1L, new ReturnRequest(1, 1, 0, "PHONE", LocalDateTime.of(2026, 12, 7, 11, 0), LocalDate.of(2026, 12, 7), "단순 변심", ver)));
        assertThat(done.refundAmt()).isZero();
        assertThat(done.pointRestoreAmt()).isEqualTo(39_000);
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", id);
        assertThat(r.get("REFUND_REQUEST_STATUS_CD") + " " + r.get("TARGET_PAYMENT_ID") + " " + r.get("REFUND_TOTAL_AMT")).isEqualTo("COMPLETED null 39000");
        assertThat(points.balance(m)).isEqualTo(39_000);
        pointChecks();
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

    @Test
    @DisplayName("구매 적립: 결제하면 예정, 결품이 나면 남은 수량으로 줄고, 구매 확정하면 쓸 수 있다. 확정 뒤 하나씩 반품하면 그만큼 거두고 합이 1원까지 같다")
    void earnConfirmReturn() {
        long m = rich(0, 0);
        long id = order(m, List.of(line(4, 4, null)), null, null, 436_000), it = itemOf(id);
        pay(m, id);
        long all = l(item(it).get("EXPECTED_POINT_EARN_AMT"));
        assertThat(all).isPositive();
        assertThat(earn(it)).containsEntry("POINT_LEDGER_STATUS_CD", "SCHEDULED").extractingByKey("POINT_AMT").satisfies(a -> assertThat(l(a)).isEqualTo(all));
        deliver(id, 4, 1);
        assertThat(l(earn(it).get("POINT_AMT"))).isEqualTo(all * 3 / 4);
        assertThat(points.balance(m)).isZero();
        confirmPurchase(m, id);
        assertThat(earn(it)).containsEntry("POINT_LEDGER_STATUS_CD", "CONFIRMED");
        assertThat(points.balance(m)).isEqualTo(all * 3 / 4);
        for (int left = 2; left >= 0; left--) {
            asWorker(() -> returns.confirm(it, 1L, one(it)));
            assertThat(points.balance(m)).as("남은 " + left).isEqualTo(all * left / 4);
            pointChecks();
        }
        assertThat(checks.countCheck("ORDER_POINT_EARN")).isZero();
        // docs/db/2-4차구현/01_승인묶음.md 배송비-2 B, 1519~1522: 결품이 섞인 주문은 면제 배송비를 빼지 않는다.
        assertThat(refunded(id)).isEqualTo(436_000);
        assertThat(breakdown.violations()).isEmpty();
    }

    @Test
    @DisplayName("구매 적립: 이미 쓴 적립은 도착한 반품의 환불에서 빼고, 미리 보기와 저장과 매일 검증이 같다. 미리 본 뒤 잔액이 바뀌면 다시 확인하게 한다")
    void earnShortageDeducted() {
        long m = rich(0, 0);
        long id = order(m, List.of(line(4, 2, null)), null, null, 218_000), it = itemOf(id);
        pay(m, id);
        deliver(id, 2, 0);
        confirmPurchase(m, id);
        long got = points.balance(m), half = l(item(it).get("EXPECTED_POINT_EARN_AMT")) - l(item(it).get("EXPECTED_POINT_EARN_AMT")) / 2;
        assertThat(got).isPositive();
        assertThat(asWorker(() -> returns.preview(it, one(it))).pointShortageDeductedAmt()).isZero();
        long other = pointOrder(m, List.of(line(4, 1, null)), got, 109_000 - got);   // 받은 적립을 모두 쓴다
        assertThat(points.balance(m)).isZero();
        var seen = asWorker(() -> returns.preview(it, one(it)));
        assertThat(seen.pointShortageDeductedAmt()).isEqualTo(half);
        assertThat(seen.refundAmt()).isEqualTo(109_000 - half);
        ReturnResult done = asWorker(() -> returns.confirm(it, 1L, one(it)));
        assertThat(done.refundAmt()).isEqualTo(109_000 - half);
        assertThat(done.pointShortageDeductedAmt()).isEqualTo(half);
        assertThat(breakdown.violations()).isEmpty();
        // 마지막 회차의 끝수 셈이 앞에서 뺀 적립을 되돌려주지 않는다
        ReturnResult last = asWorker(() -> returns.confirm(it, 1L, one(it)));
        assertThat(refunded(id)).isEqualTo(218_000 - 3_000 - got);
        assertThat(last.waivedDeliveryFeeDeductedAmt()).isEqualTo(3_000);
        assertThat(breakdown.violations()).isEmpty();
        pay(m, other);
        pointChecks();
        assertThat(points.balance(m)).isZero();
    }

    @Test
    @DisplayName("같은 부분 반품을 동시에 확인하고 다시 보내도 한 번만 차감하고 마지막 환불에서는 남은 몫만 거둔다")
    void concurrentPurchaseRefund() throws Exception {
        long m = rich(0, 0);
        long id = order(m, List.of(line(4, 2, null)), null, null, 218_000), it = itemOf(id);
        pay(m, id);
        deliver(id, 2, 0);
        confirmPurchase(m, id);
        long got = points.balance(m), first = got - got / 2;
        assertThat(got).isPositive();
        pointOrder(m, List.of(line(4, 1, null)), got, 109_000 - got);
        ReturnRequest request = one(it);
        Callable<String> submit = () -> {
            ReturnResult r = asWorker(() -> returns.confirm(it, 1L, request));
            assertThat(r.pointShortageDeductedAmt()).isEqualTo(first);
            return "OK";
        };
        assertThat(together(List.of(submit, submit))).containsExactlyInAnyOrder("OK", "ROW_VERSION_CONFLICT");
        assertThat(together(List.of(submit))).containsExactly("ROW_VERSION_CONFLICT");
        assertThat(refunded(id)).isEqualTo(109_000 - first);
        // 새로 받은 금액에서는 이미 환불에서 차감한 첫 회차 몫을 거두지 않는다.
        tx.execute(x -> points.grantByAdmin(new com.shop.payment.point.PointLedgerService.AdminGrant(
                m, "T:" + key(), got, LocalDate.of(2027, 12, 31), "시험", "시험 적립", 7, 1L, null)));
        assertThat(asWorker(() -> returns.preview(it, one(it))).pointShortageDeductedAmt()).isZero();
        assertThat(asWorker(() -> returns.confirm(it, 1L, one(it))).pointShortageDeductedAmt()).isZero();
        assertThat(points.balance(m)).isEqualTo(first);
        assertThat(refunded(id)).isEqualTo(218_000 - 3_000 - first);
        assertThat(breakdown.violations()).isEmpty();
    }

    @Autowired com.shop.delivery.service.WaybillShortageService missingItems;

    @Test
    @DisplayName("환불에서 빼는 적립은 도착한 반품의 몫뿐이다: 반품 1벌, 못 받은 1벌, 반품 1벌, 반품 1벌. 못 받은 1벌의 몫은 환불에서 빼지 않고 다른 적립금에서만 거두며, 있는 적립금은 도착한 반품의 몫부터 채운다 (D23-65)")
    void missingShareNeverFromRefund() {
        long m = rich(0, 0);
        long id = order(m, List.of(line(4, 4, null)), null, null, 436_000), it = itemOf(id);
        pay(m, id);
        deliver(id, 4, 0);
        confirmPurchase(m, id);
        long all = points.balance(m), one = all / 4;
        assertThat(one * 4).as("시험은 딱 나누어지는 금액으로").isEqualTo(all);
        assertThat(asWorker(() -> returns.confirm(it, 1L, one(it))).pointShortageDeductedAmt()).as("적립금이 있으면 거기서 거둔다").isZero();
        assertThat(points.balance(m)).isEqualTo(3 * one);
        pointOrder(m, List.of(line(4, 1, null)), 3 * one, 109_000 - 3 * one);

        Map<String, Object> w = jdbc.queryForMap("SELECT wi.SHIPMENT_WAYBILL_ID AS W, wi.SHIPMENT_REQUEST_ITEM_ID AS I FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID WHERE ri.ORDER_ITEM_ID = ?", it);
        long wb = l(w.get("W")), ri = l(w.get("I"));
        asWorker(() -> missingItems.confirm(wb, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(ri, 1, "WAREHOUSE_OMISSION", 0, null)), "고객 전화"));
        var q = asWorker(() -> missingItems.quoteMissingRefund(wb, ri, 1));
        assertThat(q.refundAmt()).isEqualTo(109_000);
        asWorker(() -> missingItems.refundMissing(wb, new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(ri, 1, q.rowVer(), q.refundAmt(), "문의 전화 12-07",
                new com.shop.delivery.service.WaybillShortageService.CustomerRequest("PHONE", LocalDateTime.of(2026, 12, 7, 11, 30), "다시 받지 않고 환불을 원함")), r -> {}));

        tx.execute(x -> points.grantByAdmin(new com.shop.payment.point.PointLedgerService.AdminGrant(m, "T:" + key(), one, LocalDate.of(2027, 12, 31), "시험", "시험 적립", 7, 1L, null)));
        assertThat(asWorker(() -> returns.preview(it, one(it))).pointShortageDeductedAmt()).as("있는 1벌 몫으로 도착한 반품을 채운다").isZero();
        assertThat(asWorker(() -> returns.confirm(it, 1L, one(it))).pointShortageDeductedAmt()).isZero();
        assertThat(points.balance(m)).isZero();

        assertThat(asWorker(() -> returns.preview(it, one(it))).pointShortageDeductedAmt()).as("마지막 반품은 그 1벌의 몫만").isEqualTo(one);
        assertThat(asWorker(() -> returns.confirm(it, 1L, one(it))).pointShortageDeductedAmt()).isEqualTo(one);
        // docs/db/2-4차구현/01_승인묶음.md 배송비-3 A, 1561~1563: 미수령 환불이 확정된 주문은 면제 배송비를 빼지 않는다.
        assertThat(refunded(id)).isEqualTo(436_000 - one);
        assertThat(breakdown.violations()).isEmpty();
        pointChecks();
    }

    @Test
    @DisplayName("구매 적립이 모두 소멸하면 전량 반품해도 다른 적립과 환불에서 빼지 않는다")
    void expiredPurchaseRefund() {
        long m = rich(0, 500);
        long id = order(m, List.of(line(4, 1, null)), null, null, 109_000), it = itemOf(id);
        pay(m, id);
        deliver(id, 1, 0);
        confirmPurchase(m, id);
        assertThat(points.balance(m)).isGreaterThan(500);
        assertThat(jdbc.update("UPDATE PAY_POINT_LEDGER SET EXPIRES_DT = ? WHERE ORDER_ITEM_ID = ? AND POINT_TRANSACTION_TYPE_CD = 'ACCRUAL'",
                LocalDate.of(2026, 12, 6), it)).isOne();
        assertThat(asWorker(() -> returns.preview(it, one(it))).pointShortageDeductedAmt()).isZero();
        assertThat(asWorker(() -> returns.confirm(it, 1L, one(it))).pointShortageDeductedAmt()).isZero();
        assertThat(points.balance(m)).isEqualTo(500);
        assertThat(refunded(id)).isEqualTo(109_000 - 3_000);
    }

    @Test
    @DisplayName("구매 적립: 전체 취소하면 예정이 사라지고, 구매 확정과 다른 주문의 결제가 겹쳐도 교착이 없다")
    void earnCancelAndRace() throws Exception {
        long m = rich(0, 0);
        long c = order(m, List.of(line(4, 1, null)), null, null, 109_000);
        pay(m, c);
        cancelOrder(m, c);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_POINT_LEDGER WHERE ORDER_ID = ? AND POINT_LEDGER_STATUS_CD <> 'CANCELED'", Integer.class, c)).isZero();
        long id = order(m, List.of(line(4, 1, null)), null, null, 109_000), next = order(m, List.of(line(7, 2, null)), null, null, 78_000);
        pay(m, id);
        deliver(id, 1, 0);
        clock.set(NOW.plusMinutes(5));   // 다음 주문의 결제 기한 안으로
        long retries = com.shop.common.persistence.LockConflictRetry.retryCount();
        assertThat(together(List.of(() -> { confirmPurchase(m, id); return "OK"; }, () -> { pay(m, next); return "OK"; }, () -> { confirmPurchase(m, id); return "OK"; }))).containsOnly("OK");
        assertThat(com.shop.common.persistence.LockConflictRetry.retryCount()).isEqualTo(retries);
        assertThat(points.balance(m)).isEqualTo(l(item(itemOf(id)).get("EXPECTED_POINT_EARN_AMT")));
        assertThat(checks.countCheck("ORDER_POINT_EARN")).isZero();
        pointChecks();
    }

    // ---------------------------------------------------------------- 임직원 할인. SKU 4는 109,000원이라 30%는 32,700원

    private long employee(LocalDate due) {
        long m = copyMember("이임직");
        jdbc.update("INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, EMPLOYEE_YN, EMPLOYEE_VERIFIED_AT, EMPLOYEE_COMPANY_EMAIL_HASH, EMPLOYEE_REVERIFICATION_DUE_DT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'Y', ?, ?, ?, 'SYSTEM', 'TEST')",
                m, NOW.minusDays(10), hash(), due);
        return m;
    }

    private long limitRow(long member, int year, long limit, long used) {
        return tx.execute(x -> {
            jdbc.update("INSERT INTO MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT (MEMBER_ID, DISCOUNT_YEAR_VAL, LIMIT_STATUS_CD, STATUS_CHANGED_AT, BASE_DISCOUNT_LIMIT_AMT, ANNUAL_DISCOUNT_LIMIT_AMT, USED_DISCOUNT_AMT, LIMIT_GRANTED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                    + " VALUES (?, ?, 'AVAILABLE', ?, ?, ?, ?, ?, 'SYSTEM', 'TEST')", member, year, NOW, limit, limit, used, NOW);
            return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        });
    }

    /** 예약, 사용, 넘어온 금액, 되돌린 금액 */
    private void limits(long member, int year, long reserved, long used, long merged, long restored) {
        Map<String, Object> r = jdbc.queryForMap("SELECT * FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ? AND DISCOUNT_YEAR_VAL = ?", member, year);
        assertThat(List.of(l(r.get("RESERVED_DISCOUNT_AMT")), l(r.get("USED_DISCOUNT_AMT")), l(r.get("MERGED_USED_DISCOUNT_AMT")), l(r.get("RESTORED_DISCOUNT_AMT")))).as(year + "년 한도").containsExactly(reserved, used, merged, restored);
    }

    private void employeeChecks() {
        for (String rule : List.of("EMPLOYEE_DISCOUNT_SUM", "EMPLOYEE_LIMIT_BALANCE", "ITEM_PAYMENT_AMT", "DISCOUNT_SUM")) assertThat(checks.countCheck(rule)).as(rule).isZero();
    }

    private Map<String, Object> memberDetail(long orderId) { return jdbc.queryForMap("SELECT * FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID = ?", orderId); }

    @Test
    @DisplayName("임직원 할인: 30%를 깎고 한도를 예약한다. 결제하면 사용, 하나 결품이면 그 몫을 되돌리고, 남은 것을 취소하면 0원이 된다. 만료하면 예약이 풀린다")
    void employeeLifecycle() {
        long m = employee(LocalDate.of(2027, 6, 30));
        Quote q = quote(m, List.of(line(4, 2, null)), null, null);
        assertThat(q.employeeDiscountAmt()).isEqualTo(65_400);
        assertThat(q.employeeDiscountResultCd()).isEqualTo("APPLIED");
        assertThat(q.employeeLimitLeftAmt()).isEqualTo(2_000_000);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT WHERE MEMBER_ID = ?", Integer.class, m)).as("미리 보기는 한도를 만들지 않는다").isZero();
        long id = order(m, List.of(line(4, 2, null)), null, null, q.paymentAmt()), it = itemOf(id);
        limits(m, 2026, 65_400, 0, 0, 0);
        assertThat(memberDetail(id)).containsEntry("ORDER_EMPLOYEE_YN", "Y").containsEntry("EMPLOYEE_DISCOUNT_RESULT_CD", "APPLIED");
        assertThat(l(jdbc.queryForObject("SELECT EMPLOYEE_PURCHASE_MARKET_PRICE_AMT FROM ORD_ORDER_ITEM WHERE ORDER_ITEM_ID = ?", Long.class, it))).isEqualTo(218_000);
        pay(m, id);
        limits(m, 2026, 0, 65_400, 0, 0);
        employeeChecks();
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        asWorker(() -> work.reportPickShortage(reqItem, 1, "NT" + key().substring(0, 8).toUpperCase()));
        limits(m, 2026, 0, 32_700, 0, 32_700);
        employeeChecks();

        long c = order(m, List.of(line(4, 1, null)), null, null, 76_300);
        pay(m, c);
        cancelOrder(m, c);
        limits(m, 2026, 0, 32_700, 0, 65_400);
        long e = order(m, List.of(line(4, 1, null)), null, null, 76_300);
        limits(m, 2026, 32_700, 32_700, 0, 65_400);
        asWorker(() -> { tx.executeWithoutResult(x -> paymentSupport.expire(paymentSupport.lockById(e), "PAYMENT_TIMEOUT", null, NOW.plusHours(1))); return null; });
        limits(m, 2026, 0, 32_700, 0, 65_400);
        employeeChecks();
    }

    @Test
    @DisplayName("한도가 20,000원 남았으면 20,000원만 깎고, 두 번 함께 주문하면 하나만 그 금액으로 된다. 다 쓴 임직원도 할인 없이 주문한다. 합친 계정이 한도를 넘은 금액은 그대로 적힌다")
    void employeeLimitShort() throws Exception {
        long m = employee(LocalDate.of(2027, 6, 30));
        limitRow(m, 2026, 2_000_000, 1_980_000);
        Quote q = quote(m, List.of(line(4, 1, null)), null, null);
        assertThat(q.employeeDiscountAmt()).isEqualTo(20_000);
        assertThat(q.employeeDiscountResultCd()).isEqualTo("LIMIT_PARTIAL");
        Callable<String> buy = () -> {
            try { order(m, List.of(line(4, 1, null)), null, null, 89_000); return "OK"; } catch (BusinessException ex) { return ex.code().name(); }
        };
        assertThat(together(List.of(buy, buy))).containsExactlyInAnyOrder("OK", "ORDER_AMOUNT_CHANGED");
        limits(m, 2026, 20_000, 1_980_000, 0, 0);
        Quote none = quote(m, List.of(line(4, 1, null)), null, null);
        assertThat(none.employeeDiscountResultCd()).isEqualTo("LIMIT_EXHAUSTED");
        assertThat(none.employeeDiscountAmt()).isZero();
        jdbc.update("UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT SET MERGED_USED_DISCOUNT_AMT = 700000 WHERE MEMBER_ID = ?", m);
        long id = order(m, List.of(line(4, 1, null)), null, null, none.paymentAmt());
        assertThat(l(memberDetail(id).get("EMPLOYEE_USED_BEFORE_ORDER_AMT"))).isEqualTo(2_700_000);
        assertThat(quote(m, List.of(line(4, 1, null)), null, null).employeeLimitLeftAmt()).isZero();
    }

    @Test
    @DisplayName("12월 31일에 주문하고 1월 1일에 결제하고 취소해도 주문한 해의 한도에서 옮긴다. 새해 주문은 새 한도를 만든다")
    void employeeYearEnd() {
        long m = employee(LocalDate.of(2027, 6, 30));
        clock.set(LocalDateTime.of(2026, 12, 31, 23, 50));
        long id = order(m, List.of(line(4, 1, null)), null, null, 76_300);
        clock.set(LocalDateTime.of(2027, 1, 1, 0, 5));
        pay(m, id);
        limits(m, 2026, 0, 32_700, 0, 0);
        order(m, List.of(line(4, 1, null)), null, null, 76_300);
        limits(m, 2027, 32_700, 0, 0, 0);
        cancelOrder(m, id);
        limits(m, 2026, 0, 0, 0, 32_700);
        limits(m, 2027, 32_700, 0, 0, 0);
        employeeChecks();
    }

    @Test
    @DisplayName("재인증 기한 당일까지 임직원이다. 주문한 뒤 자격이 끝나도 그 값으로 결제하지만 결제 기한은 늘어나지 않는다 (OC-395 A)")
    void employeeEnded() {
        long m = employee(NOW.toLocalDate()), late = employee(NOW.toLocalDate().minusDays(1));
        assertThat(quote(late, List.of(line(4, 1, null)), null, null)).satisfies(q -> { assertThat(q.employeeDiscountAmt()).isZero(); assertThat(q.employeeDiscountResultCd()).isNull(); assertThat(q.employeeLimitLeftAmt()).isNull(); });
        long id = order(m, List.of(line(4, 1, null)), null, null, 76_300);
        jdbc.update("UPDATE MBR_MEMBER_ELIGIBILITY SET EMPLOYEE_YN = 'N', EMPLOYEE_COMPANY_EMAIL_HASH = NULL WHERE MEMBER_ID = ?", m);
        Object due = row(id).get("PAYMENT_DUE_AT");
        ActorContext.callAs(Actor.member(m), () -> { tx.executeWithoutResult(x -> { var o = paymentSupport.lockById(id); paymentSupport.changePaymentDue(o, o.paymentDueAt.plusHours(5), NOW); }); return null; });
        assertThat(row(id).get("PAYMENT_DUE_AT")).isEqualTo(due);
        pay(m, id);
        limits(m, 2026, 0, 32_700, 0, 0);
    }

    @Test
    @DisplayName("계정을 합친 뒤 옛 주문을 취소하면 옛 한도와 남는 한도가 함께 줄고, 합치기 전에 잡은 예약이 만료돼도 같다")
    void employeeMerged() {
        long old = employee(LocalDate.of(2027, 6, 30)), kept = employee(LocalDate.of(2027, 6, 30));
        long keptLimit = limitRow(kept, 2026, 2_000_000, 0);
        long paid = order(old, List.of(line(4, 1, null)), null, null, 76_300), open = order(old, List.of(line(4, 1, null)), null, null, 76_300);
        pay(old, paid);
        jdbc.update("UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT SET LIMIT_STATUS_CD = 'MERGED', MERGED_INTO_DISCOUNT_LIMIT_ID = ? WHERE MEMBER_ID = ?", keptLimit, old);
        jdbc.update("UPDATE MBR_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT SET MERGED_USED_DISCOUNT_AMT = 65400 WHERE MEMBER_ID = ?", kept);
        cancelOrder(old, paid);
        limits(old, 2026, 32_700, 0, 0, 32_700);
        limits(kept, 2026, 0, 0, 32_700, 0);
        asWorker(() -> { tx.executeWithoutResult(x -> paymentSupport.expire(paymentSupport.lockById(open), "PAYMENT_TIMEOUT", null, NOW.plusHours(1))); return null; });
        limits(old, 2026, 0, 0, 0, 32_700);
        limits(kept, 2026, 0, 0, 0, 0);
        employeeChecks();
    }

    // ---------------------------------------------------------------- 결제 수단 할인 (PYC-254 A, PYC-255 A)

    private static final com.shop.order.discount.PaymentChoice SHINHAN = new com.shop.order.discount.PaymentChoice("CARD", null, "SHINHAN"), KAKAO = new com.shop.order.discount.PaymentChoice("EASY_PAY", "KAKAO_PAY", null);

    /** 결제 수단 할인. 테스트 데이터 106(토스페이 5,000원)을 본뜬다 */
    private long payPolicy(Integer amt, String rate, long min, String stackable, com.shop.order.discount.PaymentChoice c, long... styles) {
        long id = policy(106, amt, rate, min, stackable, styles);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET CONDITION_PAYMENT_METHOD_CD = ?, CONDITION_EASY_PAY_PROVIDER_CD = ?, CONDITION_CARD_COMPANY_CD = ? WHERE DISCOUNT_POLICY_ID = ?",
                c.methodCd(), c.easyPayProviderCd(), c.cardCompanyCd(), id);
        return id;
    }

    private Quote quoteBy(long member, List<OrderCreateRequest.Line> lines, Long cart, com.shop.order.discount.PaymentChoice c) {
        return orders.quote(member, SalesChannel.APP, new QuoteRequest("CART", lines, null, cart, null, null, c));
    }

    private long orderBy(long member, List<OrderCreateRequest.Line> lines, Long cart, com.shop.order.discount.PaymentChoice c, long amount) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "호수 " + key().substring(0, 8), "DOOR", null, null, null, null);
        String no = orders.create(member, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11", null, null, null, cart, null, null, c)).orderNo();
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
    }

    private String startCard(long member, long orderId) { return payments.start(member, no(orderId), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo(); }

    private static com.shop.payment.pg.PgPayment cardOf(com.shop.payment.pg.FakePgClient.Request r, String issuer) {
        var p = com.shop.payment.pg.FakePgClient.cardApproval(r, OffsetDateTime.of(NOW, ZoneOffset.ofHours(9)));
        var c = p.card();
        return new com.shop.payment.pg.PgPayment(p.status(), p.paymentKey(), p.lastTransactionKey(), p.method(), p.approvedAt(), p.totalAmount(), p.balanceAmount(), null, true,
                new com.shop.payment.pg.PgPayment.Card(c.amount(), issuer, issuer, c.number(), 0, false, null, c.approveNo(), false, c.cardType(), c.ownerType(), c.authMethod()), null, p.receiptUrl(), p.orderId());
    }

    private void paymentChecks() {
        for (String rule : List.of("DISCOUNT_SUM", "ITEM_PAYMENT_AMT", "PAYMENT_CONDITION", "ORDER_POINT_USE")) assertThat(checks.countCheck(rule)).as(rule).isZero();
    }

    private static void code(org.assertj.core.api.ThrowableAssert.ThrowingCallable c, ErrorCode want) {
        assertThatThrownBy(c).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(want));
    }

    @Test
    @DisplayName("결제 수단 할인: 쿠폰까지 뺀 금액에서 가장 큰 하나를 건다. 다른 수단이 더 유리하면 알려 주기만 한다. 최소 금액과 예산이 모자라면 까닭을 준다")
    void paymentMethodQuote() {
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET POLICY_END_AT = ? WHERE DISCOUNT_POLICY_ID = 106", NOW);   // 테스트 데이터의 토스페이 할인은 끝난 것으로
        try {
            long five = payPolicy(null, "5.0", 0, "Y", SHINHAN, 2), small = payPolicy(1_000, null, 0, "Y", new com.shop.order.discount.PaymentChoice("CARD", null, null), 2);
            payPolicy(3_000, null, 200_000, "Y", KAKAO, 2);
            List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null));
            long cc = coupon(3, policy(102, 9_000, null, 0, "Y"));
            Quote none = quoteBy(3, lines, cc, null), any = quoteBy(3, lines, cc, new com.shop.order.discount.PaymentChoice("CARD", null, "HYUNDAI")), best = quoteBy(3, lines, cc, SHINHAN);
            assertThat(none.paymentAmt()).isEqualTo(100_000);
            assertThat(none.paymentMethodDiscountAmt()).isZero();
            assertThat(any.paymentMethodDiscountAmt()).isEqualTo(1_000);
            assertThat(best.paymentMethodDiscountAmt()).isEqualTo(5_000);   // (109,000 − 9,000) × 5%. 두 할인을 더하지 않는다
            assertThat(best.paymentAmt()).isEqualTo(95_000);
            assertThat(best.promotionDiscountAmt()).isEqualTo(5_000);
            assertThat(best.lines()).singleElement().satisfies(x -> { assertThat(x.promotionDiscountAmt()).isZero(); assertThat(x.paymentMethodDiscountAmt()).isEqualTo(5_000); });
            assertThat(best.betterPayment()).isNull();
            assertThat(any.betterPayment()).satisfies(b -> { assertThat(b.condition()).isEqualTo(SHINHAN); assertThat(b.saveAmt()).isEqualTo(4_000); });
            assertThat(none.paymentOffers()).filteredOn(o -> o.condition().equals(KAKAO)).singleElement()
                    .satisfies(o -> { assertThat(o.stateCd()).isEqualTo("MIN_PURCHASE"); assertThat(o.shortAmt()).isEqualTo(91_000); assertThat(o.paymentAmt()).isEqualTo(100_000); });
            // 예산이 모자라면 그 할인만 빼고 다음 것을 건다
            jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 4999, BUDGET_EXHAUSTION_BASE_AMT = 1 WHERE DISCOUNT_POLICY_ID = ?", five);
            assertThat(quoteBy(3, lines, cc, SHINHAN).paymentMethodDiscountAmt()).isEqualTo(1_000);
            jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET POLICY_END_AT = ? WHERE DISCOUNT_POLICY_ID = ?", NOW, small);
            assertThat(quoteBy(3, lines, cc, SHINHAN)).satisfies(q -> { assertThat(q.paymentMethodDiscountAmt()).isZero(); assertThat(q.paymentOffers()).anyMatch(o -> o.stateCd().equals("BUDGET_EXHAUSTED")); });
            code(() -> orderBy(3, lines, cc, SHINHAN, 95_000), ErrorCode.ORDER_AMOUNT_CHANGED);   // 화면을 본 뒤 행사가 끝났다
        } finally {
            jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET POLICY_END_AT = '2026-12-31 23:59:59' WHERE DISCOUNT_POLICY_ID = 106");
        }
    }

    @Test
    @DisplayName("결제 수단 할인: 주문에 조건을 적고 다른 수단으로는 결제를 시작하지 못한다. 맞는 카드로 내면 끝나고, 일부 반품과 취소까지 합이 맞는다")
    void paymentMethodOrder() {
        long p = payPolicy(null, "5.0", 0, "Y", SHINHAN, 2);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 100000, BUDGET_EXHAUSTION_BASE_AMT = 1 WHERE DISCOUNT_POLICY_ID = ?", p);
        List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null), line(7, 1, null));
        long id = orderBy(3, lines, null, SHINHAN, 148_000 - 5_450);
        balanced(id);
        assertThat(sum(id, "d.ITEM_PAYMENT_METHOD_DISCOUNT_AMT")).isEqualTo(5_450);
        assertThat(money(p)).containsExactly(5_450L, 0L);
        assertThat(orderQuery.detail(3, no(id)).paymentCondition).satisfies(c -> { assertThat(c.choice()).isEqualTo(SHINHAN); assertThat(c.discountAmt).isEqualTo(5_450); });
        code(() -> payments.start(3, no(id), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("EASY_PAY", "KAKAO_PAY")), ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
        code(() -> payments.start(3, no(id), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null, 148_000L)), ErrorCode.ORDER_AMOUNT_CHANGED);   // 할인 전 금액을 보고 있던 화면
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_PAYMENT WHERE ORDER_ID = ?", Integer.class, id)).isZero();
        pay(3, id);
        assertThat(row(id).get("ORDER_STATUS_CD")).as("결제와 같은 트랜잭션에서 출고 요청까지 간다 (IM-63 A)").isEqualTo("SHIPMENT_REQUESTED");
        assertThat(money(p)).containsExactly(0L, 5_450L);
        paymentChecks();
        cancelOrder(3, id);
        assertThat(refunded(id)).isEqualTo(142_550);
        assertThat(money(p)).containsExactly(0L, 0L);
        paymentChecks();
    }

    @Autowired com.shop.stat.mapper.StatMapper stats;

    private Map<String, Long> todaySales() {
        Map<String, Long> sum = new java.util.HashMap<>();
        for (Map<String, Object> r : stats.calcSales(NOW.toLocalDate(), NOW.toLocalDate(), NOW.toLocalDate().plusDays(1).atStartOfDay()))
            for (String c : List.of("PRODUCT_SALES_AMT", "PROMOTION_DISCOUNT_AMT", "PAYMENT_METHOD_DISCOUNT_AMT", "PAID_AMT", "GRADE_DISCOUNT_AMT", "COUPON_DISCOUNT_AMT", "DELIVERY_FEE_AMT")) sum.merge(c, l(r.get(c)), Long::sum);
        return sum;
    }

    @Test
    @DisplayName("매출 통계: 즉시 할인과 결제 수단 할인을 함께 받은 주문은 두 할인을 따로 한 번씩 세고, 판매가에서 할인을 모두 뺀 값이 결제 금액과 같다")
    void paymentMethodInSalesStatistics() {
        policy(104, 5_000, null, 0, "Y", 2);
        payPolicy(10_000, null, 0, "Y", SHINHAN);
        Map<String, Long> before = todaySales();
        Quote q = quoteBy(3, List.of(line(4, 1, null)), null, SHINHAN);
        assertThat(q.paymentMethodDiscountAmt()).isEqualTo(10_000);
        long id = orderBy(3, List.of(line(4, 1, null)), null, SHINHAN, q.paymentAmt());
        pay(3, id);
        Map<String, Long> after = todaySales();
        after.replaceAll((c, v) -> v - before.getOrDefault(c, 0L));
        assertThat(after.get("PROMOTION_DISCOUNT_AMT")).isEqualTo(5_000);
        assertThat(after.get("PAYMENT_METHOD_DISCOUNT_AMT")).isEqualTo(10_000);
        assertThat(after.get("PAID_AMT")).isEqualTo(l(row(id).get("PAYMENT_AMT")));
        assertThat(after.get("PRODUCT_SALES_AMT") - after.get("GRADE_DISCOUNT_AMT") - after.get("COUPON_DISCOUNT_AMT") - 15_000 + after.get("DELIVERY_FEE_AMT")).isEqualTo(after.get("PAID_AMT"));
    }

    @Test
    @DisplayName("승인 전에 다른 카드인 것을 알면 PG에 승인을 요청하지 않고, 그 주문은 맞는 카드로 다시 낼 수 있다")
    void wrongCardBeforeApproval() {
        payPolicy(null, "5.0", 0, "Y", SHINHAN, 2);
        long id = orderBy(3, List.of(line(4, 1, null)), null, SHINHAN, 103_550);
        for (String issuer : List.of("61", "ZZ")) {   // 다른 카드사, 우리가 모르는 코드
            String no = startCard(3, id), pk = "pk-" + key();
            pg.prepareIssuer(pk, issuer);
            var v = payments.confirm(3, no, new PaymentConfirmRequest(pk, 103_550L));
            assertThat(v.paymentStatusCd).isEqualTo("FAILED");
            assertThat(v.paymentFailureReasonCd).isEqualTo("PAYMENT_METHOD_MISMATCH");
            assertThat(v.autoCancelStatusCd).isNull();
            assertThat(v.payAgain).isTrue();
            assertThat(pg.calls(pk)).isZero();
        }
        assertThat(refunded(id)).isZero();
        pay(3, id);
        assertThat(row(id).get("ORDER_STATUS_CD")).as("결제와 같은 트랜잭션에서 출고 요청까지 간다 (IM-63 A)").isEqualTo("SHIPMENT_REQUESTED");
        paymentChecks();
    }

    @Test
    @DisplayName("승인한 뒤 다른 카드로 드러나면 주문을 확정하지 않고 전액 취소한다. 취소가 확인되기 전에는 다시 결제하지 못하고, 확인되면 결제할 수 있다")
    void wrongCardAfterApproval() {
        payPolicy(null, "5.0", 0, "Y", SHINHAN, 2);
        long id = orderBy(3, List.of(line(4, 1, null)), null, SHINHAN, 103_550);
        String no = startCard(3, id), pk = "pk-" + key(), cno = no + "-C001";
        pg.prepare(pk, r -> cardOf(r, "61"));
        pg.prepareCancel(cno, r -> { throw new com.shop.payment.pg.PgUnknownResultException("read timeout"); });
        payments.confirm(3, no, new PaymentConfirmRequest(pk, 103_550L));
        var v = payments.view(3, no);
        assertThat(v.paymentStatusCd).isEqualTo("APPROVED");
        assertThat(v.paymentFailureReasonCd).isEqualTo("PAYMENT_METHOD_MISMATCH");
        assertThat(v.autoCancelStatusCd).isEqualTo("UNKNOWN");
        assertThat(v.payAgain).isFalse();
        assertThat(row(id).get("ORDER_STATUS_CD")).isEqualTo("PAYMENT_PENDING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Integer.class, id)).isZero();
        assertThat(orderQuery.detail(3, no(id)).cancelingPaymentNo).isEqualTo(no);
        code(() -> startCard(3, id), ErrorCode.PAYMENT_CANCEL_UNCONFIRMED);
        payments.confirm(3, no, new PaymentConfirmRequest(pk, 103_550L));   // 브라우저가 한 번 더 보냈다
        assertThat(pg.calls(pk)).isEqualTo(1);
        assertThat(refunded(id)).isEqualTo(103_550);   // 취소 요청은 하나

        pg.prepareCancelInquiry(cno, r -> com.shop.payment.pg.FakePgClient.doneCancel(new com.shop.payment.pg.FakePgClient.CancelRequest(r.pgCd(), r.paymentKey(), cno, 103_550, 0, null, 1), OffsetDateTime.of(NOW, ZoneOffset.ofHours(9))));
        clock.set(NOW.plusMinutes(6));
        refunds.inquireAndRetryCancels();
        assertThat(payments.view(3, no)).satisfies(x -> { assertThat(x.autoCancelStatusCd).isEqualTo("CANCELED"); assertThat(x.payAgain).isTrue(); });
        pay(3, id);
        assertThat(row(id).get("ORDER_STATUS_CD")).as("결제와 같은 트랜잭션에서 출고 요청까지 간다 (IM-63 A)").isEqualTo("SHIPMENT_REQUESTED");
        assertThat(refunded(id)).isEqualTo(103_550);
        paymentChecks();
    }

    @Test
    @DisplayName("승인 결과를 못 받은 결제를 나중에 조회해 다른 카드로 드러나도 확정하지 않고 취소한다. 우리 카드사로 바꿀 수 없는 코드도 맞는 것으로 보지 않는다")
    void wrongCardFoundByInquiry() {
        payPolicy(null, "5.0", 0, "Y", SHINHAN, 2);
        for (String issuer : List.of("61", "ZZ")) {
            long id = orderBy(3, List.of(line(4, 1, null)), null, SHINHAN, 103_550);
            String no = startCard(3, id), pk = "pk-" + key();
            pg.prepare(pk, r -> { throw new com.shop.payment.pg.PgUnknownResultException("read timeout"); });
            assertThat(payments.confirm(3, no, new PaymentConfirmRequest(pk, 103_550L))).satisfies(v -> { assertThat(v.paymentStatusCd).isEqualTo("UNKNOWN"); assertThat(v.payAgain).isFalse(); });
            code(() -> startCard(3, id), ErrorCode.PAYMENT_IN_PROGRESS);
            pg.prepareInquiry(pk, r -> cardOf(new com.shop.payment.pg.FakePgClient.Request(r.pgCd(), r.paymentKey(), r.orderId(), 103_550), issuer));
            paymentBatch.inquireUnknownApprovals();
            assertThat(payments.view(3, no)).satisfies(v -> { assertThat(v.paymentFailureReasonCd).isEqualTo("PAYMENT_METHOD_MISMATCH"); assertThat(v.autoCancelStatusCd).isEqualTo("CANCELED"); assertThat(v.payAgain).isTrue(); });
            assertThat(row(id).get("ORDER_STATUS_CD")).isEqualTo("PAYMENT_PENDING");
            paymentChecks();
        }
    }
}
