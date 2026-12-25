package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.Hasher;
import com.shop.common.security.JwtService;
import com.shop.common.security.TokenAudience;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.DeviceSessionRow;
import com.shop.member.domain.LoginAccountRow;
import com.shop.member.domain.MemberDetailRow;
import com.shop.member.domain.MemberRow;
import com.shop.member.mapper.DeviceSessionMapper;
import com.shop.member.mapper.LoginAccountMapper;
import com.shop.member.mapper.MemberMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

/**
 * 이메일 로그인·토큰 재발급·로그아웃 (7-1~7-3, 8-1, 8-2, 30-3, C-111, C-205, IM-7 A).
 * 잠금 순서: 언제나 회원 행을 먼저 배타 잠금한 뒤 로그인 계정·토큰 행을 잡는다. 비밀번호 변경·탈퇴·주문과 같은 순서라 교착이 나지 않는다 (STB-49).
 * 실패 횟수·잠금·재사용 감지 폐기는 오류를 돌려줘도 남아야 하므로 BusinessException에서 되돌리지 않는다.
 */
@Service
public class AuthService {

    /** 로그인·재발급을 허용하는 상태: 정상, 탈퇴 유예(유예 중에는 탈퇴 조회·철회만 쓰게 각 기능이 막는다, C-184). */
    static final Set<String> LOGIN_ALLOWED = Set.of("ACTIVE", "WITHDRAWAL_PENDING");

    private final MemberMapper members;
    private final com.shop.member.mapper.MemberAccountMapper accountMapper;
    private final LoginAccountMapper accounts;
    private final DeviceSessionMapper sessions;
    private final Hasher hasher;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final MemberPolicy props;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    /** 없는 이메일에도 해시 비교를 한 번 해서 응답 시간으로 가입 여부를 알 수 없게 한다. */
    private final String dummyHash;

    public AuthService(MemberMapper members, com.shop.member.mapper.MemberAccountMapper accountMapper, LoginAccountMapper accounts, DeviceSessionMapper sessions, Hasher hasher,
                       PasswordEncoder passwords, JwtService jwt, MemberPolicy props, Clock clock) {
        this.members = members;
        this.accountMapper = accountMapper;
        this.accounts = accounts;
        this.sessions = sessions;
        this.hasher = hasher;
        this.passwords = passwords;
        this.jwt = jwt;
        this.props = props;
        this.clock = clock;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public AuthTokens login(String email, String password, String salesChannelCd, String deviceIdentifier, String ip) {
        Long memberId = members.findIdByEmailHashes(hasher.hmacAllVersions(Normalize.email(email)));
        if (memberId != null) accountMapper.lockMember(memberId);
        LoginAccountRow acc = memberId == null ? null : accounts.findEmailAccountForUpdate(memberId);
        if (acc == null) {
            passwords.matches(password, dummyHash);
            throw loginFailed();
        }
        if (acc.getLoginLockedAt() != null)
            throw new BusinessException(ErrorCode.LOGIN_LOCKED, "로그인이 잠겼습니다. 본인인증으로 잠금을 해제하세요.");
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            if (!passwords.matches(password, acc.getPasswordHash())) {
                int cnt = acc.getConsecutiveLoginFailureCnt() + 1;
                acc.setConsecutiveLoginFailureCnt(cnt).setLoginLockedAt(cnt >= props.loginFailLockCount() ? now : null);
                accounts.recordFailure(acc);
                if (acc.getLoginLockedAt() != null)
                    throw new BusinessException(ErrorCode.LOGIN_LOCKED, "로그인이 잠겼습니다. 본인인증으로 잠금을 해제하세요.");
                throw loginFailed();
            }
            requireLoginAllowed(memberId);
            acc.setLastLoginAt(now);
            if (passwords.upgradeEncoding(acc.getPasswordHash())) acc.setPasswordHash(passwords.encode(password));
            accounts.recordSuccess(acc);
            return startSession(memberId, salesChannelCd, deviceIdentifier, ip, now);
        }
    }

    /**
     * 로그인 수단 확인이 끝난 회원의 세션 시작 (이메일 로그인, 소셜 로그인 구현 IM-925 A 공통): 상태 확인 → 최근 로그인 → 기기 행 → 새 토큰 계열.
     * 호출자는 로그인 계정 행보다 회원 행을 먼저 잠가 둔다. 호출자 트랜잭션 안에서, 행위자는 그 회원으로 연 상태여야 한다.
     */
    public AuthTokens startSession(long memberId, String salesChannelCd, String deviceIdentifier, String ip, LocalDateTime now) {
        requireLoginAllowed(memberId);
        members.updateLastLogin(new MemberDetailRow().setMemberId(memberId).setLastLoginAt(now).setLastLoginChannelCd(salesChannelCd));
        members.touchActivity(new MemberRow().setMemberId(memberId).setLastActivityAt(now));
        DeviceSessionRow device = sessions.findDevice(memberId, deviceIdentifier);
        if (device == null) {
            device = new DeviceSessionRow().setMemberId(memberId).setDeviceIdentifierVal(deviceIdentifier).setSalesChannelCd(salesChannelCd)
                    .setLastAccessedAt(now).setOsNotificationAllowedYn("N").setBiometricRegisteredYn("N");
            sessions.insertDevice(device);
        } else {
            sessions.touchDevice(device.setLastAccessedAt(now).setSalesChannelCd(salesChannelCd));
        }
        return issue(memberId, device.getDeviceSessionId(), UUID.randomUUID().toString(), ip, now);
    }

    private void requireLoginAllowed(long memberId) {
        MemberRow m = members.findMember(memberId);
        if (!LOGIN_ALLOWED.contains(m.getMemberStatusCd()))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "로그인할 수 없는 회원 상태입니다: " + m.getMemberStatusCd());
    }

    /**
     * 재발급 (7-3, C-111 B): 조건부 UPDATE로 한 요청만 회전시킨다. 회전된 토큰이 다시 오면 회전 뒤 허용 간격 안이면 재시도 오류,
     * 그보다 늦으면 재사용(탈취)으로 보고 같은 계열을 모두 폐기한다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthTokens refresh(String refreshToken, String ip) {
        accountMapper.lockMember(findToken(refreshToken).getMemberId());
        DeviceSessionRow t = findToken(refreshToken);   // 잠그기를 기다리는 동안 비밀번호 변경·탈퇴가 폐기했을 수 있어 다시 읽는다
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(t.getMemberId()))) {
            if (t.getRefreshTokenRevokedAt() != null || !t.getRefreshTokenExpiresAt().isAfter(now)) throw tokenInvalid();
            if (t.getRefreshTokenRotatedAt() != null || sessions.rotate(new DeviceSessionRow().setDeviceSessionId(t.getDeviceSessionId()).setRefreshTokenRotatedAt(now)) == 0) {
                DeviceSessionRow cur = sessions.findTokenByHash(t.getRefreshTokenHash());
                if (cur.getRefreshTokenRevokedAt() == null && cur.getRefreshTokenRotatedAt() != null
                        && !cur.getRefreshTokenRotatedAt().plus(props.refreshReuseGrace()).isBefore(now))
                    throw new BusinessException(ErrorCode.REFRESH_RETRY, "동시에 재발급을 요청했습니다. 잠시 뒤 다시 시도하세요.");
                sessions.revokeFamily(t.getRefreshTokenFamilyIdentifierVal(), "REUSE_DETECTED", now, new DeviceSessionRow());
                throw tokenInvalid();
            }
            MemberRow m = members.findMember(t.getMemberId());
            if (!LOGIN_ALLOWED.contains(m.getMemberStatusCd()))
                throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "로그인할 수 없는 회원 상태입니다: " + m.getMemberStatusCd());
            members.touchActivity(new MemberRow().setMemberId(t.getMemberId()).setLastActivityAt(now));
            sessions.touchDevice(new DeviceSessionRow().setDeviceSessionId(t.getParentDeviceSessionId()).setLastAccessedAt(now));
            return issue(t.getMemberId(), t.getParentDeviceSessionId(), t.getRefreshTokenFamilyIdentifierVal(), ip, now);
        }
    }

    /** 본인을 다시 확인한 기기에 새 로그인을 준다 (비밀번호 변경). 부른 트랜잭션에서 함께 저장한다 */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public AuthTokens newSession(long memberId, long deviceRowId, String ip, LocalDateTime now) {
        return issue(memberId, deviceRowId, UUID.randomUUID().toString(), ip, now);
    }

    /** 로그아웃: 이 기기 토큰 계열을 폐기한다(LOGOUT). 없는 토큰이어도 성공으로 본다. */
    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return;
        DeviceSessionRow t = sessions.findTokenByHash(Hasher.sha256(refreshToken));
        if (t == null) return;
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(t.getMemberId()))) {
            sessions.revokeFamily(t.getRefreshTokenFamilyIdentifierVal(), "LOGOUT", now(), new DeviceSessionRow());
        }
    }

    private DeviceSessionRow findToken(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) throw tokenInvalid();
        DeviceSessionRow t = sessions.findTokenByHash(Hasher.sha256(refreshToken));
        if (t == null) throw tokenInvalid();
        return t;
    }

    private AuthTokens issue(long memberId, long deviceRowId, String family, String ip, LocalDateTime now) {
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        LocalDateTime exp = now.plus(props.refreshTokenTtl());
        sessions.insertToken(new DeviceSessionRow().setMemberId(memberId).setParentDeviceSessionId(deviceRowId)
                .setRefreshTokenHash(Hasher.sha256(token)).setRefreshTokenFamilyIdentifierVal(family).setRefreshTokenIssuedAt(now).setRefreshTokenExpiresAt(exp).setRefreshTokenIssuedIp(ip));
        JwtService.IssuedToken access = jwt.issue(TokenAudience.MEMBER, memberId, deviceRowId, family);
        com.shop.member.domain.AccountRows.GuardState g = accountMapper.findGuardState(memberId, null, null);
        return new AuthTokens(access.value(), access.expiresAt(), token, exp.atZone(ZoneId.of("Asia/Seoul")).toInstant(),
                g != null && "Y".equals(g.identityReverificationRequiredYn));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException loginFailed() {
        return new BusinessException(ErrorCode.LOGIN_FAILED, "이메일 또는 비밀번호가 맞지 않습니다.");
    }

    private static BusinessException tokenInvalid() {
        return new BusinessException(ErrorCode.REFRESH_TOKEN_INVALID, "다시 로그인하세요.");
    }
}
