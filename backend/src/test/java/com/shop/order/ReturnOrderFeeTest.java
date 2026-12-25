package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.batch.SumCheckProbe;
import com.shop.batch.SumChecks;
import com.shop.claim.service.NotArrivedReturnService;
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
import com.shop.payment.pg.FakePgClient;
import com.shop.payment.pg.PgDeclinedException;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.payment.service.RefundProcessor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * STB-155 재현 (11번). 단순 변심만 있는 무료배송 주문에서 반품의 차례만 바꾸면 환불 합계가 달라지는지 본다.
 * 지금의 금액을 맞는 값으로 적지 않는다. 묻는 것은 하나다: 같은 상품을 모두 반품했으면 합계가 차례와 상관없이 같은가.
 * 고칠지는 사용자가 정한다. 그때까지 떨어지는 것이 재현이므로 이 가지는 합치지 않는다.
 * 실제 서비스(주문, 결제, 출고, 배송 완료, 고객 신청, 도착 확인)를 부르고, 상품 값과 할인만 시험 자료로 바꾼다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, ReturnOrderFeeTest.Clocks.class, com.shop.NotificationInsertHook.class})
class ReturnOrderFeeTest {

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

    /** 살 것. off = 이 줄의 상품 할인, point = 이 줄에 쓴 적립금 */
    record Buy(String name, int qty, long price, long off, long point) {}

    /** item번째 상품 qty벌을 한 번에 반품 */
    record Step(int item, int qty) {}

    /** pay = 상품 결제 금액 */
    record Item(long id, String no, long requestItemId, int qty, long pay) {}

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
    @Autowired NotArrivedReturnService notArrived;
    @Autowired ConsumerWithdrawalReturnService returns;
    @Autowired ReturnRefundBreakdown daily;   // 주문 매일 검증의 WAIVED_FEE_REFUND 규칙
    @Autowired SumChecks sumChecks;
    @Autowired FakePgClient pg;
    @Autowired RefundProcessor processor;

    final Map<Long, Long> boxes = new HashMap<>();   // 주문 ID → 배송 완료된 운송장 ID
    long maxOrderId, maxShipmentId, maxExceptionId, maxLedgerId, maxRunId;
    List<Map<String, Object>> savedStock;

    /** SKU 1(코트), 7과 8(파자마)과 그 판매가 행 */
    static final long[] SKUS = {1, 7, 8}, PRICE_HIST = {1, 16, 18};
    List<Long> savedPrices;
    List<Map<String, Object>> savedDetails, savedLists;

    @BeforeEach
    void save() {
        clock.set(NOW);
        savedPrices = java.util.Arrays.stream(PRICE_HIST).mapToObj(h -> jdbc.queryForObject("SELECT SALE_PRICE_AMT FROM PRD_PRICE_HIST WHERE PRICE_HIST_ID = ?", Long.class, h)).toList();
        savedDetails = jdbc.queryForList("SELECT STYLE_ID, GRADE_DISCOUNT_EXCLUDED_YN FROM PRD_STYLE_SALE_DETAIL");
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET GRADE_DISCOUNT_EXCLUDED_YN = 'Y'");
        savedLists = jdbc.queryForList("SELECT PRICE_HIST_ID, LIST_PRICE_AMT FROM PRD_PRICE_HIST WHERE PRICE_ROW_TYPE_CD = 'LIST_PRICE'");
        jdbc.update("UPDATE PRD_PRICE_HIST SET LIST_PRICE_AMT = 900000 WHERE PRICE_ROW_TYPE_CD = 'LIST_PRICE'");
        maxOrderId = max("ORDER_ID", "ORD_ORDER");
        maxShipmentId = max("SHIPMENT_ID", "DLV_SHIPMENT");
        maxExceptionId = max("STOCK_EXCEPTION_ID", "INV_STOCK_EXCEPTION");
        maxLedgerId = max("STOCK_LEDGER_ID", "INV_STOCK_LEDGER");
        maxRunId = max("BATCH_RUN_ID", "SYS_BATCH_RUN");
        savedStock = jdbc.queryForList("SELECT STOCK_ID, NORMAL_QTY, DEFECTIVE_QTY, RESERVED_QTY, ALLOCATED_QTY, SAFETY_STOCK_QTY, FIRST_GENERAL_ORDERABLE_AT, SOLD_OUT_AT,"
                + " STOCK_QUANTITY_CHANGED_AT, LAST_OUTBOUND_AT FROM INV_STOCK");
    }

    private long max(String col, String table) {
        return jdbc.queryForObject("SELECT COALESCE(MAX(" + col + "), 0) FROM " + table, Long.class);
    }

    @AfterEach
    void restorePrices() {
        cleanRows();
        for (int i = 0; i < PRICE_HIST.length; i++) jdbc.update("UPDATE PRD_PRICE_HIST SET SALE_PRICE_AMT = ? WHERE PRICE_HIST_ID = ?", savedPrices.get(i), PRICE_HIST[i]);
        for (Map<String, Object> r : savedLists) jdbc.update("UPDATE PRD_PRICE_HIST SET LIST_PRICE_AMT = ? WHERE PRICE_HIST_ID = ?", r.get("LIST_PRICE_AMT"), r.get("PRICE_HIST_ID"));
        for (Map<String, Object> r : savedDetails) jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET GRADE_DISCOUNT_EXCLUDED_YN = ? WHERE STYLE_ID = ?", r.get("GRADE_DISCOUNT_EXCLUDED_YN"), r.get("STYLE_ID"));
    }

    void cleanRows() {
        clock.set(NOW);
        String reqs = "SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > " + maxOrderId;
        String pays = "SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID > " + maxOrderId;
        String items = "SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > " + maxOrderId;
        jdbc.update("DELETE FROM INV_STOCK_LEDGER WHERE STOCK_LEDGER_ID > ?", maxLedgerId);
        jdbc.update("DELETE FROM INV_STOCK_EXCEPTION WHERE STOCK_EXCEPTION_ID > ?", maxExceptionId);
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ") AND AUTO_CONFIRM_BASIS_ORDER_ITEM_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_STATUS_HIST WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ? AND CORRECTED_SHIPMENT_STATUS_HIST_ID IS NOT NULL", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ") AND RELEASED_SHIPMENT_STATUS_HIST_ID IS NOT NULL");
        jdbc.update("DELETE FROM DLV_SHIPMENT_STATUS_HIST WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE wi FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_WAYBILL w ON w.SHIPMENT_WAYBILL_ID = wi.SHIPMENT_WAYBILL_ID WHERE w.SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_WAYBILL WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE FROM DLV_SHIPMENT WHERE SHIPMENT_ID > ?", maxShipmentId);
        jdbc.update("DELETE d FROM PAY_PAYMENT_REFUND_DETAIL d JOIN PAY_PAYMENT_REFUND c ON c.PAYMENT_REFUND_ID = d.PAYMENT_REFUND_ID WHERE c.PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_REFUND_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID IN (" + reqs + ")");
        jdbc.update("DELETE FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM PAY_PAYMENT_METHOD_DETAIL WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT_PROCESSING WHERE PAYMENT_ID IN (" + pays + ")");
        jdbc.update("DELETE FROM PAY_PAYMENT WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE e FROM INV_STOCK_COMMITMENT_EVENT e JOIN INV_STOCK_COMMITMENT c ON c.STOCK_COMMITMENT_ID = e.STOCK_COMMITMENT_ID WHERE c.ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM INV_STOCK_COMMITMENT WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE h FROM CLM_CLAIM_STATUS_HIST h JOIN CLM_CLAIM c ON c.CLAIM_ID = h.CLAIM_ID WHERE c.ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE i FROM CLM_CLAIM_ITEM i JOIN CLM_CLAIM c ON c.CLAIM_ID = i.CLAIM_ID WHERE c.ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM CLM_CLAIM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM SYS_ADMIN_ACTION_LOG WHERE SCREEN_FUNCTION_CD = 'RETURN_NOT_ARRIVED'");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID IN (" + items + ")");
        jdbc.update("DELETE FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_MEMBER_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_RECORD WHERE ORDER_ID > ? ORDER BY ORDER_RECORD_ID DESC", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER_DETAIL WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM ORD_ORDER WHERE ORDER_ID > ?", maxOrderId);
        jdbc.update("DELETE FROM SYS_BATCH_RUN WHERE BATCH_RUN_ID > ?", maxRunId);
        for (Map<String, Object> r : savedStock)
            jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = ?, DEFECTIVE_QTY = ?, RESERVED_QTY = ?, ALLOCATED_QTY = ?, SAFETY_STOCK_QTY = ?, FIRST_GENERAL_ORDERABLE_AT = ?, SOLD_OUT_AT = ?,"
                            + " STOCK_QUANTITY_CHANGED_AT = ?, LAST_OUTBOUND_AT = ? WHERE STOCK_ID = ?",
                    r.get("NORMAL_QTY"), r.get("DEFECTIVE_QTY"), r.get("RESERVED_QTY"), r.get("ALLOCATED_QTY"), r.get("SAFETY_STOCK_QTY"), r.get("FIRST_GENERAL_ORDERABLE_AT"),
                    r.get("SOLD_OUT_AT"), r.get("STOCK_QUANTITY_CHANGED_AT"), r.get("LAST_OUTBOUND_AT"), r.get("STOCK_ID"));
        boxes.clear();
    }

    // ---------------------------------------------------------------- 경우

    static final long THRESHOLD = 50000;

    @Test
    @DisplayName("두 상품: 양말 2,000 + 니트 49,000")
    void two() { same("두 상품", List.of(new Buy("양말", 1, 2000, 0, 0), new Buy("니트", 1, 49000, 0, 0)), orders(1, 1)); }

    @Test
    @DisplayName("세 상품: 1,000 + 2,000 + 48,000. 1,000을 먼저 반품하면 기준을 넘기지 않음")
    void three() { same("세 상품", List.of(new Buy("가", 1, 1000, 0, 0), new Buy("나", 1, 2000, 0, 0), new Buy("다", 1, 48000, 0, 0)), orders(1, 1, 1)); }

    @Test
    @DisplayName("견줌: 세 상품이 모두 3,000원보다 비쌈: 20,000 + 20,000 + 12,000")
    void threeExpensive() { same("비싼 세 상품", List.of(new Buy("가", 1, 20000, 0, 0), new Buy("나", 1, 20000, 0, 0), new Buy("다", 1, 12000, 0, 0)), orders(1, 1, 1)); }

    @Test
    @DisplayName("견줌: 싼 두 상품을 모두 먼저 반품해도 기준을 넘기지 않음: 1,000 + 2,500 + 50,000")
    void cheapNotCrossing() { same("기준을 안 넘기는 싼 반품", List.of(new Buy("가", 1, 1000, 0, 0), new Buy("나", 1, 2500, 0, 0), new Buy("다", 1, 50000, 0, 0)), orders(1, 1, 1)); }

    @Test
    @DisplayName("나눠 반품: 1,500 4벌 + 45,000. 한 번에 4벌, 두 벌씩, 한 벌씩, 비싼 것 먼저")
    void split() {
        Step big = new Step(1, 1), one = new Step(0, 1), pair = new Step(0, 2);
        same("나눠 반품", List.of(new Buy("양말", 4, 1500, 0, 0), new Buy("니트", 1, 45000, 0, 0)),
                List.of(List.of(new Step(0, 4), big), List.of(pair, pair, big), List.of(one, one, one, one, big), List.of(one, big, one, pair), List.of(big, new Step(0, 4)), List.of(big, one, one, pair)));
    }

    @Test
    @DisplayName("할인: 10,000에서 9,000을 할인해 낸 값 1,000 + 49,500")
    void discounted() { same("할인", List.of(new Buy("할인 상품", 1, 10000, 9000, 0), new Buy("니트", 1, 49500, 0, 0)), orders(1, 1)); }

    @Test
    @DisplayName("적립금(2차): 2,000을 모두 적립금으로 내 낸 값 0 + 49,000")
    void paidByPoint() { same("적립금으로 낸 상품", List.of(new Buy("양말", 1, 2000, 0, 2000), new Buy("니트", 1, 49000, 0, 0)), orders(1, 1)); }

    // ---------------------------------------------------------------- 돌리고 견준다

    /** 상품마다 한 번에 반품하는 모든 차례 */
    private static List<List<Step>> orders(int... qty) {
        List<List<Step>> out = new ArrayList<>();
        permute(qty, new ArrayList<>(), out);
        return out;
    }

    private static void permute(int[] qty, List<Step> at, List<List<Step>> out) {
        if (at.size() == qty.length) out.add(List.copyOf(at));
        for (int i = 0; i < qty.length; i++) {
            int item = i;
            if (at.stream().anyMatch(s -> s.item() == item)) continue;
            at.add(new Step(i, qty[i]));
            permute(qty, at, out);
            at.removeLast();
        }
    }

    private void same(String title, List<Buy> buys, List<List<Step>> sequences) {
        Map<String, java.util.TreeSet<Long>> byState = new java.util.TreeMap<>();   // 반품한 수량의 모양 → 그때까지의 환불 합계들
        Map<List<Step>, Long> last = new java.util.LinkedHashMap<>();
        for (List<Step> steps : sequences) {
            Order o = order(buys);
            ship(o);
            int[] gone = new int[buys.size()];
            StringBuilder line = new StringBuilder();
            long deducted = 0;
            for (Step s : steps) {
                clock.set(LocalDateTime.now(clock).plusMinutes(1));
                ActorContext.callAs(Actor.member(MEMBER), () -> claims.requestByMember(MEMBER, o.no(), List.of(new ReturnRequestService.Line(o.items().get(s.item()).no(), s.qty(), "SIMPLE_CHANGE_OF_MIND")), "반품 신청"));
                var r = asWorker(() -> returns.confirm(o.items().get(s.item()).id(), 1L, new ReturnRequest(s.qty(), s.qty(), 0, "PHONE", DELIVERED.plusHours(1), LocalDate.now(clock), null, version(o, s.item()))));
                gone[s.item()] += s.qty();
                deducted += r.waivedDeliveryFeeDeductedAmt();
                long sum = refunded(o);
                byState.computeIfAbsent(java.util.Arrays.toString(gone), k -> new java.util.TreeSet<>()).add(sum);
                line.append(buys.get(s.item()).name()).append('x').append(s.qty()).append(" 환불 ").append(r.refundAmt()).append(" 뺌 ").append(r.waivedDeliveryFeeDeductedAmt()).append(" / ");
            }
            long total = refunded(o), pg = jdbc.queryForObject("SELECT PG_CANCELED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Long.class, o.paymentId());
            System.out.println("STB155|" + title + "|" + line + "합계 " + total + " 뺌 " + deducted + " 결제사 " + pg + " 낸 돈 " + o.paid() + " 매일검증 " + daily.violations());
            // 정책과 상관없이 맞아야 하는 것
            assertThat(total + deducted).as("환불 + 뺀 배송비 = 낸 돈").isEqualTo(o.paid());
            assertThat(pg).as("결제사에서 나간 돈").isEqualTo(total);
            assertThat(deducted).isBetween(0L, FEE);
            last.put(steps, total);
            cleanRows();
        }
        byState.forEach((k, v) -> System.out.println("STB155|" + title + "|도중 " + k + " " + v));
        assertThat(new java.util.TreeSet<>(last.values())).as(title + ": 모두 반품한 뒤의 환불 합계 " + last).hasSize(1);
    }

    private long refunded(Order o) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(REFUND_TOTAL_AMT), 0) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Long.class, o.id());
    }

    private long version(Order o, int item) {
        return jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Long.class, o.items().get(item).id());
    }

    private Order order(List<Buy> buys) {
        clock.set(NOW);
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = RESERVED_QTY + ALLOCATED_QTY + 40, SOLD_OUT_AT = NULL, FIRST_GENERAL_ORDERABLE_AT = COALESCE(FIRST_GENERAL_ORDERABLE_AT, '2026-12-01') WHERE WAREHOUSE_ID = 1 AND SKU_ID IN (1, 7, 8)");
        List<OrderCreateRequest.Line> lines = new ArrayList<>();
        long total = 0;
        for (int i = 0; i < buys.size(); i++) {
            jdbc.update("UPDATE PRD_PRICE_HIST SET SALE_PRICE_AMT = ? WHERE PRICE_HIST_ID = ?", buys.get(i).price(), PRICE_HIST[i]);
            lines.add(new OrderCreateRequest.Line(SKUS[i], buys.get(i).qty()));
            total += buys.get(i).price() * buys.get(i).qty();
        }
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "401동 " + key().substring(0, 8), "DOOR", null, null, null, null);
        String no = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("CART", "IOS", lines, total, ad, "TERMS-2026-11")).orderNo();
        long id = jdbc.queryForObject("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", Long.class, no);
        // 회원 1은 등급 무료배송이라 무료배송 기준으로 면제받은 주문으로 바꾸고, 할인과 적립금을 결제 전에 넣는다
        jdbc.update("UPDATE ORD_ORDER SET DELIVERY_FEE_DISCOUNT_REASON_CD = 'FREE_THRESHOLD', FREE_DELIVERY_THRESHOLD_AMT = ? WHERE ORDER_ID = ?", THRESHOLD, id);
        for (int i = 0; i < buys.size(); i++) {
            Buy b = buys.get(i);
            if (b.off() + b.point() == 0) continue;
            long cut = b.off() + b.point();
            jdbc.update("UPDATE ORD_ORDER_ITEM i JOIN ORD_ORDER_ITEM_DETAIL d ON d.ORDER_ITEM_ID = i.ORDER_ITEM_ID SET d.ITEM_GRADE_DISCOUNT_AMT = ?, d.ITEM_OTHER_POINT_USED_AMT = ?, i.ITEM_PAYMENT_AMT = i.ITEM_PAYMENT_AMT - ?"
                    + " WHERE i.ORDER_ID = ? AND i.SKU_ID = ?", b.off(), b.point(), cut, id, SKUS[i]);
            jdbc.update("UPDATE ORD_ORDER SET GRADE_DISCOUNT_AMT = GRADE_DISCOUNT_AMT + ?, POINT_USED_AMT = POINT_USED_AMT + ?, PAYMENT_AMT = PAYMENT_AMT - ?, PG_VAT_AMT = TRUNCATE((PG_TAXABLE_AMT - ?) / 11, 0),"
                    + " PG_TAXABLE_AMT = PG_TAXABLE_AMT - ? WHERE ORDER_ID = ?", b.off(), b.point(), cut, cut, cut, id);
            total -= cut;
        }
        String paymentNo = payments.start(MEMBER, no, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), total));
        NotificationTestSupport.issueContract(ntfSender, jdbc, ntfCipher, id);
        long payId = jdbc.queryForObject("SELECT PAYMENT_ID FROM PAY_PAYMENT WHERE ORDER_ID = ? AND PAYMENT_STATUS_CD = 'APPROVED'", Long.class, id);
        long request = jdbc.queryForObject("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", Long.class, id);
        List<Item> items = jdbc.query("SELECT i.ORDER_ITEM_ID, i.ORDER_ITEM_NO, ri.SHIPMENT_REQUEST_ITEM_ID, i.ORDER_QTY, i.ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM i JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.ORDER_ITEM_ID = i.ORDER_ITEM_ID"
                + " WHERE i.ORDER_ID = ? ORDER BY i.SKU_ID", (rs, n) -> new Item(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getInt(4), rs.getLong(5)), id);
        assertThat(items.stream().mapToLong(Item::pay).sum()).as("상품 결제 금액의 합 = 낸 돈").isEqualTo(total);
        return new Order(id, no, request, payId, paymentNo, total, items);
    }

    /** 모두 한 박스로 보내 12-07 10:00 배송 완료. 시계는 12-07 12:00 */
    private void ship(Order o) {
        List<PackLine> pack = new ArrayList<>();
        for (int i = 0; i < o.items().size(); i++) {
            int qty = o.items().get(i).qty();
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

    private static String key() { return UUID.randomUUID().toString(); }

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
