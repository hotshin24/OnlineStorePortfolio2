package com.shop.display.audience;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 누구에게 보일지의 판단 (PM-77 A, C-401 A, 확정표 3장). 목록, 상세, 주소로 바로 들어온 것이 모두 이 함수를 쓴다.
 * 빼는 줄이 이긴다. 넣는 줄이 있으면 그 가운데 하나에 맞아야 하고, 줄이 없으면 모두에게 보인다.
 * 지금 적용되지 않는 줄(적용 시작 전, 종료 뒤)은 없는 것으로 본다.
 */
public final class Audience {

    /** @param newMemberDays NULL이면 정책값 NEW_MEMBER_DAYS */
    public record Target(boolean include, String type, Long gradeId, Long tagId, Integer newMemberDays, LocalDateTime startAt, LocalDateTime endAt) {}

    /** @param tagIds 지금 쓸 수 있는 태그. 맞춤 기획전에 동의하지 않은 회원은 언제나 비어 있다 */
    public record Viewer(Long memberId, Long gradeId, LocalDateTime joinedAt, boolean employee, Set<Long> tagIds) {
        public static final Viewer GUEST = new Viewer(null, null, null, false, Set.of());
    }

    private Audience() {}

    public static boolean visible(List<Target> targets, Viewer v, int newMemberDays, LocalDateTime now) {
        List<Target> live = targets.stream().filter(t -> (t.startAt == null || !now.isBefore(t.startAt)) && (t.endAt == null || now.isBefore(t.endAt))).toList();
        if (live.stream().anyMatch(t -> !t.include && matches(t, v, newMemberDays, now))) return false;
        return live.stream().noneMatch(Target::include) || live.stream().anyMatch(t -> t.include && matches(t, v, newMemberDays, now));
    }

    private static boolean matches(Target t, Viewer v, int newMemberDays, LocalDateTime now) {
        if (v.memberId == null) return "GUEST".equals(t.type);
        return switch (t.type) {
            case "MEMBER" -> true;
            case "MEMBER_GRADE" -> t.gradeId != null && t.gradeId.equals(v.gradeId);
            case "NEW_MEMBER" -> v.joinedAt != null && v.joinedAt.isAfter(now.minusDays(t.newMemberDays == null ? newMemberDays : t.newMemberDays));
            case "EMPLOYEE" -> v.employee;
            case "MEMBER_TAG" -> t.tagId != null && v.tagIds.contains(t.tagId);
            default -> false;
        };
    }
}
