package com.shop.member;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 회원 인증 정책값. 값은 공통코드 회원 정책 그룹(MEMBER_POLICY)의 제안값이고, 공통코드 시드 Flyway 파일이 생기면 그 값을 읽게 바꾼다.
 *
 * @param refreshTokenTtl          리프레시 토큰 수명 [확인 필요: 정책값 없음, 14일 제안]
 * @param refreshReuseGrace        회전 뒤 이 시간 안의 같은 토큰은 동시 요청으로 보고 재시도 오류 (REFRESH_TOKEN_REUSE_GRACE_PERIOD 10초, C-111 B)
 * @param loginFailLockCount       연속 실패 잠금 횟수 (LOGIN_FAIL_LOCK_COUNT 5회)
 * @param identityResultValidity   본인인증 결과 유효 시간 (IDENTITY_VERIFICATION_RESULT_VALID_PERIOD 30분, C-108)
 * @param passwordChangeNoticeCycle 비밀번호 변경 안내 주기 (PASSWORD_CHANGE_NOTICE_CYCLE 90일, 6-1)
 * @param identityVendorCd         본인인증 업체 코드 (구현 IM-549 A, 시드 업체 21 DEMO_MOBILE_AUTH. 전에는 ID 1이라 테스트 데이터 21과 달랐음)
 * @param withdrawalGracePeriod    탈퇴 철회 유예 (WITHDRAWAL_GRACE_PERIOD 7일 = 7×24시간, 39-3, C-127)
 * @param rejoinBenefitRestrictionMonths 재가입 신규 혜택 제한 (REJOIN_BENEFIT_RESTRICTION 6개월, 39-2, C-128 B)
 * @param emailChange              이메일 변경 인증번호 (구현 IM-245 A, 정책값이 없어 설정값 [확인 필요])
 * @param passwordMinLength        회원 비밀번호 최소 길이 (PASSWORD_MIN_LENGTH 8, C-294 A, 구현 IM-374 A)
 * @param passwordMinCharTypes     영문·숫자·특수문자 중 최소 종류 수 (PASSWORD_MIN_CHAR_TYPES 2, C-294 A)
 * @param passwordReset            비밀번호 재설정 링크 (C-295 A, 구현 IM-371 A·IM-372 A)
 * @param termsVersions            동의 항목 → 문서 버전 YYYY-MM-DD (C-299 A, 구현 IM-378 A). 요청 본문 값은 쓰지 않는다
 */
@ConfigurationProperties("shop.member")
public record MemberProperties(Duration refreshTokenTtl, Duration refreshReuseGrace, int loginFailLockCount,
                               Duration identityResultValidity, Duration passwordChangeNoticeCycle, String identityVendorCd,
                               Duration withdrawalGracePeriod, int rejoinBenefitRestrictionMonths, EmailChange emailChange,
                               int passwordMinLength, int passwordMinCharTypes, PasswordReset passwordReset,
                               java.util.Map<String, String> termsVersions) {

    /**
     * @param codeValidity   인증번호 유효 시간 (10분)
     * @param attemptLimit   시도 한도 (5회)
     * @param resendInterval 다시 보내기 간격 (60초)
     */
    public record EmailChange(Duration codeValidity, int attemptLimit, Duration resendInterval) {}

    /**
     * @param linkValidity   링크 유효 시간 (PASSWORD_RESET_LINK_VALID_PERIOD 30분, C-295 A)
     * @param url            링크 앞부분. 토큰은 # 뒤에 붙인다(접속 로그·Referer에 남지 않게, IM-371 A)
     * @param resendInterval 같은 계정에 다시 보내는 최소 간격 (60초, IM-372 A)
     */
    public record PasswordReset(Duration linkValidity, String url, Duration resendInterval) {}
}
