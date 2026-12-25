package com.shop.resilience;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderCreateService.Quote;
import com.shop.order.service.OrderCreateService.QuoteRequest;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.promotion.service.CouponIssueService;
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
import org.testcontainers.mysql.MySQLContainer;

import java.sql.DriverManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2차 쿠폰과 할인에 많은 요청이 함께 들어올 때 (14번 세션, 14번_시작안내.md의 L1~L4·L7). 맞고 틀림의 기대값은 23번의 검증 문서를 따르고, 여기서는 많은 동시 요청과 교착 수를 본다.
 * 자기만의 DB 컨테이너를 써서 뒤처리를 하지 않는다. 응답 시간은 재지 않는다. 다시 시도가 교착을 가릴 수 있어 DB가 센 교착(1213) 수를 함께 찍는다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, Phase2ManyRequestsTest.Clocks.class})
class Phase2ManyRequestsTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final AtomicInteger SEQ = new AtomicInteger();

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
        @Bean @Primary MovableClock movableClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired FieldCipher ntfCipher;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired OrderCancelService cancel;
    @Autowired CouponIssueService issue;
    @Autowired MySQLContainer mysql;

    long deadlocks, retries;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.update("UPDATE PRD_STYLE_COLOR SET PREORDER_YN = 'N', PREORDER_SUSPENDED_AT = NULL, PREORDER_SUSPENSION_REASON_CD = NULL WHERE STYLE_COLOR_ID = 3");
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1000, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID IN (4, 7) AND WAREHOUSE_ID = 1", NOW);
        deadlocks = deadlocks();
        retries = LockConflictRetry.retryCount();
    }

    /** DB가 지금까지 센 교착. 앱의 다시 시도 수와 따로 본다 */
    private long deadlocks() throws Exception {
        try (var c = DriverManager.getConnection(mysql.getJdbcUrl(), "root", mysql.getPassword()); var s = c.createStatement();
             var r = s.executeQuery("SELECT COALESCE(SUM(SUM_ERROR_RAISED), 0) FROM performance_schema.events_errors_summary_global_by_error WHERE ERROR_NUMBER = 1213")) {
            r.next();
            return r.getLong(1);
        }
    }

    private void report(String what, List<String> r) throws Exception {
        Map<String, Integer> n = new TreeMap<>();
        for (String x : r) n.merge(Character.isDigit(x.charAt(0)) ? "OK" : x, 1, Integer::sum);
        System.out.println("LOAD " + what + " 결과=" + n + " 교착=" + (deadlocks() - deadlocks) + " 다시시도=" + (LockConflictRetry.retryCount() - retries));
    }

    /** n개를 threads개의 스레드로 함께. 돌려준 번호나 오류 코드 */
    private static List<String> together(int n, int threads, java.util.function.IntToLongFunction work) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<String>> f = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int at = i;
                f.add(ex.submit(() -> {
                    go.await();
                    try { return "" + work.applyAsLong(at); } catch (BusinessException e) { return e.code().name(); } catch (RuntimeException e) { return "ERROR:" + e.getClass().getSimpleName(); }
                }));
            }
            go.countDown();
            List<String> out = new ArrayList<>();
            for (Future<String> x : f) out.add(x.get(180, TimeUnit.SECONDS));
            return out;
        } finally {
            ex.shutdownNow();
        }
    }

    private static long made(List<String> r) { return r.stream().filter(x -> Character.isDigit(x.charAt(0))).count(); }

    private long one(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("L1 선착순: 회원 200명이 50장짜리 코드를 함께 넣으면 꼭 50장. 발급 누계 = 쿠폰 = 이력 = 실적 기록, 나머지는 소진 안내 (3회)")
    void l1FirstCome() throws Exception {
        long[] who = IntStream.range(0, 200).mapToLong(i -> copyMember("선착순")).toArray();
        for (int round = 0; round < 3; round++) {
            long p = policy(102, 5_000, null, 0, "Y");
            jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET MAX_ISSUE_QTY = 50, ISSUED_QTY = 0 WHERE DISCOUNT_POLICY_ID = ?", p);
            List<String> r = together(200, 200, i -> issue.enterCode(who[i], "T" + p, 0).memberCouponId());
            report("L1", r);
            assertThat(made(r)).isEqualTo(50);
            assertThat(r).filteredOn("COUPON_SOLD_OUT"::equals).hasSize(150);
            assertThat(one("SELECT ISSUED_QTY FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID = ?", p)).isEqualTo(50);
            assertThat(one("SELECT COUNT(DISTINCT MEMBER_ID) FROM PRM_MEMBER_COUPON WHERE DISCOUNT_POLICY_ID = ? AND COUPON_STATUS_CD = 'AVAILABLE'", p)).isEqualTo(50);
            assertThat(one("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE DISCOUNT_POLICY_ID = ?", p)).isEqualTo(50);
            assertThat(one("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST h JOIN PRM_MEMBER_COUPON c ON c.MEMBER_COUPON_ID = h.MEMBER_COUPON_ID WHERE c.DISCOUNT_POLICY_ID = ?", p)).isEqualTo(50);
            assertThat(one("SELECT COALESCE(SUM(METRIC_DELTA_VAL), 0) FROM PRM_DISCOUNT_POLICY_DAILY_STAT_CHANGE WHERE DISCOUNT_POLICY_ID = ? AND STAT_METRIC_CD = 'ISSUED_COUPON_CNT'", p)).isEqualTo(50);
        }
    }

    @Test
    @DisplayName("L2 연타: 한 회원이 같은 코드를 50번 함께 넣어도 1장이고, 나머지는 가진 쿠폰을 돌려받는다")
    void l2SameMember() throws Exception {
        long who = copyMember("연타"), p = policy(102, 5_000, null, 0, "Y");
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET MAX_ISSUE_QTY = 1000, ISSUED_QTY = 0 WHERE DISCOUNT_POLICY_ID = ?", p);
        List<String> r = together(50, 50, i -> issue.enterCode(who, "T" + p, 0).memberCouponId());
        report("L2", r);
        assertThat(made(r)).isPositive();
        assertThat(r.stream().distinct().filter(x -> !x.equals("COUPON_CODE_TOO_MANY_ATTEMPTS"))).as("받은 쿠폰은 하나뿐").hasSize(1);   // 코드 시도 제한에 먼저 걸리는 것은 틀린 것이 아니다. 수는 report가 적는다
        assertThat(one("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE DISCOUNT_POLICY_ID = ?", p)).isEqualTo(1);
        assertThat(one("SELECT ISSUED_QTY FROM PRM_DISCOUNT_POLICY_RULE WHERE DISCOUNT_POLICY_ID = ?", p)).isEqualTo(1);
    }

    @Test
    @DisplayName("L3 같은 쿠폰: 쿠폰 1장으로 주문 50건을 함께 하면 1건만 되고, 거절된 주문은 주문 행도 재고 확보도 남기지 않는다")
    void l3SameCoupon() throws Exception {
        long who = copyMember("한장"), p = policy(102, 5_000, null, 0, "Y"), c = coupon(who, p);
        List<OrderCreateRequest.Line> lines = List.of(line(7, 1, null));
        long amount = quote(who, lines, c, null).paymentAmt(), held = one("SELECT SUM(RESERVED_QTY + ALLOCATED_QTY) FROM INV_STOCK WHERE SKU_ID = 7");
        List<String> r = together(50, 50, i -> order(who, lines, c, null, amount));
        report("L3", r);
        assertThat(made(r)).isEqualTo(1);
        assertThat(r).filteredOn("COUPON_NOT_USABLE"::equals).hasSize(49);
        assertThat(one("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID = ?", who)).isEqualTo(1);
        assertThat(one("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ? AND COUPON_STATUS_CD = 'RESERVED'", c)).isEqualTo(1);
        assertThat(one("SELECT SUM(RESERVED_QTY + ALLOCATED_QTY) FROM INV_STOCK WHERE SKU_ID = 7")).isEqualTo(held + 1);
    }

    @Test
    @DisplayName("L4 첫 구매: 회원 20명이 저마다 주문 10건을 함께 해도 할인받은 주문은 회원마다 1건 (PM-195 A)")
    void l4FirstPurchase() throws Exception {
        long p = policy(104, 3_000, null, 0, "Y", 4);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET FIRST_PURCHASE_ONLY_YN = 'Y' WHERE DISCOUNT_POLICY_ID = ?", p);
        try {
            long[] who = IntStream.range(0, 20).mapToLong(i -> copyMember("첫구매")).toArray();
            List<OrderCreateRequest.Line> lines = List.of(line(7, 1, null));
            long amount = quote(who[0], lines, null, null).paymentAmt();
            assertThat(quote(who[0], lines, null, null).promotionDiscountAmt()).isEqualTo(3_000);
            List<String> r = together(200, 100, i -> order(who[i % 20], lines, null, null, amount));
            report("L4", r);
            assertThat(made(r)).isEqualTo(20);
            assertThat(r).filteredOn("ORDER_AMOUNT_CHANGED"::equals).hasSize(180);
            for (long m : who) assertThat(one("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID = ? AND PROMOTION_DISCOUNT_AMT = 3000", m)).isEqualTo(1);
        } finally {
            end(p);
        }
    }

    @Test
    @DisplayName("L7 예산: 100만 원 예산에 20,000원 할인 주문 100건이 함께 오면 50건만 할인. 절반을 함께 취소하고 끝으로 모두 취소하면 예약과 사용이 0이고, 원장 합계가 늘 누계와 같다")
    void l7Budget() throws Exception {
        long p = policy(104, 20_000, null, 0, "Y", 2);
        jdbc.update("UPDATE PRM_DISCOUNT_POLICY_RULE SET BUDGET_AMT = 1000000 WHERE DISCOUNT_POLICY_ID = ?", p);
        try {
            long[] who = IntStream.range(0, 100).mapToLong(i -> copyMember("예산")).toArray();
            List<OrderCreateRequest.Line> lines = List.of(line(4, 1, null));
            long amount = quote(who[0], lines, null, null).paymentAmt();
            List<String> r = together(100, 100, i -> order(who[i], lines, null, null, amount));
            report("L7 주문", r);
            assertThat(made(r)).isEqualTo(50);
            assertThat(r).filteredOn("ORDER_AMOUNT_CHANGED"::equals).hasSize(50);
            budget(p, 1_000_000, 0);
            int[] ok = IntStream.range(0, 100).filter(i -> Character.isDigit(r.get(i).charAt(0))).toArray();
            List<String> paid = together(50, 50, n -> { pay(who[ok[n]], Long.parseLong(r.get(ok[n]))); return n; });
            report("L7 결제", paid);
            assertThat(made(paid)).isEqualTo(50);
            budget(p, 0, 1_000_000);
            List<String> half = together(25, 5, n -> { cancelOrder(who[ok[n]], Long.parseLong(r.get(ok[n]))); return n; });
            report("L7 절반 취소", half);
            assertThat(made(half)).isEqualTo(25);
            budget(p, 0, 500_000);
            List<String> rest = together(25, 5, n -> { cancelOrder(who[ok[n + 25]], Long.parseLong(r.get(ok[n + 25]))); return n; });
            report("L7 모두 취소", rest);
            assertThat(made(rest)).isEqualTo(25);
            budget(p, 0, 0);
        } finally {
            end(p);
        }
    }

    @Test
    @DisplayName("L9 취소: 결제한 주문 25건을 25명이 함께 취소해도 모두 되고, 기다리다 끝나는 요청이 없다")
    void l9CancelTogether() throws Exception {
        long[] who = IntStream.range(0, 25).mapToLong(i -> copyMember("취소")).toArray(), id = new long[25];
        List<OrderCreateRequest.Line> lines = List.of(line(7, 1, null));
        for (int i = 0; i < 25; i++) {
            id[i] = order(who[i], lines, null, null, quote(who[i], lines, null, null).paymentAmt());
            pay(who[i], id[i]);
        }
        long t = System.nanoTime();
        List<String> r = together(25, 25, n -> { cancelOrder(who[n], id[n]); return n; });
        report("L9 " + (System.nanoTime() - t) / 1_000_000 + "ms", r);
        long done = one("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_STATUS_CD = 'ALL_CANCELED' AND MEMBER_ID BETWEEN ? AND ?", who[0], who[24]);
        System.out.println("LOAD L9 취소된 주문=" + done);
        assertThat(made(r)).isEqualTo(25);
        assertThat(done).isEqualTo(25);
    }

    /** 규칙의 누계 = 원장의 합 = 살아 있는 주문의 할인 합 */
    private void budget(long p, long reserved, long used) {
        assertThat(jdbc.queryForMap("SELECT CAST(r.BUDGET_RESERVED_AMT AS SIGNED) AS R, CAST(r.BUDGET_USED_AMT AS SIGNED) AS U, CAST((SELECT COALESCE(SUM(RESERVED_DELTA_AMT), 0) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER l WHERE l.DISCOUNT_POLICY_ID = r.DISCOUNT_POLICY_ID) AS SIGNED) AS LR,"
                + " CAST((SELECT COALESCE(SUM(USED_DELTA_AMT), 0) FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER l WHERE l.DISCOUNT_POLICY_ID = r.DISCOUNT_POLICY_ID) AS SIGNED) AS LU FROM PRM_DISCOUNT_POLICY_RULE r WHERE r.DISCOUNT_POLICY_ID = ?", p))
                .isEqualTo(Map.of("R", reserved, "U", used, "LR", reserved, "LU", used));
        assertThat(one("SELECT COALESCE(SUM(PROMOTION_DISCOUNT_AMT), 0) FROM ORD_ORDER WHERE ORDER_STATUS_CD <> 'ALL_CANCELED' AND ORDER_ID IN (SELECT ORDER_ID FROM PRM_DISCOUNT_POLICY_BUDGET_LEDGER WHERE DISCOUNT_POLICY_ID = ?)", p)).isEqualTo(reserved + used);
    }

    /** 다음 시험의 주문에 이 할인이 붙지 않게 끝낸다 */
    private void end(long p) { jdbc.update("UPDATE PRM_DISCOUNT_POLICY SET POLICY_END_AT = ? WHERE DISCOUNT_POLICY_ID = ?", NOW.minusHours(1), p); }

    // ---------------------------------------------------------------- 도우미 (OrderDiscountFlowTest와 같은 방식)

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private static long l(Object o) {
        return ((Number) o).longValue();
    }

    private long copyMember(String name) {
        long id = copyRow("MBR_MEMBER", "MEMBER_ID", 3, Map.of("MEMBER_NO", "M9" + (100000000 + SEQ.incrementAndGet()), "MEMBER_NM", name,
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
        o.put("DISCOUNT_POLICY_NO", "PRM2699" + String.format("%04d", SEQ.incrementAndGet()));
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

    private void cancelOrder(long member, long orderId) {
        ActorContext.callAs(Actor.member(member), () -> { cancel.cancelByCustomer(member, no(orderId)); return null; });
    }
}
