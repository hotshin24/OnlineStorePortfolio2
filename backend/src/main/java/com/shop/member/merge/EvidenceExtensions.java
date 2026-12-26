package com.shop.member.merge;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 병합 서류를 더 두는 일 (C-343 A, C-350 A). 까닭, 담당자, 끝나는 조건, 지울 날짜를 적고 다른 관리자가 승인해야 하루라도 더 둔다.
 * 한 번에 30일, 모두 두 번까지이고 저절로 늘어나지 않는다. 승인을 기다리는 요청만 있으면 원래대로 지운다.
 * 다시 연장하려면 앞의 연장을 끝내고 새로 요청해 승인받는다. 그사이에는 지켜 주지 않는다.
 * <p>잠그는 차례: 병합 이력 → 연장. 법정대리인 동의와 문의 첨부의 서류는 그 기능을 만들 때 잇는다.</p>
 */
@Service
public class EvidenceExtensions {

    static final String TARGET = "MBR_ACCOUNT_MERGE_HIST";
    private static final Set<String> REASONS = Set.of("OBJECTION", "DISPUTE", "LEGAL_PROCEEDING", "OTHER");

    public static class Row extends Audited {
        public Long evidenceRetentionExtensionId;
        public long targetRowId;
        public String extensionReasonCd;
        public String extensionReasonCn;
        public String endConditionCn;
        public LocalDate purgeDueDt;
        public long responsibleAdminUserId;
        public long requestedByAdminUserId;
        public LocalDateTime requestedAt;
        public Long approvedByAdminUserId;
        public LocalDateTime approvedAt;
        public LocalDateTime endedAt;
        public Long endedByAdminUserId;
        public String endReasonCn;
        public Long previousEvidenceRetentionExtensionId;
        public LocalDateTime evidencePurgedAt;
        public long rowVer;

        boolean holds(LocalDate today) { return approvedAt != null && endedAt == null && !purgeDueDt.isBefore(today); }
    }

    @Mapper
    public interface Rows {
        void insert(Row r);
        List<Row> findAll(@Param("mergeId") long mergeId);
        List<Row> lockAll(@Param("mergeId") long mergeId);
        Row find(@Param("id") long id);
        int approve(@Param("id") long id, @Param("adminId") long adminId, @Param("now") LocalDateTime now, @Param("w") Audited w);
        int end(@Param("id") long id, @Param("adminId") Long adminId, @Param("reason") String reason, @Param("now") LocalDateTime now, @Param("w") Audited w);
        int markPurged(@Param("mergeId") long mergeId, @Param("now") LocalDateTime now, @Param("w") Audited w);
        boolean isActiveAdmin(@Param("adminId") long adminId);
    }

    private final Rows rows;
    private final MergeMapper merges;
    private final MemberPolicy policy;
    private final Clock clock;
    private final TransactionTemplate tx;

    public EvidenceExtensions(Rows rows, MergeMapper merges, MemberPolicy policy, Clock clock, PlatformTransactionManager tm) {
        this.rows = rows;
        this.merges = merges;
        this.policy = policy;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    public List<Row> list(long mergeId) { return rows.findAll(mergeId); }

    public Row find(long id) {
        Row r = rows.find(id);
        if (r == null) throw new BusinessException(ErrorCode.MERGE_NOT_FOUND, "없는 연장 기록입니다.");
        return r;
    }

    public long request(long mergeId, String reasonCd, String reason, String endCondition, LocalDate due, Long responsible, long adminId) {
        String why = text(reason, "까닭"), until = text(endCondition, "끝나는 조건");
        LocalDate today = LocalDate.now(clock);
        if (reasonCd == null || !REASONS.contains(reasonCd) || responsible == null || !rows.isActiveAdmin(responsible)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "까닭의 종류와 담당 관리자를 확인해 주세요.");
        if (due == null || !due.isAfter(today) || due.isAfter(today.plusDays(policy.evidenceExtensionMaxDays())))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "지울 날짜는 내일부터 " + policy.evidenceExtensionMaxDays() + "일 안이어야 합니다.");
        return ActorContext.callAs(Actor.admin(adminId), () -> tx.execute(s -> {
            requireFile(mergeId);
            List<Row> all = rows.lockAll(mergeId);
            if (all.stream().anyMatch(r -> r.endedAt == null)) throw conflict("끝나지 않은 연장이 있습니다. 먼저 끝내고 요청해 주세요.");
            List<Row> used = all.stream().filter(r -> r.approvedAt != null).toList();
            if (used.size() >= policy.evidenceExtensionMaxCount()) throw conflict("연장은 " + policy.evidenceExtensionMaxCount() + "번까지입니다.");
            Row r = new Row();
            r.targetRowId = mergeId;
            r.extensionReasonCd = reasonCd;
            r.extensionReasonCn = why;
            r.endConditionCn = until;
            r.purgeDueDt = due;
            r.responsibleAdminUserId = responsible;
            r.requestedByAdminUserId = adminId;
            r.requestedAt = now();
            r.previousEvidenceRetentionExtensionId = used.isEmpty() ? null : used.getLast().evidenceRetentionExtensionId;
            rows.insert(r);
            return r.evidenceRetentionExtensionId;
        }));
    }

    public Row approve(long id, Long rowVersion, long adminId) {
        long mergeId = find(id).targetRowId;
        ActorContext.runAs(Actor.admin(adminId), () -> tx.executeWithoutResult(s -> {
            requireFile(mergeId);
            Row r = open(mergeId, id, rowVersion);
            if (r.requestedByAdminUserId == adminId) throw conflict("요청한 관리자는 승인할 수 없습니다.");
            if (r.approvedAt != null) throw conflict("이미 승인했습니다.");
            if (r.purgeDueDt.isBefore(LocalDate.now(clock))) throw conflict("지울 날짜가 지난 요청입니다. 새로 요청해 주세요.");
            rows.approve(id, adminId, now(), new Audited() {});
        }));
        return find(id);
    }

    /** 승인 전이면 거절, 승인한 뒤면 까닭이 풀린 것이다. 서류를 지우는 일은 부르는 쪽이 이어 한다 */
    public Row end(long id, String reason, Long rowVersion, long adminId) {
        String why = text(reason, "끝낸 까닭");
        long mergeId = find(id).targetRowId;
        ActorContext.runAs(Actor.admin(adminId), () -> tx.executeWithoutResult(s -> {
            merges.lockHist(mergeId);
            open(mergeId, id, rowVersion);
            rows.end(id, adminId, why, now(), new Audited() {});
        }));
        return find(id);
    }

    public boolean holds(long mergeId, LocalDateTime now) { return rows.findAll(mergeId).stream().anyMatch(r -> r.holds(now.toLocalDate())); }

    /**
     * 서류를 지우기 바로 전에, 병합 이력을 잠근 트랜잭션에서 부른다. 살아 있는 연장이 있으면 거짓이다.
     * 날짜가 지난 연장과 승인되지 않은 요청은 여기서 끝낸다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean closeForPurge(long mergeId, LocalDateTime now) {
        List<Row> all = rows.lockAll(mergeId);
        if (all.stream().anyMatch(r -> r.holds(now.toLocalDate()))) return false;
        for (Row r : all)
            if (r.endedAt == null) rows.end(r.evidenceRetentionExtensionId, null, r.approvedAt == null ? "승인되지 않은 채 서류를 지움" : "지울 날짜가 됨", now, new Audited() {});
        return true;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void purged(long mergeId, LocalDateTime now) { rows.markPurged(mergeId, now, new Audited() {}); }

    private void requireFile(long mergeId) {
        MergeMapper.Hist h = merges.lockHist(mergeId);
        if (h == null) throw new BusinessException(ErrorCode.MERGE_NOT_FOUND, "병합 신청이 없습니다.");
        if (h.evidenceFileUrl == null) throw conflict("서류가 이미 지워졌습니다.");
    }

    private Row open(long mergeId, long id, Long rowVersion) {
        Row r = rows.lockAll(mergeId).stream().filter(x -> x.evidenceRetentionExtensionId == id).findFirst().orElseThrow();
        if (r.endedAt != null) throw conflict("이미 끝난 연장입니다.");
        if (rowVersion == null || r.rowVer != rowVersion) throw conflict("다른 화면에서 바뀌었습니다. 다시 불러오세요.");
        return r;
    }

    private static String text(String v, String name) {
        if (v == null || v.isBlank() || v.strip().length() > 500) throw new BusinessException(ErrorCode.INVALID_REQUEST, name + "을(를) 500자 안으로 적어 주세요.");
        return v.strip();
    }

    private static BusinessException conflict(String why) { return new BusinessException(ErrorCode.EVIDENCE_EXTENSION_CONFLICT, why); }
    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
