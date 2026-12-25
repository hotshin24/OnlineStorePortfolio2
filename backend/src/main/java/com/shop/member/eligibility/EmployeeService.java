package com.shop.member.eligibility;

import com.shop.admin.AdminPolicy;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.Audited;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.AccountRows.EmailCode;
import com.shop.member.domain.ConsentRow;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.eligibility.EmployeeMapper.Limit;
import com.shop.member.eligibility.EmployeeMapper.Termination;
import com.shop.member.mapper.ConsentMapper;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.service.Normalize;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

/**
 * 임직원 자격: 회사 이메일로 인증하고, 1년마다 다시 인증하고, 기한이 지나면 끝난다 (32-3, 32-4 B, C-332 A~C-334 A, C-336 조건부 A).
 * 본인이 쓰고 되팔지 않겠다는 동의를 함께 받는다. 그 글의 버전 설정이 비어 있으면(세무 확인 전) 인증을 열지 않는다.
 * <p>잠그는 차례: 회원(배타) → 자격 → 한도 → 종료 기록. 주문을 함께 고치는 일은 {@link EmployeeTerminationService}가 주문을 먼저 잡는다.</p>
 */
@Service
public class EmployeeService {

    public static final String JOB = "MBR_EMPLOYEE_EXPIRY", CONSENT = "EMPLOYEE_RESALE_RESTRICTION";
    static final String ELIGIBILITY = "MBR_MEMBER_ELIGIBILITY", TERMINATION = "MBR_EMPLOYEE_ELIGIBILITY_TERMINATION";

    /**
     * @param open      인증을 받고 있는가
     * @param reviewing 자격을 확인하는 중. 새 임직원 할인만 쉰다
     * @param termsVer  동의를 받을 글의 버전
     */
    public record View(boolean open, boolean employee, boolean reviewing, LocalDateTime verifiedAt, LocalDate reverificationDueDt, String termsVer, LimitView limit) {}
    public record LimitView(int year, BigDecimal limitAmt, BigDecimal usedAmt, BigDecimal remainingAmt) {}
    public enum Result { VERIFIED, INVALID, EXPIRED }

    private final EmployeeMapper mapper;
    private final EligibilityMapper eligibility;
    private final EligibilityService rows;
    private final EmployeeEmailDomains domains;
    private final MemberAccountMapper members;
    private final ConsentMapper consents;
    private final MemberPolicy policy;
    private final AdminPolicy limits;
    private final NotificationService notifications;
    private final StatusHistory history;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final BatchRunner runner;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final SecureRandom random = new SecureRandom();

    public EmployeeService(EmployeeMapper mapper, EligibilityMapper eligibility, EligibilityService rows, EmployeeEmailDomains domains, MemberAccountMapper members, ConsentMapper consents, MemberPolicy policy,
                           AdminPolicy limits, NotificationService notifications, StatusHistory history, FieldCipher cipher, Hasher hasher, BatchRunner runner, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.eligibility = eligibility;
        this.rows = rows;
        this.domains = domains;
        this.members = members;
        this.consents = consents;
        this.policy = policy;
        this.limits = limits;
        this.notifications = notifications;
        this.history = history;
        this.cipher = cipher;
        this.hasher = hasher;
        this.runner = runner;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- 읽기

    public View view(long memberId) {
        EligibilityMapper.Row r = eligibility.find(memberId);
        LocalDate today = LocalDate.now(clock);
        boolean on = r != null && "Y".equals(r.employeeYn) && !r.employeeReverificationDueDt.isBefore(today);
        Limit l = on ? mapper.findLimit(memberId, today.getYear()) : null;
        return new View(termsVer() != null, on, on && mapper.isReviewing(memberId), on ? r.employeeVerifiedAt : null, on ? r.employeeReverificationDueDt : null, termsVer(),
                l == null ? null : new LimitView(today.getYear(), l.annualDiscountLimitAmt, l.usedAmt, l.annualDiscountLimitAmt.subtract(l.usedAmt).max(BigDecimal.ZERO)));
    }

    /** 지금 새 임직원 할인을 줄 수 있는가. 회원 행을 잠근 주문 생성 트랜잭션에서 부른다. 기한이 지났거나 확인 중이면 거짓 */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean usable(long memberId) { return mapper.isUsable(memberId, LocalDate.now(clock)); }

    private String termsVer() {
        String v = policy.termsVersions().get(CONSENT);
        return v == null || v.isBlank() ? null : v;
    }

    // ---------------------------------------------------------------- 회사 이메일 인증

    /** 회사 이메일로 번호를 보낸다. 하루 동안 틀린 횟수는 번호를 다시 받아도 이어 센다 */
    public void requestCode(long memberId, String rawEmail) {
        requireOpen();
        String email = Normalize.email(rawEmail);
        if (!domains.accepts(email)) throw new BusinessException(ErrorCode.EMPLOYEE_EMAIL_NOT_ALLOWED, "This isn't a company email address we accept.");
        ActorContext.runAs(Actor.member(memberId), () -> tx.executeWithoutResult(s -> {
            lockEligible(memberId);
            LocalDateTime now = now(), last = mapper.findLastCodeAt(memberId);
            if (last != null && last.plus(policy.emailChange().resendInterval()).isAfter(now)) throw new BusinessException(ErrorCode.VERIFICATION_TOO_SOON, "잠시 뒤 다시 요청하세요.");
            EmailCode before = last == null || last.isBefore(now.minusDays(1)) ? null : mapper.findLastCode(memberId);
            int failed = before == null ? 0 : before.failedAttemptCnt, limit = policy.employeeEmailAttemptLimit();
            if (failed >= limit || mapper.countCodesSince(memberId, now.toLocalDate().atStartOfDay()) >= limits.dailySendLimit())
                throw new BusinessException(ErrorCode.VERIFICATION_TOO_SOON, "오늘은 더 요청할 수 없습니다. 내일 다시 해 주세요.");
            mapper.closeOpenCodes(memberId, "RESENT", now, new Audited() {});
            String code = String.format("%06d", random.nextInt(1_000_000)), ver = hasher.currentVersion();
            EmailCode c = new EmailCode();
            c.targetId = memberId;
            c.recipientHash = hasher.hmac(ver, email);
            c.recipientEnc = cipher.encrypt(email);
            c.pendingValueEnc = cipher.encrypt(email);
            c.hashKeyVer = ver;
            c.verificationCodeHash = hasher.hmac(ver, code);
            c.expiresAt = now.plus(policy.employeeEmailCodeValidity());
            c.attemptLimitCnt = limit;
            c.failedAttemptCnt = failed;
            mapper.insertCode(c);
            notifications.sendVerificationCode(Recipient.member(memberId), "EMAIL", email, c.verificationCodeId, code);
        }));
    }

    /**
     * 번호가 맞으면 임직원이 된다. 자격은 번호를 보낸 주소로만 준다. 화면이 다시 보낸 주소는 받지 않는다.
     * 틀린 횟수가 남아야 하므로 틀린 번호는 예외가 아니라 결과로 돌려준다.
     */
    public Result verify(long memberId, String code, boolean agreed, String shownTermsVer, String channel, String ip) {
        String ver = requireOpen();
        if (!agreed) throw new BusinessException(ErrorCode.EMPLOYEE_TERMS_REQUIRED, "Please agree to the employee purchase terms.");
        if (!ver.equals(shownTermsVer)) throw new BusinessException(ErrorCode.EMPLOYEE_TERMS_REQUIRED, "These terms have been updated. Please read them again.");
        return ActorContext.callAs(Actor.member(memberId), () -> tx.execute(s -> {
            lockEligible(memberId);
            LocalDateTime now = now();
            EmailCode c = mapper.lockOpenCode(memberId);
            if (c == null) return Result.EXPIRED;
            if (!c.expiresAt.isAfter(now)) {
                mapper.closeOpenCodes(memberId, "EXPIRED", now, new Audited() {});
                return Result.EXPIRED;
            }
            if (code == null || !MessageDigest.isEqual(hasher.hmac(c.hashKeyVer, code.strip()), c.verificationCodeHash)) {
                mapper.failCode(c.verificationCodeId, now, new Audited() {});
                return c.failedAttemptCnt + 1 >= c.attemptLimitCnt ? Result.EXPIRED : Result.INVALID;
            }
            if (mapper.verifyCode(c.verificationCodeId, now, new Audited() {}) != 1) return Result.EXPIRED;
            String email = cipher.decryptToString(c.pendingValueEnc);
            if (!domains.accepts(email)) throw new BusinessException(ErrorCode.EMPLOYEE_EMAIL_NOT_ALLOWED, "This isn't a company email address we accept.");   // 번호를 보낸 뒤 목록에서 멈춤
            grant(memberId, email, ver, channel, ip, now);
            return Result.VERIFIED;
        }));
    }

    private void grant(long memberId, String email, String ver, String channel, String ip, LocalDateTime now) {
        rows.create(memberId);
        boolean again = "Y".equals(eligibility.find(memberId).employeeYn);
        Long owner = mapper.findOwner(hasher.hmacAllVersions(email));
        if (owner != null && owner != memberId) throw emailUsed();
        try {
            mapper.grant(memberId, hasher.hmac(hasher.currentVersion(), email), now, now.toLocalDate().plusYears(1), new Audited() {});
        } catch (DuplicateKeyException e) {   // 같은 회사 이메일로 두 계정이 동시에
            throw emailUsed();
        }
        String last = again ? null : mapper.findLastEndReason(memberId);   // 만료 뒤 인증과 재입사를 이력에서 가린다
        mapper.openLimit(memberId, now.getYear(), policy.employeeAnnualDiscountLimit(), now, new Audited() {});
        consent(memberId, ver, "MY_PAGE", channel, ip, now);
        history.record(ELIGIBILITY, memberId, "EMPLOYEE_YN", again ? "Y" : "N", "Y", (again ? "회사 이메일 다시 인증" : "회사 이메일 인증") + (last == null ? "" : ", 앞의 종료: " + last), now);
    }

    private void consent(long memberId, String ver, String path, String channel, String ip, LocalDateTime now) {
        consents.findCurrent(memberId).stream().filter(r -> CONSENT.equals(r.getConsentItemCd())).forEach(r -> consents.retire(r.getConsentId(), new Audited() {}));
        consents.insert(new ConsentRow().setMemberId(memberId).setConsentItemCd(CONSENT).setAgreedYn("Y").setTermsVer(ver).setConsentChangedAt(now).setConsentPathCd(path).setSalesChannelCd(channel).setRequestIp(ip));
    }

    private String requireOpen() {
        String v = termsVer();
        if (v == null) throw new BusinessException(ErrorCode.EMPLOYEE_NOT_OPEN, "Employee verification isn't available yet.");
        return v;
    }

    private void lockEligible(long memberId) {
        MemberState m = members.lockMember(memberId);
        if (m == null || !"ACTIVE".equals(m.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "임직원 인증을 할 수 없는 회원 상태입니다.");
        if (mapper.isReviewing(memberId) || mapper.wasRevoked(memberId)) throw new BusinessException(ErrorCode.EMPLOYEE_VERIFICATION_BLOCKED, "Please contact customer service about your employee status.");
    }

    private static BusinessException emailUsed() { return new BusinessException(ErrorCode.EMPLOYEE_EMAIL_IN_USE, "This company email is already used by another account."); }

    // ---------------------------------------------------------------- 끝내기

    /** 퇴사. 최고 관리자가 바로 끝낸다 (C-333 A). 이미 한 주문은 그대로다 */
    public long resign(String memberNo, String reason, long adminId) {
        String why = EmployeeTerminationService.text(reason, "끝내는 까닭");
        return LockConflictRetry.run("임직원 퇴사", () -> tx.execute(s -> {
            long memberId = lockEmployee(memberNo);
            LocalDateTime now = now();
            Termination t = begin(memberId, "RESIGNED", now);
            t.terminationReasonCn = why;
            t.requestedByAdminUserId = adminId;
            t.requestedAt = now;
            return end(t, now);
        }));
    }

    /** 회원을 배타로 잡고, 지금 임직원이며 확인 중이 아닌지 본다 */
    long lockEmployee(String memberNo) {
        Long id = members.findIdByMemberNo(memberNo);
        if (id == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "회원을 찾을 수 없습니다.");
        members.lockMember(id);
        EligibilityMapper.Row r = eligibility.find(id);
        if (r == null || !"Y".equals(r.employeeYn)) throw new BusinessException(ErrorCode.EMPLOYEE_STATE_CONFLICT, "지금 임직원이 아닌 회원입니다.");
        if (mapper.isReviewing(id)) throw new BusinessException(ErrorCode.EMPLOYEE_STATE_CONFLICT, "이미 자격을 확인하는 중입니다.");
        return id;
    }

    /** 끝나기 전 자격의 사본을 담은 새 기록 */
    Termination begin(long memberId, String reasonCd, LocalDateTime now) {
        EligibilityMapper.Row r = eligibility.find(memberId);
        Limit l = mapper.findLimit(memberId, now.getYear());
        Termination t = new Termination();
        t.memberId = memberId;
        t.terminationReasonCd = reasonCd;
        t.employeeVerifiedAt = r.employeeVerifiedAt;
        t.employeeReverificationDueDt = r.employeeReverificationDueDt;
        t.employeeAnnualDiscountLimitId = l == null ? null : l.employeeAnnualDiscountLimitId;
        t.discountBlockedAt = now;
        return t;
    }

    private long end(Termination t, LocalDateTime now) {
        t.terminationStatusCd = "TERMINATED";
        t.terminatedAt = now;
        mapper.insertTermination(t);
        history.record(TERMINATION, t.employeeEligibilityTerminationId, "TERMINATION_STATUS_CD", null, "TERMINATED", t.terminationReasonCn, now);
        close(t.memberId, t.terminationReasonCd, now);
        return t.employeeEligibilityTerminationId;
    }

    /** 자격과 한도를 닫는다. 이미 산 것의 환불은 한도가 어느 상태든 받는다 */
    void close(long memberId, String reasonCd, LocalDateTime now) {
        if (mapper.revoke(memberId, new Audited() {}) == 0) return;   // 확인하는 동안 탈퇴한 회원
        mapper.endLimits(memberId, now.getYear(), now, new Audited() {});
        history.record(ELIGIBILITY, memberId, "EMPLOYEE_YN", "Y", "N", "임직원 자격 종료: " + reasonCd, now);
    }

    // ---------------------------------------------------------------- 매일: 만료와 안내

    @Scheduled(cron = "${shop.batch.schedule.mbr-employee-expiry:0 15 0 * * *}")
    @BatchJob(JOB)
    public BatchRunRow expire() {
        return runner.run(JOB, ctx -> {
            LocalDate today = ctx.now().toLocalDate();
            long after = 0;
            for (List<Long> ids; !(ids = mapper.findExpired(today, after, ctx.pageSize())).isEmpty(); after = ids.getLast())
                ctx.each(ids, id -> "MEMBER:" + id, id -> expireOne(id) ? Outcome.SUCCESS : Outcome.SKIPPED);
            after = 0;
            for (List<Long> ids; !(ids = mapper.findDueSoon(today, today.plusDays(policy.employeeReverificationAlertDays()), after, ctx.pageSize())).isEmpty(); after = ids.getLast())
                ctx.each(ids, id -> "DUE:" + id, id -> remind(id) ? Outcome.SUCCESS : Outcome.SKIPPED);
        });
    }

    boolean expireOne(long memberId) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            MemberState m = members.lockMember(memberId);
            LocalDateTime now = now();
            EligibilityMapper.Row r = eligibility.find(memberId);
            if (m == null || r == null || !"Y".equals(r.employeeYn) || !r.employeeReverificationDueDt.isBefore(now.toLocalDate()) || mapper.isReviewing(memberId)) return false;   // 그사이 다시 인증
            LocalDate ended = r.employeeReverificationDueDt;
            long id = end(begin(memberId, "EXPIRED", now), now);
            if ("ACTIVE".equals(m.memberStatusCd))
                notifications.request(NotificationType.MBR_EMPLOYEE_ELIGIBILITY_ENDED, Recipient.member(memberId), NotificationType.MBR_EMPLOYEE_ELIGIBILITY_ENDED.name() + ":" + id, null, null, Map.of("종료일자", ended.toString()));
            return true;
        }));
    }

    /** 기한마다 한 번. 작업이 하루 쉬었어도 기한 안이면 보낸다 */
    boolean remind(long memberId) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            MemberState m = members.lockMember(memberId);
            EligibilityMapper.Row r = eligibility.find(memberId);
            if (m == null || !"ACTIVE".equals(m.memberStatusCd) || r == null || !"Y".equals(r.employeeYn)) return false;
            String key = NotificationType.MBR_EMPLOYEE_REVERIFICATION_DUE.name() + ":" + memberId + ":" + r.employeeReverificationDueDt;
            if (notifications.requested(key)) return false;
            notifications.request(NotificationType.MBR_EMPLOYEE_REVERIFICATION_DUE, Recipient.member(memberId), key, null, null, Map.of("재인증기한", r.employeeReverificationDueDt.toString()));
            return true;
        }));
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
