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
import com.shop.order.service.OrderCreateService.QuoteRequest;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.product.service.ProductQueryService;
import com.zaxxer.hikari.HikariDataSource;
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
 * 많은 고객이 함께 주문을 취소할 때 (STB-113, 14번 세션). 취소가 모두 되고, 그동안 다른 고객의 주문이 기다리지 않는지 본다. 자기만의 DB 컨테이너를 쓴다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ManyCancelsTest.Clocks.class})
class ManyCancelsTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final AtomicInteger SEQ = new AtomicInteger();
    static final int CANCELS = 25, ORDERS = 10;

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
    @Autowired FieldCipher ntfCipher;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired OrderCancelService cancel;

    @Test
    @DisplayName("결제한 주문 25건을 25명이 함께 취소하는 동안 다른 회원 10명이 주문해도, 취소도 주문도 모두 되고 5초 넘게 기다리는 요청이 없다")
    void cancelsDoNotBlockOrders() throws Exception {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1000, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID = 7 AND WAREHOUSE_ID = 1", NOW);
        long[] who = IntStream.range(0, CANCELS + ORDERS).mapToLong(i -> copyMember("취소")).toArray(), id = new long[CANCELS], ms = new long[CANCELS + ORDERS];
        for (int i = 0; i < CANCELS; i++) {
            id[i] = order(who[i]);
            pay(who[i], id[i]);
        }
        long retries = LockConflictRetry.retryCount(), started = System.nanoTime();
        List<String> r = together(CANCELS + ORDERS, CANCELS + ORDERS, n -> {
            if (n >= CANCELS) sleep(300);   // 취소가 먼저 들어온 뒤에 새 주문이 온다
            long t = System.nanoTime();
            try {
                if (n < CANCELS) cancelOrder(who[n], id[n]); else order(who[n]);
                return n;
            } finally {
                ms[n] = (System.nanoTime() - t) / 1_000_000;
            }
        });
        long total = (System.nanoTime() - started) / 1_000_000;
        List<String> cancels = r.subList(0, CANCELS), news = r.subList(CANCELS, CANCELS + ORDERS);
        long saved = one("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_STATUS_CD = 'ALL_CANCELED' AND MEMBER_ID BETWEEN ? AND ?", who[0], who[CANCELS - 1]);
        long refunds = one("SELECT COUNT(*) FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE o.MEMBER_ID BETWEEN ? AND ?", who[0], who[CANCELS - 1]);
        long refunded = one("SELECT COUNT(*) FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE r.REFUND_REQUEST_STATUS_CD = 'COMPLETED' AND o.MEMBER_ID BETWEEN ? AND ?", who[0], who[CANCELS - 1]);
        System.out.println("LOAD 취소 결과=" + tally(cancels) + " 가장 느린 취소=" + IntStream.range(0, CANCELS).mapToLong(i -> ms[i]).max().orElse(0) + "ms"
                + " / 그동안의 주문 결과=" + tally(news) + " 가장 느린 주문=" + IntStream.range(CANCELS, CANCELS + ORDERS).mapToLong(i -> ms[i]).max().orElse(0) + "ms"
                + " / 전체=" + total + "ms 취소가 저장된 주문=" + saved + " 환불 요청=" + refunds + " 환불 완료=" + refunded + " 다시시도=" + (LockConflictRetry.retryCount() - retries));
        assertThat(made(cancels)).as("취소 성공").isEqualTo(CANCELS);
        assertThat(made(news)).as("그동안의 새 주문").isEqualTo(ORDERS);
        assertThat(saved).isEqualTo(CANCELS);
        assertThat(refunds).isEqualTo(CANCELS);
        assertThat(java.util.Arrays.stream(ms).max().orElse(0)).as("가장 느린 요청(ms)").isLessThan(5_000);
    }

    static final int PAYS = 10, READS = 20;
    static final long PG_MS = 700;

    @Test
    @DisplayName("결제사가 느릴 때(0.7초) 25건을 저마다 두 번 눌러 취소하고, 그동안 결제 10건·주문 10건·상품 조회 20건이 온다. 모두 되고, 환불은 주문마다 한 번이며, 재고가 돌아오고, 연결이 남김없이 돌아온다")
    void slowPgDoubleCancels(@Autowired FakePgClient pg, @Autowired ProductQueryService products, @Autowired HikariDataSource pool) throws Exception {
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 1000, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID = 7 AND WAREHOUSE_ID = 1", NOW);
        String styleNo = jdbc.queryForObject("SELECT st.STYLE_NO FROM PRD_SKU s JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = s.STYLE_COLOR_ID JOIN PRD_STYLE st ON st.STYLE_ID = c.STYLE_ID WHERE s.SKU_ID = 7", String.class);
        long[] who = IntStream.range(0, CANCELS + PAYS + ORDERS).mapToLong(i -> copyMember("취소")).toArray(), id = new long[CANCELS + PAYS];
        for (int i = 0; i < CANCELS + PAYS; i++) id[i] = order(who[i]);
        String held = "SELECT SUM(ALLOCATED_QTY + RESERVED_QTY) FROM INV_STOCK WHERE SKU_ID = 7", normal = "SELECT SUM(NORMAL_QTY) FROM INV_STOCK WHERE SKU_ID = 7";
        String[] cno = new String[CANCELS];
        for (int i = 0; i < CANCELS; i++) {
            pay(who[i], id[i]);
            cno[i] = jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", String.class, id[i]) + "-C001";
            pg.prepareCancel(cno[i], c -> {
                sleep(PG_MS);
                return FakePgClient.doneCancel(c, java.time.OffsetDateTime.now());
            });
        }
        long heldBefore = one(held), normalBefore = one(normal);
        int total = CANCELS * 2 + PAYS + ORDERS + READS;
        long[] ms = new long[total];
        List<String> r = together(total, total, n -> {
            if (n >= CANCELS * 2) sleep(300);   // 취소가 먼저 들어온 뒤에
            long t = System.nanoTime();
            try {
                if (n < CANCELS * 2) cancelOrder(who[n / 2], id[n / 2]);
                else if (n < CANCELS * 2 + PAYS) pay(who[n - CANCELS], id[n - CANCELS]);
                else if (n < total - READS) order(who[n - CANCELS]);
                else products.detail(SalesChannel.APP, styleNo);
                return n;
            } finally {
                ms[n] = (System.nanoTime() - t) / 1_000_000;
            }
        });
        int[] cut = {0, CANCELS * 2, CANCELS * 2 + PAYS, total - READS, total};
        String[] name = {"취소(두 번씩)", "결제", "주문", "상품 조회"};
        for (int g = 0; g < name.length; g++)
            System.out.println("LOAD 느린 결제사 " + name[g] + "=" + tally(r.subList(cut[g], cut[g + 1])) + " 가장 느림=" + java.util.Arrays.stream(ms, cut[g], cut[g + 1]).max().orElse(0) + "ms");
        assertThat(made(r)).as("모두 됨 %s", tally(r)).isEqualTo(total);
        assertThat(java.util.Arrays.stream(ms).max().orElse(0)).as("가장 느린 요청(ms)").isLessThan(5_000);

        String range = " BETWEEN " + who[0] + " AND " + who[CANCELS - 1];
        assertThat(one("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDER_STATUS_CD = 'ALL_CANCELED' AND MEMBER_ID" + range)).isEqualTo(CANCELS);
        assertThat(jdbc.queryForList("SELECT o.ORDER_ID FROM ORD_ORDER o JOIN PAY_PAYMENT p ON p.ORDER_ID = o.ORDER_ID LEFT JOIN PAY_REFUND_REQUEST q ON q.ORDER_ID = o.ORDER_ID"
                + " WHERE o.MEMBER_ID" + range + " AND p.PAYMENT_STATUS_CD = 'APPROVED' GROUP BY o.ORDER_ID, p.APPROVED_AMT, p.PG_CANCELED_AMT"
                + " HAVING COUNT(q.REFUND_REQUEST_ID) <> 1 OR SUM(q.REFUND_REQUEST_STATUS_CD = 'COMPLETED') <> 1 OR p.PG_CANCELED_AMT <> p.APPROVED_AMT", Long.class)).as("환불이 빠지거나 두 번인 주문").isEmpty();
        for (String c : cno) assertThat(pg.cancelCalls(c)).as("결제사에 보낸 취소 " + c).isEqualTo(1);
        assertThat(one(held)).as("취소한 25벌이 풀리고 새 주문 10벌이 잡힘").isEqualTo(heldBefore - CANCELS + ORDERS);
        assertThat(one(normal)).isEqualTo(normalBefore);
        assertThat(pool.getHikariPoolMXBean().getActiveConnections()).as("돌아오지 않은 연결").isZero();
        assertThat(pool.getHikariPoolMXBean().getThreadsAwaitingConnection()).isZero();
        assertThat(pool.getMaximumPoolSize()).as("연결 수를 늘려서 통과한 것이 아님").isEqualTo(10);
        assertThat(pool.getConnectionTimeout()).isEqualTo(30_000);
    }

    private static Map<String, Integer> tally(List<String> r) {
        Map<String, Integer> n = new TreeMap<>();
        for (String x : r) n.merge(Character.isDigit(x.charAt(0)) ? "OK" : x, 1, Integer::sum);
        return n;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); }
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

    private static String key() {
        return UUID.randomUUID().toString();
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

    private long order(long member) {
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(7L, 1));
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "호수 " + key().substring(0, 8), "DOOR", null, null, null, null);
        long amount = orders.quote(member, SalesChannel.APP, new QuoteRequest("CART", lines, null)).paymentAmt();
        String no = orders.create(member, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        return one("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", no);
    }

    private String no(long orderId) { return jdbc.queryForObject("SELECT ORDER_NO FROM ORD_ORDER WHERE ORDER_ID = ?", String.class, orderId); }

    private void pay(long member, long orderId) {
        long amount = one("SELECT PAYMENT_AMT FROM ORD_ORDER WHERE ORDER_ID = ?", orderId);
        String p = payments.start(member, no(orderId), SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(member, p, new PaymentConfirmRequest("pk-" + key(), amount));
    }

    private void cancelOrder(long member, long orderId) {
        ActorContext.callAs(Actor.member(member), () -> { cancel.cancelByCustomer(member, no(orderId)); return null; });
    }
}
