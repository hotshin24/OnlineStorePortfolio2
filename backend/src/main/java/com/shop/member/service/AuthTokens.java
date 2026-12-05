package com.shop.member.service;

import java.time.Instant;

/** 로그인·재발급 결과: 액세스 토큰(JWT)과 리프레시 토큰 원문(DB에는 해시만, 7-2). */
public record AuthTokens(String accessToken, Instant accessTokenExpiresAt, String refreshToken, Instant refreshTokenExpiresAt) {
}
