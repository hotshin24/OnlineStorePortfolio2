package com.shop.pickup.rule;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 회수 기한이 지난 반품을 어떻게 할지 (클레임 CL-216 A, 배송 DC-279 A, 확정설계_배송.md 28-2).
 * 저절로 끝내는 것은 고객 책임이 확인되고 고객이 안내를 받은 때뿐이다. 하나라도 분명하지 않으면 사람이 본다.
 */
public final class PickupExpiryRules {

    /** 고객 부재, 고객 거부, 상품 미준비, 고객이 준 주소·연락처 오류. 미방문과 기타는 넣지 않는다 */
    private static final Set<String> CUSTOMER = Set.of("CUSTOMER_ABSENT", "CUSTOMER_REFUSED", "ITEM_NOT_READY", "ADDRESS_ERROR");

    public enum Action {
        /** 할 일 없음 */ NONE,
        /** 고객에게 안내 */ NOTICE,
        /** 관리자 확인 목록으로 */ CHECK,
        /** 신청을 끝냄 */ WITHDRAW
    }

    /**
     * @param moved     가져간 박스가 있음(집화·이동 중·도착·분실). 시각을 모르더라도 상태로 본다
     * @param waiting   택배사에 접수해 결과를 기다리는 회수가 있음
     * @param failures  끝난 접수의 실패 사유. 사유를 모르면 빈 값이나 null
     * @param requested 안내를 요청했음
     * @param finished  안내가 도착했거나 더 보낼 수단이 없음
     * @param reachedAt 안내가 도착한 시각. 도착하지 않았으면 null
     */
    public record Facts(LocalDateTime dueAt, boolean moved, boolean waiting, List<String> failures, boolean requested, boolean finished, LocalDateTime reachedAt) {}

    private PickupExpiryRules() {}

    /** 승인한 날부터 달력으로 days일째 되는 날의 끝. 12월 6일에 승인하고 14일이면 12월 20일까지 */
    public static LocalDateTime dueAt(LocalDate approvedDt, int days) { return approvedDt.plusDays(days).atTime(23, 59, 59); }

    /** 고객에게 알리는 마지막 날. 안내가 늦었으면 보낸 날부터 noticeDays일을 더 준다 */
    public static LocalDate lastDay(LocalDateTime dueAt, LocalDate noticeDt, int noticeDays) {
        LocalDate given = noticeDt.plusDays(noticeDays), due = dueAt.toLocalDate();
        return given.isAfter(due) ? given : due;
    }

    public static Action decide(Facts f, LocalDateTime now, int noticeDays) {
        if (f.moved()) return Action.NONE;
        boolean over = now.isAfter(f.dueAt());
        boolean companySide = f.failures().stream().anyMatch(r -> r == null || !CUSTOMER.contains(r));
        if (!f.requested() && !companySide && !now.toLocalDate().isBefore(f.dueAt().toLocalDate().minusDays(noticeDays)) && !(over && (f.waiting() || f.failures().isEmpty())))
            return Action.NOTICE;
        if (!over) return Action.NONE;
        if (companySide || f.waiting() || f.failures().isEmpty()) return Action.CHECK;
        if (f.finished() && f.reachedAt() == null) return Action.CHECK;
        if (f.reachedAt() == null) return Action.NONE;   // 안내의 결과를 기다린다
        return now.toLocalDate().isAfter(f.reachedAt().toLocalDate().plusDays(noticeDays)) ? Action.WITHDRAW : Action.NONE;
    }
}
