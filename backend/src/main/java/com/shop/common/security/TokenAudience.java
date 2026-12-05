package com.shop.common.security;

/** 토큰 종류. JWT의 typ 클레임 값이고, 회원·관리자 경로가 각자 자기 종류만 받는다 (IM-7 A). */
public enum TokenAudience {
    MEMBER, ADMIN
}
