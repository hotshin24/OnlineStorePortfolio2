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
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.payment.service.RefundProcessor;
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
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * STB-113의 독립 확인 (14번 세션). 고친 세션의 시험과 따로 만들었고, 고치기 전과 뒤에 똑같이 돌린다. 값을 모두 찍은 다음에 판정한다.
 * 보는 것: 함께 온 취소의 성공과 시간, 그동안의 주문·결제·상품 조회, 연결을 기다린 요청 수, 중복 취소, 재고 복원, 환불 누락, 끝난 뒤 쓰는 연결 수.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, CancelStormCheckTest.Clocks.class})
class CancelStormCheckTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final AtomicInteger SEQ = new AtomicInteger();
    static final int CANCELS = 25, ORDERS = 10, PAYS = 10, LOOKS = 40;
    /** 통과 기준: 결제사가 빠르면 어떤 요청도 5초를 넘지 않는다 (재기 전에 정함) */
    static final long LIMIT_MS = 5_000;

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
    @Autowired RefundProcessor refunds;
    @Autowired ProductQueryService products;
    @Autowired FakePgClient pg;
    @Autowired javax.sql.DataSource ds;

    private record Out(String kind, String result, long ms) {}

    @Test
    @DisplayName("결제사가 빠를 때: 취소 25건과 함께 온 주문 10건, 결제 10건, 상품 조회 40건이 모두 되고 5초를 넘지 않는다")
    void fastPg() throws Exception { storm("빠른 결제사", 0); }

    @Test
    @DisplayName("결제사가 취소마다 3초 걸릴 때: 취소는 늦어도 주문·결제·상품 조회는 모두 되고 5초를 넘지 않는다")
    void slowPg() throws Exception { storm("느린 결제사 3초", 3_000); }

    private void storm(String name, long pgMs) throws Exception {
        long held = held();
        stock();
        long[] who = members(CANCELS + ORDERS + PAYS), id = new long[CANCELS], due = new long[PAYS];
        for (int i = 0; i < CANCELS; i++) {
            id[i] = order(who[i]);
            pay(who[i], id[i]);
            if (pgMs > 0) pg.prepareCancel(paymentNo(id[i]) + "-C001", r -> { sleep(pgMs); return FakePgClient.doneCancel(r, java.time.OffsetDateTime.now(java.time.ZoneId.of("Asia/Seoul"))); });
        }
        for (int i = 0; i < PAYS; i++) due[i] = order(who[CANCELS + ORDERS + i]);
        List<Callable<Out>> work = new ArrayList<>();
        for (int i = 0; i < CANCELS; i++) { int n = i; work.add(() -> timed("취소", 0, () -> cancelOrder(who[n], id[n]))); }
        for (int i = 0; i < ORDERS; i++) { int n = i; work.add(() -> timed("주문", 200, () -> order(who[CANCELS + n]))); }
        for (int i = 0; i < PAYS; i++) { int n = i; work.add(() -> timed("결제", 200, () -> pay(who[CANCELS + ORDERS + n], due[n]))); }
        for (int i = 0; i < LOOKS; i++) { int n = i; work.add(() -> timed("조회", 200 + n * 25L, () -> products.list(SalesChannel.APP, null, null, ProductQueryService.Sort.NEW, null, 20))); }
        List<Out> out = go(name, work);
        int[] left = settle(name, who[0], who[CANCELS - 1]);
        long live = one("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID BETWEEN ? AND ? AND ORDER_STATUS_CD <> 'ALL_CANCELED'", who[0], who[who.length - 1]);
        System.out.println("STORM " + name + " 재고: 살아 있는 주문=" + live + " 잡힌 수량 증가=" + (held() - held));
        assertThat(held() - held).as("재고 복원: 잡힌 수량 = 살아 있는 주문").isEqualTo(live);
        assertThat(left).as("환불 누락, 두 번 보낸 취소, 금액 차이").containsOnly(0);
        assertThat(active()).as("끝난 뒤 쓰는 연결").isZero();
        assertThat(out).as("모두 성공").allMatch(o -> o.result().equals("OK"));
        assertThat(out).filteredOn(o -> pgMs == 0 || !o.kind().equals("취소")).allMatch(o -> o.ms() < LIMIT_MS);
    }

    @Test
    @DisplayName("같은 주문을 다섯 번씩 함께 취소: 주문 10건이 한 번씩만 취소되고 환불 요청과 결제사 취소도 한 번씩이며 재고가 한 번만 돌아온다")
    void sameOrderFiveTimes() throws Exception {
        long held = held();
        stock();
        long[] who = members(10), id = new long[10];
        for (int i = 0; i < 10; i++) { id[i] = order(who[i]); pay(who[i], id[i]); }
        assertThat(held()).isEqualTo(held + 10);
        List<Callable<Out>> work = new ArrayList<>();
        for (int i = 0; i < 50; i++) { int n = i % 10; work.add(() -> timed("취소", 0, () -> cancelOrder(who[n], id[n]))); }
        List<Out> out = go("같은 주문 다섯 번", work);
        int[] left = settle("같은 주문 다섯 번", who[0], who[9]);
        long canceled = one("SELECT COUNT(*) FROM ORD_ORDER WHERE MEMBER_ID BETWEEN ? AND ? AND ORDER_STATUS_CD = 'ALL_CANCELED'", who[0], who[9]);
        System.out.println("STORM 같은 주문 다섯 번 취소된 주문=" + canceled + " 잡힌 수량 증가=" + (held() - held));
        assertThat(canceled).isEqualTo(10);
        assertThat(held()).as("재고는 한 번만 돌아옴").isEqualTo(held);
        assertThat(left).containsOnly(0);
        assertThat(active()).isZero();
        assertThat(out).allMatch(o -> o.result().equals("OK") && o.ms() < LIMIT_MS);
    }

    // ---------------------------------------------------------------- 도우미

    private Out timed(String kind, long wait, Runnable r) {
        sleep(wait);
        long t = System.nanoTime();
        String result = "OK";
        try { r.run(); } catch (BusinessException e) { result = e.code().name(); } catch (RuntimeException e) { result = e.getClass().getSimpleName(); }
        return new Out(kind, result, (System.nanoTime() - t) / 1_000_000);
    }

    /** 모두 함께 시작하고, 도는 동안 연결을 기다린 요청 수와 쓴 연결 수의 최댓값을 20ms마다 본다 */
    private List<Out> go(String name, List<Callable<Out>> work) throws Exception {
        AtomicInteger waiting = new AtomicInteger(), using = new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean end = new java.util.concurrent.atomic.AtomicBoolean();
        Thread eye = Thread.ofPlatform().daemon().start(() -> {
            while (!end.get()) {
                waiting.accumulateAndGet(pool().getThreadsAwaitingConnection(), Math::max);
                using.accumulateAndGet(pool().getActiveConnections(), Math::max);
                sleep(20);
            }
        });
        ExecutorService ex = Executors.newFixedThreadPool(work.size());
        CountDownLatch go = new CountDownLatch(1);
        long t = System.nanoTime();
        List<Out> out = new ArrayList<>();
        try {
            List<Future<Out>> f = work.stream().map(w -> ex.submit(() -> { go.await(); return w.call(); })).toList();
            go.countDown();
            for (Future<Out> x : f) out.add(x.get(180, TimeUnit.SECONDS));
        } finally {
            end.set(true);
            ex.shutdownNow();
        }
        eye.join(1_000);
        for (String k : out.stream().map(Out::kind).distinct().toList()) {
            List<Out> of = out.stream().filter(o -> o.kind().equals(k)).toList();
            long[] ms = of.stream().mapToLong(Out::ms).sorted().toArray();
            Map<String, Integer> n = new TreeMap<>();
            of.forEach(o -> n.merge(o.result(), 1, Integer::sum));
            System.out.println("STORM " + name + " " + k + " 결과=" + n + " 가운데=" + ms[ms.length / 2] + "ms 가장 느림=" + ms[ms.length - 1] + "ms");
        }
        System.out.println("STORM " + name + " 전체=" + (System.nanoTime() - t) / 1_000_000 + "ms 연결 대기 최대=" + waiting.get() + " 쓴 연결 최대=" + using.get() + "/" + pool().getTotalConnections());
        return out;
    }

    /** 배치가 남은 환불을 마친 뒤: [환불 요청이 없거나 끝나지 않은 취소 주문, 결제사에 두 번 이상 보낸 취소, 환불액이 낸 금액과 다른 주문] */
    private int[] settle(String name, long from, long to) {
        String of = " FROM ORD_ORDER o JOIN PAY_PAYMENT p ON p.ORDER_ID = o.ORDER_ID AND p.PAYMENT_STATUS_CD = 'APPROVED' WHERE o.MEMBER_ID BETWEEN " + from + " AND " + to + " AND o.ORDER_STATUS_CD = 'ALL_CANCELED'";
        String done = "SELECT COUNT(*)" + of + " AND (SELECT COUNT(*) FROM PAY_REFUND_REQUEST r WHERE r.ORDER_ID = o.ORDER_ID AND r.REFUND_REQUEST_STATUS_CD = 'COMPLETED') = 1";
        long canceled = one("SELECT COUNT(*)" + of), now = one(done);
        refunds.processDueRefunds();
        refunds.inquireAndRetryCancels();
        long after = one(done);
        int twice = (int) jdbc.queryForList("SELECT p.PAYMENT_NO" + of, String.class).stream().filter(x -> pg.cancelCalls(x + "-C001") != 1 || pg.cancelCalls(x + "-C002") != 0).count();
        int amount = (int) one("SELECT COUNT(*)" + of + " AND p.APPROVED_AMT <> (SELECT COALESCE(SUM(c.REFUND_AMT), 0) FROM PAY_PAYMENT_REFUND c WHERE c.PAYMENT_ID = p.PAYMENT_ID AND c.PAYMENT_REFUND_PROCESS_STATUS_CD = 'COMPLETED')");
        System.out.println("STORM " + name + " 취소된 주문=" + canceled + " 바로 환불 끝=" + now + " 배치 뒤 환불 끝=" + after + " 결제사 취소가 한 번이 아닌 것=" + twice + " 금액이 다른 것=" + amount + " 쓰는 연결=" + active() + " 다시시도 누적=" + LockConflictRetry.retryCount());
        return new int[] {(int) (canceled - after), twice, amount};
    }

    private com.zaxxer.hikari.HikariPoolMXBean pool() {
        try { return ds.unwrap(HikariDataSource.class).getHikariPoolMXBean(); } catch (java.sql.SQLException e) { throw new IllegalStateException(e); }
    }

    private int active() {
        for (int i = 0; i < 50 && pool().getActiveConnections() > 0; i++) sleep(100);
        return pool().getActiveConnections();
    }

    private void stock() { jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 200, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, ?) WHERE SKU_ID = 7 AND WAREHOUSE_ID = 1", NOW); }

    private long held() { return one("SELECT SUM(RESERVED_QTY + ALLOCATED_QTY) FROM INV_STOCK WHERE SKU_ID = 7"); }

    private long[] members(int n) { return IntStream.range(0, n).mapToLong(i -> copyMember("취소")).toArray(); }

    private String paymentNo(long orderId) { return jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", String.class, orderId); }

    private long one(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); }
    }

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
