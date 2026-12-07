package com.shop.common.security;

/** 토큰 종류. JWT의 typ 클레임 값 (IM-7 A). 관리자는 JWT 대신 DB 세션이라 회원 하나만 남는다 (IM-115 A). */
public enum TokenAudience {
    MEMBER
}
