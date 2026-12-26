package com.shop.payment;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.order.service.ReturnRefundBreakdown;
import com.shop.payment.domain.RefundRequestRow;
import com.shop.payment.mapper.PostSaleRefundDetailMapper;
import com.shop.payment.service.PostSaleRefundDetails;
import com.shop.payment.service.PostSaleRefundDetails.*;
import com.shop.payment.service.RefundRequestService.PointShare;
import com.shop.payment.service.RefundRequestService.WithdrawalQuote;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PostSaleRefundDetailsTest {
    private final PostSaleRefundDetailMapper mapper = mock(PostSaleRefundDetailMapper.class);
    private final ReturnRefundBreakdown breakdown = mock(ReturnRefundBreakdown.class);
    private final PostSaleRefundDetails service = new PostSaleRefundDetails(mapper, breakdown);
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 26, 21, 0);

    private static RefundRequestRow refund(WithdrawalQuote q) {
        RefundRequestRow r = new RefundRequestRow(); r.refundRequestId = 10L;
        r.paymentRefundAmt = q.refundAmt(); r.pointRestoreAmt = q.points().total();
        return r;
    }

    private Basis basis() {
        Basis b = new Basis(); b.orderId = 1; b.orderQty = 3; b.unitPriceAmt = 10000;
        when(mapper.findBasis(2)).thenReturn(b);
        ClaimBasis c = new ClaimBasis(); c.reasonCd = "SIMPLE_CHANGE_OF_MIND"; c.adminId = 21L;
        when(mapper.findClaim(3, 2)).thenReturn(c);
        when(breakdown.ofOrder(1)).thenReturn(List.of());
        return b;
    }

    @Test
    void threeReturnsKeepApprovedRounding() {
        Basis b = basis();
        long[] item = {9666, 9666, 9668}, point = {333, 333, 334};
        for (int i = 0; i < 3; i++) {
            b.endedQty = i + 1;
            int seq = i + 1;
            WithdrawalQuote q = new WithdrawalQuote(item[i], 0, 0, item[i], 29000, 0, 0, new PointShare(point[i], 0), 0, 1);
            ActorContext.callAs(Actor.admin(21), () -> { service.arrival(2, seq, 3, q, refund(q), LocalDate.of(2026, 12, 26), now); return null; });
        }
        ArgumentCaptor<Detail> rows = ArgumentCaptor.forClass(Detail.class);
        verify(mapper, times(3)).insert(rows.capture());
        assertThat(rows.getAllValues()).extracting(d -> d.rounding).containsExactly(1L, 1L, -2L);
        assertThat(rows.getAllValues()).extracting(d -> d.points).containsExactly(333L, 333L, 334L);
        assertThat(rows.getAllValues()).extracting(d -> d.item).containsExactly(9666L, 9666L, 9668L);
    }

    @Test
    void zeroRefundStillHasDetailAndRemoteFeeIsSeparate() {
        Basis b = basis(); b.orderQty = b.endedQty = 1;
        when(mapper.remoteFee("WITHDRAW:2:1")).thenReturn(2000L);
        WithdrawalQuote q = new WithdrawalQuote(10000, 3000, 0, 0, 10000, 0, 7000, PointShare.NONE, 0, 1);
        ActorContext.callAs(Actor.admin(21), () -> { service.arrival(2, 1, 3, q, null, now.toLocalDate(), now); return null; });
        ArgumentCaptor<Detail> row = ArgumentCaptor.forClass(Detail.class); verify(mapper).insert(row.capture());
        assertThat(row.getValue().refundId).isNull();
        assertThat(row.getValue().payment).isZero();
        assertThat(row.getValue().returnFee).isEqualTo(5000);
        assertThat(row.getValue().remoteFee).isEqualTo(2000);
    }

    @Test
    void initialLossUsesNoArrivalAndKeepsBatchActor() {
        Basis b = basis(); b.endedQty = 1;
        WithdrawalQuote q = new WithdrawalQuote(10000, 0, 0, 10000, 30000, 0, 0, PointShare.NONE, 0, 1);
        ActorContext.callAs(Actor.batch("LOSS_REFUND"), () -> { service.loss(2, 3, false, 0, q, refund(q), now); return null; });
        ArgumentCaptor<Detail> row = ArgumentCaptor.forClass(Detail.class); verify(mapper).insert(row.capture());
        assertThat(row.getValue().type).isEqualTo("COURIER_LOST");
        assertThat(row.getValue().key).isEqualTo("WITHDRAW_LOST:3");
        assertThat(row.getValue().arrived).isNull();
        assertThat(row.getValue().seq).isZero();
        assertThat(row.getValue().adminId).isEqualTo(21);
    }

    @Test
    void unapprovedGiftAndRepeatedLossAreNotDisguised() {
        Basis b = basis(); b.endedQty = 1;
        WithdrawalQuote q = new WithdrawalQuote(10000, 0, 0, 9000, 30000, 0, 0, PointShare.NONE, 0, 1, 1000);
        ActorContext.callAs(Actor.admin(21), () -> {
            service.arrival(2, 1, 3, q, null, now.toLocalDate(), now);
            service.loss(2, 3, false, 1, q, null, now);
            return null;
        });
        verify(mapper, never()).insert(any());
    }
}
