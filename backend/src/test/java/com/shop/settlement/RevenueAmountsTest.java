package com.shop.settlement;

import com.shop.settlement.RevenueAmounts.Sold;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.RoundingMode;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 매출의 끝수. DB 없이 돈다 */
class RevenueAmountsTest {

    @Test
    @DisplayName("배송 완료의 매출: 앞서 취소하고 환불한 몫을 뺀 나머지. 되돌리면 합이 0원")
    void recognized() {
        Sold s = new Sold(100000, 10000, 0, 3, RoundingMode.DOWN);
        RevenueAmounts all = RevenueAmounts.recognized(s, 3);
        assertThat(all).isEqualTo(new RevenueAmounts(300000, 10000, 0, 290000, 26363));
        assertThat(RevenueAmounts.recognized(s, 2).net()).isEqualTo(290000 - 96666);
        assertThat(all.plus(all.negate())).isEqualTo(RevenueAmounts.ZERO);
    }

    @Test
    @DisplayName("부가세의 끝수는 규칙 한 곳에서: 배송비 3,000원이면 버림 272원, 반올림 273원")
    void vatRule() {
        assertThat(List.of(SettlementRules.vat(3000, RoundingMode.DOWN), SettlementRules.vat(3000, RoundingMode.HALF_UP), SettlementRules.vat(110000, RoundingMode.HALF_UP))).containsExactly(272L, 273L, 10000L);
    }
}
