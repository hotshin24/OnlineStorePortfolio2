package com.shop.closing;

import com.shop.closing.ClosingRules.Month;
import com.shop.closing.ClosingRules.Problem;
import com.shop.closing.ClosingRules.Status;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;

import static com.shop.closing.ClosingRules.Status.CLOSED;
import static com.shop.closing.ClosingRules.Status.FINALIZED;
import static com.shop.closing.ClosingRules.Status.OPEN;
import static com.shop.closing.ClosingRules.Status.PRE_CLOSED;
import static com.shop.closing.ClosingRules.Status.REVISION_ALLOWED;
import static org.assertj.core.api.Assertions.assertThat;

/** 재고 월 마감 규칙. DB 없이 돈다 */
class ClosingRulesTest {

    private static final YearMonth NOV = YearMonth.of(2026, 11), DEC = NOV.plusMonths(1), JAN = NOV.plusMonths(2);
    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);

    private static Month m(YearMonth ym, Status s) { return new Month(ym, s, 0, s == OPEN || s == PRE_CLOSED ? null : ym.plusMonths(1).atDay(3).atStartOfDay(), null); }

    @Test
    @DisplayName("원장: 미마감과 수정 입력 허용은 모두, 가마감은 늦게 확정되는 사유만, 마감·결산 확정과 행이 없는 달은 거절")
    void ledger() {
        assertThat(ClosingRules.acceptsLedger(OPEN, false)).isTrue();
        assertThat(ClosingRules.acceptsLedger(REVISION_ALLOWED, false)).isTrue();
        assertThat(ClosingRules.acceptsLedger(PRE_CLOSED, true)).isTrue();
        assertThat(ClosingRules.acceptsLedger(PRE_CLOSED, false)).isFalse();
        for (Status s : new Status[]{CLOSED, FINALIZED, null}) assertThat(ClosingRules.acceptsLedger(s, true)).as(String.valueOf(s)).isFalse();
    }

    @Test
    @DisplayName("마감: 말일에는 안 되고 다음 날부터. 앞 달이 마감이어야 하고 첫 달은 보지 않는다. 가마감을 거치지 않아도 된다")
    void close() {
        List<Month> all = List.of(m(NOV, OPEN), m(DEC, OPEN), m(JAN, OPEN));
        assertThat(ClosingRules.close(all, NOV, NOV.atEndOfMonth())).containsExactly(Problem.MONTH_NOT_ENDED);
        assertThat(ClosingRules.close(all, NOV, JAN_1)).isEmpty();
        assertThat(ClosingRules.close(all, DEC, JAN_1)).containsExactly(Problem.PREVIOUS_MONTH_NOT_CLOSED);
        assertThat(ClosingRules.close(all, YearMonth.of(2026, 10), JAN_1)).containsExactly(Problem.MONTH_NOT_FOUND);
        assertThat(ClosingRules.close(List.of(m(NOV, PRE_CLOSED)), NOV, JAN_1)).isEmpty();
        assertThat(ClosingRules.close(List.of(m(NOV, REVISION_ALLOWED), m(DEC, OPEN)), DEC, JAN_1)).as("앞 달을 고치는 중").containsExactly(Problem.PREVIOUS_MONTH_NOT_CLOSED);
        assertThat(ClosingRules.close(List.of(m(NOV, CLOSED), m(JAN, OPEN)), JAN, LocalDate.of(2027, 2, 1))).as("12월 행이 빠짐").containsExactly(Problem.PREVIOUS_MONTH_NOT_CLOSED);
        assertThat(ClosingRules.close(List.of(m(NOV, CLOSED)), NOV, JAN_1)).containsExactly(Problem.STATUS_NOT_ALLOWED);
    }

    @Test
    @DisplayName("가마감은 미마감에서만, 가마감 취소는 가마감에서만")
    void preClose() {
        assertThat(ClosingRules.preClose(List.of(m(NOV, OPEN)), NOV, JAN_1)).isEmpty();
        assertThat(ClosingRules.preClose(List.of(m(NOV, REVISION_ALLOWED)), NOV, JAN_1)).containsExactly(Problem.STATUS_NOT_ALLOWED);
        assertThat(ClosingRules.cancelPreClose(List.of(m(NOV, PRE_CLOSED)), NOV)).isEmpty();
        assertThat(ClosingRules.cancelPreClose(List.of(m(NOV, CLOSED)), NOV)).containsExactly(Problem.STATUS_NOT_ALLOWED);
    }

    @Test
    @DisplayName("마감 수정: 가장 최근에 마감한 달부터 뒤에서 앞으로. 다음 달이 가마감이면 먼저 취소. 요청자는 승인하지 못하고 결산 확정한 달은 열지 못한다")
    void revision() {
        assertThat(ClosingRules.allowRevision(List.of(m(NOV, CLOSED), m(DEC, CLOSED)), NOV, 1L, 2L)).containsExactly(Problem.LATER_MONTH_CLOSED);
        assertThat(ClosingRules.allowRevision(List.of(m(NOV, CLOSED), m(DEC, CLOSED)), DEC, 1L, 2L)).isEmpty();
        assertThat(ClosingRules.allowRevision(List.of(m(NOV, CLOSED), m(DEC, REVISION_ALLOWED)), NOV, 1L, 2L)).isEmpty();
        assertThat(ClosingRules.allowRevision(List.of(m(NOV, CLOSED), m(DEC, PRE_CLOSED)), NOV, 1L, 2L)).containsExactly(Problem.LATER_MONTH_PRE_CLOSED);
        assertThat(ClosingRules.allowRevision(List.of(m(NOV, CLOSED)), NOV, 1L, 1L)).containsExactly(Problem.APPROVER_IS_REQUESTER);
        assertThat(ClosingRules.allowRevision(List.of(m(NOV, CLOSED)), NOV, 1L, null)).containsExactly(Problem.APPROVER_REQUIRED);
        assertThat(ClosingRules.allowRevision(List.of(m(NOV, FINALIZED)), NOV, 1L, 2L)).containsExactly(Problem.STATUS_NOT_ALLOWED);
    }

    @Test
    @DisplayName("결산 확정: 앞 달이 결산 확정이고, 다시 마감한 달은 스냅샷 재계산이 끝났고, 정산도 확정이어야 한다")
    void finalizeMonth() {
        assertThat(ClosingRules.finalizeMonth(List.of(m(NOV, CLOSED)), NOV, true)).isEmpty();
        assertThat(ClosingRules.finalizeMonth(List.of(m(NOV, CLOSED)), NOV, false)).containsExactly(Problem.SETTLEMENT_NOT_FINALIZED);
        assertThat(ClosingRules.finalizeMonth(List.of(m(NOV, CLOSED), m(DEC, CLOSED)), DEC, true)).containsExactly(Problem.PREVIOUS_MONTH_NOT_FINALIZED);
        LocalDateTime t = LocalDateTime.of(2026, 12, 5, 9, 0);
        assertThat(ClosingRules.finalizeMonth(List.of(new Month(NOV, CLOSED, 1, t, null)), NOV, true)).containsExactly(Problem.RECALCULATION_PENDING);
        assertThat(ClosingRules.finalizeMonth(List.of(new Month(NOV, CLOSED, 1, t, t.minusSeconds(1))), NOV, true)).containsExactly(Problem.RECALCULATION_PENDING);
        assertThat(ClosingRules.finalizeMonth(List.of(new Month(NOV, CLOSED, 1, t, t)), NOV, true)).isEmpty();
    }
}
