package com.shop.demo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shop.ShopApplication;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.SalesChannel;
import com.shop.order.service.OrderCreateRequest;
import com.shop.payment.pg.PgClient;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentStartRequest;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import com.shop.common.web.BusinessException;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 오너 승인 뒤 1번이 격리된 shop_big에서만 실행하는 시험 자료 도구. */
public final class ExpoOrders {
    public record Entry(String day, int sequence, String key, String outcome) {}

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("today")) { ExpoToday.main(java.util.Arrays.copyOfRange(args, 1, args.length)); return; }
        if (args.length > 0 && args[0].equals("backlog")) { ExpoBacklog.main(java.util.Arrays.copyOfRange(args, 1, args.length)); return; }
        if ((args.length != 4 && args.length != 5) || !args[3].equals("OWNER_APPROVED_SHOP_EXPO"))
            throw new IllegalArgumentException("manifest.json offset limit OWNER_APPROVED_SHOP_EXPO [workers:1~4] 필요");
        var mapper = new ObjectMapper();
        List<Entry> entries = mapper.readValue(Path.of(args[0]).toFile(),
                mapper.getTypeFactory().constructCollectionType(List.class, Entry.class));
        int offset = Integer.parseInt(args[1]), limit = Integer.parseInt(args[2]);
        validate(entries, offset, limit);
        int workers = args.length == 5 ? Integer.parseInt(args[4]) : 1;
        if (workers < 1 || workers > 4) throw new IllegalArgumentException("workers 1~4 필요");
        execute(entries, offset, limit, workers, null);
    }

    static void execute(List<Entry> entries, int offset, int limit, int workers, LocalDateTime backlogAt) throws Exception {
        // 외부 업체를 사용하는 설정은 명령행으로도 받지 않는다. DB 접속 설정은 1번의 격리 환경에서 공급.
        try (var ctx = new SpringApplicationBuilder(ShopApplication.class, Config.class)
                .properties("spring.config.location=classpath:/application.yml", "server.port=0",
                        "shop.batch.scheduling.enabled=false", "spring.main.banner-mode=off")
                .initializers(c -> c.getBeanFactory().registerSingleton("demoTestClassExclude", new DemoOrders.TestClassExclude()))
                .run("--spring.flyway.enabled=false", "--shop.payment.pg.client=fake", "--shop.delivery.courier.client=fake",
                        "--shop.notification.vendor.client=fake")) {
            var s = new DemoOrders.Scenario(ctx);
            if (!"shop_big".equals(s.jdbc.queryForObject("SELECT DATABASE()", String.class)))
                throw new IllegalStateException("shop_big DB만 허용 (옛 사본 shop_expo에는 쓰지 않음)");
            if (ctx.getBeansOfType(PgClient.class).isEmpty() || ctx.getBeansOfType(PgClient.class).values().stream().anyMatch(p -> !"FAKE".equals(p.environmentCode())))
                throw new IllegalStateException("FAKE PG만 허용");
            if (s.jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version REGEXP '^[0-9]+$' AND CAST(version AS UNSIGNED) >= 344 AND success = 1", Integer.class) < 1)
                throw new IllegalStateException("V344 이상 적용 확인 필요 (실행기는 마이그레이션하지 않음)");
            if (s.jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success = 0", Integer.class) != 0)
                throw new IllegalStateException("실패한 마이그레이션 확인 필요");
            if (ctx.getBeansOfType(com.shop.delivery.carrier.CourierClient.class).isEmpty()
                    || ctx.getBeansOfType(com.shop.delivery.carrier.CourierClient.class).values().stream().anyMatch(p -> !(p instanceof com.shop.delivery.carrier.FakeCourierClient))
                    || ctx.getBeansOfType(com.shop.notification.vendor.NotificationVendorClient.class).isEmpty()
                    || ctx.getBeansOfType(com.shop.notification.vendor.NotificationVendorClient.class).values().stream().anyMatch(p -> !(p instanceof com.shop.notification.vendor.FakeNotificationVendorClient)))
                throw new IllegalStateException("FAKE 택배·알림만 허용");
            if (backlogAt != null) { ExpoBacklog.run(ctx, backlogAt, limit, workers); return; }
            var channels = SalesChannel.values();
            long[] weights = new long[channels.length];
            for (int i = 0; i < channels.length; i++)
                weights[i] = s.jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER WHERE ORDERED_AT >= '2026-12-13' AND ORDERED_AT < '2026-12-20' AND SALES_CHANNEL_CD = ?", Long.class, channels[i].name());
            channelIndex(0, 2400, weights); // 관측 주문이 없으면 임의 비율을 만들지 않고 중단
            System.out.println("EXPO_CHANNEL_WEIGHTS " + java.util.Arrays.toString(weights));
            // 식별자만 읽는다. 이름·전화·주소 등 다른 회원의 개인정보는 조회하지 않는다.
            var members = s.jdbc.queryForList("SELECT MEMBER_ID FROM MBR_MEMBER WHERE MEMBER_STATUS_CD = 'ACTIVE'"
                    + " AND TEST_ACCOUNT_YN = 'N' AND BIRTH_DT <= ? ORDER BY MEMBER_ID LIMIT 500000",
                    Long.class, LocalDate.of(2026, 12, 20).minusYears(19));
            if (members.size() < entries.stream().mapToInt(ExpoOrders::ordinal).max().orElseThrow() + 1) throw new IllegalStateException("겹치지 않는 정상 성인 회원 부족: " + members.size());
            var pool = products(s);
            var failed = new AtomicInteger();
            var done = new AtomicInteger();
            var completed = new boolean[Math.min(limit, entries.size() - offset)];
            var nextOffset = new AtomicInteger(offset);
            // 단일 실행만 허용. 같은 JVM/다른 프로세스의 겹친 구간 실행도 차단.
            try (var connection = ctx.getBean(javax.sql.DataSource.class).getConnection();
                 var lock = connection.createStatement()) {
                try (var result = lock.executeQuery("SELECT GET_LOCK('expo-orders-v1', 0)")) {
                    if (!result.next() || result.getInt(1) != 1) throw new IllegalStateException("다른 실행기 동작 중");
                }
                try {
                    try (var executor = Executors.newFixedThreadPool(workers)) {
                        var futures = new ArrayList<Future<?>>();
                        for (int worker = 0; worker < workers; worker++) {
                            final int lane = worker;
                            futures.add(executor.submit(() -> {
                                var scenario = new DemoOrders.Scenario(ctx);
                                var transaction = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
                                for (int i = offset; i < Math.min(entries.size(), offset + limit); i++) {
                                    if (i % workers != lane) continue;
                                    Entry e = entries.get(i);
                                    try {
                                        run(scenario, transaction, ctx.getBean(com.shop.order.service.OrderNotices.class), members, e, channels[channelIndex(e.sequence(), dayCount(e), weights)], pool, lane, workers);
                                        done.incrementAndGet();
                                        synchronized (completed) {
                                            nextOffset.set(checkpoint(completed, offset, i));
                                            System.out.println("EXPO_DONE next-offset=" + nextOffset.get() + " key=" + e.key());
                                        }
                                    } catch (RuntimeException ex) {
                                        failed.incrementAndGet();
                                        System.err.println("EXPO_FAILED offset=" + i + " key=" + e.key() + " reason=" + DemoOrders.Scenario.message(ex));
                                    }
                                }
                            }));
                        }
                        for (var future : futures) future.get();
                    }
                    System.out.println("EXPO_RESULT succeeded=" + done.get() + " failed=" + failed.get() + " next-offset=" + nextOffset.get());
                    if (failed.get() > 0) throw new IllegalStateException("실패 " + failed.get() + "건: EXPO_FAILED offset 재실행 필요");
                } finally { lock.executeQuery("SELECT RELEASE_LOCK('expo-orders-v1')").close(); }
            }
        }
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        DemoOrders.MovableClock demoClock() { return new DemoOrders.MovableClock(java.time.Instant.now(), true); }
    }

    static int checkpoint(boolean[] completed, int offset, int finished) {
        completed[finished - offset] = true;
        int next = 0;
        while (next < completed.length && completed[next]) next++;
        return offset + next;
    }

    static int dayCount(Entry e) { if (ExpoToday.isToday(e)) return 2150; return e.day().equals("2026-12-20") ? 2400 : e.day().equals("2026-12-26") ? 2596 : 2000; }
    static int ordinal(Entry e) {
        if (ExpoToday.isToday(e)) return 14996 + e.sequence();
        int day = (int) java.time.temporal.ChronoUnit.DAYS.between(LocalDate.of(2026, 12, 20), LocalDate.parse(e.day()));
        return (day == 0 ? 0 : 2400 + (day - 1) * 2000) + e.sequence();
    }
    static LocalDateTime orderedAt(Entry e) {
        if (ExpoToday.isToday(e)) return LocalDate.parse(e.day()).atStartOfDay().plusSeconds((e.sequence() + 1L) * 86400 / 2150);
        // 마지막 주문의 40분 후 처리도 그날 안에 둔다.
        return LocalDate.parse(e.day()).atStartOfDay().plusSeconds(e.sequence() * (86400L - 2400) / dayCount(e));
    }
    static DemoOrders.Member member(long id, int ordinal) {
        String name = "가상자료 수령인", phone = "010-0000-0000";
        String[] a = DemoOrders.Scenario.ADDRESSES[ordinal % DemoOrders.Scenario.ADDRESSES.length];
        return new DemoOrders.Member(id, name, phone, new OrderCreateRequest.Address(name, phone, a[0], a[1], a[2],
                "가상자료 " + ordinal + "호, 실제 배송 금지", "DOOR", "FREE_ACCESS", null, null, a[4]));
    }
    record Product(long skuId, long styleId, long weight, LocalDateTime start, LocalDateTime end,
                   boolean pc, boolean mobile, boolean app, LocalDateTime noticeStart, LocalDateTime noticeEnd) {
        Product(long skuId, long styleId, long weight, LocalDateTime start, LocalDateTime end, boolean pc, boolean mobile, boolean app) {
            this(skuId, styleId, weight, start, end, pc, mobile, app, start, end);
        }
        boolean visible(SalesChannel c, LocalDateTime at) {
            return !at.isBefore(start) && (end == null || at.isBefore(end))
                    && !at.isBefore(noticeStart) && (noticeEnd == null || at.isBefore(noticeEnd))
                    && switch (c) { case PC -> pc; case MOBILE_WEB -> mobile; case APP -> app; };
        }
    }
    static Product pick(List<Product> pool, java.util.Set<Long> used, int ordinal, int attempt) {
        long total = 0;
        for (var p : pool) if (!used.contains(p.skuId())) total = Math.addExact(total, p.weight());
        if (total == 0) throw new IllegalStateException("판매 가능 대체 SKU 부족");
        long position = new java.util.Random(20261220L + ordinal * 31L + attempt).nextLong(total);
        for (var p : pool) if (!used.contains(p.skuId())) {
            if (position < p.weight()) return p;
            position -= p.weight();
        }
        throw new IllegalStateException("상품 선택 실패");
    }
    static List<Product> products(DemoOrders.Scenario s) {
        // 한 번 읽는 후보 자료. 실제 quote/create가 가격·고시·재고·회원 조건을 다시 검증한다.
        return s.jdbc.query("""
            SELECT k.SKU_ID, s.STYLE_ID, 1 + COALESCE(sold.qty, 0) AS WEIGHT,
                   GREATEST(s.SALE_START_AT, COALESCE(c.SALE_START_AT, s.SALE_START_AT),
                       COALESCE(k.SALE_START_AT, c.SALE_START_AT, s.SALE_START_AT),
                       COALESCE(s.DISPLAY_START_AT, s.SALE_START_AT),
                       COALESCE(c.DISPLAY_START_AT, s.DISPLAY_START_AT, s.SALE_START_AT)) AS START_AT,
                   LEAST(COALESCE(s.SALE_END_AT, '9999-12-31'), COALESCE(c.SALE_END_AT, '9999-12-31'),
                       COALESCE(k.SALE_END_AT, '9999-12-31'), COALESCE(c.DISPLAY_END_AT, '9999-12-31')) AS END_AT,
                   s.PC_EXPOSURE_YN, s.MOBILE_WEB_EXPOSURE_YN, s.APP_EXPOSURE_YN,
                   h.DISPLAY_START_AT AS NOTICE_START, h.DISPLAY_END_AT AS NOTICE_END
            FROM PRD_SKU k JOIN PRD_STYLE_COLOR c ON c.STYLE_COLOR_ID = k.STYLE_COLOR_ID
            JOIN PRD_STYLE s ON s.STYLE_ID = c.STYLE_ID
            JOIN PRD_STYLE_SALE_DETAIL d ON d.STYLE_ID = s.STYLE_ID
            JOIN PRD_STYLE_DISPLAY_CONTENT_HIST h ON h.STYLE_ID = s.STYLE_ID
                AND h.STYLE_DISPLAY_CONTENT_TYPE_CD = 'ITEM_NOTICE' AND h.STYLE_COLOR_ID IS NULL
            LEFT JOIN (SELECT i.SKU_ID, SUM(i.ORDER_QTY) qty FROM ORD_ORDER_ITEM i
                JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID
                WHERE o.ORDERED_AT >= '2026-11-22' AND o.ORDERED_AT < '2026-12-20'
                AND o.PAYMENT_COMPLETED_AT IS NOT NULL GROUP BY i.SKU_ID) sold ON sold.SKU_ID = k.SKU_ID
            WHERE s.STYLE_STAGE_CD = 'SALES_REGISTRATION'
              AND s.SALE_STATUS_CD = 'ON_SALE' AND c.SALE_STATUS_CD = 'ON_SALE'
              AND k.SALE_STATUS_CD = 'ON_SALE'
              AND s.FIRST_DISPLAYED_AT IS NOT NULL AND c.FIRST_DISPLAYED_AT IS NOT NULL
              AND c.FIRST_APPROVED_AT IS NOT NULL AND c.DISPLAY_YN = 'Y' AND k.DISPLAY_YN = 'Y'
              AND c.PREORDER_YN = 'N' AND s.STYLE_COMPOSITION_TYPE_CD <> 'SET'
              AND k.PER_ORDER_LIMIT_QTY IS NULL AND d.PER_ORDER_LIMIT_QTY IS NULL
              AND d.DAILY_LIMIT_QTY IS NULL AND d.PER_MEMBER_TOTAL_LIMIT_QTY IS NULL
              AND d.PURCHASE_TARGET_CD <> 'EMPLOYEE' AND d.MIN_PURCHASE_GRADE_CD IS NULL
              AND EXISTS (SELECT 1 FROM PRD_PRICE_HIST sp JOIN PRD_PRICE_HIST lp ON lp.STYLE_ID = s.STYLE_ID
                  AND lp.PRICE_ROW_TYPE_CD = 'LIST_PRICE' AND lp.APPLIED_AT IS NOT NULL AND lp.ENDED_AT IS NULL
                  WHERE sp.PRICE_HIST_ID = c.CURRENT_PRICE_HIST_ID AND sp.STYLE_ID = s.STYLE_ID
                  AND sp.SALE_PRICE_AMT <= lp.LIST_PRICE_AMT)
              AND EXISTS (SELECT 1 FROM INV_STOCK stock WHERE stock.SKU_ID = k.SKU_ID
                  AND stock.WAREHOUSE_ID = 1 AND stock.GENERAL_ORDERABLE_QTY > 0)
            ORDER BY k.SKU_ID
            """, (r, n) -> new Product(r.getLong("SKU_ID"), r.getLong("STYLE_ID"), r.getLong("WEIGHT"),
                r.getTimestamp("START_AT").toLocalDateTime(), r.getTimestamp("END_AT").toLocalDateTime(),
                "Y".equals(r.getString("PC_EXPOSURE_YN")), "Y".equals(r.getString("MOBILE_WEB_EXPOSURE_YN")), "Y".equals(r.getString("APP_EXPOSURE_YN")), r.getTimestamp("NOTICE_START").toLocalDateTime(),
                r.getTimestamp("NOTICE_END") == null ? null : r.getTimestamp("NOTICE_END").toLocalDateTime()));
    }

    static void validate(List<Entry> entries, int offset, int limit) {
        if (entries.size() != 14996 || offset < 0 || offset >= entries.size() || limit < 1 || limit > 500)
            throw new IllegalArgumentException("14,996건 명세, 유효 offset, limit 1~500 필요");
        // C42-025: 20~26일, 주말을 높인 가상 분배. 명세 순서도 재시작 offset 계약이다.
        int[] counts = {2400, 2000, 2000, 2000, 2000, 2000, 2596};
        int cursor = 0;
        for (int d = 0; d < counts.length; d++) for (int sequence = 0; sequence < counts[d]; sequence++) {
            Entry e = entries.get(cursor++);
            if (!e.day().equals(LocalDate.of(2026, 12, 20).plusDays(d).toString()) || e.sequence() != sequence)
                throw new IllegalArgumentException("날짜별 건수 또는 순번 불일치");
        }
        var keys = new java.util.HashSet<String>();
        for (Entry e : entries) {
            LocalDate day = LocalDate.parse(e.day());
            String key = "expo-202612-v1_" + e.day() + "_" + String.format(java.util.Locale.ROOT, "%06d", e.sequence());
            String outcome = e.sequence() % 20 == 0 ? "CANCELED" : e.sequence() % 20 == 1 ? "RETURNED" : "DELIVERED";
            if (day.isBefore(LocalDate.of(2026, 12, 20)) || day.isAfter(LocalDate.of(2026, 12, 26))
                    || e.sequence() < 0 || !key.equals(e.key()) || !keys.add(key) || !outcome.equals(e.outcome()))
                throw new IllegalArgumentException("변조되거나 중복된 명세");
        }
    }

    /** 결제했는데 알림 행이 없으면 같은 서비스로 다시 요청한다. 지워진 옛 주문의 알림 키가 남아 처음 요청이 건너뛰어진 경우를 되살린다 (12-27 첫 50건). */
    static void deliverNotices(DemoOrders.Scenario s, DemoOrders.Order o) {
        for (String type : List.of("ORD_ORDER_RECEIPT", "ORD_CONTRACT_DOCUMENT")) {
            String key = type + ":" + o.orderId;
            for (int round = 0; round < 5; round++) {
                var claims = s.sender.claim(20, key);
                for (var claim : claims) s.sender.send(claim);
                for (long id : s.jdbc.queryForList("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE (SEND_KEY_VAL=? OR SEND_KEY_VAL LIKE CONCAT(?,':%')) AND NOTIFICATION_SEND_STATUS_CD='ACCEPTED' AND RESULT_CONFIRMED_AT IS NULL", Long.class, key, key)) s.sender.inquire(id);
                if (claims.isEmpty()) break;
            }
        }
    }

    static void notices(DemoOrders.Scenario s, TransactionTemplate tx, com.shop.order.service.OrderNotices notices, DemoOrders.Order o) {
        if (s.jdbc.queryForObject("SELECT COUNT(*) FROM SYS_NOTIFICATION_SEND WHERE SEND_KEY_VAL = ?", Integer.class, "ORD_CONTRACT_DOCUMENT:" + o.orderId) > 0) return;
        var r = s.jdbc.queryForMap("SELECT ORDER_NO, MEMBER_ID, REPRESENTATIVE_PRODUCT_NM, PAYMENT_AMT FROM ORD_ORDER WHERE ORDER_ID = ?", o.orderId);
        long memberId = ((Number) r.get("MEMBER_ID")).longValue();
        ActorContext.runAs(Actor.member(memberId), () -> tx.executeWithoutResult(t -> notices.requestPaidNotices(o.orderId, (String) r.get("ORDER_NO"), memberId,
                (String) r.get("REPRESENTATIVE_PRODUCT_NM"), ((Number) r.get("PAYMENT_AMT")).longValue())));
    }

    static void run(DemoOrders.Scenario s, TransactionTemplate tx, com.shop.order.service.OrderNotices notices, List<Long> members, Entry e, SalesChannel channel, List<Product> pool, int lane, int workers) {
        var at = orderedAt(e);
        s.clock.set(at);
        var existing = s.jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_REQUEST_KEY_VAL = ?", Long.class, e.key());
        DemoOrders.Order o;
        if (existing.isEmpty()) {
            var member = member(members.get(ordinal(e)), ordinal(e));
            o = new DemoOrders.Order(member, channel);
            var candidates = pool.stream().filter(p -> p.styleId() % workers == lane && p.visible(channel, at)).toList();
            var used = new java.util.HashSet<Long>();
            for (int attempt = 0; attempt < 3; attempt++) {
                Product picked = pick(candidates, used, ordinal(e), attempt);
                used.add(picked.skuId());
                try {
                    var lines = List.of(new OrderCreateRequest.Line(picked.skuId(), 1));
                    var q = s.quote(o, lines);
                    var request = new OrderCreateRequest("CART", "MACOS", lines, q.paymentAmt(), member.address(), q.appliedTermsVer());
                    o.orderNo = ActorContext.callAs(Actor.member(member.id()), () -> s.orders.create(member.id(), channel, e.key(), "127.0.0.1", request)).orderNo();
                    break;
                } catch (BusinessException ex) {
                    System.err.println("EXPO_ATTEMPT_FAILED key=" + e.key() + " attempt=" + (attempt + 1) + " sku=" + picked.skuId() + " reason=" + DemoOrders.Scenario.message(ex));
                    if (attempt == 2) throw ex;
                }
            }
            o.orderId = s.jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, o.orderNo);
        } else {
            long id = existing.getFirst();
            var row = s.jdbc.queryForMap("SELECT ORDER_NO, MEMBER_ID, SALES_CHANNEL_CD FROM ORD_ORDER WHERE ORDER_ID = ?", id);
            long memberId = ((Number) row.get("MEMBER_ID")).longValue();
            var member = member(memberId, ordinal(e));
            o = new DemoOrders.Order(member, SalesChannel.valueOf((String) row.get("SALES_CHANNEL_CD")));
            o.orderId = id;
            o.orderNo = (String) row.get("ORDER_NO");
            if (itemStatus(s, o).equals(e.outcome()) && s.jdbc.queryForObject(
                    "SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'",
                    Integer.class, id) == 0) {
                notices(s, tx, notices, o);
                System.out.println("EXPO_SKIP key=" + e.key());
                return;
            }
        }
        if (itemStatus(s, o).equals("PAYMENT_PENDING")) {
            long amount = s.jdbc.queryForObject("SELECT PAYMENT_AMT FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o.orderId);
            ActorContext.runAs(Actor.member(o.member.id()), () -> {
                String payment = s.payments.start(o.member.id(), o.orderNo, o.channel, e.key() + "_pay", "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
                s.payments.confirm(o.member.id(), payment, new PaymentConfirmRequest(e.key() + "_pg", amount));
            });
        }
        notices(s, tx, notices, o);
        if (ExpoToday.isToday(e)) deliverNotices(s, o);
        if (e.outcome().equals("CANCELED")) {
            if (!itemStatus(s, o).equals("CANCELED")) s.cancel(o);
        } else if (!e.outcome().equals("PAID") && !itemStatus(s, o).equals("RETURNED")) {
            deliverNotices(s, o); // 별도 트랜잭션: 이 주문의 계약 서면만 발송
            if (List.of("PAID", "SHIPMENT_REQUESTED").contains(itemStatus(s, o))) {
                s.clock.set(at.plusMinutes(10));
                tx.executeWithoutResult(status -> s.ship(o));
            }
            if (!e.outcome().equals("SHIPPED") && itemStatus(s, o).equals("SHIPPED")) {
                s.clock.set(at.plusMinutes(20));
                tx.executeWithoutResult(status -> s.deliver(o));
            }
            if (e.outcome().equals("RETURNED") && itemStatus(s, o).equals("DELIVERED")) {
                s.clock.set(at.plusMinutes(30));
                s.defectiveReturned = true;
                s.withdraw(o, at.plusMinutes(25));
            }
        }
        if (!(e.outcome().equals("PAID") && itemStatus(s, o).equals("SHIPMENT_REQUESTED")) && !itemStatus(s, o).equals(e.outcome())) throw new IllegalStateException("예상 상태 미도달: " + e.key());
        long id = o.orderId;
        // 커밋 뒤 환불 콜백 실패도 같은 offset 재실행으로 다시 처리. 미완료를 성공으로 넘기지 않는다.
        s.clock.set(at.plusMinutes(40));
        for (long refund : s.jdbc.queryForList("SELECT REFUND_REQUEST_ID FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", Long.class, id))
            s.refunds.process(refund);
        int pending = s.jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", Integer.class, id);
        if (pending != 0) throw new IllegalStateException("환불 미완료: " + e.key());
    }
    static int channelIndex(int sequence, int count, long[] weights) {
        long total = 0;
        for (long weight : weights) {
            if (weight < 0) throw new IllegalArgumentException("음수 채널 건수");
            total = Math.addExact(total, weight);
        }
        if (total == 0 || count <= 0 || sequence < 0 || sequence >= count)
            throw new IllegalArgumentException("직전 7일 채널 관측치와 유효 순번 필요");
        long position = Math.multiplyExact((long) sequence, total) / count;
        long cumulative = 0;
        for (int i = 0; i < weights.length; i++) {
            cumulative += weights[i];
            if (position < cumulative) return i;
        }
        throw new IllegalStateException("채널 배분 실패");
    }
    static String itemStatus(DemoOrders.Scenario s, DemoOrders.Order o) {
        return s.jdbc.queryForObject("SELECT d.ORDER_ITEM_STATUS_CD FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ?", String.class, o.orderId);
    }
}
