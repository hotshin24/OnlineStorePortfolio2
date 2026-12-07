package com.shop.admin.web;

/** 관리자 세션으로 인증된 요청의 주체 (AD-15 A). stage: MFA_PENDING → PASSWORD_CHANGE(첫 로그인·만료) → ACTIVE */
public record AdminPrincipal(long adminUserId, long adminSessionId, String loginId, Stage stage) {
    public enum Stage { MFA_PENDING, PASSWORD_CHANGE, ACTIVE }
}
