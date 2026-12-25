package com.shop.closing;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * 재고 월 마감의 규칙 (재고 정책명세 "월 마감" 조). 한 행만 보는 조건은 DB CHECK가 지키고, 여러 달에 걸친 조건은 여기서 본다.
 * <p>부르는 쪽은 월 마감의 모든 행을 연월 순서로 {@code FOR UPDATE}로 잠근 뒤 읽어 넘긴다 (IC-407 A). 원장을 넣는 쪽은 그 달 행만 {@code FOR SHARE}로 잠근다.</p>
 */
public final class ClosingRules {

    public enum Status {
        OPEN, PRE_CLOSED, CLOSED, REVISION_ALLOWED, FINALIZED;

        boolean closed() { return this == CLOSED || this == FINALIZED; }
    }

    /** 할 수 없는 까닭 */
    public enum Problem {
        MONTH_NOT_FOUND, STATUS_NOT_ALLOWED, MONTH_NOT_ENDED, PREVIOUS_MONTH_NOT_CLOSED, PREVIOUS_MONTH_NOT_FINALIZED,
        LATER_MONTH_CLOSED, LATER_MONTH_PRE_CLOSED, APPROVER_REQUIRED, APPROVER_IS_REQUESTER, RECALCULATION_PENDING, NEGATIVE_MONTH_END, SETTLEMENT_NOT_FINALIZED
    }

    /** @param recalculatedAt 다시 마감한 뒤 스냅샷 재계산을 마친 때 */
    public record Month(YearMonth ym, Status status, int revisionCnt, LocalDateTime closedAt, LocalDateTime recalculatedAt) {
        /** 다시 마감했는데 그 뒤 스냅샷을 아직 다시 계산하지 않음 (IC-271 A) */
        public boolean recalculationPending() {
            return status == Status.CLOSED && revisionCnt > 0 && (recalculatedAt == null || recalculatedAt.isBefore(closedAt));
        }
    }

    private ClosingRules() {}

    /** 이 달 업무 일자로 원장을 넣어도 되는가. 행이 없는 달은 안 된다 (IC-250 A). @param allowedInPreClosing 원장 사유 코드의 ATTR2가 Y */
    public static boolean acceptsLedger(Status status, boolean allowedInPreClosing) {
        return status == Status.OPEN || status == Status.REVISION_ALLOWED || (status == Status.PRE_CLOSED && allowedInPreClosing);
    }

    public static Set<Problem> preClose(Collection<Month> all, YearMonth ym, LocalDate today) {
        return close(all, ym, today, EnumSet.of(Status.OPEN));
    }

    public static Set<Problem> cancelPreClose(Collection<Month> all, YearMonth ym) {
        Month m = find(all, ym);
        return m == null ? EnumSet.of(Problem.MONTH_NOT_FOUND) : only(m, EnumSet.of(Status.PRE_CLOSED));
    }

    /** 처음 마감과 다시 마감 */
    public static Set<Problem> close(Collection<Month> all, YearMonth ym, LocalDate today) {
        return close(all, ym, today, EnumSet.of(Status.OPEN, Status.PRE_CLOSED, Status.REVISION_ALLOWED));
    }

    /** 말일 다음 날부터, 앞 달부터 (IC-257 A). 표에서 가장 이른 달은 앞 달을 보지 않는다 (IC-272 A) */
    private static Set<Problem> close(Collection<Month> all, YearMonth ym, LocalDate today, Set<Status> from) {
        Month m = find(all, ym);
        if (m == null) return EnumSet.of(Problem.MONTH_NOT_FOUND);
        Set<Problem> out = only(m, from);
        if (!today.isAfter(ym.atEndOfMonth())) out.add(Problem.MONTH_NOT_ENDED);
        Month before = find(all, ym.minusMonths(1));
        if (!first(all, ym) && (before == null || !before.status().closed())) out.add(Problem.PREVIOUS_MONTH_NOT_CLOSED);
        return out;
    }

    /** 마감 수정: 가장 최근에 마감한 달만. 앞 달은 뒤 달을 먼저 연 뒤에 연다 (IC-257 A, IC-268 A, IC-273 A) */
    public static Set<Problem> allowRevision(Collection<Month> all, YearMonth ym, Long requester, Long approver) {
        Month m = find(all, ym);
        if (m == null) return EnumSet.of(Problem.MONTH_NOT_FOUND);
        Set<Problem> out = only(m, EnumSet.of(Status.CLOSED));
        for (Month x : all) {
            if (!x.ym().isAfter(ym)) continue;
            if (x.status().closed()) out.add(Problem.LATER_MONTH_CLOSED);
            if (x.status() == Status.PRE_CLOSED) out.add(Problem.LATER_MONTH_PRE_CLOSED);
        }
        if (requester == null || approver == null) out.add(Problem.APPROVER_REQUIRED);
        else if (Objects.equals(requester, approver)) out.add(Problem.APPROVER_IS_REQUESTER);
        return out;
    }

    /** 결산 확정: 되돌리지 않는다 (IC-265 A). @param settlementFinalized 같은 달 정산 마감이 결산 확정인가. 정산 마감 표(4차)가 없는 동안은 false라 확정할 수 없다 (IC-528 A) */
    public static Set<Problem> finalizeMonth(Collection<Month> all, YearMonth ym, boolean settlementFinalized) {
        Month m = find(all, ym);
        if (m == null) return EnumSet.of(Problem.MONTH_NOT_FOUND);
        Set<Problem> out = only(m, EnumSet.of(Status.CLOSED));
        Month before = find(all, ym.minusMonths(1));
        if (!first(all, ym) && (before == null || before.status() != Status.FINALIZED)) out.add(Problem.PREVIOUS_MONTH_NOT_FINALIZED);
        if (m.recalculationPending()) out.add(Problem.RECALCULATION_PENDING);
        if (!settlementFinalized) out.add(Problem.SETTLEMENT_NOT_FINALIZED);
        return out;
    }

    private static Set<Problem> only(Month m, Set<Status> from) {
        return from.contains(m.status()) ? EnumSet.noneOf(Problem.class) : EnumSet.of(Problem.STATUS_NOT_ALLOWED);
    }

    private static Month find(Collection<Month> all, YearMonth ym) {
        return all.stream().filter(x -> x.ym().equals(ym)).findFirst().orElse(null);
    }

    private static boolean first(Collection<Month> all, YearMonth ym) { return all.stream().noneMatch(x -> x.ym().isBefore(ym)); }
}
