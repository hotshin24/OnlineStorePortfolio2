package com.shop.freebie;

import com.shop.claim.domain.ClaimRows;
import com.shop.claim.mapper.ClaimMapper;
import com.shop.claim.mapper.LostClaimMapper;
import com.shop.claim.service.ReturnRequestService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.PolicyValues;
import com.shop.common.web.BusinessException;
import com.shop.notification.service.NotificationService;
import com.shop.order.domain.OrderShipmentItem;
import com.shop.order.mapper.OrderMapper;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.LostClaimService;
import com.shop.payment.service.RefundRequestService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** DB 경합·배상 입금의 실제 대조는 CI에서 기존 사고 시험과 함께 확인한다. */
class FreebiePickupLossTest {
    final FreebieFulfillmentMapper gifts = mock(FreebieFulfillmentMapper.class);
    final FreebieReturnMapper mapper = mock(FreebieReturnMapper.class);
    final RefundRequestService refunds = mock(RefundRequestService.class);
    final FreebiePickupService service = new FreebiePickupService(gifts, mapper, refunds);
    final LocalDateTime now = LocalDateTime.of(2026, 12, 26, 18, 0);
    FreebiePickupLossTest() {
        var gift = new FreebieFulfillmentMapper.Gift(); gift.orderId = 1; gift.freebieQty = 2;
        gift.freebieUnitValueAmt = 5000; gift.freebieReservationStatusCd = "SHIPPED"; gift.displayNm = "에코백";
        when(gifts.findGift(1)).thenReturn(gift);
        when(mapper.claimIdOf(7)).thenReturn(7L);
        // Mockito의 Integer 기본값 0 대신 실제 미기재 조회 결과를 명시한다.
        when(mapper.intakeQty(7)).thenReturn(null);
    }
    private FreebieReturnMapper.PickupReturn loss(int confirmed) {
        var row = new FreebieReturnMapper.PickupReturn(); row.orderId = 1; row.claimId = 7; row.claimItemId = 8L;
        row.qty = 2; row.confirmed = confirmed; row.confirmable = 2; row.inspectedBy = 7L;
        return row;
    }
    @Test void omittedQuantityIsDistinctFromZeroAndBoundsUseRemainingGift() {
        service.request(1, 7, null, now);
        verifyNoInteractions(mapper);
        when(mapper.recordIntake(eq(7L), anyInt(), eq(now), any())).thenReturn(1);
        service.request(1, 7, 0, now);
        verify(mapper).recordIntake(eq(7L), eq(0), eq(now), any());
        when(mapper.allocatedQty(1)).thenReturn(1);
        assertThatThrownBy(() -> service.request(1, 7, 2, now)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.request(1, 7, -1, now)).isInstanceOf(BusinessException.class);
        verify(mapper, never()).insertRequested(any());
        service.request(1, 7, 1, now);
        verify(mapper).insertRequested(argThat(r -> r.orderId == 1 && r.claimId == 7 && r.qty == 1));
        when(mapper.intakeQty(7)).thenReturn(null, 0);
        assertThat(service.notice(1, 7).returnQty()).isNull();
        assertThat(service.notice(1, 7).returnQty()).isZero();
        assertThat(service.notice(1, 7)).extracting(FreebiePickupService.Notice::name, FreebiePickupService.Notice::qty,
                FreebiePickupService.Notice::unitValueAmt).containsExactly("에코백", 2, 5000L);
    }
    @Test void omittedIntakeDuringProductLossDefersGiftWithoutDeducting() {
        var feeClaims = mock(com.shop.claim.mapper.ReturnShippingFeeMapper.class);
        when(feeClaims.findLastClaim(9)).thenReturn(7L);
        var r = new FreebieReturnService(gifts, mapper, null, null, feeClaims);
        var item = new OrderShipmentItem(); item.orderItemId = 9; item.orderQty = 1;
        var plan = r.planLost(1, List.of(item), 9, 1, 7);
        assertThat(plan.deduction()).isZero();
        r.record(1, 9, 0, plan, "WITHDRAW_LOST:8", now);
        verify(mapper).insertRequested(argThat(row -> row.claimId == 7 && row.qty == 2));
        verify(mapper, never()).insertReturn(any());
        verify(mapper, never()).finishRequested(any());
    }
    @Test void explicitZeroIntakeDuringProductLossStillDeducts() {
        when(mapper.intakeQty(7)).thenReturn(0);
        var r = new FreebieReturnService(gifts, mapper, null, null, null);
        var item = new OrderShipmentItem(); item.orderItemId = 9; item.orderQty = 1;
        assertThat(r.planLost(1, List.of(item), 9, 1, 7).deduction()).isEqualTo(10000);
    }
    @Test void confirmedLossExemptsValueBeforeCompensationAndNeverRestocks() {
        when(mapper.pickupReturn(8)).thenReturn(loss(0));
        when(mapper.acceptLoss(any(), eq(2), eq(now))).thenReturn(1);
        ActorContext.runAs(Actor.admin(7), () -> service.settle(8, null, now));
        verifyNoInteractions(refunds);
        verify(mapper).advanceClaim(argThat(r -> r.claimId == 7));
        verify(mapper).recordDeduction(argThat(r -> r.deduction == 0), eq("FREEBIE_LOST:8:2"));
        when(mapper.returnedQty(1)).thenReturn(2);
        var stocks = mock(FreebieStockMapper.class); var ledger = mock(FreebieStockService.class);
        var r = new FreebieReturnService(gifts, mapper, stocks, ledger, null);
        var item = new OrderShipmentItem(); item.orderItemId = 9; item.orderQty = 1;
        var plan = r.plan(1, List.of(item), 9, 1, 0, 0);
        assertThat(plan.deduction()).isZero();
        r.record(1, 9, 1, plan, "WITHDRAW:9:1", now);
        verifyNoInteractions(stocks, ledger);
    }
    @Test void mainProductLossAllocatesNewVersionBeforeGiftDeductionHistory() {
        var versions = new java.util.concurrent.atomic.AtomicInteger(4);
        var used = new java.util.HashSet<Integer>(java.util.Set.of(4));
        when(mapper.advanceClaim(any())).thenAnswer(i -> { versions.incrementAndGet(); return 1; });
        when(mapper.recordDeduction(any(), anyString())).thenAnswer(i -> {
            assertThat(used.add(versions.get())).as("클레임 이력의 행 버전은 중복할 수 없다").isTrue();
            return 1;
        });
        var feeClaims = mock(com.shop.claim.mapper.ReturnShippingFeeMapper.class);
        when(feeClaims.findLastClaim(9)).thenReturn(7L);
        when(mapper.pickupReturns(1)).thenReturn(List.of());
        var r = new FreebieReturnService(gifts, mapper, null, null, feeClaims);
        r.record(1, 9, 0, new FreebieReturnService.Plan(2, 0, 0, 10000), "WITHDRAW_LOST:8:REVIEW", now);
        assertThat(used).containsExactlyInAnyOrder(4, 5);
        var order = inOrder(mapper);
        order.verify(mapper).advanceClaim(argThat(row -> row.claimId == 7));
        order.verify(mapper).recordDeduction(any(), eq("WITHDRAW_LOST:8:REVIEW"));
    }
    @Test void giftLossAllocatesNewVersionBeforeHistoryAndCompletion() {
        var versions = new java.util.concurrent.atomic.AtomicInteger(4);
        var used = new java.util.HashSet<Integer>(java.util.Set.of(4));
        when(mapper.advanceClaim(any())).thenAnswer(i -> { versions.incrementAndGet(); return 1; });
        when(mapper.recordDeduction(any(), anyString())).thenAnswer(i -> {
            assertThat(used.add(versions.get())).as("사은품 분실 이력도 별도 행 버전이 필요하다").isTrue();
            return 1;
        });
        var completion = mock(ReturnRequestService.class);
        ReflectionTestUtils.setField(service, "claims", completion);
        when(mapper.pickupReturn(8)).thenReturn(loss(0));
        when(mapper.acceptLoss(any(), eq(2), eq(now))).thenReturn(1);
        ActorContext.runAs(Actor.admin(7), () -> service.settle(8, 2, now));
        assertThat(used).containsExactlyInAnyOrder(4, 5);
        var order = inOrder(mapper, completion);
        order.verify(mapper).advanceClaim(any());
        order.verify(mapper).recordDeduction(any(), eq("FREEBIE_LOST:8:2"));
        order.verify(completion).completeIfDone(7, now);
    }
    @Test void customerOmissionDeductsSnapshotValueAndCannotBecomeCourierLoss() {
        var r = new FreebieReturnService(gifts, mapper, null, null, null);
        var item = new OrderShipmentItem(); item.orderItemId = 9; item.orderQty = 1;
        assertThat(r.plan(1, List.of(item), 9, 1, 0, 0).deduction()).isEqualTo(10000);
        var row = loss(0); row.notPacked = 2; row.confirmable = 0;
        when(mapper.pickupReturn(8)).thenReturn(row);
        ActorContext.runAs(Actor.admin(7), () -> service.settle(8, null, now));
        assertThatThrownBy(() -> ActorContext.runAs(Actor.admin(7), () -> service.settle(8, 1, now)))
                .isInstanceOf(BusinessException.class);
        verify(mapper, never()).acceptLoss(any(), anyInt(), any());
        verifyNoInteractions(refunds);
    }
    @Test void unclearGiftUsesExistingReviewAndDifferentAdministratorForDecision() {
        var cases = mock(LostClaimMapper.class); var claims = mock(ClaimMapper.class);
        var orders = mock(OrderMapper.class); var returns = mock(ReturnRequestService.class);
        var primaryRefunds = mock(ConsumerWithdrawalReturnService.class); var giftReview = mock(FreebiePickupService.class);
        var review = new LostClaimService(cases, claims, orders, returns, primaryRefunds,
                mock(NotificationService.class), Clock.systemUTC(), mock(PolicyValues.class));
        ReflectionTestUtils.setField(review, "freebies", giftReview);
        var c = new LostClaimMapper.Case(); c.claimItemId = 8; c.claimId = 7; c.orderId = 1; c.claimRowVer = 2;
        c.claimItemKindCd = "FREEBIE_RETURN"; c.claimStatusCd = "APPROVED"; c.itemResultCd = "PENDING";
        c.pickupRequestStatusCd = "PICKUP_COMPLETED"; c.requestedQty = 2; c.arrivedQty = 1;
        var step = new LostClaimMapper.Step(); step.reasonCd = "LOST_CLAIM_REVIEW_REQUESTED"; step.adminUserId = 7;
        when(cases.find(8)).thenReturn(c); when(cases.steps(8)).thenReturn(List.of(step));
        when(cases.touch(eq(7L), eq(2L), any(), anyString(), anyString())).thenReturn(1);
        assertThat(review.detail(8, 7).missingQty()).isEqualTo(1);
        assertThat(review.detail(8, 7).actions().get("DECIDE")).contains("다른 관리자");
        assertThat(review.detail(8, 9).actions().get("DECIDE")).isNull();
        assertThatThrownBy(() -> ActorContext.callAs(Actor.admin(7), () -> review.approve(8, "확인한 증거", 2)))
                .isInstanceOf(BusinessException.class);
        ActorContext.callAs(Actor.admin(9), () -> review.approve(8, "확인한 증거", 2));
        verify(giftReview).settle(eq(8L), eq(1), any());
        ActorContext.callAs(Actor.admin(9), () -> review.reject(8, "자료 부족", "반환 자료를 확인할 수 없습니다", 2));
        verify(returns, never()).recordLoss(anyLong(), anyInt(), any());
        verify(claims, times(2)).insertHist(any(ClaimRows.Hist.class));
        verifyNoInteractions(primaryRefunds);
    }
    @Test void lateLossReturnsOnlyDeductedValueAndDuplicateOrConflictingDecisionCannotPayAgain() {
        when(mapper.pickupReturn(8)).thenReturn(loss(0), loss(2));
        when(mapper.acceptLoss(any(), eq(2), eq(now))).thenReturn(1);
        when(mapper.outstandingDeduction(1)).thenReturn(7000L);
        ActorContext.runAs(Actor.admin(7), () -> { service.settle(8, null, now); service.settle(8, null, now); });
        verify(refunds, times(1)).createFreebieLossRefund(1, "FREEBIE_LOST:8:2", 7000, now);
        verify(mapper, times(1)).recordDeduction(argThat(r -> r.deduction == -7000), eq("FREEBIE_LOST:8:2"));
        when(mapper.pickupReturn(8)).thenReturn(loss(0)); when(mapper.acceptLoss(any(), eq(2), eq(now))).thenReturn(0);
        assertThatThrownBy(() -> ActorContext.runAs(Actor.admin(7), () -> service.settle(8, null, now)))
                .isInstanceOf(BusinessException.class);
        verifyNoMoreInteractions(refunds);
    }
    @Test void giftDeductionDoesNotChangeShippingFeeOrPoints() {
        var r = new FreebieReturnService(null, null, null, null, null);
        var q = new RefundRequestService.WithdrawalQuote(20000, 1000, 2000, 18000, 50000, 10000, 3000,
                RefundRequestService.PointShare.NONE, 0, 1);
        var result = r.deduct(q, new FreebieReturnService.Plan(2, 0, 0, 10000));
        assertThat(result.refundAmt()).isEqualTo(8000);
        assertThat(result.returnShippingFeeDeductedAmt()).isEqualTo(3000);
        assertThat(result.waivedDeliveryFeeDeductedAmt()).isEqualTo(1000);
        assertThat(result.deliveryFeeRefundedAmt()).isEqualTo(2000);
        assertThat(result.points()).isSameAs(q.points());
    }
}
