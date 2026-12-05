package com.shop.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 액세스 토큰 (구현 결정 IM-7 A 짧은 JWT, IM-21 A HS256). 회원·관리자 키를 나눠, 회원 토큰은 관리자 경로에서 서명 검사로 실패한다.
 * 키는 Base64로 쓴 32바이트 이상.
 */
@ConfigurationProperties("shop.jwt")
public record JwtProperties(String issuer, String memberKey, String adminKey, Duration accessTokenTtl) {
}
