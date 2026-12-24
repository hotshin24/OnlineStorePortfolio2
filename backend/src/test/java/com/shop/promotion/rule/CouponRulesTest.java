package com.shop.promotion.rule;

import com.shop.promotion.rule.CouponRules.*;
import com.shop.promotion.rule.DiscountRules.Benefit.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.OptionalLong;

import static com.shop.promotion.rule.CouponRules.*;
import static org.assertj.core.api.Assertions.assertThat;

class CouponRulesTest {

    private static final LocalDateTime END = LocalDateTime.of(2026, 12, 31, 0, 0);
    private static final BigDecimal RATE_LIMIT = new BigDecimal(50);

    @Test
    @DisplayName("예약 해제와 복원: 9-3 표의 여섯 칸")
    void backToAvailable() {
        LocalDateTime before = END.minusSeconds(1);
        assertThat(release(false, END, before)).containsExactly(State.AVAILABLE);
        assertThat(release(true, END, before)).containsExactly(State.AVAILABLE, State.REVOKED);
        assertThat(release(true, END, END)).containsExactly(State.EXPIRED);
        assertThat(restore(false, END, before)).containsExactly(State.AVAILABLE);
        assertThat(restore(true, END, before)).containsExactly(State.AVAILABLE, State.REVOKED);
        assertThat(restore(false, END, END)).isEmpty();
    }

    @Test
    @DisplayName("결재: 할인율 초과와 계산할 수 없는 비용은 한도를 몰라도 항상 필요, 나머지는 한도가 정해져야 판정")
    void approvals() {
        Fixed f = new Fixed(5_000);
        Rate noMax = new Rate(new BigDecimal(10), null), over = new Rate(new BigDecimal("50.1"), 1_000L);
        assertThat(maxCost(true, null, 1_000, f)).isEqualTo(OptionalLong.of(5_000_000));
        assertThat(maxCost(true, 3_000_000L, 1_000, f)).isEqualTo(OptionalLong.of(3_000_000));
        assertThat(maxCost(true, null, null, f)).isEmpty();
        assertThat(maxCost(true, null, 1_000, noMax)).isEmpty();
        assertThat(maxCost(false, null, 1_000, f)).isEmpty();   // 쿠폰이 아니면 예산이 있어야 계산된다
        assertThat(approval(over, OptionalLong.of(1), RATE_LIMIT, null)).isEqualTo(Approval.REQUIRED);
        assertThat(approval(f, OptionalLong.empty(), RATE_LIMIT, null)).isEqualTo(Approval.REQUIRED);
        assertThat(approval(f, OptionalLong.of(100), RATE_LIMIT, null)).isEqualTo(Approval.UNDECIDED);
        assertThat(approval(f, OptionalLong.of(100), RATE_LIMIT, 100L)).isEqualTo(Approval.NOT_REQUIRED);
        assertThat(approval(f, OptionalLong.of(101), RATE_LIMIT, 100L)).isEqualTo(Approval.REQUIRED);
        assertThat(approval(new Rate(RATE_LIMIT, 10L), OptionalLong.of(100), RATE_LIMIT, 100L)).isEqualTo(Approval.NOT_REQUIRED);
    }
}
