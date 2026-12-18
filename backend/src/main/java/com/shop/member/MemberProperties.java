package com.shop.member;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 회원 설정값 중 공통코드 정책 키가 없는 것 (구현 IM-568 A). 정책값은 {@link MemberPolicy}가 공통코드에서 읽는다.
 *
 * @param identityVendorCd 본인인증 업체 코드 (구현 IM-549 A, 시드 업체 21 DEMO_MOBILE_AUTH)
 * @param passwordReset    비밀번호 재설정 링크 주소와 다시 보내기 간격 (C-295 A, 구현 IM-371 A·IM-372 A)
 * @param termsVersions    동의 항목 → 문서 버전 YYYY-MM-DD (C-299 A, 구현 IM-378 A). 요청 본문 값은 쓰지 않는다
 * @param attribution      가입 유입 경로 다듬기 (구현 IM-759 A): 우리 사이트 도메인은 유입 도메인으로 저장하지 않는다
 */
@ConfigurationProperties("shop.member")
public record MemberProperties(String identityVendorCd, PasswordResetLink passwordReset, java.util.Map<String, String> termsVersions,
                               Attribution attribution) {

    /**
     * @param url            링크 앞부분. 토큰은 # 뒤에 붙인다(접속 로그·Referer에 남지 않게, IM-371 A)
     * @param resendInterval 같은 계정에 다시 보내는 최소 간격 (60초, IM-372 A)
     */
    public record PasswordResetLink(String url, Duration resendInterval) {}

    /** @param ownDomains 우리 사이트 도메인. 유입 도메인이 이 값이거나 그 하위 도메인이면 비운다 (구현 IM-759 A) */
    public record Attribution(java.util.List<String> ownDomains) {}
}
