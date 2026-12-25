package com.shop.member.merge;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.member.RowCopy;
import com.shop.member.merge.AccountMergeService.Request;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderShipmentSupport;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.promotion.service.CouponOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 계정 병합의 독립 판정 (13번, 2026-12-25). 고친 사람의 시험은 쿠폰 되돌리기를 직접 불렀다. 여기서는 주문, 결제, 취소, 탈퇴 확정의 실제 서비스를 병합과 겹친다.
 * 끝나면 DB를 버린다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MergeConcurrencyJudgeTest.Clocks.class})
@DirtiesContext
class MergeConcurrencyJudgeTest {

    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final long ASKER = 7, APPROVER = 1, SKU = 7;
    static final int ROUNDS = 20;
    static final AtomicLong SEQ = new AtomicLong(System.nanoTime() % 1_000_000 * 1000);
    static final byte[] PAPER = "%PDF-1.4 fake paper for tests".getBytes(StandardCharsets.UTF_8);

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean
        @Primary
        Clock judgeClock() { return Clock.fixed(NOW.atZone(KST).toInstant(), KST); }
    }

    @TempDir static Path papers;

    @DynamicPropertySource
    static void evidenceRoot(DynamicPropertyRegistry r) { r.add("shop.member.merge.evidence-root", papers::toString); }

    @Autowired JdbcTemplate jdbc;
    @Autowired AccountMergeService merges;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired OrderCancelService cancels;
    @Autowired CouponOrderService coupons;
    @Autowired MemberLockSupport locks;
    @Autowired MemberWithdrawalBatchService withdrawals;
    @Autowired OrderShipmentSupport shipments;
    @Autowired TransactionTemplate tx;
    @Autowired com.shop.common.crypto.FieldCipher cipher;

    long s, t, policy;

    @BeforeEach
    void ready() {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 500, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID = ? AND WAREHOUSE_ID = 1", NOW, SKU);
        policy = policy();
        members();
    }

    // ---------------------------------------------------------------- 준비

    private void members() {
        s = member();
        t = member();
    }

    private long member() {
        long id = RowCopy.copy(jdbc, SEQ, "MBR_MEMBER", "MEMBER_ID = 1", Map.of());
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("MEMBER_ID", id);
        d.put("DEFAULT_DELIVERY_ADDRESS_ID", null);
        d.put("NICKNAME_NM", null);
        d.put("EMAIL_ENC", cipher.encrypt("judge" + id + "@example.com"));   // 탈퇴 확정이 읽어 따로 보관한다
        d.put("MOBILE_PHONE_NUMBER_ENC", cipher.encrypt("01077770000"));
        RowCopy.copy(jdbc, SEQ, "MBR_MEMBER_DETAIL", "MEMBER_ID = 1", d);
        jdbc.update("INSERT INTO MBR_MEMBER_ELIGIBILITY (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        jdbc.update("INSERT INTO MBR_MEMBER_SETTING (MEMBER_ID, CREATED_BY_TYPE_CD, CREATED_BY) VALUES (?, 'SYSTEM', 'test')", id);
        return id;
    }

    private long insert(String table, String keyCol, Object from, Map<String, Object> over) {
        Map<String, Object> row = new LinkedHashMap<>(jdbc.queryForMap("SELECT * FROM " + table + " WHERE " + keyCol + " = ? LIMIT 1", from));
        jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND (GENERATION_EXPRESSION <> '' OR EXTRA LIKE '%auto_increment%')",
                String.class, table).forEach(row::remove);
        row.putAll(over);
        jdbc.update("INSERT INTO " + table + " (" + String.join(", ", row.keySet()) + ") VALUES (" + String.join(", ", Collections.nCopies(row.size(), "?")) + ")", row.values().toArray());
        return jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    /** 장바구니 쿠폰 5,000원. 1인 한도 없음 */
    private long policy() {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("DISCOUNT_POLICY_NO", "PRM2698" + String.format("%04d", SEQ.incrementAndGet() % 10000));
        o.put("BENEFIT_METHOD_CD", "FIXED_AMOUNT");
        o.put("DISCOUNT_AMT", 5000);
        o.put("DISCOUNT_RT", null);
        o.put("MIN_PURCHASE_AMT", 0);
        o.put("GRADE_DISCOUNT_STACKABLE_YN", "Y");
        o.put("POLICY_START_AT", NOW.minusDays(1));
        o.put("POLICY_END_AT", NOW.plusDays(20));
        return tx.execute(x -> {
            long id = insert("PRM_DISCOUNT_POLICY", "DISCOUNT_POLICY_ID", 102L, o);
            Map<String, Object> rule = new LinkedHashMap<>(Map.of("DISCOUNT_POLICY_ID", id, "PUBLIC_COUPON_CD", "J" + id));
            for (String c : List.of("BUDGET_AMT", "BUDGET_EXHAUSTION_BASE_AMT", "BUDGET_EXHAUSTED_AT", "BUDGET_STATUS_CHANGED_AT", "BUDGET_ARCHIVED_LEDGER_ID", "BUDGET_ARCHIVED_AT")) rule.put(c, null);
            for (String c : List.of("BUDGET_RESERVED_AMT", "BUDGET_USED_AMT", "BUDGET_ARCHIVED_USED_AMT")) rule.put(c, 0);
            insert("PRM_DISCOUNT_POLICY_RULE", "DISCOUNT_POLICY_ID", 102L, rule);
            return id;
        });
    }

    private long coupon(long member) {
        return tx.execute(x -> insert("PRM_MEMBER_COUPON", "MEMBER_COUPON_ID", 8802L, Map.of("DISCOUNT_POLICY_ID", policy, "MEMBER_ID", member,
                "ISSUE_KEY_VAL", "J:" + UUID.randomUUID(), "USAGE_START_AT", NOW.minusDays(1), "EXPIRES_AT", NOW.plusDays(15))));
    }

    private long order(long member, Long coupon) {
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(SKU, 1, null));
        long amount = orders.quote(member, SalesChannel.APP, new OrderCreateService.QuoteRequest("CART", lines, null, coupon, null)).paymentAmt();
        String detail = "호수 " + UUID.randomUUID().toString().substring(0, 8);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, detail, "DOOR", null, null, null, null);
        String no = orders.create(member, SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1",
                new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11", null, null, null, coupon, null)).orderNo();
        return jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
    }

    private String no(long orderId) { return jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId); }

    private long paidOrder(long member, Long coupon) {
        long o = order(member, coupon);
        long amount = jdbc.queryForObject("SELECT PAYMENT_AMT FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o);
        String p = payments.start(member, no(o), SalesChannel.APP, UUID.randomUUID().toString(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(member, p, new PaymentConfirmRequest("pk-" + UUID.randomUUID(), amount));
        return o;
    }

    private long ask() {
        return merges.request(new Request(s, t, "judge-" + SEQ.incrementAndGet(), "CUSTOMER_SERVICE_DOCUMENT", NOW.minusMinutes(5), NOW.minusMinutes(5), "DUPLICATE_SIGNUP", "같은 사람의 두 계정", "BASIC_CERTIFICATE", PAPER, true), ASKER);
    }

    private String opened(long id) { return jdbc.queryForObject("SELECT LOWER(HEX(EVIDENCE_FILE_HASH)) FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id); }
    private String approve(long id) { return merges.approve(id, APPROVER, merges.preview(id).fingerprint(), opened(id)).mergeStatusCd; }
    private String state(long id) { return jdbc.queryForObject("SELECT MERGE_STATUS_CD FROM MBR_ACCOUNT_MERGE_HIST WHERE ACCOUNT_MERGE_HIST_ID = ?", String.class, id); }
    private String status(long m) { return jdbc.queryForObject("SELECT MEMBER_STATUS_CD FROM MBR_MEMBER WHERE MEMBER_ID = ?", String.class, m); }
    private int count(String sql, Object... a) { return jdbc.queryForObject(sql, Integer.class, a); }
    private String couponOf(long c) { return jdbc.queryForObject("SELECT CONCAT(MEMBER_ID, ':', COUPON_STATUS_CD) FROM PRM_MEMBER_COUPON WHERE MEMBER_COUPON_ID = ?", String.class, c); }

    /** 업무가 거절한 것(409 등)은 그 코드로, 잠금 충돌이나 그 밖의 오류는 "오류:"로 */
    private static String outcome(Callable<?> c) {
        try {
            return String.valueOf(c.call());
        } catch (BusinessException e) {
            return "거절:" + e.code();
        } catch (Throwable e) {
            Throwable r = e;
            while (r.getCause() != null) r = r.getCause();
            return "오류:" + e.getClass().getSimpleName() + ":" + r.getMessage();
        }
    }

    /** 두 일을 같은 때에 시작한다 @param lateMs 둘째를 늦게 시작할 밀리초. 음수면 첫째를 늦춘다 */
    private static List<String> together(Callable<?> a, Callable<?> b, int lateMs) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> x = pool.submit(() -> { go.await(); Thread.sleep(Math.max(0, -lateMs)); return outcome(a); });
            Future<String> y = pool.submit(() -> { go.await(); Thread.sleep(Math.max(0, lateMs)); return outcome(b); });
            go.countDown();
            return List.of(x.get(60, TimeUnit.SECONDS), y.get(60, TimeUnit.SECONDS));
        }
    }

    private Object cancel(long member, String orderNo) {
        ActorContext.callAs(Actor.member(member), () -> { cancels.cancelByCustomer(member, orderNo); return null; });
        return "취소됨";
    }

    // ---------------------------------------------------------------- 시험

    @Test
    @DisplayName("병합과 실제 고객 취소를 겹쳐도: 어느 쪽도 잠금 오류로 끝나지 않고, 취소는 되며, 다시 승인하면 합쳐진다. 되살아난 쿠폰은 남는 회원의 1장이고 환불 요청은 1건이다")
    void cancelVersusMerge() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < ROUNDS; i++) {
            if (i > 0) members();
            long c = coupon(s), o = paidOrder(s, c), id = ask();
            String no = no(o), fp = merges.preview(id).fingerprint(), hash = opened(id);
            long from = s;
            List<String> r = together(() -> merges.approve(id, APPROVER, fp, hash).mergeStatusCd, () -> cancel(from, no), 10 - i * 8);
            seen.add(r + " " + state(id));
            assertThat(r).as("%d번째 %s", i, seen).noneMatch(x -> x.startsWith("오류:"));
            if (r.get(1).startsWith("거절:")) cancel(t, no);   // 병합이 먼저 끝나 남는 회원의 주문이 됨
            assertThat(state(id)).as("진행 중인 환불 때문이면 신청 상태로 남는다").isIn("REQUESTED", "COMPLETED");
            for (int k = 0; k < 40 && !state(id).equals("COMPLETED"); k++) {
                String again = outcome(() -> approve(id));
                if (!again.equals("COMPLETED")) Thread.sleep(250);
            }
            assertThat(state(id)).as("%s", seen).isEqualTo("COMPLETED");
            assertThat(couponOf(c)).as("%s", seen).isEqualTo(t + ":AVAILABLE");
            assertThat(count("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND COUPON_EVENT_TYPE_CD = 'RESTORED'", c)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND COUPON_EVENT_TYPE_CD = 'MEMBER_MERGED'", c)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", o)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_ID = ? AND MEMBER_ID = ?", o, t)).isEqualTo(1);
        }
        System.out.println("판정 취소: " + seen);
        assertThat(seen).as("병합이 먼저인 차례").anyMatch(x -> x.startsWith("[COMPLETED")).as("취소가 먼저인 차례").anyMatch(x -> x.startsWith("[거절"));
    }

    @Test
    @DisplayName("병합과 실제 새 주문을 겹쳐도: 합쳐진 회원에게 주문이나 쓸 수 있는 쿠폰이 남지 않고, 잠금 오류로 끝나지 않는다 (없어지는 회원과 남는 회원 모두)")
    void newOrderVersusMerge() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < ROUNDS * 2; i++) {
            if (i > 0) members();
            long buyer = i % 2 == 0 ? s : t;
            long c = coupon(buyer), id = ask();
            paidOrder(s, null);
            String fp = merges.preview(id).fingerprint(), hash = opened(id);
            List<String> r = together(() -> merges.approve(id, APPROVER, fp, hash).mergeStatusCd, () -> "주문:" + order(buyer, c), 10 - i / 2 * 8);
            seen.add((i % 2 == 0 ? "없어지는 " : "남는 ") + r + " " + state(id));
            assertThat(r).as("%d번째 %s", i, seen).noneMatch(x -> x.startsWith("오류:"));
            assertThat(state(id)).isIn("REQUESTED", "COMPLETED");
            if (state(id).equals("COMPLETED")) {
                assertThat(status(s)).isEqualTo("MERGED");
                assertThat(count("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID = ?", s)).as("%s", seen).isZero();
                assertThat(count("SELECT COUNT(*) FROM PRM_MEMBER_COUPON WHERE MEMBER_ID = ? AND COUPON_STATUS_CD IN ('AVAILABLE', 'RESERVED')", s)).as("%s", seen).isZero();
            } else {
                assertThat(status(s)).isEqualTo("ACTIVE");
                assertThat(r.get(1)).as("주문이 먼저 들어가 병합이 물러난 것이다").startsWith("주문:");
            }
        }
        System.out.println("판정 새 주문: " + seen);
        for (String who : List.of("없어지는 ", "남는 ")) assertThat(seen).as("주문이 먼저인 차례").anyMatch(x -> x.startsWith(who + "[거절")).as("병합이 먼저인 차례").anyMatch(x -> x.startsWith(who + "[COMPLETED"));
    }

    @Test
    @DisplayName("남는 회원의 탈퇴 확정과 쿠폰 되살리기를 겹쳐도: 잠금 오류가 없고, 확정이 먼저면 옮기지 않으며 쿠폰은 한 번만 되살아난다")
    void withdrawalVersusRestore() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < ROUNDS; i++) {
            if (i > 0) members();
            long c = coupon(s), o = paidOrder(s, c), id = ask();
            assertThat(approve(id)).isEqualTo("COMPLETED");
            // 구매 확정까지 끝난 주문이라야 탈퇴가 확정된다. 그 뒤의 반품이 쿠폰을 되살리는 경우다
            jdbc.update("UPDATE MBR_MEMBER SET MEMBER_STATUS_CD = 'WITHDRAWAL_PENDING', WITHDRAWAL_TYPE_CD = 'SELF', WITHDRAWAL_REQUESTED_AT = ?, WITHDRAWAL_SCHEDULED_AT = ? WHERE MEMBER_ID = ?", NOW.minusDays(8), NOW.minusDays(1), t);
            finishItems(o);
            jdbc.update("UPDATE SYS_BATCH_RUN r JOIN SYS_BATCH_JOB j ON j.BATCH_JOB_ID = r.BATCH_JOB_ID SET r.BASE_DT = DATE_SUB(r.BASE_DT, INTERVAL ? DAY) WHERE j.JOB_CD = 'MBR_WITHDRAWAL_BATCH'", i + 1);   // 같은 날 두 번째 실행은 건너뛰므로
            List<String> r = together(() -> withdrawals.confirmWithdrawals() == null ? "실행" : "실행", () -> tx.execute(x -> {
                shipments.lockOrder(o);
                locks.lockShared(t);
                return coupons.restore(o, List.of(c), "ORDER_RETURNED", NOW);
            }), i * 10 - 60);
            seen.add(r + " " + status(t) + " " + couponOf(c));
            assertThat(r).as("%d번째 %s", i, seen).noneMatch(x -> x.startsWith("오류:"));
            assertThat(r.get(1)).isEqualTo("1");
            assertThat(couponOf(c)).isIn(t + ":AVAILABLE", s + ":AVAILABLE");
            assertThat(count("SELECT COUNT(*) FROM PRM_MEMBER_COUPON_HIST WHERE MEMBER_COUPON_ID = ? AND COUPON_EVENT_TYPE_CD = 'RESTORED'", c)).isEqualTo(1);
        }
        System.out.println("판정 탈퇴: " + seen);
        assertThat(seen).as("한 번도 확정되지 않았으면 이 시험은 아무것도 보지 않은 것이다").anyMatch(x -> x.contains("WITHDRAWN"));
    }

    /** 배송과 구매 확정을 거친 것처럼 상품의 상태를 바꾼다. 값 규칙을 지키려고 시험 자료의 확정된 상품에서 때를 본뜬다 */
    private void finishItems(long orderId) {
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID SET d.ORDER_ITEM_STATUS_CD = 'PURCHASE_CONFIRMED', d.FIRST_SHIPPED_AT = ?, d.DELIVERED_AT = ?,"
                + " d.PURCHASE_CONFIRMED_AT = ?, d.PURCHASE_CONFIRMATION_METHOD_CD = 'CUSTOMER' WHERE i.ORDER_ID = ?", NOW, NOW, NOW, orderId);
    }

    @Test
    @DisplayName("두 계정의 주문을 함께 실은 출고가 주문을 번호 순으로 잠그는 동안 병합이 들어와도 출고 쪽이 교착으로 되돌려지지 않는다")
    void combinedShipmentVersusMerge() throws Exception {
        long low = paidOrder(t, null), high = paidOrder(s, null), id = ask();   // 번호는 남는 회원의 주문이 앞이고, 회원 번호는 없어지는 회원이 앞이다
        String fp = merges.preview(id).fingerprint(), hash = opened(id);
        CountDownLatch first = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<String> shipping = pool.submit(() -> outcome(() -> tx.execute(x -> {
                shipments.lockOrder(low);
                first.countDown();
                sleep(1500);   // 그사이 병합이 주문을 잠그기 시작한다
                shipments.lockOrder(high);
                return "잠금";
            })));
            assertThat(first.await(20, TimeUnit.SECONDS)).isTrue();
            Future<String> merging = pool.submit(() -> outcome(() -> merges.approve(id, APPROVER, fp, hash).mergeStatusCd));
            String a = shipping.get(60, TimeUnit.SECONDS), b = merging.get(60, TimeUnit.SECONDS);
            System.out.println("판정 합포장: 출고 " + a + " / 병합 " + b);
            assertThat(a).as("병합: %s", b).isEqualTo("잠금");
            assertThat(b).isEqualTo("COMPLETED");
        }
    }

    @Test
    @DisplayName("STB-152 독립 확인: 두 계정의 주문 6건이 번호로 뒤섞여 있고 회원 번호의 앞뒤가 바뀌어도, 번호 순으로 잠그는 출고와 병합이 10번 모두 교착 없이 끝난다")
    void combinedShipmentManyOrders() throws Exception {
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            if (i > 0) members();
            if (i % 2 == 1) {   // 없어지는 회원의 번호가 뒤인 경우
                long x = s;
                s = t;
                t = x;
            }
            List<Long> all = new ArrayList<>();
            for (int k = 0; k < 6; k++) all.add(paidOrder((k + i / 2) % 2 == 0 ? t : s, null));
            long id = ask();
            String fp = merges.preview(id).fingerprint(), hash = opened(id);
            int stop = i % 5;   // 몇 번째까지 잠그고 병합을 기다릴지
            CountDownLatch some = new CountDownLatch(1);
            try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
                Future<String> shipping = pool.submit(() -> outcome(() -> tx.execute(x -> {
                    for (int k = 0; k < all.size(); k++) {
                        shipments.lockOrder(all.get(k));
                        if (k == stop) {
                            some.countDown();
                            sleep(700);
                        }
                    }
                    return "잠금";
                })));
                assertThat(some.await(20, TimeUnit.SECONDS)).isTrue();
                Future<String> merging = pool.submit(() -> outcome(() -> merges.approve(id, APPROVER, fp, hash).mergeStatusCd));
                seen.add(shipping.get(60, TimeUnit.SECONDS) + "/" + merging.get(60, TimeUnit.SECONDS));
            }
            assertThat(count("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID = ?", s)).as("%s", seen).isZero();
            assertThat(count("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID = ?", t)).as("%s", seen).isEqualTo(6);
        }
        System.out.println("판정 합포장 여러 건: " + seen);
        assertThat(seen).allMatch(x -> x.equals("잠금/COMPLETED"));
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
