package com.shop.member.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 회원 쿠키 Secure 설정 shop.member.cookie-secure (관리자 shop.admin.cookie-secure와 같은 방식, 기본 true) */
@Component
class AuthCookieSettings {

    AuthCookieSettings(@Value("${shop.member.cookie-secure:true}") boolean secure) {
        AuthCookies.secure = secure;
    }
}
