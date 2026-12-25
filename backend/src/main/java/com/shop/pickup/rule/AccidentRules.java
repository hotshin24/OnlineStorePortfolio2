package com.shop.pickup.rule;

import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * 배송 사고의 기한·배상 한도·결정·종결 규칙. 출고와 회수가 같다 (배송 DC-237 A~DC-243 A, 확정설계_배송.md 2-9·2-14).
 * DB CHECK와 같은 조건을 먼저 확인해 관리자에게 까닭을 알려 주고, CHECK가 볼 수 없는 것(다른 사고와의 합계)도 본다.
 */
public final class AccidentRules {

    public enum Type { TOTAL_LOSS, PARTIAL_LOSS, DAMAGE, DELAY, MISDELIVERY }

    public enum State {
        RECEIVED, NOTIFIED, ACCEPTED, CLAIMED, DECIDED, CLOSED;

        /** 종결은 {@link #closeReasons}로 따로 본다. 배상 결정 → 배상 청구는 이의 제기다 (DC-243 A). 종결한 사고는 다시 열지 않는다 */
        public boolean canMoveTo(State next) {
            return switch (this) {
                case RECEIVED -> next == NOTIFIED;
                case NOTIFIED -> next == ACCEPTED;
                case ACCEPTED -> next == CLAIMED;
                case CLAIMED -> next == DECIDED;
                case DECIDED -> next == CLAIMED;
                case CLOSED -> false;
            };
        }
    }

    public enum Decision { FULL, PARTIAL, REJECTED }

    public enum CloseReason { SETTLED, REJECTION_ACCEPTED, CLAIM_WITHDRAWN, NO_LOSS, LIABILITY_EXPIRED, DUPLICATE }

    /** 정책값. 세 값 모두 계약으로 확인하지 않은 가정이다 (2-9 "기한은 정책값으로") */
    public record Periods(int noticeDays, int compensationDueDays, int liabilityMonths) {
        public Periods {
            if (noticeDays < 1 || compensationDueDays < 1 || liabilityMonths < 1) throw new IllegalArgumentException("기간은 1 이상이다");
        }
    }

    /** @param noticeDeadline 일부 멸실·훼손만. 나머지는 null */
    public record Deadlines(LocalDate noticeDeadline, LocalDate liabilityExpiry) {}

    /** 같은 박스의 다른 사고. 승인액과 받은 금액은 없으면 0 */
    public record OtherAccident(boolean closed, long approvedAmt, long receivedAmt) {}

    private AccidentRules() {}

    /**
     * 사고를 등록하거나 유형을 바꿀 때 기산일에서 다시 계산한다.
     *
     * @param baseDate 받은 날 또는 도착 예정일. 연착·오배송은 아직 모르면 null이고 기한도 비운다
     */
    public static Deadlines deadlines(Type type, LocalDate baseDate, Periods p) {
        if (baseDate == null) {
            if (type != Type.DELAY && type != Type.MISDELIVERY) throw new IllegalArgumentException("멸실·훼손은 기산일이 있어야 한다");
            return new Deadlines(null, null);
        }
        boolean notice = type == Type.PARTIAL_LOSS || type == Type.DAMAGE;
        return new Deadlines(notice ? baseDate.plusDays(p.noticeDays()) : null, baseDate.plusMonths(p.liabilityMonths()));
    }

    public static LocalDate compensationDue(LocalDate proofSubmitted, Periods p) {
        return proofSubmitted.plusDays(p.compensationDueDays());
    }

    /**
     * 이 사고로 더 청구하거나 승인받을 수 있는 금액. 운송장 행을 잠근 뒤 다시 읽은 값으로 부른다 (DC-241 A).
     * 끝난 사고는 실제로 받은 금액만, 열린 사고는 받을 승인액까지 뺀다.
     */
    public static long remainingLimit(long limitAmt, Collection<OtherAccident> others) {
        long used = others.stream().mapToLong(o -> o.closed() ? o.receivedAmt() : Math.max(o.approvedAmt(), o.receivedAmt())).sum();
        return Math.max(0, limitAmt - used);
    }

    /** 결정과 승인액이 맞는지. 전액 = 청구액, 일부는 0 초과 청구액 미만, 거절 = 0 (C12) */
    public static boolean validDecision(Decision decision, long claimAmt, long approvedAmt) {
        return claimAmt >= 1 && switch (decision) {
            case FULL -> approvedAmt == claimAmt;
            case PARTIAL -> approvedAmt > 0 && approvedAmt < claimAmt;
            case REJECTED -> approvedAmt == 0;
        };
    }

    /**
     * 지금 고를 수 있는 종결 사유 (2-9 표, C16, C17, 전이표). 화면에는 이 목록만 보인다.
     *
     * @param decision        결정이 없으면 null
     * @param liabilityExpiry 책임 소멸 일자. 기한 미산정이면 null
     */
    public static Set<CloseReason> closeReasons(State state, Decision decision, long approvedAmt, long receivedAmt, LocalDate liabilityExpiry, LocalDate today) {
        Set<CloseReason> out = EnumSet.noneOf(CloseReason.class);
        if (state == State.CLOSED) return out;
        // 배상 대사 완료와 거절 수용은 배상 결정에서만. 이의를 내 다시 다투는 중(배상 청구)에는 옛 결정으로 끝내지 않는다
        if (state == State.DECIDED && decision != Decision.REJECTED && receivedAmt > 0 && receivedAmt == approvedAmt) out.add(CloseReason.SETTLED);
        if (state == State.DECIDED && decision == Decision.REJECTED) out.add(CloseReason.REJECTION_ACCEPTED);
        out.add(CloseReason.CLAIM_WITHDRAWN);
        if (receivedAmt == 0) {
            out.add(CloseReason.NO_LOSS);
            out.add(CloseReason.DUPLICATE);
        }
        // 문서는 소멸 일자가 있어야 한다고만 적었다. 그 날이 지나야 고를 수 있게 한다 (구현 해석)
        if (liabilityExpiry != null && today.isAfter(liabilityExpiry)) out.add(CloseReason.LIABILITY_EXPIRED);
        return out;
    }
}
