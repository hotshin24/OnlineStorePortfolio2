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

    private AuthCookies() {}

    static ResponseCookie set(String name, String path, String value, Duration maxAge) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(true).sameSite("Strict").path(path).maxAge(maxAge).build();
    }

    static ResponseCookie clear(String name, String path) {
        return set(name, path, "", Duration.ZERO);
    }

    static String read(HttpServletRequest req, String name) {
        if (req.getCookies() == null) return null;
        for (Cookie c : req.getCookies()) if (name.equals(c.getName())) return c.getValue();
        return null;
    }

    static boolean isApp(String channelCd) {
        return "APP".equals(channelCd);
    }
}
