package com.shop.member.social;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunRow;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.service.AuthService;
import com.shop.member.service.AuthTokens;
import com.shop.member.service.JoinTicket;
import com.shop.member.service.MemberQueryService;
import com.shop.member.service.SignupCommand;
import com.shop.member.service.SignupService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * 소셜 로그인 (회원 정책명세 소셜 로그인 조, 1차로 당김 회원 C-309·구현 IM-925 A~IM-930 A).
 * - 시작: 서명한 state + 같은 nonce 쿠키, 제공자 동의 쪽 주소.
 * - 돌아옴: state·nonce 확인 → 코드 교환 → 목적별: 로그인(이미 연결된 계정) / 가입 필요(소셜 가입 쿠키) / 연결 / 탈퇴 전 재확인.
 * - 가입: 소셜 → 본인인증 → 약관 동의 (IM-926 A). 본인인증 CI가 기존 회원이면 그 회원에 연결하고 로그인 (IM-927 B).
 * - 해제·탈퇴 확정: 제공자 연결 폐기, 실패면 1시간마다 재시도 배치(총 3회, IM-929 A).
 */
@Service
public class SocialLoginService {

    public static final String JOB = "MBR_SOCIAL_TOKEN_REVOKE";
    public static final Set<String> PROVIDERS = Set.of("KAKAO", "NAVER", "GOOGLE", "APPLE");
    public static final List<String> ORDER = List.of("EMAIL", "KAKAO", "NAVER", "GOOGLE", "APPLE");
    static final Duration STATE_TTL = Duration.ofMinutes(10);
    static final Duration SIGNUP_TTL = Duration.ofMinutes(30);
    static final Duration REAUTH_TTL = Duration.ofMinutes(5);

    public enum Intent { LOGIN, LINK, REAUTH }

    public enum Outcome { SIGNED_IN, SIGNUP_REQUIRED, LINKED, REAUTHED }

    public record Started(String authorizeUrl, String nonce) {}

    /** tokens는 SIGNED_IN, signupTicket은 SIGNUP_REQUIRED, reauthTicket은 REAUTHED일 때만 */
    public record CallbackResult(Outcome outcome, String provider, String next, AuthTokens tokens, String signupTicket, String reauthTicket) {}

    public record SignupPreview(String provider, String maskedEmail, boolean emailRequired, String nickname) {}

    public record LoginMethod(String loginTypeCd, boolean connected, LocalDateTime connectedAt, LocalDateTime lastLoginAt, boolean pendingRevoke) {}

    private final org.springframework.beans.factory.ObjectProvider<SocialRevokeFollowUp> followUps;
    private final SocialProviderClient provider;
    private final SocialAccountMapper mapper;
    private final SocialAccounts accounts;
    private final SocialTickets tickets;
    private final MemberAccountMapper members;
    private final SignupService signup;
    private final AuthService auth;
    private final FieldCipher cipher;
    private final BatchRunner runner;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final String redirectUri;
    private final SecureRandom random = new SecureRandom();

    public SocialLoginService(SocialProviderClient provider, SocialAccountMapper mapper, SocialAccounts accounts, SocialTickets tickets,
                              MemberAccountMapper members, SignupService signup, AuthService auth, FieldCipher cipher, BatchRunner runner,
                              PlatformTransactionManager tm, Clock clock, org.springframework.beans.factory.ObjectProvider<SocialRevokeFollowUp> followUps,
                              @Value("${shop.member.social.redirect-uri:/auth/callback}") String redirectUri) {
        this.followUps = followUps;
        this.provider = provider;
        this.mapper = mapper;
        this.accounts = accounts;
        this.tickets = tickets;
        this.members = members;
        this.signup = signup;
        this.auth = auth;
        this.cipher = cipher;
        this.runner = runner;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
        this.redirectUri = redirectUri;
    }

    // ------------------------------------------------------------------ 시작

    public Started start(String providerCd, Intent intent, String next, Long memberId) {
        String p = provider(providerCd);
        if (intent != Intent.LOGIN && memberId == null) throw new BusinessException(ErrorCode.UNAUTHORIZED, "로그인이 필요합니다.");
        byte[] raw = new byte[18];
        random.nextBytes(raw);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String state = tickets.encode(new SocialTickets.State(p, intent.name(), safeNext(next), memberId, nonce, Instant.now(clock).plus(STATE_TTL)));
        return new Started(provider.authorizeUrl(p, state, redirectUri), nonce);
    }

    // ------------------------------------------------------------------ 돌아옴

    @Transactional(noRollbackFor = BusinessException.class)
    public CallbackResult callback(String providerCd, String code, String stateValue, String cookieNonce, String salesChannelCd,
                                   String deviceIdentifier, String ip) {
        String p = provider(providerCd);
        SocialTickets.State st = tickets.decodeState(stateValue);
        if (st == null || !st.provider().equals(p) || st.expiresAt().isBefore(Instant.now(clock)) || cookieNonce == null || !cookieNonce.equals(st.nonce()))
            throw new BusinessException(ErrorCode.SOCIAL_STATE_INVALID, "로그인 요청이 만료됐거나 맞지 않습니다. 다시 시도하세요.");
        LocalDateTime now = now();
        SocialProviderClient.Profile pr;
        try {
            pr = provider.exchange(p, code, redirectUri);
        } catch (SocialProviderClient.SocialProviderException e) {
            try (ActorContext.Scope ignored = ActorContext.open(st.memberId() == null ? Actor.external(p) : Actor.member(st.memberId()))) {
                accounts.event(st.memberId(), p, "UNKNOWN", "LOGIN", "FAILED", e.providerErrorRawVal(), e.getMessage(), now, ip);
            }
            throw new BusinessException(ErrorCode.SOCIAL_LOGIN_FAILED, "소셜 로그인을 마치지 못했습니다. 다시 시도하세요.");
        }
        Intent intent = Intent.valueOf(st.intent());
        // 회원 행 → 로그인 계정 행 순서 (STB-49). 계정의 주인과 연결하려는 회원을 회원 ID 순으로 잠근다
        java.util.TreeSet<Long> locked = new java.util.TreeSet<>();
        Long owner = mapper.findMemberIdByExternal(p, pr.externalId());
        if (owner != null) locked.add(owner);
        if (intent == Intent.LINK) locked.add(st.memberId());
        locked.forEach(members::lockMember);
        SocialAccountMapper.Row row = mapper.lockByExternal(p, pr.externalId());
        if (row != null && !locked.contains(row.memberId)) {   // 잠그는 사이 다른 회원의 계정이 됨
            if (intent == Intent.LINK) throw new BusinessException(ErrorCode.SOCIAL_ACCOUNT_IN_USE, "이 소셜 계정은 다른 회원에 연결돼 있습니다.");
            throw new BusinessException(ErrorCode.SOCIAL_LOGIN_FAILED, "소셜 로그인을 마치지 못했습니다. 다시 시도하세요.");
        }
        if (row != null && row.providerTokenRevocationAttemptCnt != null && row.providerTokenRevocationAttemptCnt > 0) {
            // 해제·탈퇴로 폐기 대기 중인 같은 소셜 계정을 다시 씀: 폐기하지 않고 옛 행만 지운다 (C-69, 39-1)
            try (ActorContext.Scope ignored = ActorContext.open(Actor.member(row.memberId))) {
                accounts.cancelPendingRevoke(row, now, ip);
            }
            row = null;
        }
        switch (intent) {
            case LOGIN -> {
                if (row == null) {
                    String ticket = tickets.encode(new SocialTickets.Signup(p, pr.externalId(), pr.email(), pr.emailVerified(), pr.nickname(),
                            pr.profileJson(), pr.refreshToken(), Instant.now(clock).plus(SIGNUP_TTL)));
                    return new CallbackResult(Outcome.SIGNUP_REQUIRED, p, st.next(), null, ticket, null);
                }
                try (ActorContext.Scope ignored = ActorContext.open(Actor.member(row.memberId))) {
                    row.providerProfileJsonEnc = cipher.encrypt(pr.profileJson());
                    row.providerRefreshTokenEnc = pr.refreshToken() == null ? null : cipher.encrypt(pr.refreshToken());
                    row.lastLoginAt = now;
                    mapper.updateLogin(row);
                    AuthTokens t = auth.startSession(row.memberId, salesChannelCd, deviceIdentifier, ip, now);
                    return new CallbackResult(Outcome.SIGNED_IN, p, st.next(), t, null, null);
                }
            }
            case LINK -> {
                long memberId = st.memberId();
                try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
                    MemberState m = members.lockMember(memberId);
                    if (m == null || !"ACTIVE".equals(m.memberStatusCd))
                        throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "연결할 수 없는 회원 상태입니다.");
                    if (row != null && row.memberId != memberId)
                        throw new BusinessException(ErrorCode.SOCIAL_ACCOUNT_IN_USE, "이 소셜 계정은 다른 회원에 연결돼 있습니다.");
                    if (row == null) {
                        SocialAccountMapper.Row mine = mapper.lockByMemberAndType(memberId, p);
                        if (mine != null && mine.providerTokenRevocationAttemptCnt != null && mine.providerTokenRevocationAttemptCnt > 0)
                            accounts.cancelPendingRevoke(mine, now, ip);
                        else if (mine != null)
                            throw new BusinessException(ErrorCode.SOCIAL_ACCOUNT_IN_USE, "이미 다른 " + p + " 계정이 연결돼 있습니다. 먼저 해제하세요.");
                        accounts.insertSocialFor(memberId, join(p, pr), now);
                    }
                    return new CallbackResult(Outcome.LINKED, p, st.next(), null, null, null);
                }
            }
            default -> {
                if (row == null || row.memberId.longValue() != st.memberId())
                    throw new BusinessException(ErrorCode.SOCIAL_REAUTH_REQUIRED, "이 회원에 연결된 " + p + " 계정으로 다시 로그인하세요.");
                String ticket = tickets.encode(new SocialTickets.Reauth(st.memberId(), p, Instant.now(clock).plus(REAUTH_TTL)));
                return new CallbackResult(Outcome.REAUTHED, p, st.next(), null, null, ticket);
            }
        }
    }

    // ------------------------------------------------------------------ 가입

    public SignupPreview signupPreview(String signupTicket) {
        SocialTickets.Signup s = signupTicket(signupTicket);
        return new SignupPreview(s.provider(), s.email() == null ? null : MemberQueryService.maskEmail(s.email()), s.email() == null, s.nickname());
    }

    /**
     * 소셜 가입 (IM-926 A·IM-927 B): 가입용 본인인증 결과의 CI가 기존 회원이면 그 회원에 연결, 아니면 새 회원(이메일은 제공자 값, 없으면 입력 값).
     * 어느 쪽이든 로그인 상태로 끝낸다.
     */
    @Transactional
    public AuthTokens signup(JoinTicket join, String signupTicket, SignupCommand cmd, String deviceIdentifier, String ip) {
        SocialTickets.Signup s = signupTicket(signupTicket);
        SignupService.SocialJoin sj = new SignupService.SocialJoin(s.provider(), s.externalId(), s.emailVerified(),
                cipher.encrypt(s.profileJson()), s.refreshToken() == null ? null : cipher.encrypt(s.refreshToken()));
        LocalDateTime now = now();
        Long linked = signup.linkByIdentity(join, sj);
        long memberId;
        if (linked != null) {
            memberId = linked;
        } else {
            String email = s.email() != null ? s.email() : cmd.email();
            if (email == null || email.isBlank()) throw new BusinessException(ErrorCode.INVALID_REQUEST, "이메일을 입력하세요.");
            SignupCommand c = new SignupCommand(email, null, cmd.nickname() != null ? cmd.nickname() : s.nickname(), cmd.salesChannelCd(),
                    cmd.consents(), cmd.requestIp(), cmd.attribution());
            memberId = signup.signupSocial(join, c, sj).memberId();
        }
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            return auth.startSession(memberId, cmd.salesChannelCd(), deviceIdentifier, ip, now);
        }
    }

    // ------------------------------------------------------------------ 내 계정

    @Transactional(readOnly = true)
    public List<LoginMethod> methods(long memberId) {
        List<SocialAccountMapper.Method> rows = mapper.methods(memberId);
        List<LoginMethod> out = new ArrayList<>();
        for (String t : ORDER) {
            SocialAccountMapper.Method r = rows.stream().filter(x -> x.loginTypeCd().equals(t)).findFirst().orElse(null);
            boolean pending = r != null && r.revokeAttemptCnt() > 0;
            out.add(new LoginMethod(t, r != null && !pending, r == null || pending ? null : r.connectedAt(), r == null ? null : r.lastLoginAt(), pending));
        }
        return out;
    }

    /** 연결 해제 (IM-925 A): 이메일은 해제하지 않음, 마지막으로 남은 로그인 수단은 409 (반영 해석). 폐기 실패면 행은 대기로 남는다 */
    @Transactional
    public List<LoginMethod> unlink(long memberId, String providerCd, String ip) {
        String p = provider(providerCd);
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            members.lockMember(memberId);   // 두 해제가 함께 와도 마지막 수단이 남게 회원 행으로 줄을 세운다
            SocialAccountMapper.Row row = mapper.lockByMemberAndType(memberId, p);
            if (row == null || (row.providerTokenRevocationAttemptCnt != null && row.providerTokenRevocationAttemptCnt > 0))
                throw new BusinessException(ErrorCode.LOGIN_METHOD_NOT_FOUND, "연결되지 않은 로그인 수단입니다.");
            long active = mapper.methods(memberId).stream().filter(x -> x.revokeAttemptCnt() == 0).count();
            if (active <= 1) throw new BusinessException(ErrorCode.LOGIN_METHOD_LAST, "로그인 수단이 하나뿐이라 해제할 수 없습니다. 다른 수단을 먼저 추가하세요.");
            accounts.event(memberId, p, row.externalAccountIdentifierVal, "UNLINK", "SUCCESS", null, null, now, ip);
            accounts.revoke(row, ip, now);
        }
        return methods(memberId);
    }

    /** 탈퇴 신청 전 재확인 (C-298 A): 소셜만 쓰는 회원이 5분 안에 그 회원의 소셜 계정으로 다시 로그인했는지 */
    public boolean reauthenticated(long memberId, String reauthTicket) {
        SocialTickets.Reauth r = tickets.decodeReauth(reauthTicket);
        return r != null && r.memberId() == memberId && r.expiresAt().isAfter(Instant.now(clock));
    }

    /** 탈퇴 확정 (28-3 보완): 소셜 행마다 폐기 1회. 실패한 행은 대기로 남고 재시도 배치가 처리한다. 호출자 트랜잭션·행위자 안에서 */
    public void revokeOnWithdrawal(long memberId, LocalDateTime now) {
        for (Long id : mapper.socialIdsOfMember(memberId)) {
            SocialAccountMapper.Row row = mapper.lockById(id);
            if (row != null && (row.providerTokenRevocationAttemptCnt == null || row.providerTokenRevocationAttemptCnt == 0)) accounts.revoke(row, null, now);
        }
    }

    // ------------------------------------------------------------------ 재시도 배치 (IM-929 A)

    @Scheduled(cron = "${shop.batch.schedule.mbr-social-token-revoke:0 0 * * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow retryRevokes() {
        return runner.run(JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findRevokePending(after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "LOGIN_ACCOUNT:" + id, id -> tx.execute(s -> {
                    SocialAccountMapper.Row row = mapper.lockById(id);
                    if (row == null || row.providerTokenRevocationAttemptCnt == null || row.providerTokenRevocationAttemptCnt < 1
                            || row.providerTokenRevocationAttemptCnt > 2) return BatchRunner.Outcome.SKIPPED;
                    boolean gone = accounts.revoke(row, null, ctx.now());
                    ctx.count(gone ? "removed" : "stillPending");
                    return BatchRunner.Outcome.SUCCESS;
                }));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
            followUps.forEach(SocialRevokeFollowUp::afterRevokes);
        });
    }

    // ------------------------------------------------------------------ 도우미

    private SocialTickets.Signup signupTicket(String v) {
        SocialTickets.Signup s = tickets.decodeSignup(v);
        if (s == null || s.expiresAt().isBefore(Instant.now(clock)))
            throw new BusinessException(ErrorCode.SOCIAL_SIGNUP_INVALID, "소셜 가입 정보가 없거나 만료됐습니다. 다시 소셜 로그인으로 시작하세요.");
        return s;
    }

    private SignupService.SocialJoin join(String p, SocialProviderClient.Profile pr) {
        return new SignupService.SocialJoin(p, pr.externalId(), pr.emailVerified(), cipher.encrypt(pr.profileJson()),
                pr.refreshToken() == null ? null : cipher.encrypt(pr.refreshToken()));
    }

    static String provider(String cd) {
        String p = cd == null ? "" : cd.toUpperCase();
        if (!PROVIDERS.contains(p)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "지원하지 않는 소셜 로그인입니다: " + cd);
        return p;
    }

    /** 돌아갈 쪽은 사이트 안 경로만 (열린 리다이렉트 막기) */
    static String safeNext(String next) {
        if (next == null || !next.startsWith("/") || next.length() > 300) return null;
        if (next.indexOf('\\') >= 0 || next.chars().anyMatch(Character::isISOControl)) return null;
        return next.split("[?#]", 2)[0].contains("//") ? null : next;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
