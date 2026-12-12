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
 * @param identityVendorId         본인인증 업체 ID (SYS_EXTERNAL_VENDOR 값 참조, SYS 테이블이 생기기 전이라 설정값)
 * @param withdrawalGracePeriod    탈퇴 철회 유예 (WITHDRAWAL_GRACE_PERIOD 7일 = 7×24시간, 39-3, C-127)
 * @param rejoinBenefitRestrictionMonths 재가입 신규 혜택 제한 (REJOIN_BENEFIT_RESTRICTION 6개월, 39-2, C-128 B)
 * @param emailChange              이메일 변경 인증번호 (구현 IM-245 A, 정책값이 없어 설정값 [확인 필요])
 */
@ConfigurationProperties("shop.member")
public record MemberProperties(Duration refreshTokenTtl, Duration refreshReuseGrace, int loginFailLockCount,
                               Duration identityResultValidity, Duration passwordChangeNoticeCycle, long identityVendorId,
                               Duration withdrawalGracePeriod, int rejoinBenefitRestrictionMonths, EmailChange emailChange) {

    /**
     * @param codeValidity   인증번호 유효 시간 (10분)
     * @param attemptLimit   시도 한도 (5회)
     * @param resendInterval 다시 보내기 간격 (60초)
     */
    public record EmailChange(Duration codeValidity, int attemptLimit, Duration resendInterval) {}
}
