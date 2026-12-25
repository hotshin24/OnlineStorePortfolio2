package com.shop.promotion;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderCreateService.QuoteRequest;
import com.shop.order.service.PurchaseConfirmService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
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

import java.time.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 탈퇴 확정과 회원 쿠폰 (프로모션 PM-46 A, PM-48 A: tools/pdfgen/policy/prm_content.py). 확정 트랜잭션에서 쓰지 않은 쿠폰(사용 가능·만료·회수)과 그 이력을 지운다.
 * 쓴 쿠폰과 주문 행이 가리키는 쿠폰은 이력과 함께 남긴다. 유예 중에는 철회할 수 있으므로 지우지 않는다. 이 시험만의 DB라서 행을 지우지 않는다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, WithdrawalCouponPurgeTest.Clocks.class})
class WithdrawalCouponPurgeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary
        MovableClock couponPurgeClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired TransactionTemplate tx;
    @Autowired NotificationSender ntfSender;
    @Autowired FieldCipher ntfCipher;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired OrderCancelService cancel;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired PurchaseConfirmService confirm;
    @Autowired MemberWithdrawalBatchService withdrawals;

    @BeforeEach
    void open() {
        clock.set(NOW);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 50, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID IN (1, 7) AND WAREHOUSE_ID = 1", NOW);
        jdbc.update("UPDATE MBR_MEMBER SET WITHDRAWAL_SCHEDULED_AT = '2099-01-01' WHERE MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING'");   // 시험 자료의 유예 회원은 비켜 둔다
    }

    @Test
    @DisplayName("쓰지 않은 쿠폰(사용 가능·만료·회수)과 이력은 탈퇴 확정에서 지워지고, 쓴 쿠폰은 이력과 함께 남는다. 유예 중에는 모두 그대로이고 다른 회원의 쿠폰도 그대로다")
    void unusedCouponsGoUsedStay() {
        long m = copyMember("김탈퇴"), other = copyMember("박남음");
        long policy = policy(102, 5_000, null, 0, "Y");
        List<Long> unused = List.of(issued(m, policy), ended(m, policy, "EXPIRED"), ended(m, policy, "REVOKED"));
        List<Long> others = List.of(issued(other, policy), ended(other, policy, "EXPIRED"), ended(other, policy, "REVOKED"));
        long used = issued(m, policy);
        buyAndConfirm(m, used);
        assertThat(state(used)).isEqualTo("USED");
        Map<String, Object> usedRow = row(used);
        long usedHist = hist(used);
        assertThat(usedHist).isGreaterThan(1);

        pending(m);
        run(LocalDateTime.of(2026, 12, 13, 12, 0));   // 예정 하루 전
        assertThat(status(m)).isEqualTo("WITHDRAWAL_PENDING");
        for (long c : unused) {
            assertThat(exists(c)).as("유예 중에는 지우지 않는다: " + c).isTrue();
            assertThat(hist(c)).isPositive();
        }

        run(LocalDateTime.of(2026, 12, 14, 12, 1));
        assertThat(status(m)).isEqualTo("WITHDRAWN");
        for (long c : unused) {
            assertThat(exists(c)).as("쓰지 않은 쿠폰 " + c).isFalse();
            assertThat(hist(c)).as("쓰지 않은 쿠폰의 이력 " + c).isZero();
        }
        assertThat(row(used)).as("쓴 쿠폰은 그대로").isEqualTo(usedRow);
        assertThat(hist(used)).isEqualTo(usedHist);
        for (long c : others) {
            assertThat(exists(c)).as("다른 회원의 쿠폰 " + c).isTrue();
            assertThat(hist(c)).isPositive();
        }
    }

    @Test
    @DisplayName("주문을 취소해 돌려받은 쿠폰은 쓰지 않은 상태여도 주문 행이 가리키므로 남는다: 상품·장바구니·배송비 쿠폰, 그 뒤 만료된 것도. 함께 있던 다른 쿠폰만 지워진다")
    void couponsPointedByOrdersStay() {
        long m = copyMember("이취소");
        long pajama = jdbc.queryForObject("SELECT c.STYLE_ID FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID WHERE k.SKU_ID = 7", Long.class);
        long product = issued(m, policy(101, 3_000, null, 0, "Y", pajama)), cart = issued(m, policy(102, 2_000, null, 0, "Y")), fee = issued(m, policy(103, null, null, 0, "Y"));
        long order = order(m, List.of(new OrderCreateRequest.Line(7L, 1, product)), cart, fee);
        pay(m, order);
        ActorContext.callAs(Actor.member(m), () -> { cancel.cancelByCustomer(m, no(order)); return null; });
        List<Long> pointed = List.of(product, cart, fee);
        for (long c : pointed) {
            assertThat(state(c)).as("취소로 돌려받음").isEqualTo("AVAILABLE");
            assertThat(orderRowsPointing(c)).as("주문 행은 계속 가리킨다").isPositive();
        }
        // 그 가운데 하나는 돌려받은 뒤 만료됐다
        tx.executeWithoutResult(s -> next(product, "EXPIRED", null));
        long loose = issued(m, policy(102, 1_000, null, 0, "Y"));
        Map<Long, Long> histBefore = new HashMap<>();
        for (long c : pointed) histBefore.put(c, hist(c));

        pending(m);
        run(LocalDateTime.of(2026, 12, 15, 12, 1));
        assertThat(status(m)).isEqualTo("WITHDRAWN");
        for (long c : pointed) {
            assertThat(exists(c)).as("주문 행이 가리키는 쿠폰 " + c).isTrue();
            assertThat(hist(c)).isEqualTo(histBefore.get(c));
            assertThat(orderRowsPointing(c)).isPositive();
        }
        assertThat(exists(loose)).as("아무 주문도 가리키지 않는 쿠폰").isFalse();
        assertThat(hist(loose)).isZero();
    }

    @Test
    @DisplayName("탈퇴를 철회한 회원의 쿠폰은 그대로 쓸 수 있다")
    void revokedWithdrawalKeepsCoupons() {
        long m = copyMember("최철회");
        long c = issued(m, policy(102, 5_000, null, 0, "Y"));
        pending(m);
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'ACTIVE', MEMBER_STATUS_CHANGED_AT = ?, WITHDRAWAL_TYPE_CD = NULL, WITHDRAWAL_REQUESTED_AT = NULL, WITHDRAWAL_SCHEDULED_AT = NULL WHERE MEMBER_ID = ?", NOW, m);
        run(LocalDateTime.of(2026, 12, 16, 12, 1));
        assertThat(status(m)).isEqualTo("ACTIVE");
        assertThat(state(c)).isEqualTo("AVAILABLE");
        assertThat(hist(c)).isEqualTo(1);
        clock.set(LocalDateTime.of(2026, 12, 16, 13, 0));
        long order = order(m, List.of(new OrderCreateRequest.Line(7L, 1, null)), c, null);
        assertThat(state(c)).isEqualTo("RESERVED");
        assertThat(orderRowsPointing(c)).isPositive();
        assertThat(order).isPositive();
    }

    // ---------------------------------------------------------------- 도우미

    /** 12-14 12:00에 확정될 유예 회원으로 */
    private void pending(long m) {
        jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', MEMBER_STATUS_CHANGED_AT = ?, WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = ?",
                LocalDateTime.of(2026, 12, 7, 12, 0), LocalDateTime.of(2026, 12, 7, 12, 0), LocalDateTime.of(2026, 12, 14, 12, 0), m);
    }

    private void run(LocalDateTime at) {
        clock.set(at);
        BatchRunRow r = withdrawals.confirmWithdrawals();
        assertThat(r.batchRunStatusCd).as(r.errorSummaryCn + " " + r.failedItemJson).isEqualTo("SUCCEEDED");
        assertThat(r.failedItemJson).isNull();
    }

    private String status(long m) { return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m); }
    private boolean exists(long c) { return jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", Integer.class, c) == 1; }
    private long hist(long c) { return jdbc.queryForObject("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ?", Long.class, c); }
    private Map<String, Object> row(long c) { return jdbc.queryForMap("SELECT * FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", c); }

    private long orderRowsPointing(long c) {
        return jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM ORD_ORDER_ITEM_DETAIL WHERE PRODUCT_MEMBER_COUPON_ID = ? OR CART_MEMBER_COUPON_ID = ?) + (SELECT COUNT(*) FROM ORD_ORDER WHERE DELIVERY_FEE_MEMBER_COUPON_ID = ?)",
                Long.class, c, c, c);
    }

    /** 발급된 쿠폰과 발급 이력 1행 */
    private long issued(long member, long policyId) {
        long id = coupon(member, policyId);
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET ROW_VER = 0 WHERE MEMBER_COUPON_ID = ?", id);
        jdbc.update("INSERT INTO PRM_MEMBER_COUPON_HIST (MEMBER_COUPON_ID, AFTER_MEMBER_COUPON_ROW_VER, COUPON_EVENT_TYPE_CD, AFTER_STATUS_CD, OCCURRED_AT, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 0, 'ISSUED', 'AVAILABLE', ?, 'SYSTEM', 'test')", id, NOW);
        return id;
    }

    /** 쓰지 않은 채 끝난 쿠폰: 만료 또는 정책 중지로 회수 */
    private long ended(long member, long policyId, String to) {
        long id = issued(member, policyId);
        tx.executeWithoutResult(s -> next(id, to, to.equals("REVOKED") ? "POLICY_STOPPED" : null));
        return id;
    }

    private void next(long id, String to, String reason) {
        jdbc.update("UPDATE PRM_MEMBER_COUPON SET COUPON_STATUS_CD = ?, REVOCATION_REASON_CD = ?, STATUS_CHANGED_AT = ?, ROW_VER = ROW_VER + 1 WHERE MEMBER_COUPON_ID = ? AND COUPON_STATUS_CD = 'AVAILABLE'", to, reason, NOW, id);
        jdbc.update("INSERT INTO PRM_MEMBER_COUPON_HIST (MEMBER_COUPON_ID, AFTER_MEMBER_COUPON_ROW_VER, COUPON_EVENT_TYPE_CD, COUPON_EVENT_REASON_CD, BEFORE_STATUS_CD, AFTER_STATUS_CD, OCCURRED_AT, CREATED_BY_TYPE_CD, CREATED_BY)"
                + " SELECT MEMBER_COUPON_ID, ROW_VER, ?, ?, 'AVAILABLE', ?, ?, 'SYSTEM', 'test' FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", to, reason, to, NOW, id);
    }

    /** 장바구니 쿠폰을 써서 산 뒤 받고 구매를 확정한다 (끝난 거래라 탈퇴 확정이 미뤄지지 않는다) */
    private void buyAndConfirm(long member, long cartCoupon) {
        long id = order(member, List.of(new OrderCreateRequest.Line(1L, 1, null)), cartCoupon, null);
        pay(member, id);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        long reqItem = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", Long.class, req);
        assertThat(asWorker(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = asWorker(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, 1)), "MEDIUM"));
        asWorker(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 11, 0));
        asWorker(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        String item = jdbc.queryForObject("SELECT ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", String.class, id);
        ActorContext.callAs(Actor.member(member), () -> { confirm.confirmByCustomer(member, no(id), item); return null; });
    }

    private long order(long member, List<OrderCreateRequest.Line> lines, Long cart, Long fee) {
        long amount = orders.quote(member, SalesChannel.APP, new QuoteRequest("CART", lines, null, cart, fee)).paymentAmt();
        return order(member, lines, cart, fee, amount);
    }

    private void pay(long member, long orderId) {
        long amount = jdbc.queryForObject("SELECT PAYMENT_AMT FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, orderId);
        String p = payments.start(member, no(orderId), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(member, p, new PaymentConfirmRequest("pk-" + key(), amount));
    }

    private long order(long member, List<OrderCreateRequest.Line> lines, Long cart, Long fee, long amount) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "호수 " + key().substring(0, 8), "DOOR", null, null, null, null);
        String no = orders.create(member, SalesChannel.APP, key(), "127.0.0.1",
                new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11", null, null, null, cart, fee)).orderNo();
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private <T> T asWorker(Callable<T> c) {
        return ActorContext.callAs(Actor.admin(21), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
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

    private String no(long orderId) { return jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId); }
}
