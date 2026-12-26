package com.shop.freebie;

import com.shop.claim.mapper.ReturnShippingFeeMapper;
import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class FreebieReturnClaimBindingTest {
    final FreebieFulfillmentMapper gifts = mock(FreebieFulfillmentMapper.class);
    final FreebieReturnMapper mapper = mock(FreebieReturnMapper.class);
    final ReturnShippingFeeMapper claims = mock(ReturnShippingFeeMapper.class);
    final FreebieReturnService service = new FreebieReturnService(gifts, mapper, null, null, claims);
    final LocalDateTime now = LocalDateTime.of(2026, 12, 27, 0, 0);

    @Test void legacyMissingClaimFailsBeforeWritingInsteadOfUnboxingNull() {
        // MyBatis의 MAX 조회가 행은 반환하되 값은 NULL인 경우와 같다.
        doAnswer(i -> null).when(claims).findLastClaim(9);
        assertThatThrownBy(() -> service.record(1, 9, 0,
                new FreebieReturnService.Plan(2, 0, 0, 10000), "WITHDRAW:9:1", now))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(mapper, gifts);
    }

    @ParameterizedTest @NullSource @ValueSource(ints = {0, 2})
    void reviewedLossUsesPendingClaimForEveryIntakeAndCannotApproveTwice(Integer intake) {
        var gift = new FreebieFulfillmentMapper.Gift(); gift.orderId = 1; gift.freebieQty = 2;
        gift.freebieUnitValueAmt = 5000; gift.freebieReservationStatusCd = "SHIPPED";
        when(gifts.findGift(1)).thenReturn(gift);
        when(mapper.claimIdOf(8)).thenReturn(7L);
        when(mapper.intakeQty(7)).thenReturn(intake);
        when(mapper.pickupReturns(1)).thenReturn(List.of());
        var item = new com.shop.order.domain.OrderShipmentItem(); item.orderItemId = 9; item.orderQty = 1;
        var cases = mock(com.shop.claim.mapper.LostClaimMapper.class);
        var claimRows = mock(com.shop.claim.mapper.ClaimMapper.class);
        var refundService = mock(com.shop.order.service.ConsumerWithdrawalReturnService.class);
        var c = new com.shop.claim.mapper.LostClaimMapper.Case();
        c.claimItemId = 8; c.claimId = 7; c.orderId = 1; c.orderItemId = 9; c.claimRowVer = 2;
        c.claimItemKindCd = "ORDER_ITEM"; c.claimStatusCd = "APPROVED"; c.itemResultCd = "PENDING";
        c.pickupRequestStatusCd = "PICKUP_COMPLETED"; c.requestedQty = 1;
        var requested = new com.shop.claim.mapper.LostClaimMapper.Step();
        requested.reasonCd = "LOST_CLAIM_REVIEW_REQUESTED"; requested.adminUserId = 7;
        var steps = new java.util.ArrayList<com.shop.claim.mapper.LostClaimMapper.Step>(); steps.add(requested);
        when(cases.find(8)).thenReturn(c); when(cases.steps(8)).thenReturn(steps);
        when(cases.touch(eq(7L), eq(2L), any(), anyString(), anyString())).thenReturn(1);
        // 심사 서비스와 사은품 기록은 실제 코드, 중간 본품 환불만 대역으로 연결한다.
        doAnswer(i -> {
            var plan = service.planLost(1, List.of(item), 9, 1, 8);
            assertThat(plan.deduction()).isEqualTo(Integer.valueOf(0).equals(intake) ? 10000 : 0);
            service.record(1, 9, 0, plan, "WITHDRAW_LOST:8:REVIEW", now, 8L);
            return null;
        }).when(refundService).refundReviewedLoss(eq(9L), eq(8L), eq(1), any());
        doAnswer(i -> {
            com.shop.claim.domain.ClaimRows.Hist h = i.getArgument(0);
            var approved = new com.shop.claim.mapper.LostClaimMapper.Step();
            approved.reasonCd = h.statusChangeReasonCd; approved.adminUserId = 9; steps.add(approved);
            return 1;
        }).when(claimRows).insertHist(any());
        var review = new com.shop.order.service.LostClaimService(cases, claimRows,
                mock(com.shop.order.mapper.OrderMapper.class), mock(com.shop.claim.service.ReturnRequestService.class),
                refundService, mock(com.shop.notification.service.NotificationService.class),
                java.time.Clock.systemUTC(), mock(com.shop.common.code.PolicyValues.class));
        com.shop.common.actor.ActorContext.runAs(com.shop.common.actor.Actor.admin(9), () -> {
            review.approve(8, "증거 확인", 2);
            assertThatThrownBy(() -> review.approve(8, "증거 확인", 2)).isInstanceOf(BusinessException.class);
        });
        verify(refundService, times(1)).refundReviewedLoss(eq(9L), eq(8L), eq(1), any());
        verify(mapper, times(1)).recordDeduction(argThat(r -> r.claimId == 7), eq("WITHDRAW_LOST:8:REVIEW"));
        if (Integer.valueOf(0).equals(intake)) verify(mapper).insertReturn(argThat(r -> r.claimId == 7));
        else verify(mapper).insertRequested(argThat(r -> r.claimId == 7));
        verifyNoInteractions(claims);
    }

    @Test void noGiftWorkNeedsNoClaim() {
        service.record(1, 9, 0, new FreebieReturnService.Plan(0, 0, 0, 0), "WITHDRAW:9:1", now);
        verifyNoInteractions(claims, mapper, gifts);
    }

    @Test void pointShortageAlsoRejectsMissingClaimBeforeWriting() {
        when(claims.findLastClaim(9)).thenReturn(null);
        var claimRows = mock(com.shop.claim.mapper.ClaimMapper.class);
        var fees = new com.shop.claim.service.ReturnShippingFee(claims, claimRows, null);
        com.shop.common.actor.ActorContext.runAs(com.shop.common.actor.Actor.admin(9), () ->
                assertThatThrownBy(() -> fees.recordPointShortage(9, 1000, "WITHDRAW:9:1", now))
                        .isInstanceOf(BusinessException.class));
        verifyNoInteractions(claimRows);
    }

    @Test void legacyCompletedClaimStillRecordsAgainstThatClaim() {
        when(claims.findLastClaim(9)).thenReturn(7L);
        when(mapper.pickupReturns(1)).thenReturn(List.of());
        service.record(1, 9, 0, new FreebieReturnService.Plan(2, 0, 0, 10000), "WITHDRAW:9:1", now);
        verify(mapper).insertReturn(argThat(r -> r.claimId == 7 && r.deduction == 10000));
    }
}
