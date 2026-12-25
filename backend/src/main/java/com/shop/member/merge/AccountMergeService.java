package com.shop.member.merge;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.scheduling.annotation.Scheduled;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.ai.run.AiMemberSupport;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.Audited;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.domain.ConsentRow;
import com.shop.member.domain.MemberGradeRows.Change;
import com.shop.member.domain.MemberGradeRows.Current;
import com.shop.member.domain.MemberGradeRows.Grade;
import com.shop.member.domain.MemberGradeRows.Hist;
import com.shop.member.mapper.ConsentMapper;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.mapper.MemberGradeMapper;
import com.shop.member.merge.MergeBlockedException.Reason;
import com.shop.member.merge.MergeMapper.Coupon;
import com.shop.member.merge.MergeMapper.Deposit;
import com.shop.member.merge.MergeMapper.Limit;
import com.shop.member.merge.MergeMapper.Login;
import com.shop.member.sanction.SanctionService;
import com.shop.member.setting.MemberSettingMapper;
import com.shop.member.social.SocialLoginService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 계정 병합의 안쪽 처리 (회원 C-318 A, C-327 A, C-337 B). 관리자가 요청하고 다른 관리자가 미리 본 내용을 확인해 승인하면 한 트랜잭션에서 옮긴다.
 * <p><b>아직 부르는 화면과 API가 없다.</b> 서류는 신청 때 받아 암호화해 두고, 승인할 관리자가 열어 본 뒤에만 승인할 수 있다. 처리가 끝나면 바로 지운다 (C-338 A, C-342 A).</p>
 * 잠금: 두 회원의 주문(번호 순) → 두 회원(번호 순) → 병합 이력 → 제재, 원장, 쿠폰 등. 어느 하나라도 옮기지 못하거나 병합 전후의 합계가 다르면 모두 되돌린다.
 */
@Service
public class AccountMergeService implements com.shop.member.social.SocialRevokeFollowUp, com.shop.member.service.MemberWithdrawalListener {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AccountMergeService.class);

    static final String TABLE = "MBR_ACCOUNT_MERGE_HIST";
    public static final int MAX_EVIDENCE_BYTES = MergeEvidenceStore.MAX_BYTES;
    /** 진행 중인 돈이나 심사. 끝나면 풀리므로 신청 상태로 둔다 (확정설계_회원 3장 "합칠 때 지키는 것") */
    private static final Set<Reason> WAITING = Set.of(Reason.PAYMENT_IN_PROGRESS, Reason.DEPOSIT_PAYOUT_PENDING, Reason.SANCTION_REVIEW_PENDING);

    /**
     * @param identityVerifiedAt 남는 계정의 본인인증을 마친 때
     * @param sourceVerifiedAt   없어지는 계정을 확인한 때
     * @param masked             올리는 관리자가 주민등록번호 뒷자리가 가려진 것을 확인했다
     */
    public record Request(long sourceMemberId, long targetMemberId, String key, String verificationMethodCd, LocalDateTime identityVerifiedAt, LocalDateTime sourceVerifiedAt,
                          String reasonCd, String reason, String evidenceTypeCd, byte[] evidence, boolean masked) {}

    /** @param hash 승인할 때 그대로 돌려줄 값. 서류를 열어 보지 않으면 알 수 없다 */
    public record Evidence(String typeCd, String contentType, byte[] bytes, String hash) {}

    /**
     * 옮길 것 미리 보기. 이름과 연락처는 없다.
     * @param sanctions   두 계정의 살아 있는 제재. 기간과 기능이 그대로 남는 계정에 남는다
     * @param fingerprint 승인할 때 그대로 돌려줄 값. 그사이 하나라도 바뀌었으면 409
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Preview(Map<String, Object> counts, List<Map<String, Object>> sanctions, String blockedReason, String fingerprint) {}

    private final MergeMapper mapper;
    public static final String PURGE_JOB = "MBR_MERGE_EVIDENCE_PURGE";
    private final MergeEvidenceStore evidences;
    private final EvidenceExtensions extensions;
    private final BatchRunner runner;
    private final MemberAccountMapper members;
    private final MemberGradeMapper grades;
    private final ConsentMapper consents;
    private final MemberSettingMapper settings;
    private final SanctionService sanctions;
    private final SocialLoginService social;
    private final AiMemberSupport ai;
    private final StatusHistory history;
    private final ObjectProvider<MemberMergeListener> listeners;
    private final com.shop.member.tag.MemberTagCleaner tags;
    private final ObjectProvider<com.shop.member.service.ConsentChangeListener> consentListeners;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate tx;

    public AccountMergeService(MergeMapper mapper, MergeEvidenceStore evidences, EvidenceExtensions extensions, BatchRunner runner, MemberAccountMapper members, MemberGradeMapper grades, ConsentMapper consents, MemberSettingMapper settings, SanctionService sanctions,
                               SocialLoginService social, AiMemberSupport ai, StatusHistory history, ObjectProvider<MemberMergeListener> listeners, com.shop.member.tag.MemberTagCleaner tags, ObjectProvider<com.shop.member.service.ConsentChangeListener> consentListeners, ObjectMapper json, Clock clock,
                               PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.evidences = evidences;
        this.extensions = extensions;
        this.runner = runner;
        this.members = members;
        this.grades = grades;
        this.consents = consents;
        this.settings = settings;
        this.sanctions = sanctions;
        this.social = social;
        this.ai = ai;
        this.history = history;
        this.listeners = listeners;
        this.tags = tags;
        this.consentListeners = consentListeners;
        this.json = json;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- 신청

    /** 같은 키면 처음 신청을 돌려준다. 두 회원 가운데 하나라도 처리 중인 병합이 있으면 409 */
    public long request(Request in, long adminId) {
        if (in == null || in.sourceMemberId() == in.targetMemberId() || in.key() == null || !in.key().matches("[A-Za-z0-9_-]{8,64}") || in.identityVerifiedAt() == null || in.sourceVerifiedAt() == null
                || !Set.of("RESIDENT_REGISTRATION_ABSTRACT", "BASIC_CERTIFICATE", "OTHER").contains(String.valueOf(in.evidenceTypeCd()))
                || !Set.of("CUSTOMER_SERVICE_DOCUMENT", "MEMBER_TRANSFER").contains(String.valueOf(in.verificationMethodCd()))   // 로그인만으로는 합치지 않는다 (C-337 B)
                || !Set.of("DUPLICATE_SIGNUP", "MEMBER_TRANSFER", "OTHER").contains(String.valueOf(in.reasonCd()))
                || in.reason() == null || in.reason().isBlank() || in.reason().length() > 167) throw new BusinessException(ErrorCode.INVALID_REQUEST, "병합 신청 내용을 확인해 주세요.");
        MergeEvidenceStore.Saved file = evidences.save(in.evidence(), in.masked());
        try {
            return write(in, adminId, file);
        } catch (MergeBlockedException e) {   // 전체 정지된 계정 (C-175)
            throw conflict(e.reason.message, e.reason.name());
        } finally {
            deleteIfUnused(file.name());   // 거절됐거나 같은 키로 다시 온 신청의 파일
        }
    }

    private long write(Request in, long adminId, MergeEvidenceStore.Saved file) {
        return LockConflictRetry.run("계정 병합 신청", () -> tx.execute(s -> ActorContext.callAs(Actor.admin(adminId), () -> {
            lockMembers(in.sourceMemberId(), in.targetMemberId());
            MergeMapper.Hist old = mapper.findHistByKey(in.key());
            if (old != null) {
                if (old.sourceMemberId != in.sourceMemberId() || old.targetMemberId != in.targetMemberId()) throw conflict("다른 병합에 쓴 요청 키입니다.", null);
                return old.accountMergeHistId;
            }
            requireActive(in.sourceMemberId(), in.targetMemberId());
            if (mapper.countOpenHists(List.of(in.sourceMemberId(), in.targetMemberId())) > 0) throw conflict("이미 신청한 병합이 있습니다.", null);
            LocalDateTime now = now();
            if (in.identityVerifiedAt().isAfter(now) || in.sourceVerifiedAt().isAfter(now)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "본인 확인 시각을 확인해 주세요.");
            MergeMapper.Hist h = new MergeMapper.Hist();
            h.sourceMemberId = in.sourceMemberId();
            h.targetMemberId = in.targetMemberId();
            h.mergeRequestKeyVal = in.key();
            h.accountVerificationMethodCd = in.verificationMethodCd();
            h.identityVerifiedAt = in.identityVerifiedAt();
            h.sourceAccountVerifiedAt = in.sourceVerifiedAt();
            h.evidenceTypeCd = in.evidenceTypeCd();
            h.evidenceFileUrl = file.name();
            h.evidenceFileHash = file.sha256();
            h.mergeReasonCd = in.reasonCd();
            h.mergeReasonCn = in.reason();
            h.requestedAt = now;
            h.requestedByAdminUserId = adminId;
            mapper.insertHist(h);
            history.record(TABLE, h.accountMergeHistId, "MERGE_STATUS_CD", null, "REQUESTED", "병합 신청", now);
            return h.accountMergeHistId;
        })));
    }

    public void cancel(long id, long adminId) {
        tx.executeWithoutResult(s -> ActorContext.runAs(Actor.admin(adminId), () -> {
            MergeMapper.Hist h = requested(id);
            change(h, "CANCELED", "병합 신청 취소", now());
        }));
        tryDeleteEvidence(id);
    }

    /** 회원이 탈퇴하면 기다리던 신청을 취소한다. 파일은 다음 정리가 지운다 */
    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) {
        mapper.findOpenHistIds(memberId).forEach(id -> change(requested(id), "CANCELED", "회원 탈퇴로 병합 신청 취소", now));
    }

    // ---------------------------------------------------------------- 서류

    /**
     * 승인을 기다리는 동안에만, 신청한 관리자와 승인 권한자만 열 수 있다 (AD-64 A).
     * @param approver  이 관리자에게 승인 권한이 있는가
     * @param accessLog 연 기록을 남기는 일. 없어지는 회원 번호를 받는다. 기록하지 못하면 예외를 던져야 하고, 그러면 서류를 내주지 않는다
     */
    public Evidence openEvidence(long id, long adminId, boolean approver, java.util.function.LongConsumer accessLog) {
        MergeMapper.Hist h = mapper.findHist(id);
        if (h == null) throw notFound();
        if (!approver && !Objects.equals(h.requestedByAdminUserId, adminId)) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "신청한 관리자나 승인 권한자만 서류를 볼 수 있습니다.");
        if (!h.mergeStatusCd.equals("REQUESTED") || h.evidenceFileUrl == null) throw conflict("서류는 승인을 기다리는 동안에만 볼 수 있습니다.", "EVIDENCE_CLOSED");
        accessLog.accept(h.sourceMemberId);
        MergeEvidenceStore.Document d = sameFile(h);
        return new Evidence(h.evidenceTypeCd, d.type().contentType, d.bytes(), HexFormat.of().formatHex(d.sha256()));
    }

    private MergeEvidenceStore.Document sameFile(MergeMapper.Hist h) {
        MergeEvidenceStore.Document d = h.evidenceFileUrl == null ? null : evidences.read(h.evidenceFileUrl).orElse(null);
        if (d == null || !MessageDigest.isEqual(d.sha256(), h.evidenceFileHash)) throw conflict("서류를 찾을 수 없거나 신청 때와 다릅니다. 신청을 취소하고 다시 받아 주세요.", "EVIDENCE_MISSING");
        return d;
    }

    /** 끝난 병합의 서류를 지운다. 파일을 먼저 지우고 나서 적으므로, 적힌 것은 정말 지운 것이다 (C-342 A) */
    private boolean tryDeleteEvidence(long id) {
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            tx.executeWithoutResult(st -> ActorContext.runAs(new Actor(com.shop.common.actor.ActorType.SYSTEM, "ACCOUNT_MERGE"), () -> {
                MergeMapper.Hist h = mapper.lockHist(id);
                if (h == null || h.mergeStatusCd.equals("REQUESTED") || h.evidenceFileUrl == null) return;
                LocalDateTime now = now();
                if (!extensions.closeForPurge(id, now)) return;   // 승인된 보관 연장이 살아 있음 (C-343 A)
                evidences.delete(h.evidenceFileUrl);
                h.evidenceFileUrl = null;
                h.evidenceFileDeletedAt = now;
                RowVersions.requireUpdated(mapper.updateHist(h), TABLE, id);
                extensions.purged(id, now);
                done.set(true);
            }));
        } catch (RuntimeException e) {
            log.warn("병합 {}의 서류를 지우지 못함. 다음 정리가 다시 지운다: {}", id, e.getClass().getSimpleName());
            return false;
        }
        return done.get();
    }

    private void deleteIfUnused(String name) {
        try {
            if (mapper.countEvidenceFile(name) == 0) evidences.delete(name);
        } catch (RuntimeException e) {
            log.warn("쓰지 않은 병합 서류를 지우지 못함. 다음 정리가 다시 지운다: {}", e.getClass().getSimpleName());
        }
    }

    /** 끝난 병합에 남은 서류와 주인 없는 파일을 지운다 */
    @Scheduled(cron = "${shop.batch.schedule.mbr-merge-evidence-purge:0 40 3 * * *}")
    @BatchJob(PURGE_JOB)
    public BatchRunRow deleteLeftEvidence() {
        return runner.run(PURGE_JOB, ctx -> {
            long after = 0;
            for (List<Long> ids; !(ids = mapper.findEvidenceLeft(after, ctx.pageSize())).isEmpty(); after = ids.getLast())
                ctx.each(ids, id -> "MERGE:" + id, id -> {
                    if (tryDeleteEvidence(id)) return Outcome.SUCCESS;
                    if (extensions.holds(id, now())) return Outcome.SKIPPED;
                    throw new IllegalStateException("서류를 지우지 못함");   // 파기 작업이라 실패가 바로 알려진다
                });
            evidences.oldNames().forEach(this::deleteIfUnused);
        });
    }

    /** 보관 연장이 끝난 서류를 바로 지운다. 병합이 아직 끝나지 않았으면 끝날 때 지운다 */
    public void purgeEvidence(long id) { tryDeleteEvidence(id); }

    public List<MergeMapper.HistView> list(String status, int page) {
        if (page < 1 || status != null && !Set.of("REQUESTED", "COMPLETED", "FAILED", "CANCELED").contains(status)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "조회 조건을 확인해 주세요.");
        return mapper.findHistViews(null, status, 50, (page - 1) * 50L);
    }

    public MergeMapper.HistView view(long id) {
        return mapper.findHistViews(id, null, 1, 0).stream().findFirst().orElseThrow(AccountMergeService::notFound);
    }

    /** 옮길 것과 지금 막힌 까닭. 잠그지 않는다 */
    public Preview preview(long id) {
        MergeMapper.Hist h = mapper.findHist(id);
        if (h == null) throw notFound();
        String blocked = null;
        try {
            requireActive(h.sourceMemberId, h.targetMemberId);
            requireSettled(h.sourceMemberId, h.targetMemberId);
        } catch (MergeBlockedException e) {
            blocked = e.reason.name();
        }
        return look(h.sourceMemberId, h.targetMemberId, blocked);
    }

    private Preview look(long s, long t, String blocked) {
        Map<String, Object> counts = new LinkedHashMap<>(mapper.counts(s, t));
        listeners.forEach(l -> counts.putAll(l.totals(s, t)));
        List<Map<String, Object>> live = mapper.sanctions(s, t);
        return new Preview(counts, live, blocked, fingerprint(counts, live));
    }

    private static String fingerprint(Map<String, Object> counts, List<Map<String, Object>> live) {
        String text = counts.entrySet().stream().map(e -> e.getKey() + "=" + plain(e.getValue())).sorted().collect(Collectors.joining(";"))
                + "|" + live.stream().map(m -> m.values().stream().map(AccountMergeService::plain).collect(Collectors.joining(","))).collect(Collectors.joining(";"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String plain(Object v) { return v instanceof BigDecimal d ? d.stripTrailingZeros().toPlainString() : String.valueOf(v); }

    // ---------------------------------------------------------------- 승인과 처리

    /**
     * 다른 관리자가 승인하면 바로 옮긴다. 두 번 불러도 처음 결과 그대로다.
     * 승인하는 관리자도 서류를 열어 보아야 한다: {@link #openEvidence}가 준 값이 다르면 409.
     * 결제, 출금, 제재 심사가 끝나지 않았으면 신청과 서류를 그대로 두고 409. 끝난 뒤 같은 신청을 다시 승인한다 (C-337 B).
     * 전체 정지와 그 밖의 까닭이면 이력에 실패를 남기고 409. 미리 본 것과 다르면 아무것도 바꾸지 않고 409.
     */
    public MergeMapper.Hist approve(long id, long adminId, String fingerprint, String evidenceHash) {
        MergeMapper.Hist h = mapper.findHist(id);
        if (h == null) throw notFound();
        if (h.mergeStatusCd.equals("COMPLETED")) return h;
        try {
            LockConflictRetry.run("계정 병합", () -> tx.executeWithoutResult(s -> ActorContext.runAs(Actor.admin(adminId), () -> merge(h.sourceMemberId, h.targetMemberId, id, adminId, fingerprint, evidenceHash))));
        } catch (MergeBlockedException e) {
            if (!WAITING.contains(e.reason)) {
                tx.executeWithoutResult(s -> ActorContext.runAs(Actor.admin(adminId), () -> {
                    MergeMapper.Hist f = mapper.lockHist(id);
                    if (!f.mergeStatusCd.equals("REQUESTED")) return;
                    f.failureReasonCd = e.reason.name();
                    change(f, "FAILED", e.reason.message, now());
                }));
                tryDeleteEvidence(id);
            }
            throw conflict(e.reason.message, e.reason.name());
        }
        tryCleanup(id);
        tryDeleteEvidence(id);
        return mapper.findHist(id);
    }

    /** 두 회원의 주문을 번호 순으로 잠근다. 합포장 출고도 번호 순으로 잠그므로 차례가 다르면 교착이 된다 (STB-152). 잠그는 동안 들어온 주문은 이어서 잠근다 */
    private List<Long> lockOrders(long s, long t) {
        java.util.TreeSet<Long> locked = new java.util.TreeSet<>();
        while (true) {
            List<Long> more = mapper.findOrderIds(s, t).stream().filter(x -> !locked.contains(x)).toList();
            if (more.isEmpty()) return List.copyOf(locked);
            locked.addAll(mapper.lockOrders(more));
        }
    }

    private void merge(long s, long t, long id, long adminId, String fingerprint, String evidenceHash) {
        List<Long> locked = lockOrders(s, t);
        lockMembers(s, t);
        MergeMapper.Hist h = mapper.lockHist(id);
        if (h.mergeStatusCd.equals("COMPLETED")) return;   // 같은 승인이 두 번 들어옴
        if (!h.mergeStatusCd.equals("REQUESTED")) throw conflict("승인을 기다리는 병합이 아닙니다.", null);
        if (Objects.equals(h.requestedByAdminUserId, adminId)) throw conflict("요청한 관리자가 아닌 다른 관리자가 승인해야 합니다.", "SAME_ADMIN");
        if (!HexFormat.of().formatHex(sameFile(h).sha256()).equals(evidenceHash)) throw conflict("서류를 열어 확인한 뒤 승인해 주세요.", "EVIDENCE_NOT_SEEN");
        requireActive(s, t);
        if (!mapper.findOrderIds(s, t).equals(locked)) throw conflict("처리하는 사이에 새 주문이 들어왔습니다. 다시 해 주세요.", "NEW_ORDER");
        requireSettled(s, t);
        if (!look(s, t, null).fingerprint().equals(fingerprint)) throw new BusinessException(ErrorCode.MERGE_PREVIEW_CHANGED, "미리 본 내용과 달라졌습니다. 다시 확인하고 승인해 주세요.");

        LocalDateTime now = now();
        Map<String, Object> before = totals(s, t);
        Map<String, Object> seen = new LinkedHashMap<>();
        seen.put("sanctions", mapper.sanctions(s, t));
        Audited w = new Audited() {};

        h.movedOrderCnt = mapper.moveOrders(s, t, w);
        seen.put("payments", mapper.movePayments(s, t, w));
        seen.put("shipmentRequests", mapper.moveShipmentRequests(s, t, w));
        h.movedClaimCnt = mapper.moveClaims(s, t, w);
        mapper.movePayouts(s, t, w);
        seen.put("movedSanctions", mapper.moveSanctions(s, t, w));
        sanctions.sync(t);
        moveReviews(s, t, h, w);
        h.movedInquiryCnt = mapper.moveInquiries(s, t, w);
        seen.put("productQnas", mapper.moveProductQnas(s, t, w));
        seen.put("pendingSends", mapper.movePendingSends(s, t, w));
        moveCoupons(s, t, h, now, w);
        h.movedDepositAmt = moveDeposits(s, t, w);
        h.mergedEmployeeDiscountAmt = moveEmployeeLimits(s, t, now, w);
        moveGrade(s, t, now);
        moveConsents(s, t, now);
        seen.put("memberTags", tags.merge(s, t, now));   // 동의를 정리한 뒤에
        moveLists(s, t, seen, w);
        moveLogins(s, t, w);
        listeners.forEach(l -> {
            Map<String, Object> r = l.onMerged(s, t, now);
            seen.putAll(r);
            if (r.get("movedPointAmt") instanceof Number n) h.movedPointAmt = n.longValue();
        });
        seen.put("employeeLimitReopened", mapper.reopenLimit(t, now.getYear(), now, w));   // 임직원 자격은 위의 연결이 정한다

        members.deleteTokens(s);   // 두 계정의 로그인을 모두 끊는다 (C-337 B)
        members.deleteDevices(s);
        members.revokeOtherDevices(t, null, "ADMIN", now, new com.shop.member.domain.AccountRows.Write());   // 이 까닭이면 남은 접근 토큰도 바로 막힌다
        ai.forget(s, now);
        settings.delete(s);
        mapper.deleteDetail(s);
        if (mapper.closeMember(s, now, w) != 1) throw new IllegalStateException("흡수된 회원을 닫지 못함: " + s);
        history.record("MBR_MEMBER", s, "MEMBER_STATUS_CD", "ACTIVE", "MERGED", "계정 병합", now);

        if (mapper.countLeftovers(s) != 0) throw new IllegalStateException("흡수된 회원에게 남은 행이 있음: 병합 " + id);
        Map<String, Object> after = totals(s, t);
        if (!same(before, after)) throw new IllegalStateException("병합 전후의 합계가 다름: 병합 " + id + " " + diff(before, after));

        h.approvedByAdminUserId = adminId;
        h.mergedAt = now;
        h.mergeResultJson = json.writeValueAsString(seen);
        h.externalCleanupStatusCd = mapper.countSocialLogins(s) > 0 ? "IN_PROGRESS" : "NOT_REQUIRED";
        change(h, "COMPLETED", "병합 완료", now);
    }

    /** 흡수된 회원에게 남은 소셜 로그인의 연결을 업체에서 끊는다. 외부 호출이라 커밋한 뒤에 하고, 실패한 것은 소셜 재시도 배치가 이어 하며 {@link #cleanup}을 다시 부르면 마무리된다 */
    public boolean cleanup(long id) {
        return Boolean.TRUE.equals(tx.execute(st -> ActorContext.callAs(new Actor(com.shop.common.actor.ActorType.SYSTEM, "ACCOUNT_MERGE"), () -> {
            MergeMapper.Hist h = mapper.lockHist(id);
            if (h == null || !h.externalCleanupStatusCd.equals("IN_PROGRESS")) return false;
            LocalDateTime now = now();
            social.revokeOnWithdrawal(h.sourceMemberId, now);
            if (mapper.countSocialLogins(h.sourceMemberId) > 0) return false;
            h.externalCleanupStatusCd = "COMPLETED";
            h.externalCleanupCompletedAt = now;
            RowVersions.requireUpdated(mapper.updateHist(h), TABLE, id);
            return true;
        })));
    }

    /** 병합은 이미 끝났으므로 외부 정리가 실패해도 결과를 바꾸지 않는다. 남은 것은 소셜 재시도 배치가 이어 한다 */
    private void tryCleanup(long id) {
        try {
            cleanup(id);
        } catch (RuntimeException e) {
            log.warn("병합 {}의 소셜 연결 정리를 마치지 못함: {}", id, e.getClass().getSimpleName());
        }
    }

    @Override
    public void afterRevokes() {
        mapper.findCleanupPending(500).forEach(this::tryCleanup);
    }

    // ---------------------------------------------------------------- 확인

    private void lockMembers(long a, long b) {
        for (long m : new long[] {Math.min(a, b), Math.max(a, b)})
            if (members.lockMember(m) == null) throw notFound();
    }

    private void requireActive(long s, long t) {
        for (long m : new long[] {s, t}) {
            MemberState st = members.findMember(m);
            if (st == null) throw notFound();
            if (st.memberStatusCd.equals("SUSPENDED")) throw new MergeBlockedException(Reason.ACCOUNT_SUSPENDED);
            if (!st.memberStatusCd.equals("ACTIVE")) throw conflict("정상 회원끼리만 합칠 수 있습니다.", "MEMBER_NOT_ACTIVE");
        }
    }

    /** 진행 중인 돈과 심사가 없어야 한다 (C-317 A, C-327 A, 12-25 12:34 11번) */
    private void requireSettled(long s, long t) {
        if (mapper.countOpenPayments(s, t) > 0 || mapper.countReservedCoupons(s, t) > 0) throw new MergeBlockedException(Reason.PAYMENT_IN_PROGRESS);
        if (mapper.countOpenPayouts(s, t) > 0) throw new MergeBlockedException(Reason.DEPOSIT_PAYOUT_PENDING);
        if (mapper.countPendingSanctions(s, t) > 0) throw new MergeBlockedException(Reason.SANCTION_REVIEW_PENDING);
        if (mapper.countUnsupported(s) > 0) throw new MergeBlockedException(Reason.OTHER);   // 조용히 잃거나 옛 회원에 남기지 않게. 그 기능을 만들 때 옮기는 방법을 넣고 뺀다
    }

    private Map<String, Object> totals(long s, long t) {
        Map<String, Object> m = new LinkedHashMap<>(mapper.totals(s, t));
        listeners.forEach(l -> m.putAll(l.totals(s, t)));
        return m;
    }

    private static boolean same(Map<String, Object> a, Map<String, Object> b) {
        return a.keySet().equals(b.keySet()) && a.keySet().stream().allMatch(k -> plain(a.get(k)).equals(plain(b.get(k))));
    }

    private static String diff(Map<String, Object> a, Map<String, Object> b) {
        return Stream.concat(a.keySet().stream(), b.keySet().stream()).distinct().filter(k -> !plain(a.get(k)).equals(plain(b.get(k)))).collect(Collectors.joining(","));
    }

    // ---------------------------------------------------------------- 옮기기

    private void moveReviews(long s, long t, MergeMapper.Hist h, Audited w) {
        List<Long> touched = new ArrayList<>(mapper.findReactedReviews(s));
        touched.addAll(mapper.findReactedReviews(t));
        h.movedReviewCnt = mapper.moveReviews(s, t, w);
        mapper.deleteDuplicateHelpfuls(s, t);
        mapper.moveHelpfuls(s, t, w);
        mapper.deleteDuplicateReports(s, t);
        mapper.moveReports(s, t, w);
        List<Long> ids = touched.stream().distinct().sorted().toList();
        if (!ids.isEmpty()) mapper.recountReviews(ids, w);
    }

    /** 아직 쓰지 않은 쿠폰을 옮기고, 두 계정이 받은 수가 1인 한도를 넘으면 흡수된 계정의 것부터 회수한다 (PM-14 A). 쓴 쿠폰과 만료된 쿠폰은 옛 회원에 두고 수만 센다 */
    private void moveCoupons(long s, long t, MergeMapper.Hist h, LocalDateTime now, Audited w) {
        List<Coupon> from = mapper.lockAvailableCoupons(s), own = mapper.lockAvailableCoupons(t);
        for (Coupon c : from) {
            Audited a = new Audited() {};
            if (mapper.moveCoupon(c.memberCouponId, t, a) != 1) throw new IllegalStateException("쿠폰을 옮기지 못함: " + c.memberCouponId);
            mapper.insertCouponHist(c.memberCouponId, ++c.rowVer, "MEMBER_MERGED", null, "AVAILABLE", s, now, a);
        }
        for (Coupon c : Stream.concat(from.stream(), own.stream()).toList()) {
            if (c.perMemberIssueLimitQty == null) continue;
            LocalDate d = c.issuedAt.toLocalDate();
            LocalDateTime start = switch (c.perMemberLimitPeriodCd) {
                case "MONTH" -> d.withDayOfMonth(1).atStartOfDay();
                case "YEAR" -> d.withDayOfYear(1).atStartOfDay();
                default -> LocalDate.of(2000, 1, 1).atStartOfDay();
            };
            LocalDateTime end = switch (c.perMemberLimitPeriodCd) {
                case "MONTH" -> start.plusMonths(1);
                case "YEAR" -> start.plusYears(1);
                default -> LocalDate.of(9999, 1, 1).atStartOfDay();
            };
            if (mapper.countIssued(c.discountPolicyId, s, t, start, end) <= c.perMemberIssueLimitQty) continue;
            Audited a = new Audited() {};
            if (mapper.revokeCoupon(c.memberCouponId, now, a) != 1) throw new IllegalStateException("쿠폰을 회수하지 못함: " + c.memberCouponId);
            mapper.insertCouponHist(c.memberCouponId, ++c.rowVer, "REVOKED", "MERGE_LIMIT", "REVOKED", null, now, a);
            h.revokedCouponCnt++;
        }
        h.movedCouponCnt = from.size();
    }

    /** 남은 예치금을 입금 건마다 이동 거래로. 원래 행의 금액은 고치지 않는다 (29-2 A) */
    private long moveDeposits(long s, long t, Audited w) {
        List<Deposit> rows = mapper.lockDeposits(s);
        if (rows.isEmpty()) return 0;
        for (Deposit d : rows) mapper.insertDepositIn(t, d, new Audited() {});
        BigDecimal sum = rows.stream().map(d -> d.remainingAmt).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Map<String, Object>> parts = rows.stream().map(d -> Map.<String, Object>of("creditLedgerId", d.depositLedgerId, "deductedAmt", d.remainingAmt, "restoredAmt", 0)).toList();
        mapper.insertDepositOut(s, t, sum, json.writeValueAsString(parts), new Audited() {});
        mapper.emptyDeposits(rows.stream().map(d -> d.depositLedgerId).toList(), w);
        return sum.longValueExact();
    }

    /** 같은 해의 한도 행이 둘이면 흡수된 쪽의 쓴 금액을 남는 행에 더한다. 한도를 넘어도 사실대로 둔다 (C-313 A) */
    private long moveEmployeeLimits(long s, long t, LocalDateTime now, Audited w) {
        Map<Integer, Limit> own = mapper.lockLimits(t).stream().collect(Collectors.toMap(l -> l.discountYearVal, l -> l));
        long sum = 0;
        for (Limit l : mapper.lockLimits(s)) {
            Limit into = own.get(l.discountYearVal);
            if (into == null) {
                mapper.moveLimit(l.id, t, w);
            } else {
                mapper.addMergedLimit(into.id, l.amt, w);
                mapper.closeMergedLimit(l.id, into.id, now, w);
            }
            sum += l.amt.longValueExact();
        }
        return sum;
    }

    /** 두 계정의 지금 등급 가운데 높은 쪽. 그쪽이 수동 등급이면 기간과 까닭도 옮긴다 (C-177) */
    private void moveGrade(long s, long t, LocalDateTime now) {
        Current a = grades.lockById(s), b = grades.lockById(t);
        boolean manualExtends = a.gradeOrderSn == b.gradeOrderSn && "Y".equals(b.manualGradeYn) && !"Y".equals(a.manualGradeYn);   // 같은 등급이면 기한이 없는 쪽이 낫다
        if (a.gradeOrderSn < b.gradeOrderSn || a.gradeOrderSn == b.gradeOrderSn && !manualExtends) return;
        Grade baseA = "Y".equals(a.manualGradeYn) ? grades.findGrade(grades.findBaseGradeId(s)) : grades.findGrade(a.gradeId);
        Grade baseB = "Y".equals(b.manualGradeYn) ? grades.findGrade(grades.findBaseGradeId(t)) : grades.findGrade(b.gradeId);
        Grade base = baseA.gradeOrderSn > baseB.gradeOrderSn ? baseA : baseB;
        Change c = new Change();
        c.memberId = t;
        c.gradeId = a.gradeId;
        c.gradeAppliedAt = a.gradeCd.equals(b.gradeCd) ? b.gradeAppliedAt : now;
        c.manualGradeYn = a.manualGradeYn;
        c.manualGradeEndDt = a.manualGradeEndDt;
        c.manualGradeReasonCn = a.manualGradeReasonCn;
        grades.updateGrade(c);
        // 수동 등급이 끝나면 "수동이 아닌 마지막 행"으로 돌아간다. 그래서 원래 등급을 먼저 남기고 수동 행을 뒤에 둔다
        grades.insertHist(Hist.of(t, b.gradeId, base.gradeId, "MERGE", now, "계정 병합"));
        if ("Y".equals(a.manualGradeYn)) grades.insertHist(Hist.of(t, base.gradeId, a.gradeId, "MANUAL", now, "계정 병합으로 옮긴 수동 등급"));
    }

    /** 선택 동의는 두 계정이 모두 동의한 것만 남긴다 (C-178). 필수 약관은 남는 계정의 것 그대로 */
    private void moveConsents(long s, long t, LocalDateTime now) {
        Map<String, ConsentRow> other = consents.findCurrent(s).stream().collect(Collectors.toMap(ConsentRow::getConsentItemCd, r -> r));
        for (ConsentRow r : consents.findCurrent(t)) {
            if (!com.shop.member.domain.ConsentItems.EDITABLE.contains(r.getConsentItemCd()) || !"Y".equals(r.getAgreedYn())) continue;
            ConsentRow o = other.get(r.getConsentItemCd());
            if (o != null && "Y".equals(o.getAgreedYn())) continue;
            consents.retire(r.getConsentId(), new Audited() {});
            consents.insert(new ConsentRow().setMemberId(t).setConsentItemCd(r.getConsentItemCd()).setAgreedYn("N").setConsentChangedAt(now).setConsentPathCd("MERGE"));
            consentListeners.orderedStream().forEach(l -> l.onConsentChanged(t, r.getConsentItemCd(), false, now));   // 그 동의로 붙은 태그와 보내기를 기다리는 광고도 함께
        }
        consents.closeOnWithdrawal(s, new Audited() {});
    }

    private void moveLists(long s, long t, Map<String, Object> seen, Audited w) {
        mapper.clearDefaultAddress(s, w);
        seen.put("addresses", mapper.moveAddresses(s, t, w));
        mapper.deleteDuplicateWishes(s, t);
        seen.put("wishes", mapper.moveWishes(s, t, w));
        mapper.deleteDuplicateAlerts(s, t);
        seen.put("productAlerts", mapper.moveAlerts(s, t, w));
        mapper.mergeCartQty(s, t, w);
        mapper.deleteDuplicateCarts(s, t);
        seen.put("cartRows", mapper.moveCarts(s, t, w));
    }

    /**
     * 이메일은 남는 계정의 것을 쓴다. 소셜은 남는 계정에 없는 것만 옮기고, 같은 종류가 둘이면 최근에 로그인한 쪽을 남긴다 (C-179).
     * 지는 쪽은 흡수된 회원 아래에 두었다가 커밋한 뒤 업체 연결을 끊고 지운다.
     */
    private void moveLogins(long s, long t, Audited w) {
        mapper.deleteEmailLogin(s);
        Map<String, Login> own = mapper.lockLogins(t).stream().collect(Collectors.toMap(l -> l.loginTypeCd, l -> l));
        for (Login l : mapper.lockLogins(s)) {
            Login mine = own.get(l.loginTypeCd);
            if (mine == null) {
                mapper.moveLogin(l.loginAccountId, t, w);
            } else if (l.lastLoginAt != null && (mine.lastLoginAt == null || l.lastLoginAt.isAfter(mine.lastLoginAt))) {
                Map<String, Object> row = mapper.readLogin(l.loginAccountId);   // (회원, 종류) UK 때문에 두 행을 바로 맞바꿀 수 없다
                mapper.deleteLogin(l.loginAccountId);
                mapper.moveLogin(mine.loginAccountId, s, w);
                row.put("MEMBER_ID", t);
                mapper.insertLogin(row);
            }
        }
    }

    // ---------------------------------------------------------------- 도우미

    private MergeMapper.Hist requested(long id) {
        MergeMapper.Hist h = mapper.lockHist(id);
        if (h == null) throw notFound();
        if (!h.mergeStatusCd.equals("REQUESTED")) throw conflict("승인을 기다리는 병합이 아닙니다.", null);
        return h;
    }

    private void change(MergeMapper.Hist h, String to, String why, LocalDateTime now) {
        String from = h.mergeStatusCd;
        h.mergeStatusCd = to;
        RowVersions.requireUpdated(mapper.updateHist(h), TABLE, h.accountMergeHistId);
        history.record(TABLE, h.accountMergeHistId, "MERGE_STATUS_CD", from, to, why, now);
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static BusinessException notFound() { return new BusinessException(ErrorCode.MERGE_NOT_FOUND, "회원이나 병합 신청을 찾을 수 없습니다."); }
    private static BusinessException conflict(String why, String reason) {
        return reason == null ? new BusinessException(ErrorCode.MERGE_NOT_ALLOWED, why) : new BusinessException(ErrorCode.MERGE_NOT_ALLOWED, why, Map.of("reason", reason));
    }
}
