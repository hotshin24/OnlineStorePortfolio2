package com.shop.member.service;

import java.time.Instant;

/**
 * 로그인·재발급 결과: 액세스 토큰(JWT)과 리프레시 토큰 원문(DB에는 해시만, 7-2).
 * identityReverificationRequired: 휴대폰 재할당으로 본인인증이 필요한 회원 (C-15, 구현 IM-379 B). 앱이 안내하고, 서버 가드가 다른 기능을 막는다.
 */
public record AuthTokens(String accessToken, Instant accessTokenExpiresAt, String refreshToken, Instant refreshTokenExpiresAt,
                         boolean identityReverificationRequired) {
}
