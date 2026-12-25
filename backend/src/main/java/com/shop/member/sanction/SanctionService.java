package com.shop.member.sanction;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.code.CodeCache;
import com.shop.common.history.StatusHistRow;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.Audited;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.sanction.SanctionRules.Problem;
import com.shop.member.sanction.SanctionRules.Type;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 회원 제재: 걸기, 승인, 반려, 풀기, 이어지는 제재, 기간이 지난 제재 끝내기와 회원 상태 맞추기 (회원 C-314 A, C-315 A, 확정설계_회원.md 2장).
 * <ul>
 *   <li>전체 정지와 무기한 제한은 다른 관리자가 승인해야 적용되고, 바꾸는 것도 승인이 필요하다 (C-315 A, AD-58 고친 A). 나머지는 바로 처리한다.</li>
 *   <li>기간이 있는 제한도 같은 기능을 최근 90일에 막은 시간과 더해 30일을 넘으면 거는 것에 승인이 필요하다. 푸는 것은 바로 된다 (C-316 A).</li>
 *   <li>기간이나 유형을 바꾸면 새 행을 만들고, 새 행이 적용되는 순간 이전 행을 끝낸다. 이전 행의 해제 일시 = 새 행의 시작 일시라 빈틈도 겹침도 없다.</li>
 *   <li>전체 정지는 회원 상태와 같은 트랜잭션에서 바꾼다. 진행 중인 주문은 그대로 둔다.</li>
 *   <li>잠금은 회원 행 → 그 회원의 제재(번호 순). AI와 자동 규칙은 이 서비스를 부르지 않는다. 자동 결제 제한은 아직 만들지 않았다.</li>
 * </ul>
 */
@Service
public class SanctionService {

    /** @param startAt 비우면 지금. 지난 시각은 지금으로 본다 @param endAt 비우면 무기한 @param previousId 바꾸거나 늘리는 이전 제재 */
    public record Request(String type, String reasonCd, LocalDateTime startAt, LocalDateTime endAt, String customerNotice, String memo,
                          String evidenceType, Long evidenceId, Long previousId) {}
    public record Result(long sanctionId, String statusCd, long rowVersion) {}
    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}

    private static final String STATUS = "SANCTION_STATUS_CD";
    private static final Set<String> EVIDENCE = Set.of("ORDER", "PAYMENT", "CLAIM", "REVIEW", "INQUIRY");
    /** 다른 제재로 바꾸는 것(REPLACED)은 새 제재를 적용할 때 서비스가 적는다 */
    private static final Set<String> RELEASE_REASONS = Set.of("MISJUDGMENT", "APPEAL_ACCEPTED", "RESOLVED_BY_MEMBER");

    private final SanctionMapper mapper;
    private final StatusHistory history;
    private final CodeCache codes;
    private final Clock clock;

    private final com.shop.member.eligibility.EligibilityService eligibility;

    public SanctionService(SanctionMapper mapper, StatusHistory history, CodeCache codes, Clock clock, com.shop.member.eligibility.EligibilityService eligibility) {
        this.eligibility = eligibility;
        this.mapper = mapper;
        this.history = history;
        this.codes = codes;
        this.clock = clock;
    }

    @Transactional
    public Result request(String memberNo, Request in, long adminId) {
        Long memberId = mapper.findMemberIdByNo(memberNo);
        if (memberId == null) throw notFound();
        String status = mapper.lockMemberStatus(memberId);
        List<SanctionRow> all = mapper.lockByMember(memberId);
        LocalDateTime now = now();   // 잠근 뒤에 읽는다. 기다리는 사이에 승인된 제재를 "아직 시작 전"으로 보지 않게 (23번이 찾음)
        if (status.equals("WITHDRAWN") || status.equals("MERGED")) throw conflict("탈퇴했거나 합쳐진 회원입니다.");
        Type type = type(in.type());
        if (codes.values("SANCTION_REASON").get(in.reasonCd()) == null) throw invalid("제재 사유를 골라 주세요.");
        if ("OTHER".equals(in.reasonCd()) && blank(in.memo())) throw invalid("그 밖의 사유는 메모에 까닭을 적어 주세요.");
        if (blank(in.customerNotice()) || in.customerNotice().strip().length() > 334) throw invalid("회원에게 보일 사유를 적어 주세요(334자까지).");
        if (in.memo() != null && in.memo().strip().length() > 334) throw invalid("메모는 334자까지입니다.");
        if ((in.evidenceType() == null) != (in.evidenceId() == null) || (in.evidenceType() != null && !EVIDENCE.contains(in.evidenceType()))) throw invalid("근거로 본 주문이나 결제를 확인해 주세요.");
        LocalDateTime start = in.startAt() == null || in.startAt().isBefore(now) ? now : in.startAt();
        if (in.endAt() != null && !in.endAt().isAfter(start)) throw invalid("끝나는 때는 시작보다 뒤여야 합니다.");
        if (in.evidenceType() != null) requireEvidence(in.evidenceType(), in.evidenceId(), memberId);
        SanctionRow previous = null;
        Long linkTo = null;
        if (in.previousId() != null) {
            previous = all.stream().filter(x -> x.sanctionId.equals(in.previousId())).findFirst().orElseThrow(() -> invalid("이 회원의 제재가 아닙니다."));
            if (!previous.rule().effectiveAt(now)) throw conflict("지금 유효한 제재만 바꾸거나 늘릴 수 있습니다.");
            if (start.isAfter(now)) throw invalid("이어지는 제재는 바로 시작합니다. 시작을 비워 주세요.");   // 그때까지 이전 행을 살려 둘 상태가 없다
            if (previous.releaseRequestedAt != null) throw conflict("이 제재를 풀어 달라는 요청이 승인을 기다립니다. 먼저 승인하거나 거절해 주세요.");
            linkTo = linkTo(all, in.previousId());
        }

        SanctionRow s = new SanctionRow();
        s.memberId = memberId;
        s.restrictionTypeCd = type.name();
        s.sanctionSourceCd = "ADMIN";
        s.sanctionReasonCd = in.reasonCd();
        s.statusChangedAt = now;
        s.sanctionStartAt = start;
        s.sanctionEndAt = in.endAt();
        s.customerNoticeCn = in.customerNotice().strip();
        s.sanctionMemoDesc = blank(in.memo()) ? null : in.memo().strip();
        s.evidenceTargetTypeCd = in.evidenceType();
        s.evidenceTargetId = in.evidenceId();
        s.previousSanctionId = linkTo;
        s.requestedByAdminUserId = adminId;
        // 중대한 제재를 잇는 것은 새 제재가 가벼워도 승인을 받는다. 정지를 하루짜리 제한으로 바꿔 혼자 푸는 것을 막는다 (AD-58 고친 A, 2-16)
        boolean wait = SanctionRules.needsApproval(type, in.endAt()) || (previous != null && severe(previous)) || exceedsSum(s, previous, all);
        s.sanctionStatusCd = wait ? "PENDING" : "ACTIVE";
        if (!wait) replace(s, all, now, now);   // 이전 행을 먼저 끝낸다
        mapper.insert(s);
        if (!wait) syncMember(memberId, status, all, s, now);
        return result(s);
    }

    @Transactional
    public Result approve(long id, long rowVersion, long adminId) {
        Locked k = locked(id, rowVersion);
        SanctionRow s = k.row();
        if (!s.sanctionStatusCd.equals("PENDING")) throw conflict("승인을 기다리는 제재가 아닙니다.");
        Set<Problem> why = SanctionRules.problemsBeforeActivation(Type.valueOf(s.restrictionTypeCd), s.sanctionEndAt, s.requestedByAdminUserId, adminId, s.customerNoticeCn);
        if (why.contains(Problem.APPROVER_IS_REQUESTER)) throw new BusinessException(ErrorCode.SANCTION_SELF_APPROVAL, "요청한 사람은 승인할 수 없습니다. 다른 관리자가 승인해 주세요.");
        if (!why.isEmpty()) throw conflict("회원에게 보일 사유가 없어 적용할 수 없습니다.");
        if (k.memberStatus().equals("WITHDRAWN") || k.memberStatus().equals("MERGED")) throw conflict("탈퇴했거나 합쳐진 회원입니다.");
        if (s.sanctionEndAt != null && !s.sanctionEndAt.isAfter(k.now())) throw conflict("승인하기 전에 제재 기간이 끝났습니다. 반려하고 다시 요청해 주세요.");
        LocalDateTime askedAt = s.statusChangedAt;   // 승인 대기 행의 상태 변경 일시 = 요청한 때
        s.sanctionStartAt = SanctionRules.startWhenApplied(s.sanctionStartAt, s.sanctionEndAt, k.now());   // 지난 기간을 소급하지 않는다
        s.sanctionStatusCd = "ACTIVE";
        s.statusChangedAt = k.now();
        s.approvedByAdminUserId = adminId;
        s.approvedAt = k.now();
        replace(s, k.all(), k.now(), askedAt);
        write(s);
        syncMember(s.memberId, k.memberStatus(), k.all(), null, k.now());
        return result(s);
    }

    /** 반려 사유를 담을 칸이 없어 작업 로그에만 남긴다 */
    @Transactional
    public Result reject(long id, long rowVersion) {
        Locked k = locked(id, rowVersion);
        SanctionRow s = k.row();
        if (!s.sanctionStatusCd.equals("PENDING")) throw conflict("승인을 기다리는 제재가 아닙니다.");
        s.sanctionStatusCd = "REJECTED";
        s.statusChangedAt = k.now();
        write(s);
        return result(s);
    }

    /** 끝나기 전에 푼다. 겹친 다른 제재가 있으면 그 제한은 남는다 */
    @Transactional
    public Result release(long id, String reasonCd, String reasonDesc, long rowVersion) {
        requireReleaseReason(reasonCd, reasonDesc);
        Locked k = locked(id, rowVersion);
        SanctionRow s = k.row();
        requireReleasable(s, k.now());
        if (severe(s)) throw conflict("전체 정지와 무기한 제한은 다른 관리자의 승인을 받아야 풀 수 있습니다. 해제를 요청해 주세요.");
        released(s, k.now(), reasonCd, reasonDesc.strip(), k.now());
        write(s);
        syncMember(s.memberId, k.memberStatus(), k.all(), null, k.now());
        return result(s);
    }

    /** 중대한 제재를 풀어 달라고 요청한다. 승인할 때까지 제재는 그대로다 (AD-58 고친 A, C-325 A) */
    @Transactional
    public Result requestRelease(long id, String reasonCd, String reasonDesc, long rowVersion, long adminId) {
        requireReleaseReason(reasonCd, reasonDesc);
        Locked k = locked(id, rowVersion);
        SanctionRow s = k.row();
        requireReleasable(s, k.now());
        if (!severe(s)) throw conflict("이 제재는 승인 없이 바로 풀 수 있습니다.");
        if (s.releaseRequestedAt != null) throw conflict("이미 해제 요청이 승인을 기다립니다.");
        linkTo(k.all(), id);   // 이 제재를 바꾸는 요청이 기다리면 거절한다
        s.releaseRequestedByAdminUserId = adminId;
        s.releaseRequestedAt = k.now();
        write(s);
        history.record("MBR_SANCTION", id, STATUS, "ACTIVE", "ACTIVE", "RELEASE_REQUESTED", reasonCd + ": " + reasonDesc.strip(), k.now());
        return result(s);
    }

    @Transactional
    public Result approveRelease(long id, long rowVersion, long adminId) {
        Locked k = locked(id, rowVersion);
        SanctionRow s = k.row();
        requireReleaseWaiting(s);
        if (s.releaseRequestedByAdminUserId == adminId) throw new BusinessException(ErrorCode.SANCTION_SELF_APPROVAL, "해제를 요청한 사람은 승인할 수 없습니다. 다른 관리자가 승인해 주세요.");
        requireReleasable(s, k.now());
        StatusHistRow asked = mapper.findLastReleaseRequest(id);
        String[] why = asked.statusChangeReasonCn == null ? null : asked.statusChangeReasonCn.split(": ", 2);
        if (why == null) throw conflict("해제를 요청한 까닭이 지워졌습니다. 거절하고 다시 요청해 주세요.");   // 탈퇴를 확정하며 비운 경우
        s.releaseApprovedByAdminUserId = adminId;
        released(s, k.now(), why[0], why[1], k.now());
        write(s);
        history.record("MBR_SANCTION", id, STATUS, "ACTIVE", "RELEASED", "RELEASE_APPROVED", null, k.now(), "STATUS_HIST:" + asked.statusHistId);
        syncMember(s.memberId, k.memberStatus(), k.all(), null, k.now());
        return result(s);
    }

    /** 거절하면 기다리는 요청 칸을 비운다. 누가 왜 요청했고 왜 거절했는지는 상태 이력에 남는다 */
    @Transactional
    public Result rejectRelease(long id, String reason, long rowVersion) {
        if (blank(reason) || reason.strip().length() > 167) throw invalid("거절하는 까닭을 적어 주세요(167자까지).");
        Locked k = locked(id, rowVersion);
        SanctionRow s = k.row();
        requireReleaseWaiting(s);
        history.record("MBR_SANCTION", id, STATUS, "ACTIVE", "ACTIVE", "RELEASE_REJECTED", reason.strip(), k.now(), "STATUS_HIST:" + mapper.findLastReleaseRequest(id).statusHistId);
        clearReleaseRequest(s);
        write(s);
        return result(s);
    }

    /**
     * 배치가 부른다(자주 돌아야 한다. 전체 정지가 끝난 회원은 이것이 돌아야 다시 로그인할 수 있다).
     * 기간이 지난 제재를 "종료"로 바꾸고 회원 상태를 유효한 전체 정지에 맞춘다. 앞날에 시작하는 전체 정지와, 정지된 채 탈퇴를 철회한 회원도 여기서 정지된다.
     */
    @Transactional
    public int sync(long memberId) {
        String status = mapper.lockMemberStatus(memberId);
        List<SanctionRow> all = mapper.lockByMember(memberId);
        LocalDateTime now = now();   // 잠근 뒤에 읽는다. 기다리는 사이에 승인된 제재를 "아직 시작 전"으로 보지 않게 (23번이 찾음)
        int n = 0;
        for (SanctionRow s : all) {
            if (!s.sanctionStatusCd.equals("ACTIVE") || s.sanctionEndAt == null || s.sanctionEndAt.isAfter(now)) continue;
            clearReleaseRequest(s);   // 기다리던 해제 요청은 필요 없어졌다. 요청한 기록은 상태 이력에 있다
            s.sanctionStatusCd = "ENDED";
            s.statusChangedAt = now;
            write(s);
            n++;
        }
        syncMember(memberId, status, all, null, now);
        return n;
    }

    /** 탈퇴를 철회한 회원에게 유효한 전체 정지가 있으면 바로 정지로 둔다 (C-130 A). 철회 트랜잭션 안에서 부른다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void afterWithdrawalRevoked(long memberId) { sync(memberId); }

    /** 탈퇴를 확정할 때 자유롭게 적은 칸(메모, 회원에게 보인 사유, 푼 까닭)을 비운다. 행은 남긴다 (C-245 A, 2-11). 확정 트랜잭션 안에서 부른다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void forget(long memberId) {
        mapper.clearTexts(memberId, new Audited() {});
        mapper.clearHistoryTexts(memberId, new Audited() {});
    }

    /** 배치가 처리할 회원 번호 */
    @Transactional(readOnly = true)
    public List<Long> membersToSync(long afterId, int size) { return mapper.findMembersToSync(now(), afterId, size); }

    @Transactional(readOnly = true)
    public Page list(String status, String type, boolean releaseRequested, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.min(100, Math.max(1, size));
        return new Page(p, n, mapper.count(status, type, releaseRequested), mapper.list(status, type, releaseRequested, n, (long) (p - 1) * n));
    }

    @Transactional(readOnly = true)
    public List<SanctionRow> ofMember(String memberNo) {
        Long id = mapper.findMemberIdByNo(memberNo);
        if (id == null) throw notFound();
        return mapper.findByMember(id);
    }

    // ---------------------------------------------------------------- 도우미

    private record Locked(String memberStatus, List<SanctionRow> all, SanctionRow row, LocalDateTime now) {}

    private Locked locked(long id, long rowVersion) {
        Long memberId = mapper.findMemberIdOf(id);
        if (memberId == null) throw notFound();
        String status = mapper.lockMemberStatus(memberId);
        List<SanctionRow> all = mapper.lockByMember(memberId);
        SanctionRow s = all.stream().filter(x -> x.sanctionId == id).findFirst().orElseThrow(SanctionService::notFound);
        if (s.rowVer != rowVersion) throw new RowVersionConflictException("MBR_SANCTION", id);
        return new Locked(status, all, s, now());
    }

    /** 새 제재가 적용될 때 이전 제재를 새 제재의 시작 시각에 끝낸다. 그때 이미 유효하지 않으면 그대로 둔다 */
    private void replace(SanctionRow next, List<SanctionRow> all, LocalDateTime now, LocalDateTime askedAt) {
        if (next.previousSanctionId == null) return;
        SanctionRow p = byId(all, next.previousSanctionId);
        while (p.sanctionStatusCd.equals("REJECTED") && p.previousSanctionId != null) p = byId(all, p.previousSanctionId);   // 반려된 요청은 건너뛴다
        LocalDateTime at = SanctionRules.releaseForReplacement(p.rule(), next.sanctionStartAt);
        if (at == null) return;
        if (severe(p)) {   // 중대한 제재를 바꾸며 끝내는 승인은 새 제재의 승인이다. 그 요청자와 승인자를 옮겨 적는다 (C-325 A)
            p.releaseRequestedByAdminUserId = next.requestedByAdminUserId;
            p.releaseRequestedAt = askedAt;
            p.releaseApprovedByAdminUserId = next.approvedByAdminUserId;
        }
        released(p, at, "REPLACED", null, now);
        write(p);
    }

    /**
     * 새 요청이 가리킬 행. 이전 제재 하나를 가리키는 행은 하나뿐이라(UK) 반려된 요청이 있으면 그 요청을 가리켜 이어 간다.
     * 반려되지 않은 요청이 이미 있으면 거절한다.
     */
    private static Long linkTo(List<SanctionRow> all, Long id) {
        while (true) {
            Long at = id;
            SanctionRow next = all.stream().filter(x -> at.equals(x.previousSanctionId)).findFirst().orElse(null);
            if (next == null) return at;
            if (!next.sanctionStatusCd.equals("REJECTED")) throw conflict("이 제재를 바꾸는 요청이 이미 있습니다.");
            id = next.sanctionId;
        }
    }

    /** 회원 행을 잠근 뒤 센다. 누가 걸었는지는 보지 않는다. 바꾸는 이전 제재는 새 제재가 시작하는 때까지만 막은 것으로 센다 (C-316 A) */
    private static boolean exceedsSum(SanctionRow next, SanctionRow previous, List<SanctionRow> all) {
        List<SanctionRules.Span> others = all.stream().filter(x -> x.countsTowardSum() && x.restrictionTypeCd.equals(next.restrictionTypeCd))
                .map(x -> x == previous ? new SanctionRules.Span(x.sanctionStartAt, next.sanctionStartAt) : x.span()).toList();
        return SanctionRules.exceedsSum(others, next.span());
    }

    private static SanctionRow byId(List<SanctionRow> all, Long id) {
        return all.stream().filter(x -> x.sanctionId.equals(id)).findFirst().orElseThrow(SanctionService::notFound);
    }

    private static void requireReleaseReason(String cd, String desc) {
        if (!RELEASE_REASONS.contains(Objects.toString(cd))) throw invalid("푸는 까닭을 골라 주세요.");
        if (blank(desc) || desc.strip().length() > 167) throw invalid("푸는 까닭을 적어 주세요(167자까지).");
    }

    private static void requireReleasable(SanctionRow s, LocalDateTime now) {
        if (!s.sanctionStatusCd.equals("ACTIVE") || (s.sanctionEndAt != null && !s.sanctionEndAt.isAfter(now))) throw conflict("적용 중인 제재만 풀 수 있습니다.");
    }

    private static void requireReleaseWaiting(SanctionRow s) {
        if (!s.sanctionStatusCd.equals("ACTIVE") || s.releaseRequestedAt == null) throw conflict("승인을 기다리는 해제 요청이 없습니다.");
    }

    private static void clearReleaseRequest(SanctionRow s) {
        s.releaseRequestedByAdminUserId = null;
        s.releaseRequestedAt = null;
    }

    /** 중대한 제재 = 전체 정지와 무기한 제한. 걸 때, 바꿀 때, 풀 때 모두 다른 관리자의 승인이 필요하다 */
    private static boolean severe(SanctionRow s) { return SanctionRules.needsApproval(Type.valueOf(s.restrictionTypeCd), s.sanctionEndAt); }

    /** 근거는 그 회원의 것이어야 한다. 상품평과 문의는 아직 표가 없다 (3차) */
    private void requireEvidence(String type, long id, long memberId) {
        int n = switch (type) {
            case "ORDER" -> mapper.countOrder(id, memberId);
            case "PAYMENT" -> mapper.countPayment(id, memberId);
            case "CLAIM" -> mapper.countClaim(id, memberId);
            default -> throw invalid("상품평과 문의는 아직 근거로 고를 수 없습니다.");
        };
        if (n == 0) throw invalid("이 회원의 주문, 결제, 반품이 아닙니다.");
    }

    private static void released(SanctionRow s, LocalDateTime at, String reasonCd, String reasonDesc, LocalDateTime now) {
        Actor a = ActorContext.current();
        s.sanctionStatusCd = "RELEASED";
        s.statusChangedAt = now;
        s.releasedAt = at;
        s.releasedByTypeCd = a.type().name();
        s.releasedBy = a.id();
        s.releaseReasonCd = reasonCd;
        s.releaseReasonDesc = reasonDesc;
    }

    /**
     * 전체 정지에 맞춰 회원 상태를 고친다. 정상 ↔ 정지만 바꾼다. 휴면이나 탈퇴 유예 중인 회원은 이미 이용할 수 없어 상태를 두고, 정상으로 돌아오면 배치가 맞춘다.
     *
     * @param added 방금 넣어 all에 없는 행
     */
    private void syncMember(long memberId, String status, List<SanctionRow> all, SanctionRow added, LocalDateTime now) {
        boolean suspended = java.util.stream.Stream.concat(all.stream(), java.util.stream.Stream.ofNullable(added))
                .anyMatch(s -> s.restrictionTypeCd.equals("ACCOUNT_SUSPENSION") && s.rule().effectiveAt(now));
        String to = suspended && status.equals("ACTIVE") ? "SUSPENDED" : !suspended && status.equals("SUSPENDED") ? "ACTIVE" : null;
        if (to == null) { eligibility.refreshRestrictions(memberId, now); return; }
        if (mapper.changeMemberStatus(memberId, status, to, now, new Audited() {}) != 1) throw new RowVersionConflictException("MBR_MEMBER", memberId);
        history.record("MBR_MEMBER", memberId, "MEMBER_STATUS_CD", status, to, suspended ? "전체 정지 적용" : "전체 정지 끝남", now);
        eligibility.refreshRestrictions(memberId, now);
    }

    private void write(SanctionRow s) {
        RowVersions.requireUpdated(mapper.update(s), "MBR_SANCTION", s.sanctionId);
        s.rowVer++;
    }

    private static Type type(String v) {
        try {
            return Type.valueOf(Objects.toString(v));
        } catch (IllegalArgumentException e) {
            throw invalid("제한할 기능을 골라 주세요.");
        }
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static boolean blank(String v) { return v == null || v.isBlank(); }
    private static Result result(SanctionRow s) { return new Result(s.sanctionId, s.sanctionStatusCd, s.rowVer); }
    private static BusinessException notFound() { return new BusinessException(ErrorCode.SANCTION_NOT_FOUND, "회원이나 제재를 찾을 수 없습니다."); }
    private static BusinessException invalid(String why) { return new BusinessException(ErrorCode.SANCTION_INPUT_INVALID, why); }
    private static BusinessException conflict(String why) { return new BusinessException(ErrorCode.SANCTION_STATE_CONFLICT, why); }
}
