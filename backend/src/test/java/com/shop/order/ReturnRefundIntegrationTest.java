package com.shop.order;

import com.shop.order.mapper.ReturnRefundMapper;
import com.shop.order.service.DeliveryFeeRefundRule;
import com.shop.order.service.ReturnRefundBreakdown;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 배송비 복원(1차), 반품 배송비·적립 회수·회수 분실(후속 차수)을 한 주문에서 함께 설명한다. */
class ReturnRefundIntegrationTest {
    private final ReturnRefundMapper mapper = mock(ReturnRefundMapper.class);
    private final DeliveryFeeRefundRule rule = mock(DeliveryFeeRefundRule.class);
    private final ReturnRefundBreakdown breakdown = new ReturnRefundBreakdown(mapper, Clock.systemUTC(), rule);
    private static final LocalDateTime FIRST = LocalDateTime.of(2026, 12, 20, 12, 0);

    private Map<String, Object> item(int canceled, int returned) {
        return new java.util.HashMap<>(Map.of("ORDER_ITEM_ID", 11L, "ITEM_PAYMENT_AMT", 30_000L, "ORDER_QTY", 3,
                "CANCELED_QTY", canceled, "RETURNED_QTY", returned, "BASE_DELIVERY_FEE_AMT", 3_000L,
                "NET_DELIVERY_FEE_AMT", 0L, "DELIVERY_FEE_DISCOUNT_REASON_CD", "FREE_THRESHOLD"));
    }

    private void arrivedReturn() {
        when(mapper.findReturns(11L)).thenReturn(List.of(Map.of("SEQ", 1, "QTY", 1, "CREATED_AT", FIRST)));
        when(mapper.findPointShortage("WITHDRAW:11:1")).thenReturn(250L);
    }

    private Map<String, Object> arrivedRefund() {
        return Map.of("REFUND_REQUEST_ID", 10L, "REFUND_REQUEST_KEY_VAL", "WITHDRAW:11:1", "REFUND_TOTAL_AMT", 5_750L,
                "RETURN_FEE", 1_000L, "REQUESTED_AT", FIRST);
    }

    @Test
    void ordinaryReturnKeepsProductShareSeparateFromBothDeductions() {
        when(mapper.findItems(7L)).thenReturn(List.of(item(0, 1)));
        arrivedReturn();
        when(mapper.findRefunds(11L)).thenReturn(List.of(arrivedRefund()));
        var line = breakdown.ofOrder(7L).getFirst();
        assertThat(line.productRefundAmt()).isEqualTo(10_000L);
        assertThat(line.waivedDeliveryFeeDeductedAmt()).isEqualTo(3_000L);
        assertThat(line.returnShippingFeeDeductedAmt()).isEqualTo(1_000L);
        assertThat(line.pointShortageDeductedAmt()).isEqualTo(250L);
        assertThat(line.consistent()).isTrue();
        var before = breakdown.before(7L, 11L, 0);
        assertThat(before.productRefundedAmt()).isEqualTo(10_000L);
        assertThat(before.waivedFeeToReturn()).isEqualTo(3_000L);
    }

    @Test
    void lostReturnRestoresWaivedFeeWithoutLosingReturnFeeOrPointShortage() {
        when(mapper.findItems(7L)).thenReturn(List.of(item(1, 2)));
        arrivedReturn();
        when(mapper.findLostReturns(11L)).thenReturn(List.of(Map.of("QTY", 1, "CREATED_AT", FIRST.plusDays(1),
                "REFUND_REQUEST_ID", 20L, "REFUND_TOTAL_AMT", 13_000L)));
        when(mapper.findRefunds(11L)).thenReturn(List.of(arrivedRefund(),
                Map.of("REFUND_REQUEST_ID", 30L, "REFUND_REQUEST_KEY_VAL", "MISSING_REFUND:1:1:1", "REFUND_TOTAL_AMT", 10_000L,
                        "REQUESTED_AT", FIRST.plusDays(2))));
        when(rule.sellerFault(7L, 1L)).thenReturn(true);
        var lines = breakdown.ofOrder(7L);
        assertThat(lines).hasSize(2).allMatch(ReturnRefundBreakdown.Line::consistent);
        assertThat(lines.getFirst().waivedDeliveryFeeReturnedAmt()).isEqualTo(3_000L);
        var lost = lines.getLast();
        assertThat(lost.seq()).isZero();
        assertThat(lost.productRefundAmt()).isEqualTo(10_000L);
        assertThat(lost.deliveryFeeRefundedAmt()).isEqualTo(3_000L);
        assertThat(lost.returnShippingFeeDeductedAmt()).isZero();
        assertThat(lost.pointShortageDeductedAmt()).isZero();
        assertThat(lines.stream().mapToLong(ReturnRefundBreakdown.Line::refundAmt).sum() + 10_000L
                + lines.stream().mapToLong(l -> l.returnShippingFeeDeductedAmt() + l.pointShortageDeductedAmt()).sum()).isEqualTo(30_000L);
        var before = breakdown.before(7L, 11L, 0);
        assertThat(before.productRefundedAmt()).isEqualTo(30_000L);
        assertThat(before.waivedFeeToReturn()).isZero();
    }
}
