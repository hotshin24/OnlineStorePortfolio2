package com.shop.demo;

import com.shop.ShopApplication;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.inventory.service.InventoryReconService;
import com.shop.inventory.service.SetConversionService;
import com.shop.inventory.service.StockTransferService;
import com.shop.inventory.service.StocktakeService;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.OrderCancelService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.OrderHoldService;
import com.shop.order.service.OrderHoldService.Requester;
import com.shop.order.service.PurchaseConfirmService;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest;
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgCancel;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.pg.PgUnknownResultException;
import com.shop.payment.service.PaymentBatchService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.RefundProcessor;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 관리자 화면용 데모 주문 (관리자 02 뒤 사용자 지시 "a": 데모 생성기에 주문 데이터). demoSeed 뒤 빈 주문에 한 번 돌린다: ./gradlew demoOrders
 * 실제 서비스(주문 생성 → 결제(가짜 PG) → 계약 서면 → 작업 지시·출고·송장·포장·출발 → 배송 완료 → 구매 확정·취소·반품·보류·배송지 변경)를
 * 시계를 옮겨 가며 부르므로 모든 CHECK·이력·재고 원장·알림 행이 실제와 같다. 일정은 지난 30일, 고정 난수(20261216)라 같은 날 돌리면 같은 모양.
 * 결제 예외 3건(관리자 03, IM-564 A): 결과 불명 결제(조회 한도), 재시도 한도를 넘은 실패 취소, 조회 한도를 넘은 결과 불명 취소.
 * 가짜 PG에 결과를 준비하고 실제 처리기·배치를 불러 예외 처리함에 올린다(이 프로그램 안의 가짜 PG라 백엔드를 다시 띄우면 PG 재조회는 "거래 없음").
 * 재고 사례(관리자 05, IM-585 A): 현장 발견 2건, 파손 실사 조정 1건, 불량으로 확인한 반품 1건은 실제 서비스로. 대사 차이 1건은 고객이 취소한 주문의 확보 1행을
 * 해제가 빠진 것처럼 되돌린 뒤 실제 재고 대사 배치(최근 나흘 01:00)를 돌려 찾게 한다. 관리자 정정 해제로 풀 수 있다.
 * 창고 이동·세트(관리자 06, IM-592 A): 부산 → 이천 이동 5건(출발 전, 이동 중, 도착 기한 지남, 분실 정리 대기, 완료)과 세트 풀기 2건(1건은 정정)·되묶기 1건도 실제 서비스로.
 * 이동 중인 1건은 이천 품절 상품을 부산 재고로 산 주문의 확보가 실려 있다(출고 요청은 재고 입고 대기).
 * 공급 기한(관리자 22, IM-794 A): 결제만 하고 창고 작업을 하지 않은 주문 3건(기한 지남 2: 작업 지시 전·주문 보류, 오늘 1: 작업 지시 전).
 * 이미 데모 주문이 있는 DB에는 ./gradlew demoOrders --args=supply 로 이 사례만 더한다.
 * 출발 전 되돌리기(관리자 24, IM-812 A): 박스 하나를 송장 발번·포장 확인하고 출발하지 않은 출고 2건(출발 대기 하루 넘음, 출발 전 취소 요청 5시간 지남).
 * 이미 데모 주문이 있는 DB에는 ./gradlew demoOrders --args=undo 로 이 사례만 더한다.
 * 백엔드 테스트 소스의 설정 클래스(@TestConfiguration 등)는 컴포넌트 검색에서 뺀다 (테스트 출력 폴더 클래스 제외).
 */
public final class DemoOrders {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final long WAREHOUSE = 1;          // 이천 출고 센터
    static final Actor WORKER = Actor.admin(21);   // 이천 물류 한도윤 (테스트 데이터 관리자)
    static final long BUSAN = 2;              // 부산 보관 센터
    static final Actor BUSAN_WORKER = Actor.admin(22);   // 부산 물류 (테스트 데이터 관리자)
    static final Actor CS = Actor.admin(7);        // 고객 응대 (테스트 데이터 관리자)
    static final int DAYS = 30;

    public static void main(String[] args) {
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(ShopApplication.class, Config.class)
                // 실제 설정 파일만 (테스트 리소스 config/application.yml의 테스트 키가 .env 키를 덮지 않게), 보안 설정이 웹 빈을 써서 임의 포트로
                .properties("spring.config.location=classpath:/application.yml", "shop.batch.scheduling.enabled=false", "spring.main.banner-mode=off",
                        "server.port=0")
                .initializers(c -> c.getBeanFactory().registerSingleton("demoTestClassExclude", new TestClassExclude()))
                .run(args);
        try {
            if (java.util.Arrays.asList(args).contains("exceptions")) new Scenario(ctx).runExceptionsOnly();
            else if (java.util.Arrays.asList(args).contains("supply")) new Scenario(ctx).runSupplyOnly();   // 관리자 22: 공급 기한 사례만
            else if (java.util.Arrays.asList(args).contains("undo")) new Scenario(ctx).runUndoOnly();   // 관리자 24: 출발 전 되돌리기 사례만
            else if (java.util.Arrays.asList(args).contains("ops")) new Scenario(ctx).runOpsOnly();   // 1차 마무리 화면: 찾은 상품·웹훅 검토 사례만 (IM-906 A)
            else new Scenario(ctx).run();
        } finally {
            ctx.close();
        }
    }

    /** 테스트 출력 폴더(build/classes/java/test)의 클래스는 검색하지 않음: 테스트 설정의 고정 시계·Testcontainers가 끼지 않게 */
    static final class TestClassExclude extends TypeExcludeFilter {
        @Override
        public boolean match(MetadataReader r, MetadataReaderFactory f) throws IOException {
            return r.getResource().getURL().toString().contains("/classes/java/test/");
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof TestClassExclude;
        }

        @Override
        public int hashCode() {
            return TestClassExclude.class.hashCode();
        }
    }

    /** 원천으로 직접 넘긴다. @TestConfiguration이라 테스트 컨텍스트의 컴포넌트 검색에는 끼지 않는다 (전에는 @Configuration이라 모든 테스트에 시계가 둘이 됨) */
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @Bean
        @Primary
        MovableClock demoClock() {
            return new MovableClock(Instant.now());
        }
    }

    /** 옮길 수 있는 시계 (KST) */
    static final class MovableClock extends Clock {
        private volatile Instant now;
        private final ThreadLocal<Instant> local;

        MovableClock(Instant now) {
            this(now, false);
        }

        MovableClock(Instant now, boolean perThread) {
            this.now = now;
            local = perThread ? ThreadLocal.withInitial(() -> now) : null;
        }

        void set(LocalDateTime t) {
            if (local == null) now = t.atZone(KST).toInstant();
            else local.set(t.atZone(KST).toInstant());
        }

        @Override
        public ZoneId getZone() {
            return KST;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return local == null ? now : local.get();
        }
    }

    record Member(long id, String name, String phone, OrderCreateRequest.Address address) {}

    /** 한 주문의 상태: 앞 일이 만든 번호를 뒤 일이 쓴다 */
    static final class Order {
        final Member member;
        final SalesChannel channel;
        String orderNo;
        long orderId;
        boolean failed;
        /** 결제 예외 사례 (IM-564 A): null 보통, UNKNOWN 결과 불명 결제 */
        String mode;
        String pgKey;
        /** 정해진 상품만 살 때 (IM-592 A): null이면 고정 난수로 고름 */
        List<OrderCreateRequest.Line> fixedLines;

        Order(Member member, SalesChannel channel) {
            this.member = member;
            this.channel = channel;
        }
    }

    record Event(LocalDateTime at, int seq, String what, Order order, Consumer<Order> action, boolean required) {}

    /** 박스 하나의 신고 가액 한도 (DeclaredValues.CARRIER_LIMIT, 구현 IM-872 A). 데모 주문은 한 박스에 담으므로 상품 값 합계를 여기에 맞춘다 */
    static final long BOX_LIMIT = 3_000_000;

    static final class Scenario {
        final JdbcTemplate jdbc;
        final MovableClock clock;
        final OrderCreateService orders;
        final PaymentService payments;
        final WarehouseWorkService work;
        final com.shop.delivery.service.WarehouseUndoService undo;
        final DeliveryCompletionService completion;
        final PurchaseConfirmService confirms;
        final OrderCancelService cancels;
        final OrderHoldService holds;
        final ConsumerWithdrawalReturnService returns;
        final NotificationSender sender;
        final FakePgClient pg;
        final RefundProcessor refunds;
        final PaymentBatchService paymentBatch;
        final StocktakeService stocktake;
        final InventoryReconService recon;
        final StockTransferService transfers;
        final SetConversionService sets;
        final com.shop.product.service.StyleAdminService styles;
        final com.shop.product.service.PriceChangeService prices;
        final com.shop.product.service.PriceBatchService priceBatch;
        final com.shop.delivery.service.WaybillShortageService shortages;
        final com.shop.payment.service.PgWebhookService webhooks;
        boolean defectiveReturned;
        final Random rnd = new Random(20261216);
        final List<Event> events = new ArrayList<>();
        final Map<String, Integer> done = new LinkedHashMap<>();
        int seq;
        /** 지금부터 더하는 일은 관리자 화면에 꼭 있어야 하는 사례인가. 하나라도 건너뛰면 끝에 실패로 알린다 */
        boolean required;
        final List<String> missing = new ArrayList<>();

        Scenario(ConfigurableApplicationContext c) {
            jdbc = c.getBean(JdbcTemplate.class);
            clock = c.getBean(MovableClock.class);
            orders = c.getBean(OrderCreateService.class);
            payments = c.getBean(PaymentService.class);
            work = c.getBean(WarehouseWorkService.class);
            undo = c.getBean(com.shop.delivery.service.WarehouseUndoService.class);
            completion = c.getBean(DeliveryCompletionService.class);
            confirms = c.getBean(PurchaseConfirmService.class);
            cancels = c.getBean(OrderCancelService.class);
            holds = c.getBean(OrderHoldService.class);
            returns = c.getBean(ConsumerWithdrawalReturnService.class);
            sender = c.getBean(NotificationSender.class);
            pg = c.getBean(FakePgClient.class);
            refunds = c.getBean(RefundProcessor.class);
            paymentBatch = c.getBean(PaymentBatchService.class);
            stocktake = c.getBean(StocktakeService.class);
            recon = c.getBean(InventoryReconService.class);
            transfers = c.getBean(StockTransferService.class);
            sets = c.getBean(SetConversionService.class);
            styles = c.getBean(com.shop.product.service.StyleAdminService.class);
            prices = c.getBean(com.shop.product.service.PriceChangeService.class);
            priceBatch = c.getBean(com.shop.product.service.PriceBatchService.class);
            shortages = c.getBean(com.shop.delivery.service.WaybillShortageService.class);
            webhooks = c.getBean(com.shop.payment.service.PgWebhookService.class);
        }

        void run() {
            Long n = jdbc.queryForObject("SELECT COUNT(*) FROM ORD_ORDER", Long.class);
            if (n != null && n > 0) throw new IllegalStateException("주문이 이미 " + n + "건 있습니다. 빈 DB에 demoSeed 뒤 한 번만 돌리세요.");
            List<Member> members = members();
            if (members.size() < 5) throw new IllegalStateException("주문할 수 있는 데모 회원이 모자랍니다. demo.sql을 다시 만들고 demoSeed를 돌리세요.");
            LocalDateTime now = LocalDateTime.now(KST).truncatedTo(ChronoUnit.MINUTES).minusMinutes(5);
            LocalDate today = now.toLocalDate();
            int k = 0;
            for (int d = DAYS; d >= 0; d--) {
                LocalDate day = today.minusDays(d);
                int perDay = d == 0 ? 4 : (rnd.nextInt(10) < 3 ? 2 : 1);
                for (int i = 0; i < perDay; i++) {
                    LocalDateTime at = day.atTime(9 + rnd.nextInt(12), rnd.nextInt(60));
                    if (at.isAfter(now.minusMinutes(40))) at = now.minusMinutes(40 + i * 7L);
                    plan(members.get(k++ % members.size()), at, d, i, now);
                }
            }
            required = true;
            exceptions(members, today);
            stockCases(today, now);
            moveCases(members, today, now);
            productCases(today, now);
            supplyCases(members, today);
            undoCases(members, now);
            opsCases(members, now);
            play(now);
        }

        /** 기존 사본 DB에 결제 예외 3건만 추가: ./gradlew demoOrders --args=exceptions. 재실행하면 주문도 추가된다. */
        void runExceptionsOnly() {
            List<Member> members = members();
            if (members.size() < 4) throw new IllegalStateException("결제 예외용 데모 회원이 4명 이상 필요합니다.");
            LocalDateTime now = LocalDateTime.now(KST).truncatedTo(ChronoUnit.MINUTES).minusMinutes(5);
            required = true;
            exceptions(members, now.toLocalDate());
            play(now);
        }

        /** 출발 전 되돌리기 사례만 (관리자 24 IM-812 A): 이미 데모 주문이 있는 로컬 DB에 ./gradlew demoOrders --args=undo 로 한 번 */
        void runUndoOnly() {
            List<Member> members = members();
            LocalDateTime now = LocalDateTime.now(KST).truncatedTo(ChronoUnit.MINUTES).minusMinutes(5);
            required = true;
            undoCases(members, now);
            play(now);
        }

        /**
         * 출발 전 되돌리기 사례 (관리자 24 IM-812 A): 작업 지시 → 출고 생성 → 첫 박스 송장 발번·포장 확인까지 하고 출발하지 않은 회원 주문 2건.
         * a는 출발 대기로 하루 넘게 둠(출발 대기 정체 24시간), b는 출발 전 취소를 요청하고 5시간 둠(취소 확인 지연 4시간, 배송지 변경 사유).
         */
        void undoCases(List<Member> members, LocalDateTime now) {
            Order a = new Order(members.get(7 % members.size()), SalesChannel.PC);
            LocalDateTime at = now.minusHours(30);
            add(at, "주문", a, x -> create(x, true));
            add(at.plusHours(2), "출발 대기까지", a, this::packOnly);

            Order b = new Order(members.get(8 % members.size()), SalesChannel.APP);
            at = now.minusHours(9);
            add(at, "주문", b, x -> create(x, true));
            add(at.plusHours(2), "출발 대기까지", b, this::packOnly);
            add(now.minusHours(5), "출발 전 취소 요청", b, x -> ActorContext.runAs(WORKER, () -> undo.requestCancel(shipmentOf(x), "ADDRESS_CHANGED",
                    "고객이 전화로 배송지를 바꿔 달라고 함 (데모)")));
        }

        /** 운영 처리 사례만 (IM-906 A): 이미 데모 주문이 있는 로컬 DB에 ./gradlew demoOrders --args=ops 로 한 번 */
        void runOpsOnly() {
            List<Member> members = members();
            LocalDateTime now = LocalDateTime.now(KST).truncatedTo(ChronoUnit.MINUTES).minusMinutes(5);
            required = true;
            opsCases(members, now);
            play(now);
        }

        /**
         * 1차 마무리 화면 데모 (IM-906 A).
         * a: 배송 완료 뒤 창고 포장 누락으로 미수령 1개를 확정한 회원 주문 (출고 상세의 [찾은 상품 되돌리기]).
         * b: 결제된 주문의 결제번호로 다른 거래 번호가 든 웹훅을 받아 대상 불일치 → 운영 검토 필요 (결제 메뉴의 [웹훅 검토] 탭)
         */
        void opsCases(List<Member> members, LocalDateTime now) {
            Order a = new Order(members.get(9 % members.size()), SalesChannel.PC);
            LocalDateTime at = now.minusDays(3);
            add(at, "주문", a, x -> create(x, true));
            add(at.plusHours(3), "출고", a, this::ship);
            add(at.plusDays(1), "배송 완료", a, this::deliver);
            add(at.plusDays(1).plusHours(4), "미수령 확정", a, x -> ActorContext.runAs(WORKER, () -> {
                long w = waybills(x).getFirst();
                long item = jdbc.queryForObject("SELECT MIN(SHIPMENT_REQUEST_ITEM_ID) FROM DLV_SHIPMENT_WAYBILL_ITEM WHERE SHIPMENT_WAYBILL_ID = ?", Long.class, w);
                shortages.confirm(w, List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(item, 1, "WAREHOUSE_OMISSION", 0, null)),
                        "고객 전화: 박스에 상품 1개가 빠져 있음, 창고 포장 기록 확인 (데모)");
            }));

            Order b = new Order(members.get(10 % members.size()), SalesChannel.APP);
            at = now.minusHours(6);
            add(at, "주문", b, x -> create(x, true));
            add(at.plusHours(1), "웹훅 대상 불일치", b, x -> {
                String paymentNo = jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", String.class, x.orderId);
                Map<String, Object> body = Map.of("eventType", "PAYMENT_STATUS_CHANGED", "createdAt", LocalDateTime.now(clock).atZone(KST).toOffsetDateTime().toString(),
                        "data", Map.of("paymentKey", "demo-mismatch-" + paymentNo, "orderId", paymentNo, "status", "DONE"));
                webhooks.receive("TOSS_PAYMENTS", body, new com.shop.payment.service.PgWebhookService.Transmission("demo-" + paymentNo, 0, "127.0.0.1"));
                webhooks.processInbox();
            });
        }

        /** 작업 지시 → 출고 생성 → 박스 하나 송장 발번·포장 확인 (출발 확정은 하지 않음) */
        void packOnly(Order o) {
            ActorContext.runAs(WORKER, () -> {
                long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ? AND SHIPMENT_REQUEST_STATUS_CD = 'READY'",
                        Long.class, o.orderId);
                var r = work.release(req);
                if (!r.done()) throw new IllegalStateException("작업 지시 막힘: " + r.blockedReasonCd());
                ShipmentRow s = work.createShipment(List.of(req));
                List<PackLine> box = jdbc.query("SELECT SHIPMENT_REQUEST_ITEM_ID, REQUEST_QTY FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?"
                                + " AND BUNDLE_DELIVERY_YN = 'Y' ORDER BY SHIPMENT_REQUEST_ITEM_ID",
                        (rs, i) -> new PackLine(rs.getLong(1), rs.getInt(2)), req);
                if (box.isEmpty()) throw new IllegalStateException("묶어 담을 줄이 없음");
                IssuedWaybill w = work.issueWaybill(s.shipmentId, box, "MEDIUM");
                work.verifyPack(w.waybillId(), "BARCODE_SCAN");
            });
        }

        long shipmentOf(Order o) {
            return jdbc.queryForObject("SELECT DISTINCT w.SHIPMENT_ID FROM DLV_SHIPMENT_WAYBILL w JOIN DLV_SHIPMENT_WAYBILL_ITEM wi ON wi.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID"
                    + " JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID"
                    + " JOIN DLV_SHIPMENT_REQUEST r ON r.SHIPMENT_REQUEST_ID = ri.SHIPMENT_REQUEST_ID WHERE r.ORDER_ID = ?", Long.class, o.orderId);
        }

        /** 공급 기한 사례만 (관리자 22 IM-794 A): 이미 데모 주문이 있는 로컬 DB에 ./gradlew demoOrders --args=supply 로 한 번 */
        void runSupplyOnly() {
            List<Member> members = members();
            LocalDateTime now = LocalDateTime.now(KST).truncatedTo(ChronoUnit.MINUTES).minusMinutes(5);
            required = true;
            supplyCases(members, now.toLocalDate());
            play(now);
        }

        void play(LocalDateTime now) {
            events.sort(Comparator.comparing(Event::at).thenComparingInt(Event::seq));
            for (Event e : events) {
                if (e.order().failed && !e.what().equals("주문")) continue;
                clock.set(e.at());
                try {
                    e.action().accept(e.order());
                    done.merge(e.what(), 1, Integer::sum);
                } catch (RuntimeException ex) {
                    System.out.printf("건너뜀 %s %s %s: %s%n", e.at(), e.what(), e.order().orderNo, message(ex));
                    if (e.required()) missing.add(e.what() + " (" + e.order().orderNo + "): " + message(ex));
                    if (!e.what().equals("반품 확인") && !e.what().equals("구매 확정")) e.order().failed = true;   // 뒤 단계는 건너뜀
                }
                deliverNotifications();
            }
            clock.set(now);
            deliverNotifications();
            System.out.println("데모 주문: " + done);
            System.out.println(jdbc.queryForList("SELECT ORDER_STATUS_CD, COUNT(*) N FROM ORD_ORDER GROUP BY ORDER_STATUS_CD ORDER BY 1"));
            // 조용히 지나가면 발표 화면의 칸이 0건으로 보인다. 만든 것은 되돌리지 않고 실패로 끝내 알린다
            if (!missing.isEmpty()) throw new IllegalStateException("꼭 있어야 하는 데모 사례 " + missing.size() + "개를 만들지 못했습니다: " + String.join(" / ", missing));
        }

        /** 주문 하나의 일정. d = 오늘부터 며칠 전 */
        void plan(Member m, LocalDateTime at, int d, int i, LocalDateTime now) {
            SalesChannel ch = SalesChannel.values()[rnd.nextInt(3)];
            Order o = new Order(m, ch);
            boolean pending = (d == 2 && i == 0) || (d == 0 && i == 3);   // 결제하지 않은 주문 (이틀 전 것은 결제 만료 배치가 만료로)
            add(at, "주문", o, x -> create(x, !pending));
            if (pending) return;
            int r = rnd.nextInt(100);
            LocalDateTime ship = workday(at.toLocalDate().plusDays(1)).atTime(15, 0);
            LocalDateTime delivered = workday(ship.toLocalDate().plusDays(1)).atTime(11 + rnd.nextInt(7), rnd.nextInt(60));
            if (d == 0) {
                if (i == 1) add(at.plusMinutes(20), "보류", o, this::hold);                     // 오늘: 결제 확인 보류 중
                if (i == 2) add(at.plusMinutes(15), "배송지 변경", o, this::changeAddress);    // 오늘: 고객 전화로 배송지 변경
                return;
            }
            if (r < 8) {   // 고객이 출고 전에 취소
                add(at.plusMinutes(30 + rnd.nextInt(90)), "고객 취소", o, this::cancel);
                return;
            }
            if (d == 3 && i == 0) {   // 보류했다가 확인 뒤 해제
                add(at.plusMinutes(40), "보류", o, this::hold);
                add(at.plusHours(4), "보류 해제", o, this::release);
            }
            if (!ship.isBefore(now)) return;
            add(ship, "출고", o, this::ship);
            if (!delivered.isBefore(now) || d <= 3) return;   // 최근 3일 안 주문은 배송 중으로 남김
            add(delivered, "배송 완료", o, this::deliver);
            LocalDateTime later = delivered.plusDays(2).withHour(10 + rnd.nextInt(10));
            if (r < 28 && later.isBefore(now)) {   // 단순 변심 반품 (배송 완료 7일 안 접수, 창고 도착 일자 = 환불 기산일)
                add(later, "반품 확인", o, x -> withdraw(x, delivered.plusDays(1)));
            } else if (r < 70 && later.plusDays(1).isBefore(now)) {
                add(later.plusDays(1), "구매 확정", o, this::confirm);
            }
        }

        /**
         * 공급 기한 사례 (관리자 22 IM-794 A): 결제만 하고 창고 작업을 하지 않은 회원 주문 3건.
         * 영업일 5일 전 결제 2건(기한 지남: 작업 지시 전, 주문 보류로 출고 요청 보류)과 영업일 3일 전 결제 1건(오늘 기한: 작업 지시 전).
         * 공휴일은 세지 않으므로 공휴일이 끼면 시점이 하루 밀릴 수 있다(서버는 영업일 달력으로 기한을 정함).
         */
        void supplyCases(List<Member> members, LocalDate today) {
            Order a = new Order(members.get(4 % members.size()), SalesChannel.PC);
            LocalDateTime at = workdaysBefore(today, 5).atTime(11, 5);
            add(at, "주문", a, x -> create(x, true));

            Order b = new Order(members.get(5 % members.size()), SalesChannel.MOBILE_WEB);
            at = workdaysBefore(today, 5).atTime(13, 40);
            add(at, "주문", b, x -> create(x, true));
            add(at.plusMinutes(25), "보류", b, this::hold);

            Order c = new Order(members.get(6 % members.size()), SalesChannel.APP);
            at = workdaysBefore(today, 3).atTime(10, 15);
            add(at, "주문", c, x -> create(x, true));
        }

        static LocalDate workdaysBefore(LocalDate d, int n) {
            while (n > 0) {
                d = d.minusDays(1);
                if (d.getDayOfWeek().getValue() < 6) n--;
            }
            return d;
        }

        /** 결제 예외 사례 3건 (IM-564 A). 어제·그제·사흘 전 */
        void exceptions(List<Member> members, LocalDate today) {
            Order a = new Order(members.get(1), SalesChannel.APP);
            a.mode = "UNKNOWN";
            LocalDateTime at = today.minusDays(1).atTime(10, 20);
            add(at, "주문", a, x -> create(x, true));
            add(at.plusMinutes(3), "결과 불명 조회", a, this::inquireUntilLimit);

            Order b = new Order(members.get(2), SalesChannel.PC);
            at = today.minusDays(2).atTime(14, 10);
            add(at, "주문", b, x -> create(x, true));
            add(at.plusMinutes(40), "취소 재시도 한도", b, this::cancelFailing);

            Order c = new Order(members.get(3), SalesChannel.MOBILE_WEB);
            at = today.minusDays(3).atTime(16, 30);
            add(at, "주문", c, x -> create(x, true));
            add(at.plusMinutes(50), "취소 결과 불명", c, this::cancelUnknown);
        }

        /** 재고 사례 (IM-585 A). 주문과 상관없는 일이라 빈 Order를 하나씩 넘긴다 */
        void stockCases(LocalDate today, LocalDateTime now) {
            stockEvent(today.minusDays(4).atTime(10, 30), now, "현장 발견·실사 조정", () -> {
                long stock = stockAt(40);
                long ex = stocktake.registerFieldDiscovery(stock, WAREHOUSE, "보관 랙 A-03 선반에서 소매가 찢어진 1장 발견 (데모)").exception().stockExceptionId;
                Map<String, Object> q = jdbc.queryForMap("SELECT NORMAL_QTY, DEFECTIVE_QTY FROM INV_STOCK WHERE STOCK_ID = ?", stock);
                stocktake.adjust(ex, new StocktakeService.AdjustRequest(-1, 0, "DAMAGE", ((Number) q.get("NORMAL_QTY")).intValue(),
                        ((Number) q.get("DEFECTIVE_QTY")).intValue(), "수선할 수 없어 폐기, 판매 수량에서 뺌 (데모)", null));
            });
            stockEvent(today.minusDays(2).atTime(16, 10), now, "현장 발견", () ->
                    stocktake.registerFieldDiscovery(stockAt(120), WAREHOUSE, "랙 뒤에서 1장 발견 (데모)"));
            stockEvent(today.minusDays(1).atTime(11, 40), now, "현장 발견", () ->
                    stocktake.registerFieldDiscovery(stockAt(200), WAREHOUSE, "선반 수량이 장부보다 2장 적음, 다시 세는 중 (데모)"));
            stockEvent(today.minusDays(1).atTime(21, 0), now, "해제가 빠진 확보", this::missRelease);
            for (int d = 3; d >= 0; d--) {
                LocalDateTime at = today.minusDays(d).atTime(1, 0);
                events.add(new Event(at, seq++, "재고 대사", new Order(null, null), x -> recon.recon(), required));
            }
        }

        // ================================================================ 상품 검수 사례 (관리자 07, IM-599 A)

        static final Actor MD = Actor.admin(7);         // 김하늘 MD (브랜드 1)
        static final Actor APPROVER = Actor.admin(9);   // 박서준 가격 결재 (검수 승인 권한)
        static final long BRAND_MW = 1, SEASON_27SS = 4, CARDIGAN = 27, NAVY = 3, CREAM = 2, BLACK = 1;

        /** 작성 중(실측 빠짐)·검수 요청(최초 가격 반영됨, 승인 가능)·반려 3개. 검수는 MD 김하늘, 승인·반려는 박서준 */
        void productCases(LocalDate today, LocalDateTime now) {
            LocalDateTime sale = today.plusDays(21).atTime(10, 0);
            stockEvent(today.minusDays(3).atTime(10, 0), now, "상품 작성 중", MD, () -> {
                var c = styles.create(7, BRAND_MW, SEASON_27SS, basic("Wool Cable Cardigan", sale));
                var color = styles.addColor(7, c.styleId(), color(NAVY, "Navy"));
                for (String size : List.of("S", "M", "L")) styles.addSku(7, color.id(), sku(size));
                styles.updateContent(7, c.styleId(), content(0, null));   // 실측을 넣지 않음
            });
            stockEvent(today.minusDays(2).atTime(11, 0), now, "상품 검수 요청", MD, () -> {
                long id = complete("Merino Crew Cardigan", CREAM, "Cream", sale);
                LocalDateTime start = LocalDateTime.now(clock).plusMinutes(1);
                prices.create(7, new com.shop.product.service.PriceChangeService.CreateInput("최초 가격 (데모)", null, List.of(
                        new com.shop.product.service.PriceChangeService.Line("LIST_PRICE", id, null, null, java.math.BigDecimal.valueOf(129_000), start, null, "INITIAL"),
                        new com.shop.product.service.PriceChangeService.Line("SALE_PRICE", id, null, null, java.math.BigDecimal.valueOf(129_000), start, null, "INITIAL")), null));
                clock.set(start.plusMinutes(1));
                priceBatch.applyPrices();
                styles.requestInspection(7, id, rowVersion(id));
            });
            long[] rejected = new long[1];
            stockEvent(today.minusDays(1).atTime(14, 0), now, "상품 검수 요청", MD, () -> {
                rejected[0] = complete("Linen Blend Cardigan", BLACK, "Black", sale);
                styles.requestInspection(7, rejected[0], rowVersion(rejected[0]));
            });
            stockEvent(today.minusDays(1).atTime(16, 30), now, "상품 반려", APPROVER, () ->
                    styles.reject(9, rejected[0], "고시 세탁방법이 세탁 기호와 다릅니다. 손세탁으로 맞춰 주세요 (데모)"));
        }

        /** 검수에 필요한 항목을 모두 채운 판매 등록 단계 스타일 */
        long complete(String name, long colorId, String colorNm, LocalDateTime sale) {
            var c = styles.create(7, BRAND_MW, SEASON_27SS, basic(name, sale));
            var color = styles.addColor(7, c.styleId(), color(colorId, colorNm));
            for (String size : List.of("S", "M", "L")) styles.addSku(7, color.id(), sku(size));
            styles.updateContent(7, c.styleId(), content(0, """
                    {"S": {"TOTAL_LENGTH": 62, "CHEST_WIDTH": 50, "SLEEVE_LENGTH": 58}, "M": {"TOTAL_LENGTH": 64, "CHEST_WIDTH": 53, "SLEEVE_LENGTH": 60},
                     "L": {"TOTAL_LENGTH": 66, "CHEST_WIDTH": 56, "SLEEVE_LENGTH": 62}}"""));
            styles.changeStage(7, c.styleId(), rowVersion(c.styleId()), "SALES_REGISTRATION");
            return c.styleId();
        }

        long rowVersion(long styleId) {
            return jdbc.queryForObject("SELECT ROW_VER FROM PRD_STYLE WHERE STYLE_ID = ?", Long.class, styleId);
        }

        static com.shop.product.service.StyleAdminService.Basic basic(String name, LocalDateTime sale) {
            return new com.shop.product.service.StyleAdminService.Basic(name, CARDIGAN, "UNISEX", null, null, null, null, 7L, sale, null, null,
                    null, null, null);
        }

        static com.shop.product.service.StyleAdminService.ColorInput color(long colorId, String nm) {
            return new com.shop.product.service.StyleAdminService.ColorInput(colorId, null, nm, null, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, null);
        }

        static com.shop.product.service.StyleAdminService.SkuInput sku(String size) {
            return new com.shop.product.service.StyleAdminService.SkuInput(size, null, null, null, null, null, null, null, null, null, null, null,
                    null, null);
        }

        static com.shop.product.service.StyleAdminService.ContentInput content(long rv, String measurement) {
            return new com.shop.product.service.StyleAdminService.ContentInput(rv, "MONOWAVE Co., Ltd.", null, "[\"KR\"]", null,
                    "{\"소재\": \"울 100%\", \"색상\": \"상품 컬러와 같음\", \"치수\": \"S, M, L\", \"세탁방법\": \"드라이클리닝\"}",
                    "[\"DRY_CLEAN\", \"DO_NOT_BLEACH\"]", measurement, null, null, null, null, null, null, null, null, null, null, "Y", "N", "Y",
                    "{\"CLOSURE_TYPE\": \"BUTTON\"}", "Soft cardigan for layering (demo)", null, null, "[\"cardigan\", \"knit\"]", null, null);
        }

        void stockEvent(LocalDateTime at, LocalDateTime now, String what, Runnable action) {
            stockEvent(at, now, what, WORKER, action);
        }

        void stockEvent(LocalDateTime at, LocalDateTime now, String what, Actor actor, Runnable action) {
            if (at.isBefore(now)) events.add(new Event(at, seq++, what, new Order(null, null), x -> ActorContext.runAs(actor, action::run), required));
        }

        /** 창고 이동 5건과 세트 처리 3건 (IM-592 A). 등록·출발은 부산 담당, 도착 검수·접수 종료는 이천 담당 */
        void moveCases(List<Member> members, LocalDate today, LocalDateTime now) {
            // 완료: 열흘 전 출발, 이틀 뒤 전량 도착
            long[] done = new long[1];
            stockEvent(today.minusDays(10).atTime(10, 0), now, "이동 등록·출발", BUSAN_WORKER, () -> done[0] = send(0, 12, 12, today.minusDays(8)));
            stockEvent(today.minusDays(8).atTime(11, 0), now, "이동 도착·종료", () -> {
                transfers.arrive(done[0], 11, 1, key());
                transfers.close(done[0]);
            });
            // 분실 정리 대기: 출발 10, 도착 9에서 접수를 닫음
            long[] lost = new long[1];
            stockEvent(today.minusDays(7).atTime(10, 0), now, "이동 등록·출발", BUSAN_WORKER, () -> lost[0] = send(1, 10, 10, today.minusDays(5)));
            stockEvent(today.minusDays(5).atTime(14, 0), now, "이동 도착·종료", () -> {
                transfers.arrive(lost[0], 9, 0, key());
                transfers.close(lost[0]);
            });
            // 도착 기한 지남: 나흘 전 8장 중 5장만 도착 (재고 대사가 감시 신호 예외도 만듦, IM-298 A)
            long[] late = new long[1];
            stockEvent(today.minusDays(5).atTime(9, 30), now, "이동 등록·출발", BUSAN_WORKER, () -> late[0] = send(2, 10, 8, today.minusDays(3)));
            stockEvent(today.minusDays(4).atTime(16, 0), now, "이동 도착 일부", () -> transfers.arrive(late[0], 5, 0, key()));
            // 이동 중: 이천 품절 상품을 부산 재고로 산 주문이 실려 있음
            LocalDateTime buy = now.minusHours(30);
            Order o = new Order(members.get(0), SalesChannel.PC);
            add(buy, "주문", o, x -> {
                x.fixedLines = List.of(new OrderCreateRequest.Line(busanOnlySku(), 2));
                create(x, true);
            });
            stockEvent(now.minusHours(5), now, "이동 등록·출발", BUSAN_WORKER, () -> {
                long id = transfers.register(busanOnlySku(), BUSAN, WAREHOUSE, 10, today.plusDays(1)).inboundPlanId();
                if (transfers.dispatch(id, 10).moved().isEmpty()) throw new IllegalStateException("걸린 확보가 실리지 않음");
            });
            // 출발 전
            stockEvent(now.minusHours(2), now, "이동 등록", BUSAN_WORKER, () -> transfers.register(busanSku(3), BUSAN, WAREHOUSE, 15, today.plusDays(3)));

            long[] set = {0};
            String wrong = key();
            stockEvent(today.minusDays(6).atTime(10, 20), now, "세트 풀기", () -> {
                set[0] = jdbc.queryForObject("SELECT SKU_ID FROM INV_STOCK WHERE STYLE_COMPOSITION_TYPE_CD = 'SET' ORDER BY SKU_ID LIMIT 1", Long.class);
                sets.convert(SetConversionService.Kind.BREAKDOWN, set[0], WAREHOUSE, 3, wrong);
            });
            stockEvent(today.minusDays(6).atTime(11, 5), now, "세트 정정", () -> sets.correct(wrong, 2, "실제로는 2세트만 풂 (데모)"));
            stockEvent(today.minusDays(3).atTime(15, 0), now, "세트 풀기", () -> sets.convert(SetConversionService.Kind.BREAKDOWN, set[0], WAREHOUSE, 2, key()));
            stockEvent(today.minusDays(2).atTime(15, 0), now, "세트 되묶기", () -> sets.convert(SetConversionService.Kind.ASSEMBLY, set[0], WAREHOUSE, 1, key()));
        }

        long send(int n, int planned, int shipped, LocalDate plannedDt) {
            long id = transfers.register(busanSku(n), BUSAN, WAREHOUSE, planned, plannedDt).inboundPlanId();
            transfers.dispatch(id, shipped);
            return id;
        }

        /** 부산 재고가 있는 n번째 SKU (이천 재고도 있는 것) */
        long busanSku(int n) {
            return jdbc.queryForObject("SELECT SKU_ID FROM INV_STOCK WHERE WAREHOUSE_ID = ? ORDER BY STOCK_ID LIMIT 1 OFFSET " + n, Long.class, BUSAN);
        }

        /** 부산에만 재고가 있는 SKU: demo_sql.py가 재고가 있는 부산 행의 마지막에 넣은 이천 품절 상품 (그 뒤는 수량 0 행, 구현 IM-620 A) */
        long busanOnlySku() {
            return jdbc.queryForObject("SELECT SKU_ID FROM INV_STOCK WHERE WAREHOUSE_ID = ? AND FIRST_GENERAL_ORDERABLE_AT IS NOT NULL ORDER BY STOCK_ID DESC LIMIT 1", Long.class, BUSAN);
        }

        /** 이천 정상 수량이 넉넉한 현재고 중 n번째 */
        long stockAt(int n) {
            return jdbc.queryForObject("SELECT STOCK_ID FROM INV_STOCK WHERE WAREHOUSE_ID = ? AND AVAILABLE_QTY >= 10 ORDER BY STOCK_ID LIMIT 1 OFFSET " + n,
                    Long.class, WAREHOUSE);
        }

        /** 취소한 주문의 확보 1행을 할당으로 되돌림: 현재고 할당 수량은 이미 줄어 있어 내부 대사 ②가 차이를 찾는다 (데모용으로만 DB를 직접 고침) */
        void missRelease() {
            long id = jdbc.queryForObject("SELECT STOCK_COMMITMENT_ID FROM INV_STOCK_COMMITMENT WHERE STOCK_COMMITMENT_STATUS_CD = 'CLOSED'"
                    + " AND RELEASE_REASON_CD IN ('ORDER_CANCELED', 'SHIPMENT_REQUEST_CANCELED') AND SHIPPED_QTY = 0 AND RELEASED_QTY = COMMITTED_QTY"
                    + " ORDER BY STOCK_COMMITMENT_ID DESC LIMIT 1", Long.class);
            jdbc.update("UPDATE INV_STOCK_COMMITMENT SET STOCK_COMMITMENT_STATUS_CD = 'ALLOCATED', RELEASED_QTY = 0, RELEASE_REASON_CD = NULL,"
                    + " LAST_RELEASED_AT = NULL, CLOSED_AT = NULL WHERE STOCK_COMMITMENT_ID = ?", id);
        }

        /** PG가 계속 응답하지 않아 결과 불명 조회 배치가 한도에 닿아 예외 처리함으로 */
        void inquireUntilLimit(Order o) {
            pg.prepareInquiry(o.pgKey, r -> { throw new PgUnknownResultException("timeout (데모)"); });
            for (int i = 0; i < 30 && !open("SELECT pr.MANUAL_CHECK_REQUIRED_YN FROM PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID"
                    + " WHERE p.ORDER_ID = ?", o.orderId); i++) {
                LocalDateTime next = jdbc.queryForObject("SELECT NEXT_INQUIRY_AT FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'UNKNOWN'",
                        LocalDateTime.class, o.orderId);
                if (next == null) break;
                clock.set(next.plusSeconds(1));
                paymentBatch.inquireUnknownApprovals();
            }
            if (!open("SELECT pr.MANUAL_CHECK_REQUIRED_YN FROM PAY_PAYMENT_PROCESSING pr JOIN PAY_PAYMENT p ON p.PAYMENT_ID = pr.PAYMENT_ID WHERE p.ORDER_ID = ?",
                    o.orderId)) throw new IllegalStateException("결과 불명 결제가 예외로 올라가지 않음");
        }

        /** 고객 취소 뒤 카드사 오류가 이어져 재시도 한도 → 취소 행 예외 */
        void cancelFailing(Order o) {
            String cno = paymentNo(o) + "-C001";
            pg.prepareCancel(cno, r -> { throw new PgDeclinedException("PROVIDER_ERROR", "카드사 일시 오류 (데모)"); });
            cancel(o);
            for (int i = 0; i < 10 && !cancelOpen(cno); i++) {
                LocalDateTime next = jdbc.queryForObject("SELECT NEXT_RETRY_AT FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", LocalDateTime.class, cno);
                if (next != null) clock.set(next.plusSeconds(1));
                refunds.retryCancel(cancelId(cno));
            }
            if (!cancelOpen(cno)) throw new IllegalStateException("실패 취소가 예외로 올라가지 않음");
        }

        /** 고객 취소 요청에 PG 응답이 없고 조회도 계속 처리 중 → 조회 한도 → 취소 행 예외 */
        void cancelUnknown(Order o) {
            String cno = paymentNo(o) + "-C001";
            pg.prepareCancel(cno, r -> { throw new PgUnknownResultException("timeout (데모)"); });
            pg.prepareCancelInquiry(cno, r -> new PgCancel("IN_PROGRESS", null, 0, null, 0, 0, 0, null, null));
            cancel(o);
            for (int i = 0; i < 30 && !cancelOpen(cno); i++) {
                LocalDateTime next = jdbc.queryForObject("SELECT NEXT_INQUIRY_AT FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", LocalDateTime.class, cno);
                if (next != null) clock.set(next.plusSeconds(1));
                refunds.inquireCancel(cancelId(cno));
            }
            if (!cancelOpen(cno)) throw new IllegalStateException("결과 불명 취소가 예외로 올라가지 않음");
        }

        String paymentNo(Order o) {
            return jdbc.queryForObject("SELECT PAYMENT_NO FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", String.class, o.orderId);
        }

        long cancelId(String cancelNo) {
            return jdbc.queryForObject("SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE CANCEL_NO = ?", Long.class, cancelNo);
        }

        boolean cancelOpen(String cancelNo) {
            return open("SELECT d.MANUAL_CHECK_REQUIRED_YN FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID"
                    + " WHERE c.CANCEL_NO = ?", cancelNo);
        }

        boolean open(String sql, Object arg) {
            List<String> v = jdbc.queryForList(sql, String.class, arg);
            return !v.isEmpty() && "Y".equals(v.get(0));
        }

        void add(LocalDateTime at, String what, Order o, Consumer<Order> action) {
            events.add(new Event(at, seq++, what, o, action, required));
        }

        static LocalDate workday(LocalDate d) {
            while (d.getDayOfWeek().getValue() >= 6) d = d.plusDays(1);
            return d;
        }

        // ---------------------------------------------------------------- 일

        void create(Order o, boolean pay) {
            long member = o.member.id();
            for (int attempt = 0; attempt < 6; attempt++) {
                List<OrderCreateRequest.Line> picked = o.fixedLines != null ? o.fixedLines : lines();
                try {
                    List<OrderCreateRequest.Line> lines = underBoxLimit(o, picked);
                    var q = quote(o, lines);
                    String os = switch (o.channel) {
                        case PC -> rnd.nextBoolean() ? "WINDOWS" : "MACOS";
                        case MOBILE_WEB, APP -> rnd.nextBoolean() ? "IOS" : "ANDROID";
                    };
                    var req = new OrderCreateRequest("CART", os, lines, q.paymentAmt(), o.member.address(), q.appliedTermsVer());
                    o.orderNo = ActorContext.callAs(Actor.member(member), () -> orders.create(member, o.channel, key(), "211.36.142.8", req)).orderNo();
                    o.orderId = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, o.orderNo);
                    if (pay) {
                        ActorContext.runAs(Actor.member(member), () -> {
                            String paymentNo = payments.start(member, o.orderNo, o.channel, key(), "211.36.142.8", new PaymentStartRequest("CARD", null)).paymentNo();
                            String pk = "demo-" + key();
                            o.pgKey = pk;
                            if ("UNKNOWN".equals(o.mode)) pg.prepare(pk, r -> { throw new PgUnknownResultException("timeout (데모)"); });
                            payments.confirm(member, paymentNo, new PaymentConfirmRequest(pk, q.paymentAmt()));
                        });
                    }
                    return;
                } catch (BusinessException e) {
                    if (o.orderNo != null) throw e;   // 주문은 됐는데 결제가 실패: 그대로 알림
                }
            }
            throw new IllegalStateException("살 수 있는 상품 조합을 찾지 못함");
        }

        OrderCreateService.Quote quote(Order o, List<OrderCreateRequest.Line> lines) {
            return ActorContext.callAs(Actor.member(o.member.id()), () -> orders.quote(o.member.id(), o.channel, new OrderCreateService.QuoteRequest("CART", lines)));
        }

        /** 한도를 넘으면 뒤 상품부터 빼고, 하나 남으면 1개로 줄인다. 난수를 더 쓰지 않아 다른 주문은 그대로다 */
        List<OrderCreateRequest.Line> underBoxLimit(Order o, List<OrderCreateRequest.Line> picked) {
            List<OrderCreateRequest.Line> l = new ArrayList<>(picked);
            while (l.stream().mapToInt(OrderCreateRequest.Line::qty).sum() > 1 && quote(o, l).productTotalAmt() > BOX_LIMIT) {
                if (l.size() > 1) l.removeLast();
                else l.set(0, new OrderCreateRequest.Line(l.getFirst().skuId(), 1));
            }
            return l;
        }

        /** 이천 출고 센터에 넉넉한 SKU 중 1~3개, 수량 1~2 */
        List<OrderCreateRequest.Line> lines() {
            List<Long> skus = jdbc.queryForList("SELECT s.SKU_ID FROM INV_STOCK s WHERE s.WAREHOUSE_ID = ? AND s.GENERAL_ORDERABLE_QTY >= 5"
                            + " AND s.STYLE_COMPOSITION_TYPE_CD <> 'SET' ORDER BY s.SKU_ID",
                    Long.class, WAREHOUSE);
            int n = 1 + (rnd.nextInt(10) < 6 ? 0 : rnd.nextInt(3));
            List<OrderCreateRequest.Line> l = new ArrayList<>();
            while (l.size() < n) {
                long sku = skus.get(rnd.nextInt(skus.size()));
                if (l.stream().noneMatch(x -> x.skuId() == sku)) l.add(new OrderCreateRequest.Line(sku, rnd.nextInt(10) < 8 ? 1 : 2));
            }
            return l;
        }

        void ship(Order o) {
            ActorContext.runAs(WORKER, () -> {
                long req = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ? AND SHIPMENT_REQUEST_STATUS_CD = 'READY'",
                        Long.class, o.orderId);
                var r = work.release(req);
                if (!r.done()) throw new IllegalStateException("작업 지시 막힘: " + r.blockedReasonCd());
                ShipmentRow s = work.createShipment(List.of(req));
                List<Map<String, Object>> items = jdbc.queryForList("SELECT SHIPMENT_REQUEST_ITEM_ID, REQUEST_QTY, BUNDLE_DELIVERY_YN FROM DLV_SHIPMENT_REQUEST_ITEM"
                        + " WHERE SHIPMENT_REQUEST_ID = ? ORDER BY SHIPMENT_REQUEST_ITEM_ID", req);
                List<PackLine> together = new ArrayList<>();
                List<List<PackLine>> boxes = new ArrayList<>();
                for (Map<String, Object> it : items) {
                    PackLine p = new PackLine(((Number) it.get("SHIPMENT_REQUEST_ITEM_ID")).longValue(), ((Number) it.get("REQUEST_QTY")).intValue());
                    if ("N".equals(it.get("BUNDLE_DELIVERY_YN"))) boxes.add(List.of(p));
                    else together.add(p);
                }
                if (!together.isEmpty()) boxes.add(0, together);
                for (List<PackLine> box : boxes) {
                    IssuedWaybill w = work.issueWaybill(s.shipmentId, box, box.size() > 1 ? "LARGE" : "MEDIUM");
                    work.verifyPack(w.waybillId(), "BARCODE_SCAN");
                }
                var dsp = work.dispatch(s.shipmentId);
                if (!dsp.done()) throw new IllegalStateException("출발 막힘: " + dsp.blockedReasonCd());
            });
        }

        void deliver(Order o) {
            ActorContext.runAs(WORKER, () -> {
                for (long w : waybills(o)) {
                    var r = completion.markDelivered(w, LocalDateTime.now(clock).truncatedTo(ChronoUnit.MINUTES), "택배사 배송 조회에서 배송 완료 확인 (데모)");
                    if (!r.done()) throw new IllegalStateException("배송 완료 막힘: " + r.blockedReasonCd());
                }
            });
        }

        List<Long> waybills(Order o) {
            return jdbc.queryForList("SELECT DISTINCT w.SHIPMENT_WAYBILL_ID FROM DLV_SHIPMENT_WAYBILL w JOIN DLV_SHIPMENT_WAYBILL_ITEM wi ON wi.SHIPMENT_WAYBILL_ID = w.SHIPMENT_WAYBILL_ID"
                    + " JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID"
                    + " JOIN DLV_SHIPMENT_REQUEST r ON r.SHIPMENT_REQUEST_ID = ri.SHIPMENT_REQUEST_ID WHERE r.ORDER_ID = ? ORDER BY w.SHIPMENT_WAYBILL_ID", Long.class, o.orderId);
        }

        void confirm(Order o) {
            long member = o.member.id();
            for (String itemNo : jdbc.queryForList("SELECT i.ORDER_ITEM_NO FROM ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID"
                    + " WHERE i.ORDER_ID = ? AND d.ORDER_ITEM_STATUS_CD = 'DELIVERED' ORDER BY i.ORDER_ITEM_SN", String.class, o.orderId))
                ActorContext.runAs(Actor.member(member), () -> confirms.confirmByCustomer(member, o.orderNo, itemNo));
        }

        void cancel(Order o) {
            ActorContext.runAs(Actor.member(o.member.id()), () -> cancels.cancelByCustomer(o.member.id(), o.orderNo));
        }

        /** 첫 주문 상품 전량을 고객 철회 반품으로 확인 (접수는 전화, 하루 전) */
        void withdraw(Order o, LocalDateTime received) {
            Map<String, Object> it = jdbc.queryForMap("SELECT i.ORDER_ITEM_ID, i.ORDER_QTY, d.ROW_VER FROM ORD_ORDER_ITEM i"
                    + " JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ? ORDER BY i.ORDER_ITEM_SN LIMIT 1", o.orderId);
            long itemId = ((Number) it.get("ORDER_ITEM_ID")).longValue();
            int qty = ((Number) it.get("ORDER_QTY")).intValue();
            boolean bad = !defectiveReturned;   // 첫 반품은 불량으로 확인 (관리자 05 재고 화면의 불량 수량, IM-585 A)
            ActorContext.runAs(WORKER, () -> returns.confirm(itemId, WAREHOUSE, new ReturnRequest(qty, bad ? 0 : qty, bad ? qty : 0, "PHONE", received,
                    LocalDate.now(clock), bad ? "단순 변심 반품, 확인해 보니 화장품 얼룩이 있어 불량으로 (데모)" : "단순 변심 반품, 상품 상태 정상 (데모)",
                    ((Number) it.get("ROW_VER")).longValue())));
            defectiveReturned = true;
        }

        void hold(Order o) {
            long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o.orderId);
            ActorContext.runAs(CS, () -> holds.hold(o.orderNo, "PAYMENT_REVIEW", "PG 이상 거래 검토 요청으로 확인 전까지 보류 (데모)",
                    new Requester("ADMIN", "INTERNAL", null), ver));
        }

        void release(Order o) {
            long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o.orderId);
            ActorContext.runAs(CS, () -> holds.release(o.orderNo, "REVIEW_CLEARED", "PG 확인 결과 정상 거래 (데모)",
                    new Requester("ADMIN", "INTERNAL", null), ver, 7));
        }

        void changeAddress(Order o) {
            long ver = jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER WHERE ORDER_ID = ?", Long.class, o.orderId);
            var a = new OrderCreateRequest.Address(o.member.name(), o.member.phone(), "04524", "서울 중구 세종대로 110", "서울 중구 태평로1가 31",
                    "서울시청 본관 3층 민원실", "SECURITY_OFFICE", "CALL_SECURITY", null, "경비실에 맡겨 주세요", "1114010300");
            ActorContext.runAs(CS, () -> holds.changeAddress(o.orderNo, a, "고객 전화로 회사 주소로 변경 요청 (데모)",
                    new Requester("ORDERER", "PHONE", "ORDER_INFO_MATCH"), ver));
        }

        /** 쌓인 알림을 보내고 결과까지 (청약 수신·계약 서면 교부 일시가 이것으로 채워짐) */
        void deliverNotifications() {
            for (int round = 0; round < 5; round++) {
                List<NotificationSender.Claim> claims = sender.claim(200);
                if (claims.isEmpty()) break;
                for (NotificationSender.Claim c : claims) sender.send(c);
                for (long id : jdbc.queryForList("SELECT NOTIFICATION_SEND_ID FROM SYS_NOTIFICATION_SEND WHERE NOTIFICATION_SEND_STATUS_CD = 'ACCEPTED'"
                        + " AND RESULT_CONFIRMED_AT IS NULL", Long.class))
                    sender.inquire(id);
            }
        }

        // ---------------------------------------------------------------- 회원

        static final String[][] ADDRESSES = {
                {"06236", "서울 강남구 테헤란로 152", "서울 강남구 역삼동 737", "강남파이낸스센터 21층", "1168010100"},
                {"04527", "서울 중구 을지로 30", "서울 중구 소공동 1", "롯데호텔 별관 5층", "1114010300"},
                {"13529", "경기 성남시 분당구 판교역로 166", "경기 성남시 분당구 백현동 532", "카카오 판교 아지트 B동 7층", "4113510900"},
                {"48058", "부산 해운대구 센텀중앙로 79", "부산 해운대구 우동 1505", "센텀사이언스파크 12층", "2635010500"},
                {"03154", "서울 종로구 세종대로 209", "서울 종로구 세종로 77-6", "정부서울청사 별관 2층", "1111011900"},
                {"21390", "인천 부평구 대정로 7", "인천 부평구 부평동 199", "부평역 앞 상가 302호", "2823710100"},
                {"34126", "대전 유성구 대학로 99", "대전 유성구 궁동 220", "충남대학교 공과대학 3호관", "3020012200"},
                {"61452", "광주 동구 문화전당로 38", "광주 동구 광산동 13", "국립아시아문화전당 행정동", "2911010900"},
                {"41911", "대구 중구 동덕로 130", "대구 중구 삼덕동2가 50", "삼덕빌딩 1101호", "2711011600"},
                {"54968", "전북특별자치도 전주시 완산구 효자로 225", "전북특별자치도 전주시 완산구 효자동3가 1", "전북특별자치도청 4층", "5211114200"},
        };

        List<Member> members() {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT m.MEMBER_ID, m.MEMBER_NM FROM MBR_MEMBER m WHERE m.MEMBER_STATUS_CD = 'ACTIVE'"
                    + " AND m.BIRTH_DT <= DATE_SUB(CURDATE(), INTERVAL 19 YEAR) ORDER BY m.MEMBER_ID");
            List<Member> l = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                long id = ((Number) r.get("MEMBER_ID")).longValue();
                String nm = (String) r.get("MEMBER_NM");
                String phone = String.format("010-7%03d-%04d", id, 1000 + id * 37 % 9000);
                String[] a = ADDRESSES[(int) (id % ADDRESSES.length)];
                boolean pw = id % 3 == 0;
                l.add(new Member(id, nm, phone, new OrderCreateRequest.Address(nm, phone, a[0], a[1], a[2], a[3],
                        id % 2 == 0 ? "DOOR" : "SECURITY_OFFICE", pw ? "PASSWORD" : "FREE_ACCESS", pw ? "#" + (1000 + id * 7) : null,
                        id % 4 == 0 ? "부재 시 문 앞에 두세요" : null, a[4])));
            }
            return l;
        }

        static String key() {
            return UUID.randomUUID().toString();
        }

        static String message(RuntimeException e) {
            return e instanceof BusinessException b ? b.code() + " " + b.getMessage() : e.toString();
        }
    }
}
