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

import static com.shop.order.MixedFaultDeliveryFeeTest.Kind.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 단순 변심과 판매자 귀책이 섞인 주문의 처음 배송비 (배송비-1 A, 배송비-2 B, 배송비-3 A). 기대값은 코드가 아니라 docs/db/2-4차구현/01_승인묶음.md의 세 결정에서 정했다.
 * 회원 1이 코트 세 가지(SKU 1, 2, 3)를 쿠폰 없이 산다. 처음 배송비는 3,000원이다.
 * 셈: 환불 합계 = 끝난 수량의 상품 결제 금액 − (단순 변심만 있고 남은 금액이 기준보다 적으면 3,000). 판매자 귀책이 하나라도 확정되면 빼는 금액은 0이다.
 * 모두 커밋되므로 끝나면 이번 행을 지우고 현재고를 되돌린다.
 */
@SpringBootTest(properties = "shop.settlement.temporary-policy-enabled=false")
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, MixedFaultDeliveryFeeTest.Clocks.class, com.shop.NotificationInsertHook.class})
class MixedFaultDeliveryFeeTest {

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
    @Autowired com.shop.settlement.RevenueMapper revenueMapper;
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
    @Autowired com.shop.settlement.RevenueService revenue;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    boolean auditMonthCreated;

    final Map<Long, Long> boxes = new HashMap<>();   // 주문 ID → 배송 완료된 운송장 ID
    long maxOrderId, maxShipmentId, maxExceptionId, maxLedgerId, maxRunId;
    List<Map<String, Object>> savedStock;

    @BeforeEach
    void save() {
        clock.set(NOW);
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
    void cleanRows() {
        // 근거: V322 FK·V340 정리 순서 — 정정 자식부터 지워 환불·반품·출고 부모를 보호한다.
        jdbc.update("DELETE FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID IN (SELECT ORDER_ITEM_ID FROM ORD_ORDER_ITEM WHERE ORDER_ID > ?) ORDER BY CORRECTION_SN DESC", maxOrderId);
        clock.set(NOW);
        // C42-008에서 서비스가 만든 원장·상세를 참조 순서대로 정리한다.
        jdbc.update("DELETE FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID > ? ORDER BY REVENUE_LEDGER_ID DESC", maxOrderId);
        jdbc.update("DELETE d FROM CLM_POST_SALE_REFUND_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID WHERE i.ORDER_ID > ?", maxOrderId);
        if (auditMonthCreated) jdbc.update("DELETE FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = '202612'");
        auditMonthCreated = false;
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

    // ---------------------------------------------------------------- C42-008: 실제 서비스 → 환불 → 정산 대사

    /**
     * 승인 원문: docs/db/2-4차구현/01_승인묶음.md 배송비-2 B 1~3항, 배송비-3 A 1~5항.
     * 시험 자료: 코트 359,000원, 회원 1 등급 할인 2% = 7,180원, 한 벌 결제 351,820원.
     * 쿠폰·적립금·예치금 사용 0원, 회수비 별도 수납(환불 차감 0원). 세 벌 결제 1,055,460원.
     * 변심만 먼저 확정되면 최초 배송비 3,000원을 빼서 348,820원, 뒤 판매자 귀책에서
     * 351,820 + 3,000 = 354,820원 반환. 판매자 귀책이 먼저면 매회 351,820원.
     * 결품은 배송 전 취소라 상품 매출 반대 행을 만들지 않는다. 판매 후 환불과 구분하여
     * 원장 잔액 = 배송한 상품 결제액 - (누적 환불 - 배송 전 결품 상품액)으로 대사한다.
     * 아래 숫자는 제품 환불 함수나 실제 조회 결과에서 계산하지 않은 손계산 상수다.
     */
    static Stream<Arguments> moneyAuditCases() {
        Step c = new Step(CHANGE, 0), s = new Step(SHORT, 1),
                d = new Step(DEFECT, 0), m = new Step(MISSING, 1), last = new Step(CHANGE, 1);
        return Stream.of(
                Arguments.of("부분 반품 뒤 결품", List.of(c, s, c),
                        List.of(348820L, 354820L, 351820L), List.of(354820L, 351820L, 0L)),
                Arguments.of("결품 뒤 반품", List.of(s, c, c),
                        List.of(351820L, 351820L, 351820L), List.of(0L, 351820L, 0L)),
                Arguments.of("불량과 변심", List.of(d, c, last),
                        List.of(351820L, 351820L, 351820L), List.of(703640L, 351820L, 0L)),
                Arguments.of("변심 뒤 미수령", List.of(c, m, c),
                        List.of(348820L, 354820L, 351820L), List.of(706640L, 351820L, 0L)),
                Arguments.of("불량과 변심 순서 바꿈", List.of(c, d, last),
                        List.of(348820L, 354820L, 351820L), List.of(706640L, 351820L, 0L)));
    }

    @ParameterizedTest(name = "C42-008 {0}")
    @MethodSource("moneyAuditCases")
    @DisplayName("혼합 귀책 다섯 흐름: 회차별 손계산 환불·결제 취소·복원·매출 원장·월 정산을 실제 MySQL로 대사")
    void mixedFaultMoneyAudit(String scenario, List<Step> steps, List<Long> refunds, List<Long> balances) {
        auditMonthCreated = jdbc.update("""
                INSERT INTO SCM_SETTLEMENT_MONTHLY_CLOSING (CLOSING_YM, CREATED_BY_TYPE_CD, CREATED_BY)
                SELECT '202612', 'SYSTEM', 'C42-008' WHERE NOT EXISTS
                (SELECT 1 FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = '202612')
                """) == 1;
        assertThat(jdbc.queryForObject("SELECT SETTLEMENT_CLOSING_STATUS_CD FROM SCM_SETTLEMENT_MONTHLY_CLOSING WHERE CLOSING_YM = '202612'", String.class))
                .as("대사할 시험 월은 열려 있어야 함").isEqualTo("OPEN");
        Order o = order(false, 2, 1);
        assertThat(o.paid()).as("손계산 시험 자료의 결제액").isEqualTo(1055460L);
        assertThat(o.items()).extracting(Item::pay).containsExactly(703640L, 351820L);
        assertThat(auditSum("ORD_ORDER", "POINT_USED_AMT + DEPOSIT_USED_AMT", "ORDER_ID", o.id())).isZero();
        threshold(o, false, steps);
        long cumulative = 0;
        for (int n = 0; n < steps.size(); n++) {
            Step step = steps.get(n);
            if (step.kind() != SHORT && !boxes.containsKey(o.id())) {
                ship(o, steps);
                revenue.recognize(o.id(), java.time.YearMonth.of(2026, 12), note -> {
                    throw new AssertionError(scenario + " 매출 알림: " + note);
                });
            }
            long before = refunded(o);
            act(o, step);
            cumulative += refunds.get(n);
            assertThat(refunded(o) - before).as(scenario + " 회차 " + (n + 1)).isEqualTo(refunds.get(n));
            assertThat(refundCount(o)).as("회차마다 환불 요청 하나").isEqualTo(n + 1);
            assertThat(auditSum("PAY_REFUND_REQUEST", "REFUND_TOTAL_AMT", "ORDER_ID", o.id())).isEqualTo(cumulative);
            assertThat(auditSum("PAY_REFUND_REQUEST", "PAYMENT_REFUND_AMT", "ORDER_ID", o.id())).isEqualTo(cumulative);
            assertThat(auditSum("PAY_REFUND_REQUEST", "PAYMENT_REFUND_COMPLETED_AMT", "ORDER_ID", o.id())).isEqualTo(cumulative);
            assertThat(auditSum("PAY_PAYMENT_REFUND", "REFUND_AMT", "PAYMENT_ID", o.paymentId())).isEqualTo(cumulative);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? AND REFUND_REQUEST_STATUS_CD <> 'COMPLETED'", Long.class, o.id())).isZero();
            assertThat(auditSum("PAY_REFUND_REQUEST", "POINT_RESTORE_AMT + POINT_RESTORE_COMPLETED_AMT + DEPOSIT_RESTORE_AMT + DEPOSIT_RESTORE_COMPLETED_AMT", "ORDER_ID", o.id()))
                    .as("사용하지 않은 적립금·예치금은 복원도 0원").isZero();
            settled(o, cumulative);
            revenue.recognize(o.id(), java.time.YearMonth.of(2026, 12), note -> {
                throw new AssertionError(scenario + " 환불 후 매출 알림: " + note);
            });
            if (step.kind() == SHORT) {
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID = ? AND ORDER_ITEM_ID = ?", Long.class,
                        o.id(), o.items().get(step.item()).id())).as("배송 전 결품 상품에 가상의 매출·반대 행을 만들지 않음").isZero();
            }
            long expectedBalance = balances.get(n);
            assertThat(auditSum("SCM_SETTLEMENT_REVENUE_LEDGER", "NET_REVENUE_AMT", "ORDER_ID", o.id()))
                    .as(scenario + " 회차 " + (n + 1) + " 매출 원장 잔액").isEqualTo(expectedBalance);
            assertThat(auditSum("SCM_SETTLEMENT_REVENUE_LEDGER", "SUPPLY_REVENUE_AMT + VAT_AMT", "ORDER_ID", o.id()))
                    .as("공급가액 + 부가세 = 순매출").isEqualTo(expectedBalance);
            assertThat(revenue.recognize(o.id(), java.time.YearMonth.of(2026, 12), note -> {
                throw new AssertionError(note);
            })).as("원장 재실행 중복 없음").isZero();
            auditMonthly(expectedBalance, o);
        }
        assertThat(cumulative).isEqualTo(1055460L);
        assertThat(auditSum("SCM_SETTLEMENT_REVENUE_LEDGER", "VAT_AMT", "ORDER_ID", o.id())).as("전량 종료 뒤 부가세도 0원").isZero();
    }

    private long auditSum(String table, String amount, String keyColumn, long id) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(" + amount + "), 0) FROM " + table + " WHERE " + keyColumn + " = ?", Long.class, id);
    }

    /** 실제 월 집계 SQL도 호출한다. 이번 주문 이외의 원장은 시험 트랜잭션 안에서만 제외하고 모두 롤백한다. */
    private void auditMonthly(long expectedBalance, Order o) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbc.update("DELETE FROM SCM_SETTLEMENT_FREIGHT_COST_ALLOCATION");
            jdbc.update("DELETE FROM SCM_SETTLEMENT_REVENUE_LEDGER WHERE ORDER_ID IS NULL OR ORDER_ID <> ? ORDER BY REVENUE_LEDGER_ID DESC", o.id());
            revenue.aggregate("202612");
            assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(NET_REVENUE_AMT), 0) FROM SCM_SETTLEMENT_MONTHLY_REVENUE WHERE RECOGNITION_YM = '202612'", Long.class))
                    .as("월 정산 줄의 합").isEqualTo(expectedBalance);
            status.setRollbackOnly();
        });
    }

    // ---------------------------------------------------------------- 무료배송으로 면제받은 주문 (배송비-3 A 1·2·3항)

    static Stream<Arguments> eachReason() {
        List<Arguments> out = new ArrayList<>();
        for (Kind k : List.of(SHORT, MISSING, DEFECT))
            for (boolean sellerFirst : new boolean[]{false, true})
                for (boolean low : new boolean[]{false, true}) out.add(Arguments.of(k, sellerFirst, low));
        return out.stream();
    }

    @ParameterizedTest(name = "{0}, 판매자 귀책 먼저 {1}, 낮은 기준 {2}")
    @MethodSource("eachReason")
    @DisplayName("면제 배송비: 사유 하나와 단순 변심이 섞이면 어느 차례든 빼지 않고, 먼저 뺐으면 판매자 귀책이 확정될 때 돌려준다")
    void oneReasonEitherOrder(Kind reason, boolean sellerFirst, boolean low) {
        Step change = new Step(CHANGE, 0), seller = new Step(reason, 1);
        Order o = order(false, 1, 1);
        // 셈: 변심 한 벌 + 판매자 귀책 한 벌 = 낸 돈 전부, 빼는 배송비 0
        play(o, low, sellerFirst ? List.of(seller, change) : List.of(change, seller));
        settled(o, o.paid());
    }

    static Stream<Arguments> allReasons() {
        // 불량과 변심은 SKU 1의 두 벌, 결품은 SKU 2, 미수령은 SKU 3
        Step c = new Step(CHANGE, 0), d = new Step(DEFECT, 0), s = new Step(SHORT, 1), m = new Step(MISSING, 2);
        return Stream.of(List.of(c, s, m, d), List.of(c, d, m, s), List.of(c, m, d, s), List.of(s, c, m, d), List.of(m, c, d, s), List.of(d, c, s, m),
                        List.of(s, m, c, d), List.of(s, m, d, c), List.of(d, m, s, c), List.of(m, d, s, c))
                .flatMap(x -> Stream.of(Arguments.of(x, false), Arguments.of(x, true)));
    }

    @ParameterizedTest(name = "{0}, 낮은 기준 {1}")
    @MethodSource("allReasons")
    @DisplayName("면제 배송비: 결품, 미수령, 불량이 모두 섞이면 변심이 몇 번째든 합계가 같고, 뺐던 3,000원은 처음 확정된 판매자 귀책에서 한 번만 돌아간다")
    void allReasonsAnyOrder(List<Step> steps, boolean low) {
        Order o = order(false, 2, 1, 1);
        // 셈: 네 벌이 모두 끝남 = 낸 돈 전부. 판매자 귀책이 세 번이어도 돌려주는 3,000원은 한 번
        play(o, low, steps);
        settled(o, o.paid());
    }

    static Stream<Arguments> oneItemCases() {
        List<Arguments> out = new ArrayList<>();
        for (boolean low : new boolean[]{false, true}) {
            out.add(Arguments.of(SHORT, true, low));   // 출고하지 않은 수량이 남은 상품은 배송 완료가 아니라 반품이 먼저일 수 없다
            for (Kind k : List.of(MISSING, DEFECT))
                for (boolean sellerFirst : new boolean[]{false, true}) out.add(Arguments.of(k, sellerFirst, low));
        }
        return out.stream();
    }

    @ParameterizedTest(name = "{0}, 판매자 귀책 먼저 {1}, 낮은 기준 {2}")
    @MethodSource("oneItemCases")
    @DisplayName("면제 배송비, 한 상품 세 벌: 한 벌은 판매자 귀책, 한 벌은 변심이면 두 벌 값을 그대로 돌려주고, 남은 한 벌까지 변심으로 반품해도 빼지 않는다")
    void partOfOneItem(Kind reason, boolean sellerFirst, boolean low) {
        Step change = new Step(CHANGE, 0), seller = new Step(reason, 0);
        Order o = order(false, 3);
        // 셈: 두 벌이 끝나면 (결제 금액 ÷ 3 버림) × 2, 세 벌이 끝나면 끝수까지 낸 돈 전부
        play(o, low, sellerFirst ? List.of(seller, change, change) : List.of(change, seller, change));
        settled(o, o.paid());
    }

    @ParameterizedTest(name = "{0}, 판매자 귀책 먼저 {1}, 낮은 기준 {2}")
    @MethodSource("eachReason")
    @DisplayName("면제 배송비, 다른 상품 두 벌 가운데 한 벌만 판매자 귀책이고 한 벌은 남아도 같다")
    void partOfAnotherItem(Kind reason, boolean sellerFirst, boolean low) {
        Step change = new Step(CHANGE, 0), seller = new Step(reason, 1);
        Order o = order(false, 1, 2);
        play(o, low, sellerFirst ? List.of(seller, change) : List.of(change, seller));
        // 셈: 변심 한 벌 값 + 다른 상품 결제 금액 ÷ 2 버림, 빼는 배송비 0
        settled(o, o.items().get(0).pay() + o.items().get(1).pay() / 2);
    }

    static Stream<Arguments> oneArrival() {
        return Stream.of(Arguments.of(false, false), Arguments.of(false, true), Arguments.of(true, false), Arguments.of(true, true));
    }

    @ParameterizedTest(name = "불량 신청 먼저 {0}, 낮은 기준 {1}")
    @MethodSource("oneArrival")
    @DisplayName("면제 배송비: 한 상품의 불량 한 벌과 변심 한 벌이 한 번에 도착해도 섞인 주문이라 빼지 않는다")
    void bothInOneArrival(boolean defectFirst, boolean low) {
        Step change = new Step(CHANGE, 0), defect = new Step(DEFECT, 0);
        Order o = order(false, 2);
        threshold(o, low, List.of(defect));
        ship(o, List.of());
        for (Step s : defectFirst ? List.of(defect, change) : List.of(change, defect)) { tick(); prepare(o, s); }
        tick();
        giveBack(o, 0, 1, 1, version(o, 0));
        settled(o, o.paid());   // 셈: 두 벌 값 = 낸 돈 전부, 빼는 배송비 0
    }

    // ---------------------------------------------------------------- 단순 변심만 (배송비-2 B 4항, 배송비-3 A 5항)

    @Test
    @DisplayName("단순 변심만: 남은 금액이 기준보다 적어지는 반품에서 3,000원을 한 번 빼고, 남은 금액이 기준과 같으면 빼지 않는다")
    void changeOfMindOnly() {
        Step first = new Step(CHANGE, 0), second = new Step(CHANGE, 1);
        Order high = order(false, 1, 1);
        play(high, false, List.of(first, second));   // 첫 반품에서 뺌
        settled(high, high.paid() - FEE);            // 셈: 낸 돈 − 3,000

        Order edge = order(false, 1, 1);
        setThreshold(edge, edge.items().get(1).net());   // 첫 반품 뒤 남는 금액 = 기준
        ship(edge, List.of());
        act(edge, first);
        assertThat(refunded(edge)).as("남은 금액 = 기준이면 그대로").isEqualTo(edge.items().get(0).pay());
        act(edge, second);
        settled(edge, edge.paid() - FEE);   // 셈: 낸 돈 − 3,000 (두 번째 반품에서 한 번)
    }

    @Test
    @DisplayName("신청 두 건이 한 번에 도착하면 첫 신청을 가리키는 상세 하나로 전체 수량을 담는다")
    void postSaleTwoClaimsOneArrival() {
        Order o = order(false, 2);
        threshold(o, false, List.of(new Step(DEFECT, 0)));
        ship(o, List.of());
        tick(); prepare(o, new Step(CHANGE, 0));
        long first = jdbc.queryForObject("SELECT CLAIM_ITEM_ID FROM CLM_CLAIM_ITEM WHERE ORDER_ITEM_ID=?", Long.class, o.items().get(0).id());
        tick(); prepare(o, new Step(DEFECT, 0));
        tick(); giveBack(o, 0, 1, 1, version(o, 0));
        var row = jdbc.queryForMap("SELECT * FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID=?", o.items().get(0).id());
        assertThat(((Number) row.get("CLAIM_ITEM_ID")).longValue()).isEqualTo(first);
        assertThat(((Number) row.get("REFUNDED_QTY")).intValue()).isEqualTo(2);
        assertThat(revenueMapper.findItems(o.id())).allSatisfy(i -> assertThat(i.missingClaimAt).isNull());
        settled(o, o.paid());
    }

    @Test
    @DisplayName("판매 후 반품: 환불 요청과 승인된 금액 상세가 함께 저장된다")
    void postSaleArrivalDetail() {
        Order o = order(true, 1, 1);
        playOnly(o, List.of(new Step(DEFECT, 0), new Step(DEFECT, 1)));
        var rows = jdbc.queryForList("SELECT d.* FROM CLM_POST_SALE_REFUND_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID=d.ORDER_ITEM_ID WHERE i.ORDER_ID=? ORDER BY d.POST_SALE_REFUND_DETAIL_ID", o.id());
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("REFUND_PROCESS_TYPE_CD", "ARRIVAL");
        assertThat(((Number) rows.get(1).get("ORIGINAL_DELIVERY_FEE_REFUND_AMT")).longValue()).isEqualTo(FEE);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_POST_SALE_REFUND_DETAIL d JOIN PAY_REFUND_REQUEST r ON r.REFUND_REQUEST_ID=d.REFUND_REQUEST_ID WHERE r.ORDER_ID=? AND d.PAYMENT_REFUND_AMT=r.PAYMENT_REFUND_AMT AND d.POINT_RESTORE_AMT=r.POINT_RESTORE_AMT AND d.GROSS_SALES_AMT-d.COUPON_DISCOUNT_AMT-d.OTHER_DISCOUNT_AMT-d.POINT_RESTORE_AMT-d.DEPOSIT_RESTORE_AMT-d.ROUNDING_DIFF_AMT=d.ITEM_REFUND_AMT", Integer.class, o.id())).isEqualTo(2);
    }

    @Test
    @DisplayName("구매 확정 뒤 미수령만 상세를 저장하고 원래 운송장과 상품을 잇는다")
    void postSaleMissingDetail() {
        Order o = order(true, 2);
        ship(o, List.of());
        jdbc.update("UPDATE ORD_ORDER_ITEM_DETAIL SET ORDER_ITEM_STATUS_CD='PURCHASE_CONFIRMED' WHERE ORDER_ITEM_ID=?", o.items().get(0).id());
        act(o, new Step(MISSING, 0));
        var rows = jdbc.queryForList("SELECT * FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID=?", o.items().get(0).id());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("REFUND_PROCESS_TYPE_CD", "MISSING_AFTER_PURCHASE_CONFIRM");
        assertThat(((Number) rows.get(0).get("SOURCE_SHIPMENT_WAYBILL_ID")).longValue()).isEqualTo(boxes.get(o.id()));
        assertThat(((Number) rows.get(0).get("SOURCE_SHIPMENT_REQUEST_ITEM_ID")).longValue()).isEqualTo(o.items().get(0).requestItemId());
        assertThat(rows.get(0).get("CLAIM_ITEM_ID")).isNull();
    }

    @Test
    @DisplayName("뒤늦은 판매자 귀책으로 돌려준 면제 배송비는 승인 전까지 상세에 숨겨 적지 않는다")
    void postSaleUnapprovedWaivedReturn() {
        Order o = order(false, 1, 1);
        play(o, false, List.of(new Step(CHANGE, 0), new Step(DEFECT, 1)));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID=?", Integer.class, o.items().get(0).id())).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM CLM_POST_SALE_REFUND_DETAIL WHERE ORDER_ITEM_ID=?", Integer.class, o.items().get(1).id())).isZero();
        settled(o, o.paid());
    }

    // ---------------------------------------------------------------- 배송비를 낸 주문 (배송비-1 A)

    static Stream<List<Step>> paidMixed() {
        List<List<Step>> out = new ArrayList<>();
        for (Kind k : List.of(SHORT, MISSING, DEFECT)) {
            out.add(List.of(new Step(CHANGE, 0), new Step(k, 1)));
            out.add(List.of(new Step(k, 1), new Step(CHANGE, 0)));
        }
        allReasons().map(Arguments::get).filter(a -> !(boolean) a[1]).forEach(a -> out.add(steps(a[0])));
        return out.stream();
    }

    @SuppressWarnings("unchecked")
    private static List<Step> steps(Object o) { return (List<Step>) o; }

    @ParameterizedTest(name = "{0}")
    @MethodSource("paidMixed")
    @DisplayName("배송비를 낸 주문: 단순 변심이 섞이면 어느 차례든 처음 배송비 3,000원은 돌려주지 않는다")
    void paidFeeKeptWhenMixed(List<Step> steps) {
        Order o = steps.size() == 2 ? order(true, 1, 1) : order(true, 2, 1, 1);
        playOnly(o, steps);
        settled(o, o.paid() - FEE);   // 셈: 상품 값 전부 = 낸 돈 − 3,000
    }

    static Stream<List<Step>> paidSellerOnly() {
        Step d = new Step(DEFECT, 0), s = new Step(SHORT, 1), m = new Step(MISSING, 2);
        return Stream.of(List.of(d, s, m), List.of(d, m, s), List.of(s, d, m), List.of(s, m, d), List.of(m, d, s), List.of(m, s, d));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("paidSellerOnly")
    @DisplayName("배송비를 낸 주문: 모두 판매자 귀책이면 어느 차례든 처음 배송비까지 낸 돈을 모두 돌려준다")
    void paidFeeReturnedWhenAllSeller(List<Step> steps) {
        Order o = order(true, 1, 1, 1);
        playOnly(o, steps);
        settled(o, o.paid());   // 셈: 상품 값 전부 + 3,000 = 낸 돈
    }

    // ---------------------------------------------------------------- 확정되지 않은 판매자 귀책은 치지 않는다

    @Test
    @DisplayName("도착 전인 불량 신청은 치지 않아 변심 반품에서 뺀다. 철회해도 그대로고, 다시 신청한 불량이 도착해 확정되면 그때 돌려준다")
    void openThenWithdrawnClaimNotCounted() {
        Order o = order(false, 1, 1);
        threshold(o, false, List.of());
        ship(o, List.of());
        String open = prepare(o, new Step(DEFECT, 1));
        act(o, new Step(CHANGE, 0));
        long deducted = o.items().get(0).pay() - FEE;   // 셈: 변심 한 벌 값 − 3,000
        settled(o, deducted);
        tick();
        withdraw(o, open);
        settled(o, deducted);
        act(o, new Step(DEFECT, 1));
        settled(o, o.paid());   // 셈: 두 벌 값, 뺐던 3,000원은 돌아감
    }

    @Test
    @DisplayName("이미 철회한 불량 신청이 있어도 단순 변심만 있는 주문과 같이 뺀다")
    void withdrawnBeforeChangeNotCounted() {
        Order o = order(false, 1, 1);
        threshold(o, false, List.of());
        ship(o, List.of());
        String claimNo = prepare(o, new Step(DEFECT, 1));
        tick();
        withdraw(o, claimNo);
        act(o, new Step(CHANGE, 0));
        settled(o, o.items().get(0).pay() - FEE);   // 셈: 변심 한 벌 값 − 3,000
    }

    @ParameterizedTest(name = "거절이 먼저 {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("거절된 불량 신청(오지 않아 닫음)은 변심 반품의 앞이든 뒤든 치지 않는다")
    void rejectedClaimNotCounted(boolean rejectFirst) {
        Order o = order(false, 1, 1);
        threshold(o, false, List.of());
        ship(o, List.of());
        Step change = new Step(CHANGE, 0);
        prepare(o, change);
        String defect = prepare(o, new Step(DEFECT, 1));
        if (!rejectFirst) finish(o, change);
        clock.set(LocalDateTime.of(2026, 12, 22, 10, 0));
        long ver = notArrived.listByOrderNo(o.no()).stream().filter(c -> c.claim().claimNo().equals(defect)).findFirst().orElseThrow().rowVersion();
        assertThat(asWorker(() -> notArrived.check(o.no(), defect, NotArrivedReturnService.Cause.CUSTOMER, "12-22 고객과 통화: 보내지 않고 계속 입기로 함", ver, "127.0.0.1")).closed()).isTrue();
        assertThat(jdbc.queryForObject("SELECT CLAIM_STATUS_CD FROM CLM_CLAIM WHERE CLAIM_NO = ?", String.class, defect)).isEqualTo("REJECTED");
        tick();
        if (rejectFirst) finish(o, change);
        settled(o, o.items().get(0).pay() - FEE);   // 셈: 변심 한 벌 값 − 3,000
    }

    @Test
    @DisplayName("미수령 확정을 누락 없음으로 고친 주문은 판매자 귀책이 없으므로 변심 반품에서 뺀다")
    void correctedMissingNotCounted() {
        Order o = order(false, 1, 1);
        threshold(o, false, List.of());
        ship(o, List.of());
        tick();
        prepare(o, new Step(MISSING, 1));
        tick();
        confirmMissing(o, 1, 0);
        act(o, new Step(CHANGE, 0));
        settled(o, o.items().get(0).pay() - FEE);   // 셈: 변심 한 벌 값 − 3,000
    }

    // ---------------------------------------------------------------- 한 번만 (배송비-2 B 2·5항, 배송비-3 A 2·3항)

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Kind.class, names = {"SHORT", "MISSING", "DEFECT"})
    @DisplayName("같은 판매자 귀책 요청을 두 번 보내도 환불이 늘지 않고, 남은 한 벌이 같은 사유로 끝나도 3,000원은 다시 돌아가지 않는다")
    void sameRequestTwice(Kind reason) {
        Order o = order(false, 1, 2);
        threshold(o, false, List.of());
        ship(o, reason == SHORT ? List.of(new Step(SHORT, 1), new Step(SHORT, 1)) : List.of());
        act(o, new Step(CHANGE, 0));
        Item b = o.items().get(1);
        long a = o.items().get(0).pay(), half = b.pay() / 2;
        tick();
        Runnable same;
        switch (reason) {
            case SHORT -> {
                String notice = notice();
                same = () -> asWorker(() -> work.reportPickShortage(b.requestItemId(), 1, notice));
            }
            case MISSING -> {
                confirmMissing(o, 1, 2);
                long box = boxes.get(o.id());
                var q = asWorker(() -> shortages.quoteMissingRefund(box, b.requestItemId(), 1));
                same = () -> asWorker(() -> shortages.refundMissing(box, new MissingRefundInput(b.requestItemId(), 1, q.rowVer(), q.refundAmt(), "문의 전화", null), x -> {}));
            }
            default -> {
                prepare(o, new Step(DEFECT, 1));
                prepare(o, new Step(DEFECT, 1));
                long ver = version(o, 1);
                same = () -> giveBack(o, 1, 0, 1, ver);
            }
        }
        same.run();
        assertThat(refunded(o)).as("셈: 변심 한 벌 + 판매자 귀책 한 벌, 빼는 배송비 0").isEqualTo(a + half);
        int requests = refundCount(o);
        try {
            same.run();   // 결품은 "이미 처리함"으로 답하고, 나머지는 행 버전으로 거절한다
        } catch (BusinessException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.ROW_VERSION_CONFLICT);
        }
        assertThat(refunded(o)).as("같은 요청을 다시 보냄").isEqualTo(a + half);
        assertThat(refundCount(o)).isEqualTo(requests);
        tick();
        finish(o, new Step(reason, 1));
        settled(o, o.paid());   // 셈: 세 벌 값 = 낸 돈 전부
        assertThatThrownBy(same::run).as("끝난 주문에 다시 보냄").isInstanceOf(BusinessException.class);
        settled(o, o.paid());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Kind.class, names = {"SHORT", "MISSING", "DEFECT"})
    @DisplayName("뺐던 배송비를 돌려주는 결제사 취소가 실패해 다시 보내고 한 번 더 불러도 결제사에서 나간 돈은 낸 돈과 같다")
    void pgRetryOnce(Kind reason) {
        Order o = order(false, 1, 1);
        Step seller = new Step(reason, 1);
        threshold(o, false, List.of());
        ship(o, List.of(seller));
        act(o, new Step(CHANGE, 0));
        pg.prepareCancel(o.paymentNo() + "-C002", r -> {
            if (r.call() == 1) throw new PgDeclinedException("PROVIDER_ERROR", "잠시 뒤 다시 시도");
            return FakePgClient.doneCancel(r, OffsetDateTime.now());
        });
        act(o, seller);
        assertThat(refunded(o)).as("셈: 두 벌 값 = 낸 돈 전부").isEqualTo(o.paid());
        List<Long> failed = jdbc.queryForList("SELECT PAYMENT_REFUND_ID FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ? AND PAYMENT_REFUND_PROCESS_STATUS_CD = 'FAILED'", Long.class, o.paymentId());
        assertThat(failed).hasSize(1);
        jdbc.update("UPDATE PAY_PAYMENT_REFUND SET NEXT_RETRY_AT = ? WHERE PAYMENT_REFUND_ID = ?", LocalDateTime.now(clock).minusSeconds(1), failed.get(0));
        assertThat(processor.retryCancel(failed.get(0))).isEqualTo(RefundProcessor.Result.COMPLETED);
        processor.retryCancel(failed.get(0));
        assertThat(pg.cancelCalls(o.paymentNo() + "-C002")).as("실패 한 번, 성공 한 번").isEqualTo(2);
        settled(o, o.paid());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = Kind.class, names = {"SHORT", "MISSING", "DEFECT"})
    @DisplayName("변심 반품과 판매자 귀책이 함께 들어와도 어느 쪽이 먼저 끝나든 합계는 낸 돈과 같다")
    void together(Kind reason) throws Exception {
        for (int round = 0; round < 3; round++) {
            Order o = order(false, 1, 1);
            Step change = new Step(CHANGE, 0), seller = new Step(reason, 1);
            threshold(o, false, List.of());
            ship(o, List.of(seller));
            tick();
            prepare(o, change);
            prepare(o, seller);
            atOnce(() -> finish(o, change), () -> finish(o, seller));
            settled(o, o.paid());   // 셈: 두 벌 값, 빼는 배송비 0
        }
    }

    @Test
    @DisplayName("결품 환불 완료 안내 직전에 반품이 들어와도 회원과 결제 잠금이 교착하지 않고 결제사 환불이 끝난다")
    void shortageNoticeAndReturnLockOrder() throws Exception {
        Order o = order(false, 1, 1);
        Step change = new Step(CHANGE, 0), seller = new Step(SHORT, 1);
        threshold(o, false, List.of());
        ship(o, List.of(seller));
        tick();
        prepare(o, change);
        var race = com.shop.NotificationInsertHook.race("PAY_REFUND_COMPLETED",
                com.shop.NotificationInsertHook.Mode.PAUSE_BEFORE,
                () -> { finish(o, seller); return true; },
                () -> { finish(o, change); return true; });
        assertThat(race.holder().ok()).as(race.holder().error()).isTrue();
        assertThat(race.intruder().ok()).as(race.intruder().error()).isTrue();
        assertThat(race.retries()).isZero();
        settled(o, o.paid());
    }

    @Test
    @DisplayName("한 상품의 변심 한 벌과 불량 한 벌의 도착 확인이 함께 들어와도 합계는 낸 돈과 같다")
    void togetherOnOneItem() throws Exception {
        for (int round = 0; round < 3; round++) {
            Order o = order(false, 2);
            Step change = new Step(CHANGE, 0), defect = new Step(DEFECT, 0);
            threshold(o, false, List.of());
            ship(o, List.of());
            tick();
            prepare(o, change);
            prepare(o, defect);
            atOnce(() -> finish(o, change), () -> finish(o, defect));
            settled(o, o.paid());   // 셈: 두 벌 값, 빼는 배송비 0
        }
    }

    // ---------------------------------------------------------------- 반품 회수 배송비와 매일 검증

    @ParameterizedTest(name = "불량 먼저 {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("반품 회수 배송비는 다른 항목: 처음 배송비를 빼지 않게 돼도 변심 신청의 회수 배송비는 고객 부담, 불량 신청은 면제로 남는다")
    void returnShippingFeeIsSeparate(boolean defectFirst) {
        Order o = order(false, 1, 1);
        Step change = new Step(CHANGE, 0), defect = new Step(DEFECT, 1);
        play(o, false, defectFirst ? List.of(defect, change) : List.of(change, defect));
        settled(o, o.paid());   // 셈: 두 벌 값, 빼는 배송비 0
        assertThat(claimOf(o, 0)).containsEntry("FAULT_PARTY_CD", "CUSTOMER").containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", null);
        assertThat(claimOf(o, 1)).containsEntry("FAULT_PARTY_CD", "SELLER").containsEntry("SHIPPING_FEE_WAIVER_REASON_CD", "SELLER_FAULT");
    }

    @Test
    @DisplayName("매일 검증: 세 사유가 섞인 주문을 앞뒤 차례로 처리한 뒤 면제 배송비 규칙과 결제·주문·재고 합계 규칙에 그 주문이 나오지 않는다")
    void dailyChecksClean() {
        Step c = new Step(CHANGE, 0), d = new Step(DEFECT, 0), s = new Step(SHORT, 1), m = new Step(MISSING, 2);
        for (List<Step> steps : List.of(List.of(c, s, m, d), List.of(s, m, d, c))) {
            Order o = order(false, 2, 1, 1);
            play(o, false, steps);
            settled(o, o.paid());   // 셈: 네 벌 값 = 낸 돈 전부
            for (SumChecks.Rule rule : SumCheckProbe.ALL) {
                String rows = String.valueOf(SumCheckProbe.run(sumChecks, rule, LocalDateTime.now(clock), null).get("rows"));
                assertThat(rows).as(rule.code()).doesNotContainPattern("PAY_PAYMENT:" + o.paymentId() + "\\b");
                for (Item i : o.items()) assertThat(rows).as(rule.code()).doesNotContainPattern("ORD_ORDER_ITEM:" + i.id() + "\\b");
            }
        }
    }

    // ---------------------------------------------------------------- 도우미: 차례대로 처리하고 정책의 셈과 견준다

    /** 한 벌씩 처리할 때마다 환불 합계를 정책의 셈과 견준다. low = 판매자 귀책분만 빠졌을 때 남는 금액을 기준으로 (변심이 기준을 깨게) */
    private void play(Order o, boolean low, List<Step> steps) {
        long threshold = threshold(o, low, steps);
        int[] gone = new int[o.items().size()];
        boolean change = false, seller = false;
        for (Step s : steps) {
            if (s.kind() != SHORT && !boxes.containsKey(o.id())) ship(o, steps);
            act(o, s);
            gone[s.item()]++;
            if (s.kind() == CHANGE) change = true; else seller = true;
            long products = 0, left = 0;
            for (int i = 0; i < gone.length; i++) {
                Item it = o.items().get(i);
                products += gone[i] == it.qty() ? it.pay() : it.pay() / it.qty() * gone[i];   // 끝수는 마지막 한 벌이 갖는다
                left += it.net() * (it.qty() - gone[i]) / it.qty();
            }
            // 셈: 끝난 수량의 상품 값 − (변심만 있고 남은 금액 < 기준이면 3,000)
            long expected = products - (change && !seller && left < threshold ? FEE : 0);
            assertThat(refunded(o)).as(steps + " 가운데 " + s + "까지, 기준 " + threshold).isEqualTo(expected);
        }
    }

    /** 가운데 금액은 보지 않고 차례대로만 처리한다 */
    private void playOnly(Order o, List<Step> steps) {
        for (Step s : steps) {
            if (s.kind() != SHORT && !boxes.containsKey(o.id())) ship(o, steps);
            act(o, s);
            refunded(o);
        }
    }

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

    private void withdraw(Order o, String claimNo) {
        ActorContext.runAs(Actor.member(MEMBER), () -> claims.withdrawByMember(MEMBER, o.no(), claimNo));
    }

    /** 둘을 함께 시작한다. 화면이 하듯, 그 사이 금액이나 행 버전이 바뀌어 거절되면 다시 읽고 보낸다 */
    private void atOnce(Runnable a, Runnable b) throws Exception {
        ExecutorService ex = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<?>> fs = new ArrayList<>();
            for (Runnable r : List.of(a, b)) fs.add(ex.submit(() -> { go.await(); rereading(r); return null; }));
            go.countDown();
            for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
        } finally {
            ex.shutdownNow();
        }
    }

    private static void rereading(Runnable r) {
        for (int i = 0; ; i++) {
            try {
                r.run();
                return;
            } catch (BusinessException e) {
                if (i == 3 || !Set.of(ErrorCode.ROW_VERSION_CONFLICT, ErrorCode.REFUND_AMOUNT_CHANGED).contains(e.code())) throw e;
            }
        }
    }

    // ---------------------------------------------------------------- 도우미: 결과 읽기

    /** 그 주문의 환불 합계. 부를 때마다 낸 돈을 넘지 않는지 본다 */
    private long refunded(Order o) {
        long sum = jdbc.queryForObject("SELECT COALESCE(SUM(REFUND_TOTAL_AMT), 0) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Long.class, o.id());
        assertThat(sum).as("환불 합계는 낸 돈을 넘지 않는다").isLessThanOrEqualTo(o.paid());
        assertThat(jdbc.queryForObject("SELECT PG_CANCELED_AMT + REFUND_PENDING_AMT <= APPROVED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Boolean.class, o.paymentId())).isTrue();
        return sum;
    }

    private int refundCount(Order o) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ?", Integer.class, o.id());
    }

    /** 환불 요청의 합, 결제사에서 실제로 나간 돈이 기대 금액과 같고 면제 배송비 매일 검증에 위반이 없다 */
    private void settled(Order o, long expected) {
        // 배송비-2 B 승인 5항, 배송비-3 A 승인 3항 및 ord_content.py 혼합 귀책 규칙: 환불 합계는 낸 돈을 넘지 않는다.
        assertThat(refunded(o)).as("혼합 귀책 환불 상한: DB에서 다시 읽은 요청 합계").isBetween(0L, o.paid());
        assertThat(refunded(o)).as("환불 합계").isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT PG_CANCELED_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Long.class, o.paymentId()))
                .as(() -> "결제사에서 나간 돈; " + refundState(o)).isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT REFUND_PENDING_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", Long.class, o.paymentId())).as("환불 대기").isZero();
        assertThat(daily.violations()).as("면제 배송비 매일 검증").isEmpty();
    }

    /** C34-021: 대기나 재처리로 실패를 숨기지 않고, 요청 누락·미전송·완료 반영 실패를 구별할 상태만 남긴다. */
    private String refundState(Order o) {
        return "payment=" + jdbc.queryForMap("SELECT PG_CANCELED_AMT, REFUND_PENDING_AMT FROM PAY_PAYMENT WHERE PAYMENT_ID = ?", o.paymentId())
                + "; requests=" + jdbc.queryForList("SELECT REFUND_REQUEST_ID, REFUND_TOTAL_AMT, PAYMENT_REFUND_COMPLETED_AMT, REFUND_REQUEST_STATUS_CD, REFUND_HOLD_REASON_CD, NEXT_PROCESS_AT FROM PAY_REFUND_REQUEST WHERE ORDER_ID = ? ORDER BY REFUND_REQUEST_ID", o.id())
                + "; cancels=" + jdbc.queryForList("SELECT REFUND_REQUEST_ID, REFUND_AMT, PAYMENT_REFUND_PROCESS_STATUS_CD FROM PAY_PAYMENT_REFUND WHERE PAYMENT_ID = ? ORDER BY PAYMENT_REFUND_ID", o.paymentId())
                + "; fakePgCalls=" + List.of(pg.cancelCalls(o.paymentNo() + "-C001"), pg.cancelCalls(o.paymentNo() + "-C002"));
    }

    private long version(Order o, int item) {
        return jdbc.queryForObject("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", Long.class, o.items().get(item).id());
    }

    private Map<String, Object> claimOf(Order o, int item) {
        return jdbc.queryForMap("SELECT c.FAULT_PARTY_CD, c.SHIPPING_FEE_WAIVER_REASON_CD FROM CLM_CLAIM c JOIN CLM_CLAIM_ITEM i ON i.CLAIM_ID = c.CLAIM_ID WHERE i.ORDER_ITEM_ID = ?", o.items().get(item).id());
    }

    // ---------------------------------------------------------------- 도우미: 주문과 배송

    /** SKU 1, 2, 3을 차례로 qtys벌 사서 결제한다. paidFee = 처음 배송비 3,000원을 낸 주문 */
    private Order order(boolean paidFee, int... qtys) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null,
                "401동 " + key().substring(0, 8), "DOOR", null, null, null, null);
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

    /** 무료배송 기준으로 면제받은 주문으로 바꾼다. 높은 기준 = 주문 금액 그대로라 한 벌만 빠져도 기준보다 적다 */
    private long threshold(Order o, boolean low, List<Step> steps) {
        long t = 0;
        for (int i = 0; i < o.items().size(); i++) {
            int item = i;
            Item it = o.items().get(i);
            long seller = low ? steps.stream().filter(s -> s.item() == item && s.kind() != CHANGE).count() : 0;
            t += it.net() * (it.qty() - seller) / it.qty();
        }
        setThreshold(o, t);
        return t;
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
