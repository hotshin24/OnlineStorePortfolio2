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
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 컨테이너 shop-expo, DB shop_expo. C42-012: 오너 승인 뒤 1번이 격리된 shop_expo에서만 실행하는 시험 소스 도구. */
public final class ExpoOrders {
    public record Entry(String day, int sequence, String key, String outcome) {}

    public static void main(String[] args) throws Exception {
        if (args.length != 4 || !args[3].equals("OWNER_APPROVED_SHOP_EXPO"))
            throw new IllegalArgumentException("manifest.json offset limit OWNER_APPROVED_SHOP_EXPO 필요");
        var mapper = new ObjectMapper();
        List<Entry> entries = mapper.readValue(Path.of(args[0]).toFile(),
                mapper.getTypeFactory().constructCollectionType(List.class, Entry.class));
        int offset = Integer.parseInt(args[1]), limit = Integer.parseInt(args[2]);
        validate(entries, offset, limit);
        // 외부 업체를 사용하는 설정은 명령행으로도 받지 않는다. DB 접속 설정은 1번의 격리 환경에서 공급.
        try (var ctx = new SpringApplicationBuilder(ShopApplication.class, DemoOrders.Config.class)
                .properties("spring.config.location=classpath:/application.yml", "server.port=0",
                        "shop.batch.scheduling.enabled=false", "spring.main.banner-mode=off")
                .initializers(c -> c.getBeanFactory().registerSingleton("demoTestClassExclude", new DemoOrders.TestClassExclude()))
                .run("--spring.flyway.enabled=false", "--shop.payment.pg.client=fake", "--shop.delivery.courier.client=fake",
                        "--shop.notification.vendor.client=fake")) {
            var s = new DemoOrders.Scenario(ctx);
            if (!"shop_expo".equals(s.jdbc.queryForObject("SELECT DATABASE()", String.class)))
                throw new IllegalStateException("shop_expo DB만 허용");
            if (ctx.getBeansOfType(PgClient.class).values().stream().anyMatch(p -> !"FAKE".equals(p.environmentCode())))
                throw new IllegalStateException("FAKE PG만 허용");
            if (s.jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '343' AND success = 1", Integer.class) != 1)
                throw new IllegalStateException("V343 적용 확인 필요 (실행기는 마이그레이션하지 않음)");
            var members = s.members();
            if (members.isEmpty()) throw new IllegalStateException("성인 데모 회원 필요");
            var tx = new TransactionTemplate(ctx.getBean(PlatformTransactionManager.class));
            // 단일 실행만 허용. 같은 JVM/다른 프로세스의 겹친 구간 실행도 차단.
            try (var connection = ctx.getBean(javax.sql.DataSource.class).getConnection();
                 var lock = connection.createStatement()) {
                try (var result = lock.executeQuery("SELECT GET_LOCK('expo-orders-v1', 0)")) {
                    if (!result.next() || result.getInt(1) != 1) throw new IllegalStateException("다른 실행기 동작 중");
                }
                try {
                    for (int i = offset; i < Math.min(entries.size(), offset + limit); i++) {
                        Entry e = entries.get(i);
                        run(s, tx, members, e);
                        System.out.println("EXPO_DONE next-offset=" + (i + 1) + " key=" + e.key());
                    }
                } finally { lock.executeQuery("SELECT RELEASE_LOCK('expo-orders-v1')").close(); }
            }
        }
    }

    static void validate(List<Entry> entries, int offset, int limit) {
        if (entries.size() != 15050 || offset < 0 || offset >= entries.size() || limit < 1 || limit > 500)
            throw new IllegalArgumentException("15,050건 명세, 유효 offset, limit 1~500 필요");
        // expo_draft.plan(2026-12-28T00:00)의 날짜별 분배. 명세 순서도 재시작 offset 계약이다.
        int[] counts = {2004, 1904, 1904, 2204, 2525, 2305, 2204};
        int cursor = 0;
        for (int d = 0; d < counts.length; d++) for (int sequence = 0; sequence < counts[d]; sequence++) {
            Entry e = entries.get(cursor++);
            if (!e.day().equals(LocalDate.of(2026, 12, 21).plusDays(d).toString()) || e.sequence() != sequence)
                throw new IllegalArgumentException("날짜별 건수 또는 순번 불일치");
        }
        var keys = new java.util.HashSet<String>();
        for (Entry e : entries) {
            LocalDate day = LocalDate.parse(e.day());
            String key = "expo-202612-v1_" + e.day() + "_" + String.format(java.util.Locale.ROOT, "%06d", e.sequence());
            String outcome = e.sequence() % 20 == 0 ? "CANCELED" : e.sequence() % 20 == 1 ? "RETURNED" : "DELIVERED";
            if (day.isBefore(LocalDate.of(2026, 12, 21)) || day.isAfter(LocalDate.of(2026, 12, 27))
                    || e.sequence() < 0 || !key.equals(e.key()) || !keys.add(key) || !outcome.equals(e.outcome()))
                throw new IllegalArgumentException("변조되거나 중복된 명세");
        }
    }

    static void run(DemoOrders.Scenario s, TransactionTemplate tx, List<DemoOrders.Member> members, Entry e) {
        var at = LocalDate.parse(e.day()).atTime(9, 0).plusSeconds(e.sequence() * 10L);
        s.clock.set(at);
        var existing = s.jdbc.queryForList("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_REQUEST_KEY_VAL = ?", Long.class, e.key());
        DemoOrders.Order o;
        if (existing.isEmpty()) {
            var original = members.get(e.sequence() % members.size());
            var a = original.address();
            String name = "가상자료 수령인";
            var address = new OrderCreateRequest.Address(name, "010-0000-0000", a.postalCode(), a.roadAddr(), a.lotNumberAddr(),
                    "가상자료 배송지 (실제 배송 금지)", "DOOR", "FREE_ACCESS", null, null, a.legalDongCd());
            o = new DemoOrders.Order(new DemoOrders.Member(original.id(), name, "010-0000-0000", address), SalesChannel.PC);
            var picked = s.lines().getFirst();
            var lines = List.of(new OrderCreateRequest.Line(picked.skuId(), 1));
            var q = s.quote(o, lines);
            var request = new OrderCreateRequest("CART", "MACOS", lines, q.paymentAmt(), address, q.appliedTermsVer());
            o.orderNo = ActorContext.callAs(Actor.member(o.member.id()), () -> s.orders.create(o.member.id(), o.channel, e.key(), "127.0.0.1", request)).orderNo();
            o.orderId = s.jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, o.orderNo);
        } else {
            long id = existing.getFirst();
            var row = s.jdbc.queryForMap("SELECT ORDER_NO, MEMBER_ID FROM ORD_ORDER WHERE ORDER_ID = ?", id);
            long memberId = ((Number) row.get("MEMBER_ID")).longValue();
            var member = members.stream().filter(m -> m.id() == memberId).findFirst().orElseThrow();
            o = new DemoOrders.Order(member, SalesChannel.PC);
            o.orderId = id;
            o.orderNo = (String) row.get("ORDER_NO");
        }
        if (itemStatus(s, o).equals("PAYMENT_PENDING")) {
            long amount = s.jdbc.queryForObject("SELECT PAYMENT_AMT FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o.orderId);
            ActorContext.runAs(Actor.member(o.member.id()), () -> {
                String payment = s.payments.start(o.member.id(), o.orderNo, o.channel, e.key() + "_pay", "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
                s.payments.confirm(o.member.id(), payment, new PaymentConfirmRequest(e.key() + "_pg", amount));
            });
        }
        if (e.outcome().equals("CANCELED")) {
            if (!itemStatus(s, o).equals("CANCELED")) s.cancel(o);
        } else if (!itemStatus(s, o).equals("RETURNED")) {
            s.deliverNotifications(); // 별도 트랜잭션: 계약 서면 교부가 출고의 선행 조건
            if (List.of("PAID", "SHIPMENT_REQUESTED").contains(itemStatus(s, o))) {
                s.clock.set(at.plusMinutes(10));
                tx.executeWithoutResult(status -> s.ship(o));
            }
            if (itemStatus(s, o).equals("SHIPPED")) {
                s.clock.set(at.plusMinutes(20));
                tx.executeWithoutResult(status -> s.deliver(o));
            }
            if (e.outcome().equals("RETURNED") && itemStatus(s, o).equals("DELIVERED")) {
                s.clock.set(at.plusMinutes(30));
                s.defectiveReturned = true;
                s.withdraw(o, at.plusMinutes(25));
            }
        }
        if (!itemStatus(s, o).equals(e.outcome())) throw new IllegalStateException("예상 상태 미도달: " + e.key());
        long id = o.orderId;
        // 커밋 뒤 환불 콜백 실패도 같은 offset 재실행으로 다시 처리. 미완료를 성공으로 넘기지 않는다.
        s.clock.set(at.plusMinutes(40));
        for (long refund : s.jdbc.queryForList("SELECT REFUND_REQUEST_ID FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", Long.class, id))
            s.refunds.process(refund);
        int pending = s.jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", Integer.class, id);
        if (pending != 0) throw new IllegalStateException("환불 미완료: " + e.key());
    }
    static String itemStatus(DemoOrders.Scenario s, DemoOrders.Order o) {
        return s.jdbc.queryForObject("SELECT d.ORDER_ITEM_STATUS_CD FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ?", String.class, o.orderId);
    }
}
