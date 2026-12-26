package com.shop.admin.service;

import com.shop.admin.AdminPolicy;
import com.shop.admin.domain.AdminSessionRow;
import com.shop.admin.domain.AdminUserRow;
import com.shop.admin.domain.AccessRightChangeHistRow;
import com.shop.admin.domain.VerificationCodeRow;
import com.shop.admin.mapper.AdminMapper;
import com.shop.admin.service.AccessLogWriter.Request;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 관리자 로그인 (구현 결정 IM-114 A~IM-117 A, AD-5 A·AD-6 A·AD-15 A·AD-16 A).
 * <ol>
 *   <li>로그인: 로그인 ID로 계정 행을 잠그고 비밀번호를 확인한 뒤 세션 행(2차 인증 전)을 만들고 인증번호를 문자로 보낸다.</li>
 *   <li>2차 인증: 인증번호를 조건부 UPDATE로 확인하고 세션의 2차 인증 완료 일시를 채운다. 실패 수 0, 마지막 로그인 일시.</li>
 *   <li>비밀번호 실패와 인증번호 실패를 같은 연속 실패 수로 세고, 기준에 닿으면 같은 문장에서 잠금·열린 세션 종료·권한 변경 이력 (AD-6 A, AD-15 A, AD-19 A).</li>
 *   <li>첫 로그인(대기)·만료면 비밀번호 변경 전에는 다른 API를 쓸 수 없고, 바꾸면 대기 → 사용 (AD-5 A).</li>
 * </ol>
 * 실패 수·잠금은 오류를 돌려줘도 남아야 하므로 BusinessException에서 되돌리지 않는다. 접속 기록도 같은 트랜잭션에 남는다 (STB-113).
 */
@Service
public class AdminAuthService {

    static final Set<String> LOGIN_ALLOWED = Set.of("ACTIVE", "PENDING");
    private static final Pattern JSON_STR = Pattern.compile("\"([^\"]+)\"");

    public record LoginResult(String sessionToken, long adminSessionId, boolean passwordChangeRequired) {}

    private final AdminMapper mapper;
    private final AccessLogWriter log;
    private final NotificationService notifications;   // 인증번호·임시 비밀번호 문자 (구현 IM-233 A, 전에는 SmsSender)
    private final PasswordEncoder passwords;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final AdminPolicy props;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    /** 없는 로그인 ID에도 해시 비교를 한 번 해서 응답 시간으로 계정 유무를 알 수 없게 한다 */
    private final String dummyHash;

    public AdminAuthService(AdminMapper mapper, AccessLogWriter log, NotificationService notifications, PasswordEncoder passwords, FieldCipher cipher,
                            Hasher hasher, AdminPolicy props, Clock clock) {
        this.mapper = mapper;
        this.log = log;
        this.notifications = notifications;
        this.passwords = passwords;
        this.cipher = cipher;
        this.hasher = hasher;
        this.props = props;
        this.clock = clock;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public LoginResult login(String loginId, String password, Request req) {
        LocalDateTime now = now();
        AdminUserRow u = loginId == null ? null : mapper.lockUserByLoginId(loginId);
        if (u == null) {
            passwords.matches(password == null ? "" : password, dummyHash);
            log.write("LOGIN_FAILURE", null, loginId, null, req, "UNKNOWN_LOGIN_ID", now);
            throw loginFailed();
        }
        if ("RETIRED".equals(u.adminUserStatusCd)) {
            passwords.matches(password == null ? "" : password, dummyHash);
            log.write("LOGIN_FAILURE", u.adminUserId, loginId, null, req, "ACCOUNT_INACTIVE", now);
            throw loginFailed();
        }
        if (!LOGIN_ALLOWED.contains(u.adminUserStatusCd)) {
            log.write("LOGIN_FAILURE", u.adminUserId, loginId, null, req, "ACCOUNT_LOCKED", now);
            throw locked();
        }
        if (password == null || !passwords.matches(password, u.passwordHash)) {
            boolean nowLocked = fail(u, now);
            log.write("LOGIN_FAILURE", u.adminUserId, loginId, null, req, "WRONG_PASSWORD", now);
            throw nowLocked ? locked() : loginFailed();
        }
        if (u.mobilePhoneNumberEnc == null) {
            log.write("LOGIN_FAILURE", u.adminUserId, loginId, null, req, "ACCOUNT_INACTIVE", now);
            throw new BusinessException(ErrorCode.ADMIN_PHONE_MISSING, "휴대폰 번호가 없어 2차 인증을 할 수 없습니다. 계정 관리자에게 문의하세요.");
        }
        try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(u.adminUserId))) {
            sendCode(u, now);
            byte[] raw = new byte[32];
            random.nextBytes(raw);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            AdminSessionRow s = new AdminSessionRow();
            s.adminUserId = u.adminUserId;
            s.sessionTokenHash = Hasher.sha256(token);
            s.issuedAt = now;
            s.absoluteExpiresAt = now.plus(props.sessionAbsoluteTimeout());
            s.lastActivityAt = now;
            s.loginIp = req.ip();
            s.userAgentVal = req.ua();
            mapper.insertSession(s);
            log.write("LOGIN_SUCCESS", u.adminUserId, loginId, s.adminSessionId, req, null, now);
            return new LoginResult(token, s.adminSessionId, passwordChangeRequired(u.adminUserStatusCd, u.passwordChangedAt, now));
        }
    }

    /** 인증번호 다시 보내기 (SY-17 A). 2차 인증 전 세션만 (보안 설정이 막음) */
    @Transactional
    public void resend(long adminUserId) {
        LocalDateTime now = now();
        AdminUserRow u = mapper.lockUser(adminUserId);
        if (u == null || !LOGIN_ALLOWED.contains(u.adminUserStatusCd)) throw locked();
        if (u.mobilePhoneNumberEnc == null) throw new BusinessException(ErrorCode.ADMIN_PHONE_MISSING, "휴대폰 번호가 없습니다.");
        sendCode(u, now);
    }

    /** 2차 인증 (AD-16 A). 이미 마친 세션이면 아무것도 하지 않는다 */
    @Transactional(noRollbackFor = BusinessException.class)
    public void verifyMfa(long adminSessionId, long adminUserId, String code, Request req) {
        LocalDateTime now = now();
        AdminUserRow u = mapper.lockUser(adminUserId);
        AdminSessionRow s = mapper.lockSession(adminSessionId);
        if (s == null || s.endedAt != null || s.adminUserId != adminUserId) throw new BusinessException(ErrorCode.UNAUTHORIZED, "다시 로그인하세요.");
        if (s.secondFactorVerifiedAt != null) return;
        if (!LOGIN_ALLOWED.contains(u.adminUserStatusCd)) {
            endSession(s.adminSessionId, "ACCOUNT_DEACTIVATED", now);
            throw locked();
        }
        VerificationCodeRow c = mapper.lockLatestOpenCode(adminUserId);
        if (c == null || !c.expiresAt.isAfter(now)) {
            if (c != null) mapper.invalidateCode(c, "EXPIRED", now);
            log.write("MFA_FAILURE", adminUserId, u.loginId, adminSessionId, req, "MFA_CODE_EXPIRED", now);
            throw new BusinessException(ErrorCode.ADMIN_MFA_EXPIRED, "인증번호가 만료됐습니다. 다시 받아 주세요.");
        }
        byte[] h = code == null ? null : hasher.hmac(c.hashKeyVer, code.trim());
        if (h != null && Arrays.equals(h, c.verificationCodeHash)) {
            try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(adminUserId))) {
                c.verificationCodeHash = h;
                if (mapper.verifyCode(c, now) != 1) throw new BusinessException(ErrorCode.ADMIN_MFA_EXPIRED, "인증번호가 만료됐습니다. 다시 받아 주세요.");
                AdminSessionRow v = new AdminSessionRow();
                v.adminSessionId = adminSessionId;
                v.secondFactorVerifiedAt = now;
                mapper.verifySessionSecondFactor(v);
                AdminUserRow ok = new AdminUserRow();
                ok.adminUserId = adminUserId;
                ok.lastLoginAt = now;
                mapper.recordLoginSuccess(ok);
            }
            log.write("MFA_SUCCESS", adminUserId, u.loginId, adminSessionId, req, null, now);
            return;
        }
        mapper.recordCodeFailure(c, now);
        boolean nowLocked = fail(u, now);
        log.write("MFA_FAILURE", adminUserId, u.loginId, adminSessionId, req, "MFA_CODE_MISMATCH", now);
        if (nowLocked) throw locked();
        throw new BusinessException(ErrorCode.ADMIN_MFA_INVALID, "인증번호가 맞지 않습니다.");
    }

    /** 비밀번호 변경 (AD-5 A, AD-24 A): 지금 비밀번호 확인, 작성 규칙, 지금 + 최근 n개 재사용 금지. 대기 계정은 사용으로 */
    @Transactional
    public void changePassword(long adminUserId, String current, String next) {
        changePassword(adminUserId, null, current, next);
    }

    @Transactional
    public String changePassword(long adminUserId, Long adminSessionId, String current, String next) {
        LocalDateTime now = now();
        AdminUserRow u = mapper.lockUser(adminUserId);
        if (u == null || !LOGIN_ALLOWED.contains(u.adminUserStatusCd)) throw locked();
        AdminSessionRow currentSession = adminSessionId == null ? null : mapper.lockSession(adminSessionId);
        if (adminSessionId != null && (currentSession == null || currentSession.adminUserId != adminUserId
                || currentSession.endedAt != null || currentSession.secondFactorVerifiedAt == null
                || !currentSession.absoluteExpiresAt.isAfter(now)
                || !currentSession.lastActivityAt.plus(props.sessionIdleTimeout()).isAfter(now)))
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "다시 로그인하세요.");
        if (current == null || !passwords.matches(current, u.passwordHash))
            throw new BusinessException(ErrorCode.ADMIN_PASSWORD_MISMATCH, "지금 비밀번호가 맞지 않습니다.");
        List<String> v = PasswordRules.violations(next, u.loginId, props);
        List<String> prev = new ArrayList<>();
        if (u.previousPasswordHashJson != null) {
            Matcher m = JSON_STR.matcher(u.previousPasswordHashJson);
            while (m.find()) prev.add(m.group(1));
        }
        if (v.isEmpty() && (passwords.matches(next, u.passwordHash)
                || prev.stream().limit(props.passwordHistoryCount()).anyMatch(h -> safeMatches(next, h))))
            v.add("지금 비밀번호와 최근 " + props.passwordHistoryCount() + "개는 다시 쓸 수 없음");
        if (!v.isEmpty()) throw new BusinessException(ErrorCode.ADMIN_PASSWORD_RULE, "비밀번호 규칙: " + String.join(", ", v));
        List<String> hist = new ArrayList<>();
        hist.add(u.passwordHash);
        hist.addAll(prev);
        AdminUserRow w = new AdminUserRow();
        w.adminUserId = adminUserId;
        w.passwordHash = passwords.encode(next);
        w.passwordChangedAt = now;
        w.previousPasswordHashJson = "[" + String.join(", ", hist.stream().limit(props.passwordHistoryCount()).map(h -> "\"" + h + "\"").toList()) + "]";
        w.expectStatusCd = u.adminUserStatusCd;
        w.adminUserStatusCd = "ACTIVE";
        w.statusChangedAt = "PENDING".equals(u.adminUserStatusCd) ? now : u.statusChangedAt;
        try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(adminUserId))) {
            if (mapper.changePassword(w) != 1) throw locked();
            mapper.endOpenSessions(adminUserId, "FORCED_TERMINATION", now, new AdminSessionRow());
            if (currentSession == null) return null;
            byte[] raw = new byte[32];
            random.nextBytes(raw);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            AdminSessionRow renewed = new AdminSessionRow();
            renewed.adminUserId = adminUserId;
            renewed.sessionTokenHash = Hasher.sha256(token);
            renewed.issuedAt = now;
            renewed.absoluteExpiresAt = currentSession.absoluteExpiresAt;
            renewed.lastActivityAt = now;
            renewed.loginIp = currentSession.loginIp;
            renewed.userAgentVal = currentSession.userAgentVal;
            mapper.insertSession(renewed);
            renewed.secondFactorVerifiedAt = now;
            mapper.verifySessionSecondFactor(renewed);
            return token;
        }
    }

    /** 로그아웃: 세션 종료 LOGOUT + 접속 기록 */
    @Transactional
    public void logout(long adminSessionId, long adminUserId, String loginId, Request req) {
        LocalDateTime now = now();
        try (ActorContext.Scope ignored = ActorContext.open(Actor.admin(adminUserId))) {
            endSession(adminSessionId, "LOGOUT", now);
        }
        log.write("LOGOUT", adminUserId, loginId, adminSessionId, req, null, now);
    }

    static boolean passwordChangeRequired(String statusCd, LocalDateTime changedAt, LocalDateTime now, AdminPolicy p) {
        return "PENDING".equals(statusCd) || changedAt == null || !changedAt.plus(p.passwordExpirePeriod()).isAfter(now);
    }

    private boolean passwordChangeRequired(String statusCd, LocalDateTime changedAt, LocalDateTime now) {
        return passwordChangeRequired(statusCd, changedAt, now, props);
    }

    private boolean safeMatches(String raw, String hash) {
        try {
            return passwords.matches(raw, hash);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 실패 1회. 기준에 닿아 잠기면 열린 세션을 끊고 권한 변경 이력(자동 잠금, 처리 관리자 NULL)을 남긴다. 잠겼으면 true */
    private boolean fail(AdminUserRow u, LocalDateTime now) {
        mapper.recordFailure(u, props.loginFailLimit(), now);
        if (u.consecutiveAuthenticationFailureCnt + 1 < props.loginFailLimit()) return false;
        AdminSessionRow audit = new AdminSessionRow();
        mapper.endOpenSessions(u.adminUserId, "ACCOUNT_DEACTIVATED", now, audit);
        AccessRightChangeHistRow h = new AccessRightChangeHistRow();
        h.accessRightChangeTypeCd = "ACCOUNT_LOCKED";
        h.processedAt = now;
        h.targetAdminUserId = u.adminUserId;
        h.beforeValueJson = "{\"status\": \"" + u.adminUserStatusCd + "\"}";
        h.afterValueJson = "{\"status\": \"LOCKED\", \"lockReason\": \"FAILED_ATTEMPT_LIMIT\"}";
        h.accessRightChangeReasonCd = "FAILED_ATTEMPT_LIMIT";
        mapper.insertPermissionChangeHist(h);
        return true;
    }

    /** 인증번호 발급·발송 (SY-16 A, SY-17 A, SY-47 A): 다시 보내기 간격·하루 발송 수, 남은 번호 무효(RESENT), 번호 원문은 저장하지 않음 */
    private void sendCode(AdminUserRow u, LocalDateTime now) {
        String phone = cipher.decryptToString(u.mobilePhoneNumberEnc).replaceAll("[^0-9]", "");
        String ver = hasher.currentVersion();
        byte[] recipient = hasher.hmac(ver, phone);
        LocalDateTime last = mapper.findLastSentAt(recipient);
        if (last != null && last.plus(props.resendMinInterval()).isAfter(now))
            throw new BusinessException(ErrorCode.VERIFICATION_TOO_SOON, "잠시 뒤 다시 요청하세요.");
        if (mapper.countSentSince(recipient, now.minusHours(24)) >= props.dailySendLimit())
            throw new BusinessException(ErrorCode.VERIFICATION_DAILY_LIMIT, "오늘 받을 수 있는 인증번호 수를 넘었습니다.");
        mapper.invalidateOpenCodes(u.adminUserId, "RESENT", now, new VerificationCodeRow());
        String code = String.format("%06d", random.nextInt(1_000_000));
        VerificationCodeRow c = new VerificationCodeRow();
        c.verificationPurposeCd = "ADMIN_LOGIN";
        c.verificationChannelCd = "SMS";
        c.verificationTargetTypeCd = "ADMIN";
        c.targetId = u.adminUserId;
        c.recipientHash = recipient;
        c.recipientEnc = u.mobilePhoneNumberEnc;
        c.hashKeyVer = ver;
        c.verificationCodeHash = hasher.hmac(ver, code);
        c.expiresAt = now.plus(props.verificationExpiry());
        c.attemptLimitCnt = props.verificationAttemptLimit();
        mapper.insertVerificationCode(c);
        notifications.sendVerificationCode(Recipient.admin(u.adminUserId), "SMS", phone, c.verificationCodeId, code);   // 커밋 뒤 바로 업체 호출 (SY-47 A, IM-233 A)
    }

    private void endSession(long adminSessionId, String reason, LocalDateTime now) {
        AdminSessionRow e = new AdminSessionRow();
        e.adminSessionId = adminSessionId;
        e.endedAt = now;
        e.sessionEndReasonCd = reason;
        mapper.endSession(e);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static BusinessException loginFailed() {
        return new BusinessException(ErrorCode.ADMIN_LOGIN_FAILED, "로그인 ID 또는 비밀번호가 맞지 않습니다.");
    }

    private static BusinessException locked() {
        return new BusinessException(ErrorCode.ADMIN_LOCKED, "계정이 잠겼습니다. 계정 관리자에게 문의하세요.");
    }
}
