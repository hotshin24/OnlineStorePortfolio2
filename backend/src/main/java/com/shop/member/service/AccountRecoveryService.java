package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.history.DataChangeLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.AccountRows.EmailAccount;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.domain.AccountRows.Write;
import com.shop.member.domain.IdentityVerificationLogRow;
import com.shop.member.domain.MemberDetailRow;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.member.mapper.MemberMapper;
import com.shop.notification.service.NotificationService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 계정 찾기 (정책명세 계정 복구 조, 30-1~30-3, C-294~C-296, 구현 IM-369 A~IM-374 A).
 * 아이디 찾기·잠금 해제·본인인증 재설정은 SHOP_IDV 쿠키의 결과를 목적과 회원으로 확인한 뒤 같은 트랜잭션에서 한 번만 쓴다.
 * 링크 재설정은 이메일 행의 토큰 해시(SHA-256)와 만료 일시를 쓴다. 잠금 순서는 회원 행 → 이메일 로그인 행.
 */
@Service
public class AccountRecoveryService {

    /** 아이디 찾기·재설정을 받는 회원 상태 (구현 IM-369 A: 정상·정지·탈퇴 유예) */
    static final Set<String> FINDABLE = Set.of("ACTIVE", "SUSPENDED", "WITHDRAWAL_PENDING");
    private static final DateTimeFormatter KEY_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final MemberAccountMapper mapper;
    private final MemberMapper members;
    private final IdentityVerificationService idv;
    private final MemberPasswordPolicy policy;
    private final PasswordEncoder passwords;
    private final NotificationService notifications;
    private final DataChangeLog changes;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final MemberPolicy props;
    private final Clock clock;
    private final com.shop.member.mapper.LoginAccountMapper logins;
    private final SecureRandom random = new SecureRandom();

    public AccountRecoveryService(MemberAccountMapper mapper, MemberMapper members, IdentityVerificationService idv, MemberPasswordPolicy policy,
                                  PasswordEncoder passwords, NotificationService notifications, DataChangeLog changes, FieldCipher cipher,
                                  Hasher hasher, MemberPolicy props, Clock clock, com.shop.member.mapper.LoginAccountMapper logins) {
        this.mapper = mapper;
        this.members = members;
        this.idv = idv;
        this.policy = policy;
        this.passwords = passwords;
        this.notifications = notifications;
        this.changes = changes;
        this.cipher = cipher;
        this.hasher = hasher;
        this.props = props;
        this.clock = clock;
        this.logins = logins;
    }

    // ------------------------------------------------------------------ 아이디 찾기 (30-1, 구현 IM-369 A)

    @Transactional
    public FoundEmail findEmail(IdentityTicket t) {
        IdentityVerificationLogRow row = idv.usable(t, IdentityVerificationService.FIND_EMAIL, null);
        Long memberId = members.findIdByCiHash(row.getCiHash());
        MemberState m = memberId == null ? null : mapper.findMember(memberId);
        if (m == null || !FINDABLE.contains(m.memberStatusCd)) {
            idv.consume(row, IdentityVerificationService.FIND_EMAIL, null);
            return new FoundEmail(false, null, null);
        }
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            idv.consume(row, IdentityVerificationService.FIND_EMAIL, memberId);
        }
        MemberDetailRow d = members.findDetail(memberId);
        return new FoundEmail(true, MemberQueryService.maskEmail(cipher.decryptToString(d.getEmailEnc())), m.joinedAt.toLocalDate());
    }

    public record FoundEmail(boolean found, String maskedEmail, LocalDate joinedAt) {}

    // ------------------------------------------------------------------ 잠금 해제 (30-3, 구현 IM-370 A)

    @Transactional
    public void unlock(IdentityTicket t) {
        IdentityVerificationLogRow row = idv.usable(t, IdentityVerificationService.UNLOCK_LOGIN, null);
        long memberId = memberByCi(row);
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            idv.consume(row, IdentityVerificationService.UNLOCK_LOGIN, memberId);
            mapper.lockMember(memberId);
            EmailAccount acc = mapper.lockEmailAccount(memberId);
            if (acc == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "이메일 로그인 계정이 없습니다.");
            mapper.unlockLogin(acc.loginAccountId, new Write());
        }
    }

    // ------------------------------------------------------------------ 재설정: 이메일 링크 (6-3 C, C-295 A, 구현 IM-371 A·IM-372 A)

    /**
     * 링크 보내기: 이메일 행이 있으면 토큰을 덮어쓰고 메일을 보낸다(대기열 없이 커밋 뒤 바로, NT-57 A). 가입하지 않은 이메일이거나
     * 60초 안에 다시 요청하면 아무것도 하지 않는다. 결과를 알리지 않으려고 언제나 정상 끝난다.
     */
    @Transactional
    public void requestLink(String email) {
        String e = Normalize.email(email);
        if (e == null || e.isBlank()) return;
        Long memberId = members.findIdByEmailHashes(hasher.hmacAllVersions(e));
        if (memberId == null) return;
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            MemberState m = mapper.lockMember(memberId);
            if (m == null || !AuthService.LOGIN_ALLOWED.contains(m.memberStatusCd)) return;
            EmailAccount acc = mapper.lockEmailAccount(memberId);
            if (acc == null) return;
            if (acc.passwordResetTokenExpiresAt != null
                    && acc.passwordResetTokenExpiresAt.minus(props.passwordReset().linkValidity()).plus(props.passwordReset().resendInterval()).isAfter(now))
                return;
            byte[] raw = new byte[32];
            random.nextBytes(raw);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            LocalDateTime expires = now.plus(props.passwordReset().linkValidity());
            mapper.setResetToken(acc.loginAccountId, Hasher.sha256(token), expires, new Write());
            notifications.sendPasswordResetLink(memberId, e, acc.loginAccountId + ":" + now.format(KEY_TIME),
                    props.passwordReset().url() + "#token=" + token, expires.format(HM));
        }
    }

    /** 링크로 재설정: 토큰 해시로 회원을 찾고 회원 행 → 이메일 행을 잠근 뒤 토큰·만료를 다시 본다. 잠금은 그대로 (C-296 B). */
    @Transactional
    public void confirmLink(String token, String newPassword) {
        if (token == null || token.isBlank()) throw tokenInvalid();
        byte[] hash = Hasher.sha256(token);
        Long memberId = mapper.findMemberIdByResetToken(hash);
        if (memberId == null) throw tokenInvalid();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            MemberState m = mapper.lockMember(memberId);
            EmailAccount acc = mapper.lockEmailAccount(memberId);
            LocalDateTime now = now();
            if (acc == null || acc.passwordResetTokenHash == null || !Arrays.equals(acc.passwordResetTokenHash, hash)
                    || !acc.passwordResetTokenExpiresAt.isAfter(now)) throw tokenInvalid();
            reset(m, acc, newPassword, false, now);
        }
    }

    // ------------------------------------------------------------------ 재설정: 본인인증 (30-2, C-296 B, 구현 IM-372 A)

    @Transactional
    public void resetByIdentity(IdentityTicket t, String newPassword) {
        IdentityVerificationLogRow row = idv.usable(t, IdentityVerificationService.RESET_PASSWORD, null);
        long memberId = memberByCi(row);
        try (ActorContext.Scope ignored = ActorContext.open(Actor.member(memberId))) {
            idv.consume(row, IdentityVerificationService.RESET_PASSWORD, memberId);
            MemberState m = mapper.lockMember(memberId);
            EmailAccount acc = mapper.lockEmailAccount(memberId);
            if (acc == null) {
                addEmailLogin(m, newPassword, now());   // 소셜만 쓰던 회원: 이메일 로그인 수단을 더해 계정을 되찾는다 (30-5, 구현 IM-925 A 반영 해석)
                return;
            }
            reset(m, acc, newPassword, true, now());
        }
    }

    /**
     * 재설정 공통 (C-296 B): 작성 규칙, 지금·직전과 다를 것 → 직전 해시 보관·새 해시·토큰 2칸 NULL·실패 0·(본인인증이면) 잠금 해제
     * → 그 회원의 모든 토큰 계열 폐기(PASSWORD_RESET) → 데이터 변경 로그에 사실만.
     */
    private void reset(MemberState m, EmailAccount acc, String newPassword, boolean unlock, LocalDateTime now) {
        if (m == null || !AuthService.LOGIN_ALLOWED.contains(m.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "비밀번호를 재설정할 수 없는 회원 상태입니다.");
        MemberDetailRow d = members.findDetail(m.memberId);
        policy.check(newPassword, cipher.decryptToString(d.getEmailEnc()));
        if (passwords.matches(newPassword, acc.passwordHash) || (acc.previousPasswordHash != null && passwords.matches(newPassword, acc.previousPasswordHash)))
            throw new BusinessException(ErrorCode.PASSWORD_REUSED, "지금이나 직전 비밀번호는 다시 쓸 수 없습니다.");
        mapper.resetPassword(acc.loginAccountId, passwords.encode(newPassword), acc.passwordHash, now,
                now.toLocalDate().plusDays(props.passwordChangeNoticeCycle().toDays()), unlock, new Write());
        mapper.revokeOtherDevices(m.memberId, null, "PASSWORD_RESET", now, new Write());
        Map<String, Object[]> c = new LinkedHashMap<>();
        c.put("PASSWORD_HASH", new Object[] {null, null});
        changes.record("MBR_LOGIN_ACCOUNT", acc.loginAccountId, c, "SCREEN", null, unlock ? "본인인증 재설정" : "링크 재설정", now);
    }

    private void addEmailLogin(MemberState m, String newPassword, LocalDateTime now) {
        if (m == null || !AuthService.LOGIN_ALLOWED.contains(m.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "비밀번호를 정할 수 없는 회원 상태입니다.");
        MemberDetailRow d = members.findDetail(m.memberId);
        policy.check(newPassword, cipher.decryptToString(d.getEmailEnc()));
        com.shop.member.domain.LoginAccountRow row = new com.shop.member.domain.LoginAccountRow().setMemberId(m.memberId).setLoginTypeCd("EMAIL")
                .setPasswordHash(passwords.encode(newPassword)).setPasswordChangedAt(now)
                .setPasswordChangeNextNoticeDt(now.toLocalDate().plusDays(props.passwordChangeNoticeCycle().toDays()));
        logins.insert(row);
        mapper.revokeOtherDevices(m.memberId, null, "PASSWORD_RESET", now, new Write());
        Map<String, Object[]> c = new LinkedHashMap<>();
        c.put("PASSWORD_HASH", new Object[] {null, null});
        changes.record("MBR_LOGIN_ACCOUNT", row.getLoginAccountId(), c, "SCREEN", null, "소셜 계정 분실: 이메일 로그인 추가", now);
    }

    private long memberByCi(IdentityVerificationLogRow row) {
        Long memberId = members.findIdByCiHash(row.getCiHash());
        if (memberId == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "가입 정보가 없습니다.");
        return memberId;
    }

    private static BusinessException tokenInvalid() {
        return new BusinessException(ErrorCode.PASSWORD_RESET_TOKEN_INVALID, "재설정 링크가 만료됐거나 이미 사용했습니다. 다시 요청하세요.");
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
