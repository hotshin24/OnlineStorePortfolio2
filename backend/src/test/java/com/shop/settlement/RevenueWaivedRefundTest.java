package com.shop.settlement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RevenueWaivedRefundTest {
    @Test
    @DisplayName("반품에서 다시 받은 배송비를 뒤 환불로 돌려주면 원래 배송비 행을 가리켜 한 번만 차감한다")
    void refundRebilledFee() {
        RevenueReturnsTest t = new RevenueReturnsTest();
        var item = t.item(8, 10000, 0, 0, 3);
        t.event("DELIVERED", 1, item, RevenueReturnsTest.DAY);
        assertThat(t.run()).isOne();
        var first = t.back(item, 1, RevenueReturnsTest.DAY.plusDays(1));
        first.waivedDeliveryFeeAmt = 3000;
        assertThat(t.run()).isEqualTo(2);
        assertThat(t.net()).isEqualTo(23000);
        var second = t.back(item, 1, RevenueReturnsTest.DAY.plusDays(2));
        second.deliveryFeeRefundAmt = 3000;
        assertThat(t.run()).isEqualTo(2);
        assertThat(t.net()).isEqualTo(10000);
        var rebill = t.ledger.stream().filter(l -> "DELIVERY_FEE:WAIVED:7".equals(l.ledgerKeyVal)).findFirst().orElseThrow();
        var refund = t.ledger.stream().filter(l -> "WAIVED_REBILL".equals(l.feeTypeCd) && l.netRevenueAmt < 0).findFirst().orElseThrow();
        assertThat(refund.originalRevenueLedgerId).isEqualTo(rebill.revenueLedgerId);
        assertThat(refund.netRevenueAmt).isEqualTo(-3000);
        assertThat(refund.supplyRevenueAmt + refund.vatAmt).isEqualTo(-3000);
        assertThat(t.run()).isZero();
        t.back(item, 1, RevenueReturnsTest.DAY.plusDays(3));
        assertThat(t.run()).isOne();
        assertThat(t.net()).isZero();
    }
}
