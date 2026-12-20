package com.shop.member.api;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;

import java.time.Duration;

/**
 * 쿠키 (IM-25 A): HttpOnly·Secure·SameSite=Strict, 쓰는 경로에만 보낸다.
 * 리프레시 토큰은 웹 채널(PC, MOBILE_WEB)만 쿠키이고 앱은 본문. 가입 진행 쿠키는 가입 경로만(C-183).
 */
final class AuthCookies {

    static final String REFRESH = "SHOP_RT";
    static final String REFRESH_PATH = "/api/members/token";
    static final String JOIN = "SHOP_JOIN";
    static final String JOIN_PATH = "/api/members/signup";
    /** 가입 밖 목적의 본인인증 결과 (구현 IM-368 A): 계정 찾기 /api/members/account, 본인 정보 변경 /api/members/me 모두 보내야 해서 /api/members */
    static final String IDV = "SHOP_IDV";
    static final String IDV_PATH = "/api/members";
    /** 소셜 로그인 state의 nonce (구현 IM-928 A, 10분): 시작(/api/members/social, /api/members/me/social)과 돌아옴 모두 보내야 해서 /api/members */
    static final String SOCIAL_STATE = "SHOP_SOCIAL";
    /** 소셜 가입 진행 (30분): 제공자 사용자 정보를 본인인증·약관 동의까지 들고 있음 */
    static final String SOCIAL_JOIN = "SHOP_SOCIAL_JOIN";
    /** 소셜만 쓰는 회원의 탈퇴 전 재확인 (5분, C-298 A) */
    static final String SOCIAL_REAUTH = "SHOP_REAUTH";
    static final String SOCIAL_REAUTH_PATH = "/api/members/me";

    /** Secure 속성 (기본 켬). 화면 테스트(frontend/e2e)는 http://127.0.0.1에서 돌아 WebKit이 Secure 쿠키를 받지 않으므로 끈다 (구현 IM-843 B 반영 해석) */
    static volatile boolean secure = true;

    private AuthCookies() {}

    static ResponseCookie set(String name, String path, String value, Duration maxAge) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(secure).sameSite("Strict").path(path).maxAge(maxAge).build();
    }

    static ResponseCookie clear(String name, String path) {
        return set(name, path, "", Duration.ZERO);
    }

    static String read(HttpServletRequest req, String name) {
        if (req.getCookies() == null) return null;
        for (Cookie c : req.getCookies()) if (name.equals(c.getName())) return c.getValue();
        return null;
    }

}
