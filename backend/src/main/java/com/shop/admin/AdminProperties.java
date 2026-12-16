package com.shop.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 관리자 설정값 중 공통코드 정책 키가 없는 것 (구현 IM-568 A). 정책값은 {@link AdminPolicy}가 공통코드에서 읽는다.
 *
 * @param cookieSecure            세션·CSRF 쿠키 Secure (IM-123 A)
 * @param temporaryPasswordLength 임시 비밀번호 길이 (IM-205 A). 정책값 최소 길이보다 짧으면 최소 길이로 만든다
 */
@ConfigurationProperties("shop.admin")
public record AdminProperties(boolean cookieSecure, int temporaryPasswordLength) {
}
