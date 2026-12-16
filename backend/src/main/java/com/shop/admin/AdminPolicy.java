package com.shop.admin;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 관리자 인증 정책값 (IM-122 A, 구현 IM-568 A). 정책값은 공통코드 ADMIN_POLICY·SYSTEM_POLICY에서 읽고(범위 CM-56 A),
 * 정책 키가 없는 값(쿠키 Secure, 임시 비밀번호 길이)은 {@link AdminProperties}.
 */
@Component
public class AdminPolicy {

    private final PolicyValues p;
    private final AdminProperties props;

    public AdminPolicy(PolicyValues p, AdminProperties props) {
        this.p = p;
        this.props = props;
    }

    /** LOGIN_FAIL_LIMIT (AD-6 A) */
    public int loginFailLimit() { return p.number(PolicyKey.ADMIN_LOGIN_FAIL_LIMIT); }

    /** PASSWORD_EXPIRE_PERIOD (AD-5 A) */
    public Duration passwordExpirePeriod() { return p.duration(PolicyKey.ADMIN_PASSWORD_EXPIRE_PERIOD); }

    /** PASSWORD_HISTORY_COUNT (AD-5 A) */
    public int passwordHistoryCount() { return p.number(PolicyKey.ADMIN_PASSWORD_HISTORY_COUNT); }

    /** PASSWORD_MIN_LENGTH (AD-24 A) */
    public int passwordMinLength() { return p.number(PolicyKey.ADMIN_PASSWORD_MIN_LENGTH); }

    /** PASSWORD_MIN_CHAR_TYPES (AD-24 A) */
    public int passwordMinCharTypes() { return p.number(PolicyKey.ADMIN_PASSWORD_MIN_CHAR_TYPES); }

    /** SESSION_IDLE_TIMEOUT (AD-15 A) */
    public Duration sessionIdleTimeout() { return p.duration(PolicyKey.ADMIN_SESSION_IDLE_TIMEOUT); }

    /** SESSION_ABSOLUTE_TIMEOUT (AD-15 A) */
    public Duration sessionAbsoluteTimeout() { return p.duration(PolicyKey.ADMIN_SESSION_ABSOLUTE_TIMEOUT); }

    /** VERIFICATION_EXPIRY_ADMIN_LOGIN (SY-16 A) */
    public Duration verificationExpiry() { return p.duration(PolicyKey.SYS_VERIFICATION_EXPIRY_ADMIN_LOGIN); }

    /** VERIFICATION_ATTEMPT_LIMIT_ADMIN_LOGIN (SY-16 A) */
    public int verificationAttemptLimit() { return p.number(PolicyKey.SYS_VERIFICATION_ATTEMPT_LIMIT_ADMIN_LOGIN); }

    /** VERIFICATION_RESEND_MIN_INTERVAL (SY-17 A) */
    public Duration resendMinInterval() { return p.duration(PolicyKey.SYS_VERIFICATION_RESEND_MIN_INTERVAL); }

    /** VERIFICATION_DAILY_SEND_LIMIT (SY-17 A) */
    public int dailySendLimit() { return p.number(PolicyKey.SYS_VERIFICATION_DAILY_SEND_LIMIT); }

    /** 세션·CSRF 쿠키 Secure (설정값, IM-123 A) */
    public boolean cookieSecure() { return props.cookieSecure(); }

    /** LONG_INACTIVE_LOCK_PERIOD (AD-6 A) */
    public Duration longInactiveLockPeriod() { return p.duration(PolicyKey.ADMIN_LONG_INACTIVE_LOCK_PERIOD); }

    /** RETIRED_PII_RETENTION_PERIOD: 퇴사일 + 이 기간이 파기 예정일 (0일, AD-27 A) */
    public Duration retiredContactRetention() { return p.duration(PolicyKey.ADMIN_RETIRED_PII_RETENTION_PERIOD); }

    /** 임시 비밀번호 길이 (IM-205 A). 정책값 최소 길이가 더 길면 그 길이 */
    public int temporaryPasswordLength() { return Math.max(props.temporaryPasswordLength(), passwordMinLength()); }

    /** PERMISSION_REVIEW_CYCLE 개월 (AD-25 A) */
    public int permissionReviewCycleMonths() { return p.number(PolicyKey.ADMIN_PERMISSION_REVIEW_CYCLE); }
}
