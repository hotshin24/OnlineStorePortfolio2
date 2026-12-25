package com.shop.cart;

import com.jayway.jsonpath.JsonPath;
import com.shop.TestcontainersConfiguration;
import com.shop.cart.CartService.*;
import com.shop.common.security.*;
import com.shop.common.web.*;
import com.shop.order.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;

import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 23번 독립 시험: 회원 장바구니를 따로 만든 모형과 맞추고, 실제 주문과 결제를 끼운다. 시계는 볼 때마다 1밀리초씩 간다. 합치지 않는 가지 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, CartIndependentTest.Ticks.class})
class CartIndependentTest {

    static final long MEMBER = 1;
    static final SalesChannel PC = SalesChannel.PC;

    @TestConfiguration(proxyBeanMethods = false)
    static class Ticks {
        @Bean @Primary Clock ticking() {
            Instant base = LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
            AtomicLong n = new AtomicLong();
            return new Clock() {
                public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
                public Clock withZone(ZoneId z) { return this; }
                public Instant instant() { return base.plusMillis(n.incrementAndGet()); }
            };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CartService carts;
    @Autowired OrderCreateService orders;
    @Autowired JwtProperties jwtProps;
    long maxOrderId;
    List<Map<String, Object>> savedStock;
    List<Long> skus;

    @BeforeEach
    void save() {
        maxOrderId = jdbc.queryForObject("SELECT COALESCE(MAX(ORDER_ID), 0) FROM ORD_ORDER", Long.class);
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, RESERVED_QTY, ALLOCATED_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT, STOCK_QUANTITY_CHANGED_AT FROM INV_STOCK");
        empty();
        skus = jdbc.queryForList("SELECT SKU_ID FROM PRD_SKU ORDER BY SKU_ID", Long.class).stream().filter(k -> "OK".equals(tried(() -> { carts.add(MEMBER, PC, new Add(k, 1, null, null)); return null; }))).limit(4).toList();
        empty();
        assertThat(skus).hasSizeGreaterThanOrEqualTo(2);
    }

    private void empty() { jdbc.update("DELETE FROM ORD_CART WHERE MEMBER_ID = ?", MEMBER); }

    @AfterEach
    void clean() { empty(); jdbc.update("DELETE FROM SYS_NOTIFICATION_SEND WHERE ORDER_ID > ?", maxOrderId); restore(); }

    void restore() {
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?, STOCK_QUANTITY_CHANGED_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"), r.get("SOLD_OUT_AT"),
                    r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("STOCK_ID"));
    }

    private String token() {
        return "Bearer " + new JwtService(jwtProps, Clock.systemUTC()).issue(TokenAudience.MEMBER, MEMBER).value();
    }

    private static String key() {
        return UUID.randomUUID().toString();
    }

    private MvcResult start(String orderNo, String requestKey, String method, String provider) throws Exception {
        String body = provider == null ? "{\"paymentMethodCd\":\"" + method + "\"}"
                : "{\"paymentMethodCd\":\"" + method + "\",\"easyPayProviderCd\":\"" + provider + "\"}";
        return mvc.perform(post("/api/members/orders/" + orderNo + "/payments").header("Authorization", token())
                .header(SalesChannel.HEADER, "APP").header("Idempotency-Key", requestKey)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private String startCard(String orderNo) throws Exception {
        MvcResult r = start(orderNo, key(), "CARD", null);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return read(r, "$.paymentNo");
    }

    private MvcResult confirm(String paymentNo, String paymentKey, long amount) throws Exception {
        return mvc.perform(post("/api/members/payments/" + paymentNo + "/confirm").header("Authorization", token())
                .contentType(MediaType.APPLICATION_JSON).content("{\"paymentKey\":\"" + paymentKey + "\",\"amount\":" + amount + "}")).andReturn();
    }

    private static <T> T read(MvcResult r, String path) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), path);
    }


    private static String tried(Callable<?> c) {
        try { c.call(); return "OK"; } catch (BusinessException e) { return e.code().name(); } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** 장바구니에서 주문. 금액은 서버가 알려 준 값으로. 재고가 없으면 null */
    private String order(Map<Long, Integer> lines) {
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, UUID.randomUUID().toString().substring(0, 8), "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> ls = lines.entrySet().stream().map(e -> new OrderCreateRequest.Line(e.getKey(), e.getValue())).toList();
        long amt = 1;
        for (int i = 0; i < 2; i++) {
            try {
                return orders.create(MEMBER, PC, key(), "127.0.0.1", new OrderCreateRequest("CART", null, ls, amt, ad, "TERMS-2026-11")).orderNo();
            } catch (BusinessException e) {
                Object p = e.properties() == null ? null : e.properties().get("paymentAmt");
                if (p == null) return null;
                amt = ((Number) p).longValue();
            }
        }
        throw new IllegalStateException("금액을 맞추지 못함");
    }

    private long payAmt(String orderNo) { return jdbc.queryForObject("SELECT PAYMENT_AMT FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, orderNo); }

    private void pay(String orderNo) throws Exception {
        MvcResult r = confirm(startCard(orderNo), "s23-" + key(), payAmt(orderNo));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, orderNo)).isIn("PAID", "SHIPMENT_REQUESTED");
    }

    static class Row { int qty, at; Row(int q, int a) { qty = q; at = a; } }
    record Bought(String no, Set<Long> skus, int at) {}

    @ParameterizedTest(name = "[23] 장바구니 무작위 {0}")
    @ValueSource(ints = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12})
    void walk(int seed) throws Exception {
        Random r = new Random(seed * 6_151L);
        Map<Long, Row> cart = new TreeMap<>();
        Map<String, Imported> keys = new HashMap<>();
        Map<String, List<Line>> sent = new HashMap<>();
        List<Bought> open = new ArrayList<>();
        Map<Long, Integer> limit = new HashMap<>();
        Map<String, Integer> did = new TreeMap<>();
        for (int s = 1; s <= 80; s++) {
            long k = skus.get(r.nextInt(skus.size()));
            int q = r.nextInt(5) == 0 ? 1 + r.nextInt(99) : 1 + r.nextInt(3), d = r.nextInt(100), at = s;
            Row row = cart.get(k);
            String got, want = "OK", what;
            if (d < 25) {
                what = "담기";
                if ((row == null ? 0 : row.qty) + q > 99) want = "CART_QTY_EXCEEDED";
                got = tried(() -> { carts.add(MEMBER, PC, new Add(k, q, null, null)); return null; });
                if ("OK".equals(got)) cart.put(k, new Row((row == null ? 0 : row.qty) + q, at));
            } else if (d < 40) {
                what = "수량";
                Long id = cartId(k);
                want = id == null ? "CART_ITEM_NOT_FOUND" : "OK";
                got = tried(() -> { carts.changeQty(MEMBER, id == null ? 1L : id, q); return null; });
                if (row != null && row.qty != q) cart.put(k, new Row(q, at));
            } else if (d < 55) {
                what = "옵션";
                long to = skus.get(r.nextInt(skus.size()));
                Long id = cartId(k);
                want = id == null ? "CART_ITEM_NOT_FOUND" : "OK";
                got = tried(() -> { carts.changeSku(MEMBER, PC, id == null ? 1L : id, to); return null; });
                if (row != null && to != k) { Row t = cart.get(to); cart.remove(k); cart.put(to, new Row(Math.min(99, row.qty + (t == null ? 0 : t.qty)), at)); }
            } else if (d < 62) {
                what = "지우기";
                Long id = cartId(k);
                got = tried(() -> { carts.remove(MEMBER, List.of(id == null ? 1L : id)); return null; });
                cart.remove(k);
            } else if (d < 78) {
                boolean again = !sent.isEmpty() && r.nextInt(3) == 0;
                what = again ? "같은 키로 다시 옮기기" : "옮기기";
                String key = again ? sent.keySet().iterator().next() : key();
                List<Line> lines = again ? sent.get(key) : List.of(new Line(k, Math.max(1, q / 2)), new Line(k, 1), new Line(skus.get(r.nextInt(skus.size())), 1), new Line(99_999_999L, 1));
                Imported[] x = new Imported[1];
                got = tried(() -> x[0] = carts.importLines(MEMBER, PC, key, lines));
                if (again) assertThat(x[0]).isEqualTo(keys.get(key));
                else {
                    keys.put(key, x[0]); sent.put(key, lines);
                    Map<Long, Integer> sum = new LinkedHashMap<>();
                    lines.forEach(l -> sum.merge(l.skuId(), l.qty(), Integer::sum));
                    sum.remove(99_999_999L);
                    assertThat(x[0]).isEqualTo(new Imported(sum.size(), List.of(99_999_999L)));
                    for (var e : sum.entrySet()) {
                        Row t = cart.get(e.getKey());
                        int now = t == null ? 0 : t.qty, max = Math.min(99, limit.computeIfAbsent(e.getKey(), this::perOrder));
                        cart.put(e.getKey(), new Row(Math.max(now, Math.min(max, now + e.getValue())), at));
                    }
                }
            } else if (d < 90) {
                what = "주문"; got = "OK";
                Map<Long, Integer> lines = new LinkedHashMap<>();
                cart.forEach((sku, x) -> { if (r.nextBoolean() && x.qty <= 2) lines.put(sku, x.qty); });
                if (lines.isEmpty()) continue;
                String no = order(lines);
                if (no == null) { did.merge("주문 못 함", 1, Integer::sum); continue; }
                open.add(new Bought(no, lines.keySet(), at));
            } else {
                what = "결제"; got = "OK";
                if (open.isEmpty()) continue;
                Bought b = open.remove(r.nextInt(open.size()));
                pay(b.no);
                b.skus.forEach(x -> { if (cart.containsKey(x) && cart.get(x).at <= b.at) cart.remove(x); });
            }
            did.merge(what + ("OK".equals(got) ? "" : " " + got), 1, Integer::sum);
            assertThat(got).as("seed " + seed + " 걸음 " + s + " " + what).isEqualTo(want);
            Map<Long, Integer> mine = new TreeMap<>(), real = new TreeMap<>();
            cart.forEach((a, b) -> mine.put(a, b.qty));
            carts.view(MEMBER, PC).items().forEach(i -> real.put(i.skuId(), i.qty()));
            assertThat(real).as("seed " + seed + " 걸음 " + s + " " + what + " " + did).isEqualTo(mine);
        }
        System.out.println("[23] 장바구니 seed " + seed + " " + did);
    }

    private Long cartId(long sku) { List<Long> x = jdbc.queryForList("SELECT CART_ID FROM ORD_CART WHERE MEMBER_ID = ? AND SKU_ID = ?", Long.class, MEMBER, sku); return x.isEmpty() ? null : x.getFirst(); }

    private int perOrder(long sku) {
        return carts.view(MEMBER, PC).items().stream().filter(i -> i.skuId() == sku && i.sku() != null && i.sku().perOrderLimitQty != null).map(i -> i.sku().perOrderLimitQty).findFirst().orElse(99);
    }

    private static List<String> all(List<Callable<?>> jobs) throws Exception {
        CyclicBarrier go = new CyclicBarrier(jobs.size());
        try (ExecutorService ex = Executors.newFixedThreadPool(jobs.size())) {
            List<Future<String>> fs = jobs.stream().map(j -> ex.submit(() -> { go.await(); return tried(j); })).toList();
            List<String> out = new ArrayList<>();
            for (Future<String> f : fs) out.add(f.get(60, TimeUnit.SECONDS));
            return out;
        }
    }

    @Test
    @DisplayName("[23] 두 창의 옮기기(같은 키 셋)와 담기 셋이 겹치면 옮기기는 한 번, 담기는 세 번 더해진다")
    void importMeetsAdd() throws Exception {
        long k = skus.get(0);
        carts.add(MEMBER, PC, new Add(k, 1, null, null));
        int max = perOrder(k);
        for (int i = 0; i < 15; i++) {
            empty();
            String key = key();
            List<Callable<?>> jobs = new ArrayList<>();
            for (int j = 0; j < 3; j++) { jobs.add(() -> carts.importLines(MEMBER, PC, key, List.of(new Line(k, 1)))); jobs.add(() -> { carts.add(MEMBER, PC, new Add(k, 1, null, null)); return null; }); }
            assertThat(all(jobs)).containsOnly("OK");
            int qty = jdbc.queryForObject("SELECT ITEM_QTY FROM ORD_CART WHERE MEMBER_ID = ?", Integer.class, MEMBER);
            if (max >= 4) assertThat(qty).isEqualTo(4); else assertThat(qty).as("1회 한도 " + max).isIn(3, 4);
        }
    }

    @Test
    @DisplayName("[23] 실제 결제 승인이 담기·옮기기·옵션 바꾸기와 겹쳐도 교착이 없고, 산 것만 빠지고 새로 담은 것은 남는다")
    void paymentMeetsCart() throws Exception {
        long k = skus.get(0), to = skus.get(1);
        Map<String, Integer> seen = new TreeMap<>();
        for (int i = 0; i < 12; i++) {
            restoreStock();
            empty();
            carts.add(MEMBER, PC, new Add(k, 1, null, null));
            String no = order(Map.of(k, 1));
            assertThat(no).as("주문 " + i).isNotNull();
            String payNo = startCard(no);
            long amt = payAmt(no), id = cartId(k);
            int kind = i % 3;
            List<String> r = all(List.of(() -> { assertThat(confirm(payNo, "s23-" + key(), amt).getResponse().getStatus()).isEqualTo(200); return null; },
                    () -> { if (kind == 0) carts.add(MEMBER, PC, new Add(k, 1, null, null)); else if (kind == 1) carts.importLines(MEMBER, PC, key(), List.of(new Line(k, 1))); else carts.changeSku(MEMBER, PC, id, to); return null; }));
            Map<Long, Integer> left = new TreeMap<>();
            carts.view(MEMBER, PC).items().forEach(x -> left.put(x.skuId(), x.qty()));
            seen.merge(List.of("담기", "옮기기", "옵션").get(kind) + " " + r.get(1) + " " + left.values(), 1, Integer::sum);
            assertThat(r.get(0)).isEqualTo("OK");
            if (kind < 2) { assertThat(r.get(1)).isEqualTo("OK"); assertThat(left.keySet()).containsExactly(k); assertThat(left.get(k)).isBetween(1, 2); }
            else if ("OK".equals(r.get(1))) assertThat(left).containsExactly(Map.entry(to, 1)); else { assertThat(r.get(1)).isEqualTo("CART_ITEM_NOT_FOUND"); assertThat(left).isEmpty(); }
            assertThat(jdbc.queryForObject("SELECT ORDER_STATUS_CD FROM ORD_ORDER WHERE ORDER_NO = ?", String.class, no)).isIn("PAID", "SHIPMENT_REQUESTED");
        }
        System.out.println("[23] 결제와 장바구니 " + seen);
    }

    /** 살 것이 떨어지지 않게 팔 수 있는 수량만 넉넉히 */
    private void restoreStock() { jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = NORMAL_QTY + 5, SOLD_OUT_AT = NULL WHERE SKU_ID = ? AND WAREHOUSE_ID = 1", skus.get(0)); }
}
