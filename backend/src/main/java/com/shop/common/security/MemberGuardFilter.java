package com.shop.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** 회원 토큰 요청을 MemberAccessGuard로 거른다 (탈퇴 유예 중 허용 목록 밖 403, 구현 IM-240 A). */
class MemberGuardFilter extends OncePerRequestFilter {

    private final MemberAccessGuard guard;

    MemberGuardFilter(MemberAccessGuard guard) {
        this.guard = guard;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (guard != null && auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            MemberAccessGuard.Denial d = guard.check(Long.parseLong(jwt.getSubject()),
                    jwt.getClaim(JwtService.DEVICE) instanceof Number n ? n.longValue() : null, jwt.getClaimAsString(JwtService.SESSION), req.getMethod(), req.getRequestURI());
            if (d != null) {
                ProblemResponses.write(res, d.code(), d.detail());
                return;
            }
        }
        chain.doFilter(req, res);
    }
}
