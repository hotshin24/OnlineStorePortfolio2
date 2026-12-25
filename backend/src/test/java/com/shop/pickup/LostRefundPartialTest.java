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
 * 회수 중 없어진 상품의 환불을 여러 번에 나눠 정할 때 (클레임 CL-219 A, CL-220 A). 기대값은 확정 문서에서만 정했다:
 * docs/db/2차구현/질문_회수분실환불_CL-219.md 맨 위 "정한 규칙", 질문_회수분실부인_CL-220_이름_NS-120.md "확정 규칙", API계약_배송회수.md의 분실 환불·배상·심사 장.
 * <ul>
 *   <li>확인된 수량까지만 환불한다. 확인 = 택배사의 분실 통보, 이어진 사고의 전부·일부 승인, 다른 관리자의 심사 승인.</li>
 *   <li>도착분과 분실분, 인정과 심사의 차례가 바뀌어도 합계가 같다. 배상액은 고객 환불을 바꾸지 않는다. 재고 기록은 온 것만.</li>
 * </ul>
 * 이 시험만의 DB라서 행을 지우지 않는다. 시험마다 끝에 모든 반품의 상한과 매일 검증을 다시 본다.
 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, LostRefundPartialTest.Clocks.class})
class LostRefundPartialTest {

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
        MovableClock lostRefundClock() {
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

    @Test
    @DisplayName("두 상자에서 한 벌씩 없어져 첫째만 인정: 인정한 것보다 많이 환불하지 않는다. 며칠 뒤 둘째도 인정하면 나머지까지 모두 환불해 합이 낸 금액과 1원까지 같다")
    void admittedOneBoxAfterAnother() {
        Shorts x = shorts(2);
        inspect(x.m(), 2);
        assertThat(refunds(x.m())).hasSize(1);
        long arrivedOnly = refunded(x.m());

        decide(x.accidents().get(0), "APPROVED_FULL", 50_000);
        assertThat(l(claimItem(x.m()).get("CONFIRMED_COURIER_LOST_QTY"))).as("확인된 수량까지만").isLessThanOrEqualTo(1);
        assertThat(refunded(x.m())).as("둘째는 아직 확인 전").isLessThan(whole(x.m()));

        clock.set(AT.plusDays(6));
        decide(x.accidents().get(1), "APPROVED_FULL", 50_000);
        everyPieceRefunded(x.m(), 2, 2);
        assertThat(refunded(x.m())).isGreaterThan(arrivedOnly);
    }

    @Test
    @DisplayName("온 상품의 반품 확인보다 두 상자의 인정이 먼저 와도 끝의 합과 수량은 같다")
    void admittedBeforeInspection() {
        Shorts x = shorts(2);
        for (Claimed a : x.accidents()) decide(a, "APPROVED_FULL", 50_000);
        assertThat(refunds(x.m())).as("온 상품의 반품 확인을 기다린다").isEmpty();
        inspect(x.m(), 2);
        everyPieceRefunded(x.m(), 2, 2);
    }

    @Test
    @DisplayName("한 상자는 택배사가 분실이라고 알리고 다른 상자는 비어서 왔다: 알린 한 벌보다 많이 환불하지 않고, 빈 상자의 사고를 뒤에 인정하면 나머지를 환불한다")
    void lostNoticeAndEmptyBox() {
        Made m = made(2);
        List<String> nos = book(m, 1, 1).trackingNos();
        event(nos.get(0), "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(nos.get(0), "ARRIVE", LocalDateTime.of(2026, 12, 11, 10, 0));
        clock.set(LocalDateTime.of(2026, 12, 15, 12, 0));
        event(nos.get(1), "PICKUP", LocalDateTime.of(2026, 12, 9, 14, 0));
        event(nos.get(1), "LOST", LocalDateTime.of(2026, 12, 15, 10, 0));
        for (String no : nos) track(no);
        count(m, nos.get(0), 0);
        long empty = boxId(nos.get(0)), gone = boxId(nos.get(1));
        admin(() -> counts.resolve(empty, m.itemId(), 1, 0, 0, null, lineVer(empty, m.itemId()), ADMIN));
        admin(() -> counts.confirmLoss(gone, ver(box(gone)), ADMIN));
        assertThat(request(m)).containsEntry("PICKUP_REQUEST_STATUS_CD", "PICKUP_COMPLETED");
        assertThat(l(claimItem(m).get("CONFIRMED_COURIER_LOST_QTY"))).isLessThanOrEqualTo(1);
        assertThat(refunded(m)).as("비어서 온 상자의 한 벌은 아직 확인 전").isLessThan(whole(m));

        decide(claimed(m, empty, LocalDateTime.of(2026, 12, 15, 12, 0)), "APPROVED_PARTIAL", 10_000);
        everyPieceRefunded(m, 2, 0);
    }

    @Test
    @DisplayName("두 벌을 모두 거절한 뒤 택배사가 한 벌만 인정하면 그 한 벌만 환불하고 나머지는 거절로 남는다. 이의가 받아들여지면 나머지까지 환불해 합이 낸 금액과 같다")
    void rejectedThenOneAdmitted() {
        Shorts x = shorts(2);
        Made m = x.m();
        long id = itemOf(m);
        inspect(m, 2);
        long before = refunded(m);
        admin(() -> lost.request(id, "상자가 두 벌 크기", "상자 사진", false, claimVer(m)));
        admin(7, () -> lost.reject(id, "내부 의견", "받은 상자의 무게가 두 벌과 같았습니다.", claimVer(m)));
        assertThat(refunded(m)).isEqualTo(before);
        assertThat(claimItem(m)).containsEntry("REJECTED_QTY", 2).containsEntry("APPROVED_QTY", 2);

        decide(x.accidents().get(0), "APPROVED_FULL", 50_000);
        assertThat(claimItem(m)).as("거절한 뒤라도 인정한 수량은 저절로 환불").containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("APPROVED_QTY", 3).containsEntry("REJECTED_QTY", 1);
        assertThat(refunds(m)).hasSize(2);
        assertThat(refunded(m)).isGreaterThan(before).isLessThan(whole(m));

        admin(() -> lost.object(id, "네 벌을 넣는 영상이 있다고 함", claimVer(m)));
        admin(() -> lost.request(id, "영상에 네 벌이 보임", "고객 영상", true, claimVer(m)));
        admin(1, () -> lost.approve(id, "영상으로 확인", claimVer(m)));
        everyPieceRefunded(m, 2, 2);
    }

    @Test
    @DisplayName("심사로 두 벌을 모두 환불한 뒤 택배사가 뒤늦게 한 상자씩 인정해도 환불과 수량은 늘지 않는다")
    void approvedThenAdmitted() {
        Shorts x = shorts(2);
        Made m = x.m();
        long id = itemOf(m);
        inspect(m, 2);
        admin(() -> lost.request(id, "상자 무게가 네 벌과 같음", "저울 사진", true, claimVer(m)));
        admin(7, () -> lost.approve(id, "무게 기록이 맞음", claimVer(m)));
        everyPieceRefunded(m, 2, 2);
        List<Long> done = refunds(m);
        for (Claimed a : x.accidents()) decide(a, "APPROVED_FULL", 50_000);
        everyPieceRefunded(m, 2, 2);
        assertThat(refunds(m)).isEqualTo(done);
    }

    @Test
    @DisplayName("한 벌은 택배사가 인정하고 남은 한 벌은 심사로 승인한 뒤, 택배사가 그 한 벌까지 인정해도 두 번 환불하지 않는다")
    void admittedThenApprovedThenAdmitted() {
        Shorts x = shorts(2);
        Made m = x.m();
        long id = itemOf(m);
        inspect(m, 2);
        decide(x.accidents().get(0), "APPROVED_FULL", 50_000);
        admin(() -> lost.request(id, "상자 무게가 네 벌과 같음", "저울 사진", true, claimVer(m)));
        admin(7, () -> lost.approve(id, "무게 기록이 맞음", claimVer(m)));
        everyPieceRefunded(m, 2, 2);
        List<Long> done = refunds(m);
        decide(x.accidents().get(1), "APPROVED_FULL", 50_000);
        assertThat(refunds(m)).isEqualTo(done);
        everyPieceRefunded(m, 2, 2);
    }

    @Test
    @DisplayName("택배사가 배상을 거절하면 환불하지 않고, 이의 뒤 일부라도 인정하면 그때 환불한다. 배상액은 환불액을 바꾸지 않는다")
    void refusedThenAdmittedAfterObjection() {
        Shorts x = shorts(1);
        Made m = x.m();
        inspect(m, 1);
        long before = refunded(m);
        Claimed a = x.accidents().getFirst();
        var no = admin(() -> money.decide(PICKUP, a.id(), "REJECTED", 0, "뜯긴 흔적이 없음", AT, a.version()));
        assertThat(refunded(m)).isEqualTo(before);
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", 0);
        var again = admin(() -> money.object(PICKUP, a.id(), "집화 때 무게와 도착 무게가 다름", AT, no.rowVersion()));
        admin(() -> money.decide(PICKUP, a.id(), "APPROVED_PARTIAL", 1_000, null, AT, again.rowVersion()));
        everyPieceRefunded(m, 1, 1);
    }

    @Test
    @DisplayName("한 상자에서 분실 한 벌과 처음부터 없었다고 본 한 벌: 배상을 인정하면 분실 한 벌만 환불하고, 없었다고 본 한 벌은 심사할 것으로 남는다")
    void otherMissingPieceIsNotRefunded() {
        Made m = made(3);
        String no = book(m, 3).trackingNos().getFirst();
        arrive(List.of(no));
        count(m, no, 1);
        long b = boxId(no), id = itemOf(m);
        admin(() -> counts.resolve(b, m.itemId(), 1, 1, 0, null, lineVer(b, m.itemId()), ADMIN));
        inspect(m, 1);
        decide(claimed(m, b, AT), "APPROVED_FULL", 50_000);
        assertThat(claimItem(m)).containsEntry("CONFIRMED_COURIER_LOST_QTY", 1).containsEntry("APPROVED_QTY", 2);
        assertThat(refunds(m)).hasSize(2);
        assertThat(refunded(m)).isLessThan(whole(m));
        assertThat(lost.list("START", null, null, null).items()).anySatisfy(r -> {
            assertThat(l(r.get("CLAIM_ITEM_ID"))).isEqualTo(id);
            assertThat(l(r.get("MISSING_QTY"))).isOne();
        });
    }

    @Test
    @DisplayName("같은 결정을 다시 보내거나 고쳐도, 같은 심사 승인을 다시 보내도 환불은 그대로다")
    void sameRequestTwice() {
        Shorts x = shorts(1);
        Made m = x.m();
        inspect(m, 1);
        Claimed a = x.accidents().getFirst();
        var d = decide(a, "APPROVED_FULL", 50_000);
        List<Long> done = refunds(m);
        assertThat(refused(() -> decide(a, "APPROVED_FULL", 50_000))).isTrue();
        admin(() -> money.correctDecision(PICKUP, a.id(), "APPROVED_PARTIAL", 20_000, null, AT, d.rowVersion()));
        assertThat(refunds(m)).isEqualTo(done);
        everyPieceRefunded(m, 1, 1);

        Shorts y = shorts(1);
        Made n = y.m();
        long id = itemOf(n);
        inspect(n, 1);
        admin(() -> lost.request(id, "상자 무게가 두 벌과 같음", "저울 사진", true, claimVer(n)));
        long v = claimVer(n);
        admin(7, () -> lost.approve(id, "무게 기록이 맞음", v));
        List<Long> once = refunds(n);
        assertThat(refused(() -> admin(7, () -> lost.approve(id, "무게 기록이 맞음", v)))).isTrue();
        assertThat(refunds(n)).isEqualTo(once);
        everyPieceRefunded(n, 1, 1);
    }

    @Test
    @DisplayName("동시성: 두 상자의 인정과 심사의 승인이 한꺼번에 와도 끝에는 모두 한 번씩만 환불되고 합이 낸 금액과 같다 (세 번)")
    void admissionsAndApprovalAtOnce() throws Exception {
        for (int i = 0; i < 3; i++) {
            Shorts x = shorts(2);
            Made m = x.m();
            long id = itemOf(m);
            inspect(m, 2);
            admin(() -> lost.request(id, "상자 무게가 네 벌과 같음", "저울 사진", true, claimVer(m)));
            long v = claimVer(m);
            Claimed a = x.accidents().get(0), b = x.accidents().get(1);
            List<String> out = together(List.of(() -> admin(7, () -> lost.approve(id, "승인", v)),
                    () -> decide(a, "APPROVED_FULL", 50_000), () -> decide(b, "APPROVED_FULL", 50_000)));
            assertThat(out.subList(1, 3)).as("택배사의 결정은 심사와 상관없이 적힌다").containsExactly("OK", "OK");
            everyPieceRefunded(m, 2, 2);
        }
    }

    // ---------------------------------------------------------------- 도우미

    /** 배상을 청구해 택배사의 답을 기다리는 사고 */
    record Claimed(long id, long version) {}

    /** 상자마다 두 벌을 보냈는데 한 벌씩만 온 반품. 부족은 모두 분실로 정했고 상자마다 사고를 청구해 두었다 */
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
