package com.shop.common.security;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** 인증된 요청의 행위자를 토큰에서 정한다(공통 결정 8번): 회원 토큰이면 MEMBER + 회원 ID, 관리자 토큰이면 ADMIN + 관리자 ID. */
class ActorFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt) {
            ActorType type = TokenAudience.ADMIN.name().equals(jwt.getClaimAsString(JwtService.TYP)) ? ActorType.ADMIN : ActorType.MEMBER;
            try (ActorContext.Scope ignored = ActorContext.open(new Actor(type, jwt.getSubject()))) {
                chain.doFilter(req, res);
            }
        } else {
            chain.doFilter(req, res);
        }
    }
}
