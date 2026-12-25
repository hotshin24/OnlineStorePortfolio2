package com.shop.member;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

/**
 * 회원 정책값 (구현 IM-568 A). 정책값은 공통코드 MEMBER_POLICY·SYSTEM_POLICY에서 읽고, 정책 키가 없는 값은 {@link MemberProperties}.
 * 이메일 변경 인증번호는 시스템 정책(SY-16 A, SY-17 A)의 이메일 변경 키를 쓴다.
 */
@Component
public class MemberPolicy {

    private final PolicyValues p;
    private final MemberProperties props;

    public MemberPolicy(PolicyValues p, MemberProperties props) {
        this.p = p;
        this.props = props;
    }

    /** 리프레시 토큰 수명 (REFRESH_TOKEN_VALID_PERIOD 14일, C-277 A·C-293 A) */
    public Duration refreshTokenTtl() { return p.duration(PolicyKey.MEMBER_REFRESH_TOKEN_VALID_PERIOD); }

    /** 회전 뒤 이 시간 안의 같은 토큰은 동시 요청 (REFRESH_TOKEN_REUSE_GRACE_PERIOD, C-111 B) */
    public Duration refreshReuseGrace() { return p.duration(PolicyKey.MEMBER_REFRESH_TOKEN_REUSE_GRACE); }

    /** 연속 실패 잠금 횟수 (LOGIN_FAIL_LOCK_COUNT, C-291 A) */
    public int loginFailLockCount() { return p.number(PolicyKey.MEMBER_LOGIN_FAIL_LOCK_COUNT); }

    /** 본인인증 결과 유효 시간 (IDENTITY_VERIFICATION_RESULT_VALID_PERIOD, C-108) */
    public Duration identityResultValidity() { return p.duration(PolicyKey.MEMBER_IDENTITY_RESULT_VALID_PERIOD); }

    /** 비밀번호 변경 안내 주기 (PASSWORD_CHANGE_NOTICE_CYCLE, 6-1) */
    public Duration passwordChangeNoticeCycle() { return p.duration(PolicyKey.MEMBER_PASSWORD_CHANGE_NOTICE_CYCLE); }

    /** 본인인증 업체 코드 (설정값, IM-549 A) */
    public String identityVendorCd() { return props.identityVendorCd(); }

    /** 탈퇴 철회 유예 (WITHDRAWAL_GRACE_PERIOD, 39-3, C-127) */
    public Duration withdrawalGracePeriod() { return p.duration(PolicyKey.MEMBER_WITHDRAWAL_GRACE_PERIOD); }

    /** 재가입 신규 혜택 제한 개월 (보유 사유 REJOIN_BENEFIT_RESTRICTION ATTR1, 39-2, C-128 B) */
    public int rejoinBenefitRestrictionMonths() { return p.number(PolicyKey.MEMBER_REJOIN_BENEFIT_RESTRICTION); }

    /** 이메일 변경 인증번호 (SYSTEM_POLICY 이메일 변경 키, 구현 IM-245 A) */
    public EmailChange emailChange() {
        return new EmailChange(p.duration(PolicyKey.SYS_VERIFICATION_EXPIRY_EMAIL_CHANGE), p.number(PolicyKey.SYS_VERIFICATION_ATTEMPT_LIMIT_EMAIL_CHANGE),
                p.duration(PolicyKey.SYS_VERIFICATION_RESEND_MIN_INTERVAL));
    }

    /** 회원 비밀번호 최소 길이 (PASSWORD_MIN_LENGTH, C-294 A) */
    public int passwordMinLength() { return p.number(PolicyKey.MEMBER_PASSWORD_MIN_LENGTH); }

    /** 재입고·발매 알림 신청 (3차 C-402 A, V101): 보낸 뒤 보관 일수, 보내지 않은 재입고 신청의 유효 일수, 회원당 개수, 입고 수량의 몇 배까지 보낼지 */
    public int restockSentRetentionDays() { return p.number(PolicyKey.MEMBER_RESTOCK_SENT_RETENTION); }
    public int restockRequestValidDays() { return p.number(PolicyKey.MEMBER_RESTOCK_REQUEST_VALID_PERIOD); }
    public int restockRequestMaxCount() { return p.number(PolicyKey.MEMBER_RESTOCK_REQUEST_MAX_COUNT); }
    public int restockSendMultiplier() { return p.number(PolicyKey.MEMBER_RESTOCK_SEND_MULTIPLIER); }

    /** 회원 태그 (3차 C-401 A, V305): 뗀 기록을 두는 일수, 조건이 돌아보는 구매 기간의 최대 일수 */
    public int tagReleasedRetentionDays() { return p.number(PolicyKey.MEMBER_TAG_RELEASED_RETENTION); }
    public int tagRuleMaxDays() { return p.number(PolicyKey.MEMBER_TAG_RULE_MAX_PERIOD); }

    /** 회원당 배송지 최대 개수 (C-64, 주소록 1차 C-311 A) */
    public int deliveryAddressMaxCount() { return p.number(PolicyKey.MEMBER_DELIVERY_ADDRESS_MAX_COUNT); }

    /** 취향 점수의 기준 (C-404 B). 기간, 반감, 주문 수를 관리자가 바꾸면 서버가 규칙 버전을 올린다 */
    public int preferencePeriodDays() { return p.number(PolicyKey.MEMBER_PREFERENCE_PERIOD); }
    public int preferenceHalfLifeDays() { return p.number(PolicyKey.MEMBER_PREFERENCE_HALF_LIFE); }
    public int preferenceHalfScoreOrders() { return p.number(PolicyKey.MEMBER_PREFERENCE_HALF_SCORE_ORDER_COUNT); }
    public int preferenceSelectedScore() { return p.number(PolicyKey.MEMBER_PREFERENCE_SELECTED_SCORE); }
    /** 찜 가격 인하 알림을 실제로 만드는가 (C-406 조건부 A). Flyway로만 켠다 */
    public boolean wishPriceDropSend() { return "Y".equals(p.text(PolicyKey.MEMBER_WISH_PRICE_DROP_SEND_YN)); }
    public Duration unsubscribeLinkValidity() { return p.duration(PolicyKey.MEMBER_UNSUBSCRIBE_LINK_VALID_PERIOD); }
    /** 임직원의 한 해 할인 한도. 그해 한도 행을 만들 때 복사한다 (C-331 조건부 A) */
    public int employeeAnnualDiscountLimit() { return p.number(PolicyKey.MEMBER_EMPLOYEE_ANNUAL_DISCOUNT_LIMIT); }
    public int employeeReverificationAlertDays() { return p.number(PolicyKey.MEMBER_EMPLOYEE_REVERIFICATION_ALERT_DAYS); }
    public Duration employeeEmailCodeValidity() { return p.duration(PolicyKey.SYS_VERIFICATION_EXPIRY_EMPLOYEE_EMAIL); }
    public int employeeEmailAttemptLimit() { return p.number(PolicyKey.SYS_VERIFICATION_ATTEMPT_LIMIT_EMPLOYEE_EMAIL); }
    /** 증빙 보관 연장: 한 번에 며칠, 모두 몇 번 (C-350 A) */
    public int evidenceExtensionMaxDays() { return p.number(PolicyKey.MEMBER_EVIDENCE_EXTENSION_MAX_DAYS); }
    public int evidenceExtensionMaxCount() { return p.number(PolicyKey.MEMBER_EVIDENCE_EXTENSION_MAX_COUNT); }
    public String preferenceRuleVer() { return p.text(PolicyKey.MEMBER_PREFERENCE_RULE_VER); }

    /** 영문·숫자·특수문자 중 최소 종류 수 (PASSWORD_MIN_CHAR_TYPES, C-294 A) */
    public int passwordMinCharTypes() { return p.number(PolicyKey.MEMBER_PASSWORD_MIN_CHAR_TYPES); }

    /** 비밀번호 재설정 링크 (유효 시간은 PASSWORD_RESET_LINK_VALID_PERIOD, C-295 A) */
    public PasswordReset passwordReset() {
        return new PasswordReset(p.duration(PolicyKey.MEMBER_PASSWORD_RESET_LINK_VALID_PERIOD), props.passwordReset().url(), props.passwordReset().resendInterval());
    }

    /** 동의 항목 → 문서 버전 (설정값, C-299 A) */
    public Map<String, String> termsVersions() { return props.termsVersions(); }

    /**
     * @param codeValidity   인증번호 유효 시간
     * @param attemptLimit   시도 한도
     * @param resendInterval 다시 보내기 간격
     */
    public record EmailChange(Duration codeValidity, int attemptLimit, Duration resendInterval) {}

    /**
     * @param linkValidity   링크 유효 시간
     * @param url            링크 앞부분
     * @param resendInterval 같은 계정에 다시 보내는 최소 간격
     */
    public record PasswordReset(Duration linkValidity, String url, Duration resendInterval) {}
}
