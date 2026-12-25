package com.shop.pickup;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.claim.service.ReturnRequestService;
import com.shop.delivery.domain.ShipmentRow;
import com.shop.delivery.service.DeliveryCompletionService;
import com.shop.delivery.service.WarehouseWorkService;
import com.shop.delivery.service.WarehouseWorkService.IssuedWaybill;
import com.shop.delivery.service.WarehouseWorkService.PackLine;
import com.shop.notification.NotificationTestSupport;
import com.shop.notification.service.NotificationSender;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import com.shop.payment.service.PaymentConfirmRequest;
import com.shop.payment.service.PaymentService;
import com.shop.payment.service.PaymentStartRequest;
import com.shop.pickup.courier.FakeReturnCourierClient;
import com.shop.pickup.courier.FakeReturnCourierClient.Trouble;
import com.shop.pickup.courier.ReturnCourierClient;
import com.shop.pickup.service.PickupBookingService;
import com.shop.pickup.service.PickupBookingService.Booking;
import com.shop.pickup.service.PickupBookingService.Box;
import com.shop.pickup.service.PickupBookingService.BoxLine;
import com.shop.pickup.service.PickupCountService;
import com.shop.pickup.service.PickupCountService.CountLine;
import com.shop.pickup.service.PickupQueryService;
import com.shop.pickup.service.PickupRequestService;
import com.shop.pickup.service.PickupRequestService.Sender;
import com.shop.pickup.service.PickupTrackingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 14번의 독립 판정: 택배사가 인정했지만 그때 환불할 수 없던 분실이 기다렸다가 환불되는지 (CL-219 A).
 * 준비 도구만 11번의 LostRefundPartialTest에서 가져왔고 [판정] 시험은 따로 골랐다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, LossWaitJudgeTest.Clocks.class})
class LossWaitJudgeTest {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 12, 0);
    static final LocalDateTime DAY8 = LocalDateTime.of(2026, 12, 8, 9, 0);
    static final long MEMBER = 1, ADMIN = 21;

    static class MovableClock extends Clock {
        final AtomicReference<Instant> at = new AtomicReference<>();
        void set(LocalDateTime t) { at.set(t.atZone(KST).toInstant()); }
        @Override public ZoneId getZone() { return KST; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return at.get(); }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {
        @Bean @Primary
        MovableClock lossWaitClock() {
            MovableClock c = new MovableClock();
            c.set(NOW);
            return c;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MovableClock clock;
    @Autowired CodeCache codes;
    @Autowired FieldCipher cipher;
    @Autowired NotificationSender sender;
    @Autowired OrderCreateService orders;
    @Autowired PaymentService payments;
    @Autowired WarehouseWorkService work;
    @Autowired DeliveryCompletionService completion;
    @Autowired ReturnRequestService claims;
    @Autowired PickupRequestService requests;
    @Autowired PickupBookingService bookings;
    @Autowired PickupTrackingService tracking;
    @Autowired PickupCountService counts;
    @Autowired com.shop.batch.SumCheckMapper sums;
    @Autowired PickupQueryService queries;
    @Autowired FakeReturnCourierClient courier;

    @BeforeEach
    void open() {
        clock.set(NOW);
        // 시험마다 같은 상품을 다시 사므로 재고를 넉넉히 두고 재판매 의심 보류를 끈다
        jdbc.update("UPDATE INV_STOCK SET NORMAL_QTY = 500, SOLD_OUT_AT = NULL WHERE SKU_ID = 1 AND WAREHOUSE_ID = 1");
        jdbc.update("UPDATE PRD_STYLE_SALE_DETAIL SET DAILY_LIMIT_QTY = NULL, PER_MEMBER_TOTAL_LIMIT_QTY = NULL, PER_ORDER_LIMIT_QTY = NULL");
        jdbc.update("UPDATE SYS_CODE SET ATTR1_VAL = '9999', ATTR5_VAL = '9999' WHERE CODE_GROUP_CD = 'ORDER_POLICY' AND CODE_CD = 'RESALE_DETECT_QTY'");
        jdbc.update("UPDATE MBR_GRADE SET MONTHLY_FREE_RETURN_EXCHANGE_LIMIT_CNT = NULL WHERE GRADE_ID = 4");   // 반품 배송비가 금액에 섞이지 않게 무료 횟수를 막지 않는다
        codes.reload();
    }

    static final com.shop.courier.domain.AccidentKind PICKUP = com.shop.courier.domain.AccidentKind.PICKUP;
    static final LocalDateTime AT = LocalDateTime.of(2026, 12, 11, 12, 0);

    @Autowired com.shop.courier.service.AccidentService accidents;
    @Autowired com.shop.order.service.ConsumerWithdrawalReturnService returns;
    @Autowired com.shop.courier.service.CompensationService money;
    @Autowired com.shop.order.service.LostClaimService lost;
    @Autowired com.shop.pickup.mapper.PickupCheckMapper dailyChecks;

    /** 언제나: 환불의 합은 그 주문의 상품에 낸 금액을 넘지 않고, 분실로 확정한 수량은 창고에 오지 않은 수량을 넘지 않으며, 매일 검증에 걸리는 것이 없다 */
    @AfterEach
    void neverMoreThanPaidOrMissing() {
        assertThat(jdbc.queryForList("""
                SELECT o.ORDER_NO FROM ORD_ORDER o JOIN (SELECT ORDER_ID, SUM(ITEM_PAYMENT_AMT) a FROM ORD_ORDER_ITEM GROUP BY ORDER_ID) i ON i.ORDER_ID = o.ORDER_ID
                  JOIN (SELECT ORDER_ID, SUM(REFUND_TOTAL_AMT) r FROM PAY_REFUND_REQUEST GROUP BY ORDER_ID) x ON x.ORDER_ID = o.ORDER_ID
                 WHERE o.ORDER_ID IN (SELECT c.ORDER_ID FROM CLM_CLAIM c JOIN CLM_CLAIM_ITEM ci ON ci.CLAIM_ID = c.CLAIM_ID JOIN DLV_PICKUP_REQUEST_ITEM p ON p.CLAIM_ITEM_ID = ci.CLAIM_ITEM_ID JOIN DLV_PICKUP_REQUEST r ON r.PICKUP_REQUEST_ID = p.PICKUP_REQUEST_ID WHERE r.CREATED_BY = '21')
                   AND x.r > i.a""")).as("낸 금액보다 많이 환불한 주문").isEmpty();
        assertThat(jdbc.queryForList("""
                SELECT ci.CLAIM_ITEM_ID FROM CLM_CLAIM_ITEM ci JOIN DLV_PICKUP_REQUEST_ITEM p ON p.CLAIM_ITEM_ID = ci.CLAIM_ITEM_ID JOIN DLV_PICKUP_REQUEST r ON r.PICKUP_REQUEST_ID = p.PICKUP_REQUEST_ID
                 WHERE r.CREATED_BY = '21' AND ci.CONFIRMED_COURIER_LOST_QTY > p.REQUEST_QTY - p.CANCELED_QTY - p.ARRIVED_QTY""")).as("오지 않은 수량보다 많은 분실").isEmpty();
        for (String rule : List.of("LOST_CLAIM_REVIEW", "RETURN_APPROVED_OVER_ARRIVED")) assertThat(dailyChecks.check(rule, 100)).as(rule).isEmpty();
        noThreeWayViolation();
    }

    // ---------------------------------------------------------------- 시험

    @Autowired com.shop.delivery.service.WaybillShortageService shortages;
    @Autowired org.springframework.transaction.PlatformTransactionManager txm;

    private record Sent(long waybillId, long requestItemId) {}

    private Sent sent(Made m) {
        Map<String, Object> r = jdbc.queryForMap("SELECT wi.SHIPMENT_WAYBILL_ID w, wi.SHIPMENT_REQUEST_ITEM_ID i FROM DLV_SHIPMENT_WAYBILL_ITEM wi JOIN DLV_SHIPMENT_REQUEST_ITEM ri ON ri.SHIPMENT_REQUEST_ITEM_ID = wi.SHIPMENT_REQUEST_ITEM_ID JOIN DLV_SHIPMENT_REQUEST q ON q.SHIPMENT_REQUEST_ID = ri.SHIPMENT_REQUEST_ID JOIN ORD_ORDER o ON o.ORDER_ID = q.ORDER_ID WHERE o.ORDER_NO = ? AND q.SHIPMENT_REQUEST_REASON_CD = 'ORDER'", m.orderNo());
        return new Sent(l(r.get("w")), l(r.get("i")));
    }

    /** 고객이 처음부터 한 벌을 받지 못했다고 확정한다: 주문 상품이 배송 완료에서 출고로 돌아간다 */
    private void oneNeverArrived(Made m) {
        Sent s = sent(m);
        admin(() -> shortages.confirm(s.waybillId(), List.of(new com.shop.delivery.service.WaybillShortageService.ShortageInput(s.requestItemId(), 1, "WAREHOUSE_OMISSION", 0, null)), "고객 전화"));
        assertThat(orderItem(m)).containsEntry("ORDER_ITEM_STATUS_CD", "SHIPPED");
    }

    /** 회수하던 상자 하나가 비어서 왔고 사고를 청구해 두었다 */
    private Claimed emptyBox(Made m, int qty) {
        String no = book(m, qty).trackingNos().get(0);
        arrive(List.of(no));
        count(m, no, 0);
        long b = boxId(no);
        admin(() -> counts.resolve(b, m.itemId(), qty, 0, 0, null, lineVer(b, m.itemId()), ADMIN));
        return claimed(m, b, AT);
    }

    private String accidentStatus(Claimed a) { return jdbc.queryForObject("SELECT COMPENSATION_DECISION_CD FROM DLV_PICKUP_WAYBILL_ACCIDENT WHERE PICKUP_WAYBILL_ACCIDENT_ID = ?", String.class, a.id()); }

    private com.shop.delivery.service.WaybillShortageService.MissingRefundResult refundMissing(Made m) {
        Sent s = sent(m);
        var q = admin(() -> shortages.quoteMissingRefund(s.waybillId(), s.requestItemId(), 1));
        return admin(() -> shortages.refundMissing(s.waybillId(), new com.shop.delivery.service.WaybillShortageService.MissingRefundInput(s.requestItemId(), 1, q.rowVer(), q.refundAmt(), "문의 전화",
                new com.shop.delivery.service.WaybillShortageService.CustomerRequest("PHONE", LocalDateTime.now(clock), "환불을 원함")), r -> {}));
    }

    @Test
    @DisplayName("[판정] 다른 한 벌이 미수령이라 못 한 분실 환불: 인정은 저장되고 기다린다. 재발송이 배송 완료가 되면 저절로 한 번만 환불한다")
    void waitsForReshipment() {
        Made m = made(3, 1);
        Claimed a = emptyBox(m, 1);
        oneNeverArrived(m);
        decide(a, "APPROVED_FULL", 50_000);
        assertThat(accidentStatus(a)).as("배상 결정은 저장").isEqualTo("APPROVED_FULL");
        assertThat(refunds(m)).as("아직 환불할 수 없다").isEmpty();
        assertThat(claimItem(m)).containsEntry("ITEM_RESULT_CD", "PENDING").containsEntry("APPROVED_QTY", 0);

        Sent s = sent(m);
        var r = admin(() -> shortages.requestMissingReship(s.waybillId(), List.of(new com.shop.delivery.service.WaybillShortageService.ReshipInput(s.requestItemId(), 1))));
        long ri = num("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", r.shipmentRequestId());
        assertThat(admin(() -> work.release(r.shipmentRequestId())).done()).isTrue();
        ShipmentRow sh = admin(() -> work.createShipment(List.of(r.shipmentRequestId())));
        IssuedWaybill w = admin(() -> work.issueWaybill(sh.shipmentId, List.of(new PackLine(ri, 1)), "MEDIUM"));
        admin(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(admin(() -> work.dispatch(sh.shipmentId)).done()).isTrue();
        assertThat(refunds(m)).as("보내기만 해서는 아직").isEmpty();
        clock.set(AT.plusDays(2));
        admin(() -> completion.markDelivered(w.waybillId(), AT.plusDays(1), "문 앞 배달"));

        long one = num("SELECT FLOOR(i.ITEM_PAYMENT_AMT / 3) FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
        assertThat(refunds(m)).as("한 벌 값, 한 번").containsExactly(one);
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("APPROVED_QTY", 1).containsEntry("ITEM_RESULT_CD", "APPROVED");
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
        assertThat(orderItem(m)).containsEntry("RETURNED_QTY", 1).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        assertThat(num("SELECT COUNT(*) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE CONCAT('WITHDRAW_RETURN:', ?, ':%')", orderItem(m).get("ORDER_ITEM_ID"))).as("온 것이 없으니 재고 기록도 없다").isZero();
    }

    @Test
    @DisplayName("[판정] 미수령 한 벌을 재발송 대신 환불하면 그 자리에서 기다리던 분실도 환불한다: 미수령과 분실이 한 벌씩이고 합은 낸 금액의 두 벌 값을 넘지 않는다")
    void waitsForMissingRefund() {
        Made m = made(3, 1);
        Claimed a = emptyBox(m, 1);
        oneNeverArrived(m);
        decide(a, "APPROVED_PARTIAL", 10_000);
        assertThat(refunds(m)).isEmpty();
        refundMissing(m);
        long paid = num("SELECT i.ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
        assertThat(refunds(m)).hasSize(2).allSatisfy(x -> assertThat(x).isEqualTo(paid / 3));
        assertThat(orderItem(m)).containsEntry("CANCELED_QTY", 1).containsEntry("RETURNED_QTY", 1).containsEntry("ORDER_ITEM_STATUS_CD", "DELIVERED");
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
    }

    @Test
    @DisplayName("[판정] 세 상자를 하루에 하나씩 인정: 회차마다 한 벌 값이고 키가 겹치지 않으며 마지막에 1원까지 낸 금액과 같다")
    void threeAdmissions() {
        Shorts x = shorts(3);
        inspect(x.m(), 3);
        for (int k = 0; k < 3; k++) {
            clock.set(AT.plusDays(k + 1));
            decide(x.accidents().get(k), "APPROVED_FULL", 50_000);
            assertThat(refunds(x.m())).as("인정 " + (k + 1) + "번째").hasSize(k + 2);
            assertThat(l(claimItem(x.m()).get("CONFIRMED_COURIER_LOST_QTY"))).isEqualTo(k + 1);
        }
        everyPieceRefunded(x.m(), 3, 3);
        assertThat(num("SELECT COUNT(DISTINCT REFUND_REQUEST_KEY_VAL) FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE o.ORDER_NO = ? AND REFUND_REQUEST_KEY_VAL LIKE 'WITHDRAW_LOST:%'", x.m().orderNo())).isEqualTo(3);
    }

    @Test
    @DisplayName("[판정] 결제에 돌려줄 돈이 모자라면 배상 결정만 저장하고 주문·클레임·쿠폰은 하나도 바꾸지 않는다. 돈이 맞으면 다시 볼 때 환불한다")
    void balanceShort() {
        Made m = made(1);
        Claimed a = emptyBox(m, 1);
        String pay = "UPDATE PAY_PAYMENT p JOIN ORD_ORDER o ON o.ORDER_ID = p.ORDER_ID SET p.APPROVED_AMT = %s, p.PG_INSTANT_DISCOUNT_AMT = %s WHERE o.ORDER_NO = ?";
        jdbc.update(pay.formatted("1000", "p.REQUEST_AMT - 1000"), m.orderNo());
        Map<String, Object> before = orderItem(m), claimBefore = claimItem(m);
        decide(a, "APPROVED_FULL", 50_000);
        assertThat(accidentStatus(a)).isEqualTo("APPROVED_FULL");
        assertThat(refunds(m)).isEmpty();
        assertThat(orderItem(m)).isEqualTo(before);
        assertThat(claimItem(m)).isEqualTo(claimBefore);
        jdbc.update(pay.formatted("p.REQUEST_AMT", "0"), m.orderNo());
        long id = l(orderItem(m).get("ORDER_ITEM_ID"));
        for (int k = 0; k < 2; k++) admin(() -> { new org.springframework.transaction.support.TransactionTemplate(txm).executeWithoutResult(t -> returns.settleLosses(id)); return null; });
        everyPieceRefunded(m, 1, 0);
        assertThat(refunds(m)).as("두 번 불러도 한 번").hasSize(1);
    }

    @Test
    @DisplayName("[판정] 두 벌을 분실로 인정했는데 한 벌은 처음부터 받지 못한 것으로 밝혀져 환불했다: 합이 낸 금액을 넘지 않는다")
    void neverReceivedAndLost() {
        Made m = made(2);
        Claimed a = emptyBox(m, 2);
        oneNeverArrived(m);
        decide(a, "APPROVED_FULL", 50_000);
        refundMissing(m);
        long paid = num("SELECT i.ITEM_PAYMENT_AMT FROM ORD_ORDER_ITEM i JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
        System.out.println("JUDGE neverReceivedAndLost paid=" + paid + " refunds=" + refunds(m) + " item=" + orderItem(m).get("ORDER_ITEM_STATUS_CD") + "/" + orderItem(m).get("RETURNED_QTY")
                + " claim=" + claim(m).get("CLAIM_STATUS_CD") + "/" + claimItem(m).get("ITEM_RESULT_CD") + "/" + claimItem(m).get("APPROVED_QTY"));
        assertThat(refunded(m)).isLessThanOrEqualTo(paid);
        assertThat(l(orderItem(m).get("CANCELED_QTY")) + l(orderItem(m).get("RETURNED_QTY"))).isLessThanOrEqualTo(2);
    }

    @Autowired com.shop.order.service.ReturnRefundBreakdown breakdown;

    /** 환불 내역의 줄이 실제 환불 요청과 하나씩 맞고, 매일 검증이 이 주문을 잡지 않는다 */
    private List<com.shop.order.service.ReturnRefundBreakdown.Line> explained(Made m) {
        var lines = breakdown.ofOrder(num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo()));
        assertThat(lines).allSatisfy(x -> assertThat(x.consistent()).as(x.toString()).isTrue());
        assertThat(lines.stream().map(com.shop.order.service.ReturnRefundBreakdown.Line::refundAmt).toList()).containsExactlyInAnyOrderElementsOf(refunds(m));
        assertThat(lines.stream().mapToInt(com.shop.order.service.ReturnRefundBreakdown.Line::qty).sum()).isEqualTo(orderItem(m).get("RETURNED_QTY"));
        assertThat(breakdown.violations()).isEmpty();
        return lines;
    }

    @Test
    @DisplayName("[판정] 환불 내역과 매일 검증: 도착, 택배사 인정 두 번, 심사가 섞여도 회차마다 수량과 금액이 실제 환불과 같다. 분실 환불의 금액이 틀리면 매일 검증이 잡는다")
    void breakdownAndDailyCheck() {
        Shorts x = shorts(3);
        Made m = x.m();
        inspect(m, 3);
        assertThat(explained(m)).hasSize(1);
        for (int k = 0; k < 2; k++) {
            clock.set(AT.plusDays(k + 1));
            decide(x.accidents().get(k), "APPROVED_FULL", 50_000);
            assertThat(explained(m)).hasSize(k + 2);
        }
        clock.set(AT.plusDays(4));
        admin(() -> lost.request(itemOf(m), "상자 무게가 같음", "저울 사진", true, claimVer(m)));
        admin(7, () -> lost.approve(itemOf(m), "무게 기록이 맞음", claimVer(m)));
        assertThat(explained(m)).hasSize(4).filteredOn(l -> l.seq() == 0).hasSize(3).allSatisfy(l -> assertThat(l.qty()).isEqualTo(1));
        everyPieceRefunded(m, 3, 3);

        long id = num("SELECT MAX(r.REFUND_REQUEST_ID) FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE o.ORDER_NO = ? AND r.REFUND_REQUEST_KEY_VAL LIKE 'WITHDRAW_LOST:%:1'", m.orderNo());
        new org.springframework.transaction.support.TransactionTemplate(txm).executeWithoutResult(t -> {
            jdbc.update("UPDATE PAY_REFUND_REQUEST SET REFUND_TOTAL_AMT = REFUND_TOTAL_AMT + 5000, PAYMENT_REFUND_COMPLETED_AMT = IF(REFUND_REQUEST_STATUS_CD = 'COMPLETED', PAYMENT_REFUND_AMT + 5000, PAYMENT_REFUND_COMPLETED_AMT), PAYMENT_REFUND_AMT = PAYMENT_REFUND_AMT + 5000 WHERE REFUND_REQUEST_ID = ?", id);
            assertThat(breakdown.violations()).as("5,000원 더 환불한 분실 회차").contains("PAY_REFUND_REQUEST:" + id);
            t.setRollbackOnly();
        });
    }

    @Test
    @DisplayName("[판정] 미수령 환불과 분실 환불이 섞인 주문의 내역도 실제와 같다")
    void breakdownWithMissing() {
        Made m = made(3, 1);
        Claimed a = emptyBox(m, 1);
        oneNeverArrived(m);
        decide(a, "APPROVED_FULL", 50_000);
        refundMissing(m);
        var lines = breakdown.ofOrder(num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", m.orderNo()));
        assertThat(lines).singleElement().satisfies(l -> {
            assertThat(l.seq()).isZero();
            assertThat(l.qty()).isEqualTo(1);
            assertThat(l.consistent()).isTrue();
            assertThat(l.refundRequestId()).isNotNull();
        });
        assertThat(breakdown.violations()).isEmpty();
    }

    /** 상자마다 두 벌을 보냈는데 한 벌씩만 온 반품. 부족은 모두 분실로 정했고 상자마다 사고를 청구해 두었다 */
    record Claimed(long id, long version) {}

    record Shorts(Made m, List<Claimed> accidents) {}

    private Shorts shorts(int boxes) {
        Made m = made(boxes * 2);
        int[] each = new int[boxes];
        java.util.Arrays.fill(each, 2);
        List<String> nos = book(m, each).trackingNos();
        arrive(nos);
        List<Claimed> out = new ArrayList<>();
        for (String no : nos) {
            count(m, no, 1);
            long b = boxId(no);
            admin(() -> counts.resolve(b, m.itemId(), 1, 0, 0, null, lineVer(b, m.itemId()), ADMIN));
        }
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        for (String no : nos) out.add(claimed(m, boxId(no), AT));
        assertThat(refunds(m)).as("사고를 등록하고 청구한 것만으로는 환불하지 않는다").isEmpty();
        return new Shorts(m, out);
    }

    private void arrive(List<String> nos) {
        clock.set(AT);
        for (String no : nos) {
            event(no, "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
            event(no, "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
            track(no);
        }
    }

    private Claimed claimed(Made m, long box, LocalDateTime at) {
        var r = admin(() -> accidents.register(PICKUP, box, new com.shop.courier.service.AccidentService.Register("PARTIAL_LOSS", "RETURN_INSPECTION", at, null, null, null, null, true)));
        var k = admin(() -> accidents.link(PICKUP, r.accidentId(), List.of(m.itemId()), r.rowVersion()));
        var n = admin(() -> accidents.notifyCourier(PICKUP, r.accidentId(), at, k.rowVersion()));
        var c = admin(() -> accidents.accepted(PICKUP, r.accidentId(), "CJ-" + r.accidentId(), at, n.rowVersion()));
        return new Claimed(r.accidentId(), admin(() -> money.claim(PICKUP, r.accidentId(), 50_000, at, null, c.rowVersion())).rowVersion());
    }

    private com.shop.courier.service.AccidentService.Result decide(Claimed a, String decision, long amount) {
        LocalDateTime at = LocalDateTime.now(clock);
        return admin(() -> money.decide(PICKUP, a.id(), decision, amount, null, at, a.version()));
    }

    private long refunded(Made m) { return refunds(m).stream().mapToLong(x -> x).sum(); }

    private long whole(Made m) { return paid(m); }

    /** 모두 정해진 뒤: 낸 금액을 1원까지 돌려줬고, 승인 = 온 것 + 분실, 거절 0, 신청은 끝났고, 재고 기록은 온 것만 */
    private void everyPieceRefunded(Made m, int lostQty, int arrivedQty) {
        assertThat(refunded(m)).as("환불의 합 " + refunds(m)).isEqualTo(whole(m));
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", lostQty).containsEntry("INSPECTED_NORMAL_QTY", arrivedQty)
                .containsEntry("APPROVED_QTY", lostQty + arrivedQty).containsEntry("REJECTED_QTY", 0).containsEntry("ITEM_RESULT_CD", "APPROVED");
        assertThat(claim(m)).containsEntry("CLAIM_STATUS_CD", "COMPLETED");
        assertThat(orderItem(m)).containsEntry("RETURNED_QTY", lostQty + arrivedQty).containsEntry("ORDER_ITEM_STATUS_CD", "RETURNED");
        assertThat(num("SELECT COALESCE(SUM(NORMAL_DELTA_QTY), 0) FROM INV_STOCK_LEDGER WHERE LEDGER_KEY_VAL LIKE CONCAT('WITHDRAW_RETURN:', ?, ':%')", orderItem(m).get("ORDER_ITEM_ID")))
                .as("재고에는 온 것만").isEqualTo(arrivedQty);
    }

    private static boolean refused(Runnable r) {
        try {
            r.run();
            return false;
        } catch (BusinessException | RowVersionConflictException e) {
            return true;
        }
    }

    record Made(String claimNo, String orderNo, long requestId, long itemId) {}

    private static <T> T admin(Callable<T> c) {
        return ActorContext.callAs(Actor.admin(ADMIN), () -> {
            try {
                return c.call();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** qty벌을 사서 받고 모두 반품을 신청한 뒤 회수 요청까지. 끝나면 12-08 09:00 */
    private Made made(int qty) { return made(qty, qty); }

    private Made made(int bought, int qty) {
        clock.set(NOW);
        OrderCreateRequest.Address ad = new OrderCreateRequest.Address("김주문", "010-1234-5678", "06236", "서울특별시 강남구 테헤란로 123", null, "101동 1001호", "DOOR", null, null, null, null);
        List<OrderCreateRequest.Line> lines = List.of(new OrderCreateRequest.Line(1L, bought));
        long amount = 0;
        try {
            orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, 1L, ad, "TERMS-2026-11"));
        } catch (BusinessException e) {
            amount = ((Number) e.properties().get("paymentAmt")).longValue();
        }
        String orderNo = orders.create(MEMBER, SalesChannel.APP, key(), "127.0.0.1", new OrderCreateRequest("BUY_NOW", "IOS", lines, amount, ad, "TERMS-2026-11")).orderNo();
        String paymentNo = payments.start(MEMBER, orderNo, SalesChannel.APP, key(), "127.0.0.1", new PaymentStartRequest("CARD", null)).paymentNo();
        payments.confirm(MEMBER, paymentNo, new PaymentConfirmRequest("pk-" + key(), amount));
        long orderId = num("SELECT ORDER_ID FROM ORD_ORDER WHERE ORDER_NO = ?", orderNo);
        NotificationTestSupport.issueContract(sender, jdbc, cipher, orderId);
        long req = num("SELECT SHIPMENT_REQUEST_ID FROM DLV_SHIPMENT_REQUEST WHERE ORDER_ID = ?", orderId);
        long reqItem = num("SELECT SHIPMENT_REQUEST_ITEM_ID FROM DLV_SHIPMENT_REQUEST_ITEM WHERE SHIPMENT_REQUEST_ID = ?", req);
        assertThat(admin(() -> work.release(req)).done()).isTrue();
        ShipmentRow s = admin(() -> work.createShipment(List.of(req)));
        IssuedWaybill w = admin(() -> work.issueWaybill(s.shipmentId, List.of(new PackLine(reqItem, bought)), "MEDIUM"));
        admin(() -> { work.verifyPack(w.waybillId(), "BARCODE_SCAN"); return null; });
        assertThat(admin(() -> work.dispatch(s.shipmentId)).done()).isTrue();
        clock.set(LocalDateTime.of(2026, 12, 7, 12, 0));
        admin(() -> completion.markDelivered(w.waybillId(), LocalDateTime.of(2026, 12, 7, 10, 0), "문 앞 배달"));
        String itemNo = jdbc.queryForObject("SELECT ORDER_ITEM_NO FROM ORD_ORDER_ITEM WHERE ORDER_ID = ?", String.class, orderId);
        String claimNo = ActorContext.callAs(Actor.member(MEMBER), () -> claims.requestByMember(MEMBER, orderNo, List.of(new ReturnRequestService.Line(itemNo, qty, "SIMPLE_CHANGE_OF_MIND")), null));
        clock.set(DAY8);
        long id = admin(() -> requests.create(claimNo, null, "경비실에 맡겨 주세요"));
        return new Made(claimNo, orderNo, id, num("SELECT PICKUP_REQUEST_ITEM_ID FROM DLV_PICKUP_REQUEST_ITEM WHERE PICKUP_REQUEST_ID = ?", id));
    }

    private static String key() { return UUID.randomUUID().toString(); }
    private long num(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }
    private Map<String, Object> request(Made m) { return jdbc.queryForMap("SELECT * FROM DLV_PICKUP_REQUEST WHERE PICKUP_REQUEST_ID = ?", m.requestId()); }
    private Map<String, Object> box(long id) { return jdbc.queryForMap("SELECT * FROM DLV_PICKUP_WAYBILL WHERE PICKUP_WAYBILL_ID = ?", id); }
    private long ver(Map<String, Object> row) { return ((Number) row.get("ROW_VER")).longValue(); }
    private long lineVer(long box, long item) { return num("SELECT ROW_VER FROM DLV_PICKUP_WAYBILL_ITEM WHERE PICKUP_WAYBILL_ID = ? AND PICKUP_REQUEST_ITEM_ID = ?", box, item); }
    private long boxId(String trackingNo) { return num("SELECT PICKUP_WAYBILL_ID FROM DLV_PICKUP_WAYBILL WHERE TRACKING_NO = ?", trackingNo); }

    private Booking book(Made m, int... qtyByBox) {
        List<Box> boxes = new ArrayList<>();
        for (int q : qtyByBox) boxes.add(new Box("MEDIUM", List.of(new BoxLine(m.itemId(), q))));
        return admin(() -> bookings.book(List.of(m.requestId()), boxes));
    }

    private void event(String no, String code, LocalDateTime at) {
        courier.addEvent(no, new ReturnCourierClient.Event(code, code, at, null, code + "-" + at, "강남", code.equals("PICKUP_FAIL") ? "CUSTOMER_ABSENT" : null, null));
    }

    private void track(String no) { admin(() -> tracking.refresh(boxId(no))); }

    private void count(Made m, String no, int qty) {
        long b = boxId(no);
        admin(() -> counts.count(b, "BARCODE_SCAN", List.of(new CountLine(m.itemId(), qty, 0)), ver(box(b)), ADMIN));
    }

    private Map<String, Object> claim(Made m) { return jdbc.queryForMap("SELECT * FROM CLM_CLAIM WHERE CLAIM_NO = ?", m.claimNo()); }
    private void inspect(Made m, int qty) { confirmReturn(l(orderItem(m).get("ORDER_ITEM_ID")), qty); }

    private Map<String, Object> claimItem(Made m) { return jdbc.queryForMap("SELECT ci.* FROM CLM_CLAIM_ITEM ci JOIN CLM_CLAIM c ON c.CLAIM_ID = ci.CLAIM_ID WHERE c.CLAIM_NO = ?", m.claimNo()); }
    private Map<String, Object> orderItem(Made m) { return jdbc.queryForMap("SELECT d.* FROM ORD_ORDER_ITEM_DETAIL d JOIN ORD_ORDER_ITEM i ON i.ORDER_ITEM_ID = d.ORDER_ITEM_ID JOIN ORD_ORDER o ON o.ORDER_ID = i.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo()); }
    private List<Long> refunds(Made m) { return jdbc.queryForList("SELECT r.REFUND_TOTAL_AMT FROM PAY_REFUND_REQUEST r JOIN ORD_ORDER o ON o.ORDER_ID = r.ORDER_ID WHERE o.ORDER_NO = ? ORDER BY r.REFUND_REQUEST_ID", Long.class, m.orderNo()); }
    /** 모두 반품했을 때 돌려받을 금액: 상품에 낸 금액에서, 무료배송 기준으로 면제받은 배송비를 한 번 뺀 것 (OC-373 B) */
    private long paid(Made m) {
        return num("SELECT i.ITEM_PAYMENT_AMT - IF(o.DELIVERY_FEE_DISCOUNT_REASON_CD = 'FREE_THRESHOLD', o.BASE_DELIVERY_FEE_AMT, 0) FROM ORD_ORDER o JOIN ORD_ORDER_ITEM i ON i.ORDER_ID = o.ORDER_ID WHERE o.ORDER_NO = ?", m.orderNo());
    }
    private static long l(Object v) { return ((Number) v).longValue(); }
    private void noThreeWayViolation() {
        assertThat(sums.find("RETURN_THREE_WAY", 1, 2, LocalDateTime.of(2026, 1, 1, 0, 0), 100)).isEmpty();
    }

    private com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult confirmReturn(long orderItemId, int qty) { return confirmReturn(orderItemId, qty, false); }

    private com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult confirmReturn(long orderItemId, int qty, Boolean sentByCustomer) { return confirmReturn(orderItemId, qty, sentByCustomer, null); }

    private com.shop.order.service.ConsumerWithdrawalReturnService.ReturnResult confirmReturn(long orderItemId, int qty, Boolean sentByCustomer, Integer lostSeen) {
        LocalDateTime at = LocalDateTime.of(2026, 12, 7, 12, 0);
        return admin(() -> returns.confirm(orderItemId, 1, new com.shop.order.service.ConsumerWithdrawalReturnService.ReturnRequest(qty, qty, 0, "PHONE", at,
                java.time.LocalDate.of(2026, 12, 11), null, num("SELECT ROW_VER FROM ORD_ORDER_ITEM_DETAIL WHERE ORDER_ITEM_ID = ?", orderItemId), null, null, sentByCustomer, lostSeen, null)));
    }

    private List<String> together(List<Callable<?>> jobs) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(jobs.size());
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<String>> fs = new ArrayList<>();
            for (Callable<?> j : jobs) fs.add(pool.submit(() -> {
                go.await();
                try {
                    admin(j);
                    return "OK";
                } catch (BusinessException e) {
                    return e.code().name();
                } catch (RowVersionConflictException e) {
                    return "ROW_VERSION_CONFLICT";
                }
            }));
            go.countDown();
            List<String> out = new ArrayList<>();
            for (Future<String> f : fs) out.add(f.get());
            return out;
        } finally {
            pool.shutdownNow();
        }
    }

    private static <T> T admin(long id, Callable<T> c) {
        return ActorContext.callAs(Actor.admin(id), () -> {
            try { return c.call(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); }
        });
    }
    private long itemOf(Made m) { return l(claimItem(m).get("CLAIM_ITEM_ID")); }
    private long claimVer(Made m) { return l(claim(m).get("ROW_VER")); }
}
