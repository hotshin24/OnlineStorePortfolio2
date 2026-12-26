package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.claim.service.ReturnRequestService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.delivery.service.WaybillShortageService;
import com.shop.delivery.service.WaybillShortageService.MissingRefundInput;
import com.shop.delivery.service.WaybillShortageService.ShortageInput;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.order.service.ReturnRefundBreakdown;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static com.shop.order.MoneyStockRegressionTest.Kind.*;
import static org.assertj.core.api.Assertions.assertThat;

@org.springframework.test.annotation.DirtiesContext(classMode = org.springframework.test.annotation.DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MoneyStockRegressionTest.Clocks.class, com.shop.NotificationInsertHook.class})
class MoneyStockRegressionTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime DELIVERED = LocalDateTime.of(2026, 12, 7, 10, 0);
    static final long MEMBER = 1;
    static final long FEE = 3000;

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();

        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }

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

    /** 한 벌이 끝나는 까닭. CHANGE 단순 변심 반품, SHORT 재고 부족 취소, MISSING 확정된 미수령의 환불, DEFECT 불량 반품 */
    enum Kind { CHANGE, SHORT, MISSING, DEFECT }

    /** item번째 상품 한 벌이 kind로 끝난다 */
    record Step(Kind kind, int item) {
        @Override public String toString() { return kind + "@" + item; }
    }

    /** pay = 상품 결제 금액, net = 무료배송 기준과 견주는 금액(상품 금액 − 상품 할인) */
    record Item(long id, String no, long requestItemId, int qty, long pay, long net) {}

    record Order(long id, String no, long requestId, long paymentId, String paymentNo, long paid, List<Item> items) {}

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired NotificationSender ntfSender;
    @Autowired FieldCipher ntfCipher;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired WaybillShortageService shortages;
    @Autowired ReturnRequestService claims;
    @Autowired ConsumerWithdrawalReturnService returns;
    @Autowired ReturnRefundBreakdown daily;   // 주문 매일 검증의 WAIVED_FEE_REFUND 규칙

    final Map<Long, Long> boxes = new HashMap<>();   // 주문 ID → 배송 완료된 운송장 ID
    @Autowired com.shop.inventory.service.InventoryReconService inventory;
    @Autowired com.shop.payment.service.PaymentDailyCheckService payment;
    @Autowired com.shop.delivery.service.DeliveryDailyCheckService delivery;
    @Autowired com.shop.order.service.OrderDailyCheckService orderChecks;

    // 고객 출고 전 취소는 전량만 가능하다. 별도 SKU의 미수령 환불로 한 줄을 취소한다.
    static Stream<Arguments> mixed() {
        Step c = new Step(CHANGE, 0), d = new Step(DEFECT, 0);
        Step p = new Step(SHORT, 1), m = new Step(MISSING, 2);
        return Stream.of(List.of(c, m, d, p), List.of(p, d, m, c))
                .flatMap(seq -> Stream.of(Arguments.of(seq, false), Arguments.of(seq, true)));
    }

    @ParameterizedTest
    @MethodSource("mixed")
    void mixedOrder(List<Step> steps, boolean paidFee) {
        Order o = order(paidFee, 2, 1, 1);
        if (!paidFee) setThreshold(o, o.items().stream().mapToLong(Item::net).sum());
        for (Step step : steps) {
            if (step.kind() != SHORT && !boxes.containsKey(o.id())) ship(o, steps);
            act(o, step);
            if (step.kind() == SHORT || step.kind() == MISSING) {
                assertThat(number("SELECT CANCELED_QTY FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID=?",
                        o.items().get(step.item()).id())).as(step.toString()).isOne();
            }
        }
        org.junit.jupiter.api.Assertions.assertAll(
                () -> money(o, paidFee),
                () -> fees(o),
                () -> stocks(o),
                () -> check(orderChecks.dailyCheck()),
                () -> check(payment.dailyCheck()),
                () -> check(delivery.dailyCheck()),
                () -> check(inventory.recon()));
    }

    private long number(String sql, Object id) {
        return jdbc.queryForObject(sql, Long.class, id);
    }

    private void money(Order o, boolean paidFee) {
        long approved = number("SELECT APPROVED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID=?", o.paymentId());
        long balance = number("SELECT REFUNDABLE_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID=?", o.paymentId());
        long canceled = number("SELECT SUM(REFUND_AMT) FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID=? AND PAYMENT_REFUND_PROCESS_STATUS_CD='COMPLETED'", o.paymentId());
        long requested = number("SELECT SUM(REFUND_TOTAL_AMT) FROM PAY_REFUND_REQUEST WHERE ORDER_ID=?", o.id());
        assertThat(approved).isEqualTo(o.paid()).isEqualTo(balance + canceled);
        assertThat(canceled).isEqualTo(requested).isEqualTo(number("SELECT PG_CANCELED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID=?", o.paymentId()));
        assertThat(number("SELECT REFUND_PENDING_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID=?", o.paymentId())).isZero();
        assertThat(balance).as("혼합 귀책의 최초 배송비 잔액").isEqualTo(paidFee ? FEE : 0);
        assertThat(requested).isEqualTo(o.items().stream().mapToLong(Item::pay).sum());
        assertThat(daily.violations()).isEmpty();
    }

    private void fees(Order o) {
        long fee = number("SELECT RETURN_DELIVERY_FEE_AMT FROM ORD_ORDER WHERE ORDER_ID=?", o.id());
        // 1차 CL-108 A·110 A. 변심은 고객이 직접 내고 불량은 착불이므로 몰에서 또 받지 않는다.
        assertThat(fee).isEqualTo(3000);
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(c.PICKUP_METHOD_CD, ':', c.FAULT_PARTY_CD, ':',
                              COALESCE(c.SHIPPING_FEE_WAIVER_REASON_CD,'NONE'), ':',
                              CAST(c.CUSTOMER_SHIPPING_FEE_AMT AS SIGNED))
                FROM CLM_CLAIM c JOIN CLM_CLAIM_ITEM i ON i.CLAIM_ID=c.CLAIM_ID
                WHERE i.ORDER_ITEM_ID=?
                """, String.class, o.items().get(0).id()))
                .containsExactlyInAnyOrder("CUSTOMER_SEND:SELLER:SELLER_FAULT:0", "CUSTOMER_SEND:CUSTOMER:NONE:0");
    }

    private void stocks(Order o) {
        var rows = jdbc.queryForList("""
                SELECT s.STOCK_ID, s.SKU_ID, s.NORMAL_QTY, s.RESERVED_QTY, s.ALLOCATED_QTY,
                  (SELECT COALESCE(SUM(NORMAL_DELTA_QTY),0) FROM INV_STOCK_LEDGER l WHERE l.STOCK_ID=s.STOCK_ID) ledger,
                  (SELECT COALESCE(SUM(REMAINING_COMMITTED_QTY),0) FROM INV_STOCK_COMMITMENT c
                   WHERE c.STOCK_ID=s.STOCK_ID AND c.STOCK_COMMITMENT_STATUS_CD='RESERVED') reservedSum,
                  (SELECT COALESCE(SUM(REMAINING_COMMITTED_QTY),0) FROM INV_STOCK_COMMITMENT c
                   WHERE c.STOCK_ID=s.STOCK_ID AND c.STOCK_COMMITMENT_STATUS_CD='ALLOCATED') allocatedSum
                FROM INV_STOCK s WHERE s.SKU_ID IN (SELECT SKU_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID=?)
                """, o.id());
        assertThat(rows.stream().map(r -> r.get("SKU_ID")).distinct().count()).isEqualTo(3);
        for (var r : rows) {
            Map.of("NORMAL_QTY","ledger","RESERVED_QTY","reservedSum","ALLOCATED_QTY","allocatedSum")
                    .forEach((col,sum) -> assertThat(((Number) r.get(col)).longValue()).as(r.toString())
                            .isEqualTo(((Number) r.get(sum)).longValue()));
        }
    }

    private void check(com.shop.batch.BatchRunRow run) {
        var checks = tools.jackson.databind.json.JsonMapper.builder().build().readTree(jdbc.queryForObject(
                "SELECT RESULT_SUMMARY_JSON FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID=?", String.class, run.batchRunId)).get("checks");
        assertThat(checks).isNotEmpty();
        List<String> failed = new ArrayList<>();
        checks.forEach(c -> {
            if (c.path("violations").asLong(-1) != 0) failed.add(c.toString());
        });
        assertThat(failed).isEmpty();
        assertThat(run.batchRunStatusCd).isEqualTo("SUCCEEDED");
    }

    // 주문·출고 조작은 같은 묶음의 MoneyStockRegressionTest 자료 구성을 재사용한다.
    private void act(Order o, Step s) {
        tick();
        prepare(o, s);
        finish(o, s);
    }

    /** 반품은 고객 신청, 미수령은 확정까지. 신청이면 반품 번호를 준다 */
    private String prepare(Order o, Step s) {
        switch (s.kind()) {
            case CHANGE, DEFECT -> {
                String reason = s.kind() == CHANGE ? "SIMPLE_CHANGE_OF_MIND" : "DEFECTIVE";
                return ActorContext.callAs(Actor.member(MEMBER), () -> claims.requestByMember(MEMBER, o.no(),
                        List.of(new ReturnRequestService.Line(o.items().get(s.item()).no(), 1, reason)), "반품 신청"));
            }
            case MISSING -> confirmMissing(o, s.item(), 1);
            default -> { }
        }
        return null;
    }

    /** 돈이 움직이는 처리: 도착 확인, 결품 통지, 미수령 환불 */
    private void finish(Order o, Step s) {
        Item it = o.items().get(s.item());
        switch (s.kind()) {
            case CHANGE -> giveBack(o, s.item(), 1, 0, version(o, s.item()));
            case DEFECT -> giveBack(o, s.item(), 0, 1, version(o, s.item()));
            case SHORT -> assertThat(asWorker(() -> work.reportPickShortage(it.requestItemId(), 1, notice())).done()).isTrue();
            case MISSING -> {
                long box = boxes.get(o.id());
                var q = asWorker(() -> shortages.quoteMissingRefund(box, it.requestItemId(), 1));
                asWorker(() -> shortages.refundMissing(box, new MissingRefundInput(it.requestItemId(), 1, q.rowVer(), q.refundAmt(), "문의 전화", null), x -> {}));
            }
        }
    }

    private void giveBack(Order o, int item, int normal, int defective, long version) {
        asWorker(() -> returns.confirm(o.items().get(item).id(), 1L, new ReturnRequest(normal + defective, normal, defective, "PHONE", DELIVERED.plusHours(1),
                LocalDate.now(clock), null, version)));
    }

    private void confirmMissing(Order o, int item, int qty) {
        long box = boxes.get(o.id());
        asWorker(() -> shortages.confirm(box, List.of(new ShortageInput(o.items().get(item).requestItemId(), qty, qty == 0 ? "NO_SHORTAGE" : "COURIER_PARTIAL_LOSS", 0, null)), "고객 전화"));
    }
    private long version(Order o, int item) {
        return jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Long.class, o.items().get(item).id());
    }
    // ---------------------------------------------------------------- 도우미: 주문과 배송

    /** SKU 1, 2, 3을 차례로 qtys벌 사서 결제한다. paidFee = 처음 배송비 3,000원을 낸 주문 */
    private Order order(boolean paidFee, int... qtys) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "401동 " + key().substring(0, 8), "DOOR", null, null, null, "1168010100");
        List<OrderCreateRequest.Line> lines = new ArrayList<>();
        for (int i = 0; i < qtys.length; i++) lines.add(new OrderCreateRequest.Line(i + 1L, qtys[i]));
        long amount;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", lines, 1L, ad, "TERMS-2026-11"));
            throw new IllegalStateException("금액 1원 주문이 통과됨");
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ORDER_AMOUNT_CHANGED);
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String no = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        assertThat(jdbc.queryForObject("SELECT BASE_DELIVERY_FEE_AMT FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no)).isEqualTo(FEE);
        // 등급 무료배송 대상이 아닌 주문으로 설정하고 결제 전 주문 스냅샷을 일치시킨다.
        assertThat(jdbc.update("""
                UPDATE ORD_MEMBER_ORDER_DETAIL m JOIN ORD_ORDER o ON o.ORDER_ID=m.ORDER_ID
                SET m.ORDER_GRADE_FREE_DELIVERY_YN='N' WHERE o.ORDER_NO=?
                """, no)).isOne();
        if (paidFee) {   // 회원 1은 등급 무료배송이라, 결제하기 전에 배송비를 내는 주문으로 바꾼다
            jdbc.update("UPDATE ORD_ORDER SET DELIVERY_FEE_DISCOUNT_AMT = 0, DELIVERY_FEE_DISCOUNT_REASON_CD = NULL, PAYMENT_AMT = PAYMENT_AMT + ?,"
                    + " PG_VAT_AMT = TRUNCATE((PG_TAXABLE_AMT + ?) / 11, 0), PG_TAXABLE_AMT = PG_TAXABLE_AMT + ? WHERE ORDER_NO = ?", FEE, FEE, FEE, no);
            amount += FEE;
        }
        String paymentNo = payments.start(MEMBER, no, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        long id = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long payId = jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", Long.class, id);
        long request = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        List<Item> items = jdbc.query("SELECT i.ORDER_ITEM_ID, i.ORDER_ITEM_NO, ri.SHIPMENT_REQUEST_ITEM_ID, i.ORDER_QTY, i.ITEM_PAYMENT_AMT, i.PRODUCT_AMT - d.ITEM_DISCOUNT_AMT AS NET FROM ORD_ORDER_ITEM i"
                        + " JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.ORDER_ITEM_ID = i.ORDER_ITEM_ID WHERE i.ORDER_ID = ? ORDER BY i.SKU_ID",
                (rs, n) -> new Item(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4), rs.getLong(5), rs.getLong(6)), id);
        assertThat(items).hasSize(qtys.length);
        assertThat(items.stream().mapToLong(Item::pay).sum() + (paidFee ? FEE : 0)).as("상품 결제 금액의 합 + 낸 배송비 = 낸 돈").isEqualTo(amount);
        return new Order(id, no, request, payId, paymentNo, amount, items);
    }
    private void setThreshold(Order o, long amount) {
        assertThat(jdbc.update("UPDATE ORD_ORDER SET DELIVERY_FEE_DISCOUNT_REASON_CD = 'FREE_THRESHOLD', FREE_DELIVERY_THRESHOLD_AMT = ? WHERE ORDER_ID = ? AND DELIVERY_FEE_DISCOUNT_AMT = ?",
                amount, o.id(), FEE)).isEqualTo(1);
    }

    /** steps에서 결품이 될 수량만 빼고 한 박스로 보내 12-07 10:00 배송 완료. 시계는 12-07 12:00 */
    private void ship(Order o, List<Step> steps) {
        List<PackLine> pack = new ArrayList<>();
        for (int i = 0; i < o.items().size(); i++) {
            int item = i;
            int qty = o.items().get(i).qty() - (int) steps.stream().filter(s -> s.item() == item && s.kind() == SHORT).count();
            if (qty > 0) pack.add(new PackLine(o.items().get(i).requestItemId(), qty));
        }
        assertThat(asWorker(() -> work.release(o.requestId())).done()).isTrue();
        ShipmentRow s = asWorker(() -> work.createShipment(List.of(o.requestId())));
        long box = asWorker(() -> work.issueWaybill(s.shipmentId, pack, "MEDIUM")).waybillId();
        asWorker(() -> { work.verifyPack(box, "BARCODE_SCAN"); return null; });
        assertThat(asWorker(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(DELIVERED.plusHours(2));
        asWorker(() -> completion.markDelivered(box, DELIVERED, "택배사 조회 화면 문 앞 배달"));
        boxes.put(o.id(), box);
    }

    /** 처리마다 1분씩 지난다 */
    private void tick() { clock.set(LocalDateTime.now(clock).plusMinutes(1)); }

    private static String key() { return UUID.randomUUID().toString(); }

    private static String notice() { return "N" + key().replace("-", "").substring(0, 12).toUpperCase(); }

    private static <T> T asWorker(Callable<T> c) {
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
}
