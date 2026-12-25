package com.shop.pickup.rule;

import com.shop.pickup.rule.LossRefundRules.Action;
import com.shop.pickup.rule.LossRefundRules.Decision;
import com.shop.pickup.rule.LossRefundRules.Facts;
import com.shop.pickup.rule.LossRefundRules.Hold;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** 오지 않은 반품 상품을 회사가 먼저 환불할지의 규칙 (클레임 CL-234 A) */
class LossRefundRulesTest {

    static final LocalDate DUE = LocalDate.of(2026, 12, 16);

    private static Facts facts(int missing, boolean completed, int open, int lost, boolean recorded, boolean corrected, boolean split, int prior, long amt) {
        return new Facts(missing, true, completed, open, lost, DUE, recorded, corrected, split, prior, amt);
    }
    private static Decision at(Facts f, int plusDays) { return LossRefundRules.decide(f, DUE.plusDays(plusDays), 1, 500_000); }

    @Test
    @DisplayName("보류할 까닭이 없으면 환불할 날 전에는 기다리고, 그날부터 환불한다")
    void refundOnDueDate() {
        Facts f = facts(1, false, 0, 1, true, false, false, 0, 500_000);
        assertThat(at(f, -1).action()).isEqualTo(Action.WAIT);
        assertThat(at(f, 0).action()).isEqualTo(Action.REFUND);
        assertThat(at(f, 3).action()).isEqualTo(Action.REFUND);
    }

    @Test
    @DisplayName("까닭이 하나라도 있으면 환불할 날을 기다리지 않고 보류한다. 기준 금액과 같으면 보류하지 않는다")
    void holds() {
        assertThat(at(facts(1, false, 0, 1, false, false, false, 0, 1), -2)).isEqualTo(new Decision(Action.HOLD, java.util.EnumSet.of(Hold.NO_PICKUP_RECORD)));
        assertThat(at(facts(1, false, 0, 1, true, true, false, 0, 1), 0).holds()).containsExactly(Hold.COUNT_CORRECTED);
        assertThat(at(facts(1, true, 0, 1, true, false, true, 0, 1), 0).holds()).containsExactly(Hold.SPLIT_BY_ADMIN);
        assertThat(at(facts(1, false, 0, 1, true, false, false, 1, 1), 0).holds()).containsExactly(Hold.REPEATED);
        assertThat(at(facts(1, false, 0, 1, true, false, false, 0, 500_001), 0).holds()).containsExactly(Hold.OVER_AMOUNT);
        assertThat(at(facts(2, true, 0, 1, true, false, false, 2, 600_000), 0).holds()).containsExactly(Hold.QTY_MISMATCH, Hold.REPEATED, Hold.OVER_AMOUNT);
    }

    @Test
    @DisplayName("아직 올 수 있는 박스가 있거나, 온 상품의 확인이 끝나지 않았거나, 오지 않은 것이 없으면 아무것도 하지 않는다")
    void waits() {
        assertThat(at(facts(2, false, 1, 1, true, false, false, 9, 999_999), 5).action()).isEqualTo(Action.WAIT);
        assertThat(at(facts(0, true, 0, 0, true, false, false, 9, 999_999), 5).action()).isEqualTo(Action.WAIT);
        assertThat(at(facts(2, false, 0, 0, true, false, false, 0, 0), 5).action()).isEqualTo(Action.WAIT);
        assertThat(LossRefundRules.decide(new Facts(1, false, true, 0, 1, DUE, true, false, false, 0, 1), DUE, 1, 500_000).action()).isEqualTo(Action.WAIT);
        // 접수하지 않은 나머지가 있으면 환불할 날까지는 기다리고, 그 뒤에는 사람이 본다
        assertThat(at(facts(2, false, 0, 1, true, false, false, 0, 1), -1).action()).isEqualTo(Action.WAIT);
        assertThat(at(facts(2, false, 0, 1, true, false, false, 0, 1), 0).holds()).containsExactly(Hold.QTY_MISMATCH);
    }
}
