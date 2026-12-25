package com.shop.member.sanction;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 회원 제재가 지금 유효한지, 승인이 필요한지, 언제부터 시작하는지 (회원 C-314 A·C-315 A, 확정설계_회원.md 2-11, 2-15, 2-16).
 * 부르는 쪽은 회원 행을 잠근 뒤 제재 행을 다시 읽어 넘긴다. 모든 시각은 한 번 읽은 now를 같이 쓴다.
 */
public final class SanctionRules {

    public enum Type { ORDER, COUPON_POINT, REVIEW, PAYMENT, INQUIRY, ACCOUNT_SUSPENSION }

    /** 적용할 수 없는 까닭 */
    public enum Problem { APPROVER_REQUIRED, APPROVER_IS_REQUESTER, CUSTOMER_NOTICE_REQUIRED }

    public enum State { PENDING, ACTIVE, REJECTED, RELEASED, ENDED }

    /** @param end null이면 무기한. 시작은 포함하고 끝은 포함하지 않는다 */
    public record Sanction(Type type, State state, LocalDateTime start, LocalDateTime end) {
        public Sanction {
            if (end != null && !end.isAfter(start)) throw new IllegalArgumentException("종료는 시작보다 뒤여야 한다");
        }

        /** 종료 배치가 늦어도 기간이 지나면 풀린 것이다. 상태 값만 보고 막지 않는다 */
        public boolean effectiveAt(LocalDateTime now) {
            return state == State.ACTIVE && !now.isBefore(start) && (end == null || now.isBefore(end));
        }
    }

    /**
     * 같은 회원·같은 기능의 제한을 세는 기간과, 승인 없이 걸 수 있는 합계 (C-316 A). 값은 승인됐고 정책값의 이름만 NS-121 답을 기다린다.
     * 이름이 정해지면 {@code MEMBER_POLICY}에서 읽게 바꾼다.
     */
    public static final int SUM_PERIOD_DAYS = 90, SUM_LIMIT_DAYS = 30;

    /** 막은 기간 하나. 시작은 포함하고 끝은 포함하지 않는다. @param end null이면 무기한 */
    public record Span(LocalDateTime start, LocalDateTime end) {}

    private SanctionRules() {}

    /** 지금 막힌 기능. 자격 테이블의 Y/N 캐시와 회원 상태(전체 정지)는 이 결과로 다시 계산한다. 겹친 제재 하나를 풀어도 남은 것이 있으면 그대로 막힌다 */
    public static Set<Type> restricted(Collection<Sanction> all, LocalDateTime now) {
        Set<Type> out = EnumSet.noneOf(Type.class);
        for (Sanction s : all) if (s.effectiveAt(now)) out.add(s.type());
        return out;
    }

    /** 전체 정지와 무기한 제한은 다른 관리자의 승인이 필요하다. 긴 제한과 되풀이는 {@link #exceedsSum}이 따로 본다 */
    public static boolean needsApproval(Type type, LocalDateTime end) {
        return type == Type.ACCOUNT_SUSPENSION || end == null;
    }

    /**
     * 이번 제한을 더하면 승인 없이 걸 수 있는 합계를 넘는가 (C-316 A). 행의 수가 아니라 막은 시간을 센다. 겹친 시간은 한 번만 센다.
     * 세는 창은 이번 제한이 시작하기 {@value #SUM_PERIOD_DAYS}일 전부터다. 이미 걸려 앞으로 막을 시간도 더해, 나누어 예약하는 것도 잡는다.
     * 딱 {@value #SUM_LIMIT_DAYS}일은 넘지 않은 것이다.
     *
     * @param others 같은 회원·같은 기능에 적용한 다른 제한이 실제로 막은(막을) 기간. 일찍 푼 것은 푼 때까지. 자동 제한은 빼고 준다
     */
    public static boolean exceedsSum(Collection<Span> others, Span next) {
        LocalDateTime from = next.start().minusDays(SUM_PERIOD_DAYS);
        List<Span> all = new ArrayList<>(others);
        all.add(next);
        all.sort(Comparator.comparing(Span::start));
        Duration sum = Duration.ZERO;
        LocalDateTime at = from;   // 여기까지는 이미 셌다
        for (Span s : all) {
            if (s.end() == null) return true;
            LocalDateTime start = s.start().isAfter(at) ? s.start() : at;
            if (!s.end().isAfter(start)) continue;
            sum = sum.plus(Duration.between(start, s.end()));
            at = s.end();
        }
        return sum.compareTo(Duration.ofDays(SUM_LIMIT_DAYS)) > 0;
    }

    /**
     * 제재를 적용 상태로 바꾸기 전의 검사. 승인자는 DB도 막고(CK_MBR_SANCTION_APPROVER_REQUIRED), 사유는 앱만 막는다
     * (사유는 탈퇴할 때 비우므로 DB에 넣으면 적용 중인 제재가 있는 회원의 탈퇴가 막힌다).
     *
     * @param requester 요청 관리자. 자동 제재면 null
     * @param approver  승인 관리자. 승인 없이 바로 적용하면 null
     */
    public static Set<Problem> problemsBeforeActivation(Type type, LocalDateTime end, Long requester, Long approver, String customerNotice) {
        Set<Problem> out = EnumSet.noneOf(Problem.class);
        if (needsApproval(type, end) && approver == null) out.add(Problem.APPROVER_REQUIRED);
        if (approver != null && approver.equals(requester)) out.add(Problem.APPROVER_IS_REQUESTER);
        if (customerNotice == null || customerNotice.isBlank()) out.add(Problem.CUSTOMER_NOTICE_REQUIRED);
        return out;
    }

    /**
     * 승인하거나 바로 적용할 때의 시작 일시. 승인이 늦어도 지난 기간을 소급해 막지 않는다.
     *
     * @throws IllegalStateException 적용하기 전에 기간이 이미 끝났다. 요청을 다시 만들어야 한다
     */
    public static LocalDateTime startWhenApplied(LocalDateTime requestedStart, LocalDateTime end, LocalDateTime now) {
        LocalDateTime start = requestedStart.isBefore(now) ? now : requestedStart;
        if (end != null && !end.isAfter(start)) throw new IllegalStateException("적용하기 전에 제재 기간이 끝났다");
        return start;
    }

    /**
     * 이전 제재를 새 제재로 바꿀 때 이전 행에 적을 해제 일시 = 새 행의 시작 일시. 빈틈도 겹침도 없다.
     *
     * @return 이전 제재가 이미 끝났거나 유효하지 않으면 null. 이때는 이전 행을 고치지 않는다
     */
    public static LocalDateTime releaseForReplacement(Sanction previous, LocalDateTime newStart) {
        return previous.effectiveAt(newStart) ? newStart : null;
    }
}
