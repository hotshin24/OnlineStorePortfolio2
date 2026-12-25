package com.shop.member.service;

import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.ExternalIdentityLogRow;
import com.shop.member.domain.GuardianConsentRow;
import com.shop.member.mapper.GuardianConsentMapper;
import com.shop.member.mapper.GuardianConsentMapper.Minor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * 만 19세 미만 회원의 법정대리인 구매 동의 (C-84~C-96, C-321 A).
 *
 * <ul>
 *   <li>회원이 로그인한 화면에서 법정대리인이 휴대폰 본인인증을 한다. 대리인은 만 19세 이상이고 회원 본인이 아니어야 한다. 실제 관계는 확인하지 않는다 (C-87).</li>
 *   <li>한도를 바꾸려면 다시 동의한다. 앞 동의는 "새 동의로 대체"로 끝나고 새 행이 앞 행을 가리킨다 (C-95). 앞서 동의한 사람만 바꿀 수 있다.
 *       다른 어른이 더 큰 한도로 덮어쓰는 일을 막는다. 대리인이 바뀌면 앞 동의를 거둔 뒤 새로 동의한다.</li>
 *   <li>거두면 다음 주문부터 막고, 결제하지 않은 주문은 만료시킨다. 결제 요청이 이미 PG로 나간 주문은 결과를 기다린다.</li>
 * </ul>
 *
 * <p>철회와 결제 승인이 동시에 올 때 (사용자 조건): 철회는 회원 행만 잠가 동의를 끝내고 커밋한 뒤, 주문을 하나씩 따로 잠가 만료시킨다.
 * 승인은 주문을 잠근 채 PG를 부르기 직전에 동의를 다시 읽는다. 그래서
 * ① 철회가 먼저 커밋되면 승인이 동의가 없는 것을 보고 PG를 부르지 않는다.
 * ② 승인이 먼저 동의를 보고 "승인 요청함"을 커밋하면, 만료 단계가 그 표시를 보고 주문을 남긴다.
 * 두 트랜잭션이 서로의 행을 잡고 기다리는 일이 없어 교착도 없다.</p>
 */
@Service
public class GuardianConsentService {

    private static final Logger log = LoggerFactory.getLogger(GuardianConsentService.class);
    static final int ADULT_AGE = 19;
    static final Set<String> RELATIONS = Set.of("FATHER", "MOTHER", "GUARDIAN");
    /** 동의 종료 뒤 보관 5년, 성년이 된 뒤 취소권 행사 기간 3년 (C-96, 민법 146조). 늦은 날까지 남긴다 */
    private static final int KEEP_YEARS = 5, CANCEL_RIGHT_YEARS = 3;

    /**
     * 화면에 보일 동의 상태. 대리인 이름은 가린다.
     * @param required       만 19세 미만이라 동의가 있어야 주문할 수 있음
     * @param adulthoodDt    만 19세가 되는 날
     * @param monthlyLimitAmt 대리인이 정한 월 구매 한도. 비었으면 한도 없음
     * @param open           동의를 받고 있는지. 아니면 화면은 동의 단추를 보이지 않는다
     */
    public record View(boolean required, boolean active, LocalDate adulthoodDt, String guardianNm, String relationCd, Long monthlyLimitAmt,
                       LocalDateTime consentedAt, LocalDateTime endedAt, String endReasonCd, String noticeVer, boolean open) {}

    public record Revoked(int expiredOrderCnt, int waitingResultOrderCnt) {}

    private final GuardianConsentMapper mapper;
    private final IdentityVerificationService identity;
    private final MemberPolicy props;
    private final ObjectProvider<GuardianRevocationListener> listeners;
    private final TransactionTemplate tx;
    private final Clock clock;

    /**
     * 동의를 받을지 (C-339 A의 조건). 지금은 "본인인증한 만 19세 이상"까지만 확인하고, 그 사람이 실제 법정대리인인지는 확인하지 않는다.
     * 자격을 확인하는 방법이 정해지고 구현될 때까지 꺼 둔다. 꺼져 있으면 새 동의를 받지 않고, 있던 동의로도 주문과 결제를 허락하지 않는다. 거두기는 언제나 된다.
     */
    private final boolean open;

    public GuardianConsentService(@Value("${shop.member.guardian-consent.open:false}") boolean open, GuardianConsentMapper mapper, IdentityVerificationService identity, MemberPolicy props,
                                  ObjectProvider<GuardianRevocationListener> listeners, PlatformTransactionManager tm, Clock clock) {
        this.open = open;
        this.mapper = mapper;
        this.identity = identity;
        this.props = props;
        this.listeners = listeners;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    /** 만 19세가 되는 날. 2월 29일생은 평년에 3월 1일 */
    public static LocalDate adulthood(LocalDate birth) {
        LocalDate d = birth.plusYears(ADULT_AGE);
        return d.getDayOfMonth() == birth.getDayOfMonth() ? d : d.plusDays(1);
    }

    static boolean minor(LocalDate birth, LocalDate today) {
        return Period.between(birth, today).getYears() < ADULT_AGE;
    }

    public String noticeVersion() {
        return props.termsVersions().get("LEGAL_GUARDIAN_NOTICE");
    }

    @Transactional(readOnly = true)
    public View view(long memberId) {
        LocalDate birth = mapper.findBirthDt(memberId);
        GuardianConsentRow c = mapper.findLatest(memberId);
        boolean required = birth == null || minor(birth, LocalDate.now(clock));
        return new View(required, c != null && c.consentEndedAt == null, birth == null ? null : adulthood(birth),
                c == null || c.legalGuardianNm == null ? null : MemberQueryService.maskName(c.legalGuardianNm), c == null ? null : c.legalGuardianRelationCd,
                c == null ? null : c.monthlyPurchaseLimitAmt, c == null ? null : c.consentedAt, c == null ? null : c.consentEndedAt,
                c == null ? null : c.consentEndReasonCd, noticeVersion(), open);
    }

    /** 유효한 동의. 주문 생성과 결제 승인이 읽는다. 없으면 null */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public GuardianConsentRow active(long memberId) {
        return open ? mapper.findActive(memberId) : null;
    }

    /** 결제 승인 직전 확인: 성년이거나 유효한 동의가 있는가 */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean purchasable(long memberId, LocalDate today) {
        LocalDate birth = mapper.findBirthDt(memberId);
        return birth != null && (!minor(birth, today) || (open && mapper.findActive(memberId) != null));
    }

    /** 동의 또는 한도를 바꾼 재동의 */
    @Transactional
    public View consent(long memberId, IdentityTicket ticket, String relationCd, Long monthlyLimitAmt, boolean noticeConfirmed, String requestIp) {
        if (!noticeConfirmed) throw new BusinessException(ErrorCode.INVALID_REQUEST, "법정대리인 동의 안내문을 확인해야 합니다.");
        if (relationCd == null || !RELATIONS.contains(relationCd)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "법정대리인 관계를 고르세요.");
        if (!open) throw new BusinessException(ErrorCode.GUARDIAN_CONSENT_CLOSED, "지금은 법정대리인 동의를 받지 않습니다.");
        if (monthlyLimitAmt != null && monthlyLimitAmt <= 0) throw new BusinessException(ErrorCode.INVALID_REQUEST, "월 구매 한도는 1원 이상이어야 합니다.");
        LocalDateTime now = now();
        Minor m = mapper.lockMember(memberId);
        if (m == null || !"ACTIVE".equals(m.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "동의를 받을 수 없는 회원 상태입니다.");
        if (!minor(m.birthDt, now.toLocalDate())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "만 19세 이상 회원은 법정대리인 동의가 필요 없습니다.");
        ExternalIdentityLogRow idv = identity.usable(ticket, IdentityVerificationService.LEGAL_GUARDIAN_CONSENT, memberId);
        if (ticket.result().birthDate() == null || minor(ticket.result().birthDate(), now.toLocalDate()))
            throw new BusinessException(ErrorCode.GUARDIAN_NOT_ELIGIBLE, "만 19세 이상만 법정대리인으로 동의할 수 있습니다.");
        if (m.ciHash != null && MessageDigest.isEqual(m.ciHash, idv.getCiHash()))
            throw new BusinessException(ErrorCode.GUARDIAN_NOT_ELIGIBLE, "회원 본인은 법정대리인이 될 수 없습니다.");
        GuardianConsentRow old = mapper.findActive(memberId);
        if (old != null && !MessageDigest.isEqual(old.legalGuardianCiHash, idv.getCiHash()))
            throw new BusinessException(ErrorCode.GUARDIAN_MISMATCH, "지금 동의한 법정대리인만 바꿀 수 있습니다. 동의한 분이 인증할 수 없으면 고객센터로 문의하세요.");
        identity.consume(idv, IdentityVerificationService.LEGAL_GUARDIAN_CONSENT, memberId);
        if (old != null) end(old, m.birthDt, "REPLACED", "IDENTITY_VERIFICATION", null, now);
        GuardianConsentRow c = new GuardianConsentRow();
        c.memberId = memberId;
        c.previousLegalGuardianConsentId = old == null ? null : old.legalGuardianConsentId;
        c.legalGuardianRelationCd = relationCd;
        c.legalGuardianNm = ticket.result().name();
        c.legalGuardianCiHash = idv.getCiHash();
        c.identityTransactionNo = idv.getVendorTransactionNo();
        c.identityVerifiedAt = idv.getVerificationCompletedAt();
        c.monthlyPurchaseLimitAmt = monthlyLimitAmt;
        c.termsVer = noticeVersion();
        c.consentedAt = now;
        c.requestIp = requestIp;
        mapper.insert(c);
        return view(memberId);
    }

    /** 법정대리인이 본인인증을 하고 거둔다. 동의한 사람과 같은 사람이어야 한다 */
    public Revoked revoke(long memberId, IdentityTicket ticket) {
        tx.executeWithoutResult(s -> {
            LocalDateTime now = now();
            Minor m = mapper.lockMember(memberId);
            GuardianConsentRow c = m == null ? null : mapper.findActive(memberId);
            if (c == null) throw noConsent();
            ExternalIdentityLogRow idv = identity.usable(ticket, IdentityVerificationService.LEGAL_GUARDIAN_CONSENT, memberId);
            if (!MessageDigest.isEqual(c.legalGuardianCiHash, idv.getCiHash()))
                throw new BusinessException(ErrorCode.GUARDIAN_MISMATCH, "동의한 법정대리인이 아닙니다. 동의한 분이 인증할 수 없으면 고객센터로 문의하세요.");
            identity.consume(idv, IdentityVerificationService.LEGAL_GUARDIAN_CONSENT, memberId);
            end(c, m.birthDt, "REVOKED", "IDENTITY_VERIFICATION", null, now);
        });
        return closeOrders(memberId);
    }

    /** 고객센터가 본인 확인을 하고 대신 거둔다. 처리한 관리자를 남긴다 */
    public Revoked revokeByAdmin(long adminUserId, long memberId) {
        tx.executeWithoutResult(s -> {
            Minor m = mapper.lockMember(memberId);
            GuardianConsentRow c = m == null ? null : mapper.findActive(memberId);
            if (c == null) throw noConsent();
            end(c, m.birthDt, "REVOKED", "CUSTOMER_SERVICE", adminUserId, now());
        });
        return closeOrders(memberId);
    }

    private Revoked closeOrders(long memberId) {
        int expired = 0, waiting = 0;
        for (GuardianRevocationListener l : listeners.orderedStream().toList()) {
            try {
                GuardianRevocationListener.Closed r = l.onConsentRevoked(memberId);
                expired += r.expired();
                waiting += r.waitingResult();
            } catch (RuntimeException e) {
                log.error("법정대리인 동의 철회 뒤 주문 정리 실패. 결제 승인이 막고 만료 배치가 정리한다: member={}", memberId, e);
            }
        }
        return new Revoked(expired, waiting);
    }

    /** 탈퇴 확정: 생년월일이 지워지기 전에 부른다. 동의를 끝내고 대리인 이름과 요청 IP를 지운다 (C-89, C-96) */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endOnWithdrawal(long memberId, LocalDateTime now) {
        GuardianConsentRow c = mapper.findActive(memberId);
        if (c != null) end(c, mapper.findBirthDt(memberId), "WITHDRAWN", "AUTOMATIC", null, now);
        mapper.clearPersonal(memberId, new Audited() {});
    }

    public List<Long> adultMembers(LocalDate today, long afterId, int limit) {
        return mapper.findAdultMembers(today, afterId, limit);
    }

    /** 성년 도달: 회원 1명 = 트랜잭션 1개 */
    @Transactional
    public void endOnAdulthood(long memberId, LocalDateTime now) {
        Minor m = mapper.lockMember(memberId);
        if (m == null || m.birthDt == null || minor(m.birthDt, now.toLocalDate())) return;
        GuardianConsentRow c = mapper.findActive(memberId);
        if (c != null) end(c, m.birthDt, "ADULTHOOD", "AUTOMATIC", null, now);
        mapper.clearPersonal(memberId, new Audited() {});
    }

    private void end(GuardianConsentRow c, LocalDate birth, String reason, String path, Long adminUserId, LocalDateTime now) {
        c.consentEndedAt = now;
        c.consentEndReasonCd = reason;
        c.consentEndRequestPathCd = path;
        c.consentEndedByAdminUserId = adminUserId;
        LocalDate base = now.toLocalDate(), keep = base.plusYears(KEEP_YEARS);
        LocalDate cancelRight = birth == null ? keep : adulthood(birth).plusYears(CANCEL_RIGHT_YEARS);
        c.piiRetentionBaseDt = base;
        c.piiRetentionEndDt = keep.isAfter(cancelRight) ? keep : cancelRight;
        if (mapper.end(c) != 1) throw noConsent();
    }

    private static BusinessException noConsent() {
        return new BusinessException(ErrorCode.GUARDIAN_CONSENT_NOT_FOUND, "유효한 법정대리인 동의가 없습니다.");
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
