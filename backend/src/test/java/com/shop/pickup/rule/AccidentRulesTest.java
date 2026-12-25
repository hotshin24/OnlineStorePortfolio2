package com.shop.pickup.rule;

import com.shop.pickup.rule.AccidentRules.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static com.shop.pickup.rule.AccidentRules.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccidentRulesTest {

    private static final Periods P = new Periods(14, 30, 12);
    private static final LocalDate BASE = LocalDate.of(2026, 12, 1);

    @Test
    @DisplayName("통지 기한은 일부 멸실·훼손만, 책임 소멸은 기산일이 있으면 모두")
    void deadlineByType() {
        assertThat(deadlines(Type.DAMAGE, BASE, P)).isEqualTo(new Deadlines(LocalDate.of(2026, 12, 15), LocalDate.of(2027, 12, 1)));
        assertThat(deadlines(Type.TOTAL_LOSS, BASE, P)).isEqualTo(new Deadlines(null, LocalDate.of(2027, 12, 1)));
        assertThat(deadlines(Type.DELAY, null, P)).isEqualTo(new Deadlines(null, null));
        assertThatThrownBy(() -> deadlines(Type.TOTAL_LOSS, null, P)).isInstanceOf(IllegalArgumentException.class);
        assertThat(deadlines(Type.DAMAGE, LocalDate.of(2028, 2, 29), P).liabilityExpiry()).isEqualTo(LocalDate.of(2029, 2, 28));   // 윤년
        assertThat(compensationDue(BASE, P)).isEqualTo(LocalDate.of(2026, 12, 31));
    }

    @Test
    @DisplayName("한도 50만 원: 끝난 사고는 받은 금액, 열린 사고는 승인액까지 뺀다")
    void limit() {
        assertThat(remainingLimit(500_000, List.of())).isEqualTo(500_000);
        assertThat(remainingLimit(500_000, List.of(new OtherAccident(true, 80_000, 50_000), new OtherAccident(false, 100_000, 30_000)))).isEqualTo(350_000);
        assertThat(remainingLimit(500_000, List.of(new OtherAccident(true, 500_000, 500_000), new OtherAccident(false, 10_000, 0)))).isZero();
    }

    @Test
    @DisplayName("결정과 승인액: 경계에서 1원 차이를 가른다")
    void decisions() {
        assertThat(validDecision(Decision.FULL, 80_000, 80_000)).isTrue();
        assertThat(validDecision(Decision.FULL, 80_000, 79_999)).isFalse();
        assertThat(validDecision(Decision.PARTIAL, 80_000, 79_999)).isTrue();
        assertThat(validDecision(Decision.PARTIAL, 80_000, 80_000)).isFalse();
        assertThat(validDecision(Decision.PARTIAL, 80_000, 0)).isFalse();
        assertThat(validDecision(Decision.REJECTED, 80_000, 0)).isTrue();
        assertThat(validDecision(Decision.FULL, 0, 0)).isFalse();
    }

    @Test
    @DisplayName("청구 전에도 손해 없음·중복 접수·청구 철회로 끝낼 수 있고, 책임 기간 경과는 소멸일이 지난 뒤")
    void closeBeforeClaim() {
        LocalDate expiry = LocalDate.of(2027, 12, 1);
        assertThat(closeReasons(State.RECEIVED, null, 0, 0, expiry, expiry))
                .containsExactlyInAnyOrder(CloseReason.CLAIM_WITHDRAWN, CloseReason.NO_LOSS, CloseReason.DUPLICATE);
        assertThat(closeReasons(State.RECEIVED, null, 0, 0, expiry, expiry.plusDays(1))).contains(CloseReason.LIABILITY_EXPIRED);
        assertThat(closeReasons(State.RECEIVED, null, 0, 0, null, expiry)).doesNotContain(CloseReason.LIABILITY_EXPIRED);
    }

    @Test
    @DisplayName("배상 대사 완료는 받은 금액 = 승인액일 때만, 거절 수용은 거절일 때만, 이의 중에는 둘 다 안 됨")
    void closeAfterDecision() {
        assertThat(closeReasons(State.DECIDED, Decision.PARTIAL, 50_000, 50_000, null, BASE))
                .containsExactlyInAnyOrder(CloseReason.SETTLED, CloseReason.CLAIM_WITHDRAWN);   // 받은 돈이 있으면 손해 없음이 아니다
        assertThat(closeReasons(State.DECIDED, Decision.PARTIAL, 50_000, 49_999, null, BASE)).doesNotContain(CloseReason.SETTLED);
        assertThat(closeReasons(State.DECIDED, Decision.REJECTED, 0, 0, null, BASE)).contains(CloseReason.REJECTION_ACCEPTED).doesNotContain(CloseReason.SETTLED);
        assertThat(closeReasons(State.CLAIMED, Decision.REJECTED, 0, 0, null, BASE)).doesNotContain(CloseReason.REJECTION_ACCEPTED);
        assertThat(closeReasons(State.CLOSED, Decision.FULL, 1, 1, null, BASE)).isEmpty();
    }

    @Test
    @DisplayName("전이: 결정 뒤 이의로 청구에 돌아가고 다시 결정한다. 단계를 건너뛰거나 종결을 되돌리지 않는다")
    void transitions() {
        assertThat(State.DECIDED.canMoveTo(State.CLAIMED)).isTrue();
        assertThat(State.CLAIMED.canMoveTo(State.DECIDED)).isTrue();
        assertThat(State.RECEIVED.canMoveTo(State.CLAIMED)).isFalse();
        for (State s : State.values()) assertThat(State.CLOSED.canMoveTo(s)).isFalse();
    }
}
