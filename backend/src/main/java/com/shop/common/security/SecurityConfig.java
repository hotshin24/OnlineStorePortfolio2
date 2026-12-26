package com.shop.common.security;

import com.shop.common.crypto.CryptoProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 보안 필터 체인 (IM-20 A). 회원 경로 /api/members/**는 회원 키 JWT만 받는다(IM-7 A). 세션·폼 로그인·CSRF는 쓰지 않는다:
 * 액세스 토큰은 Authorization 헤더, 리프레시 쿠키는 SameSite=Strict + 경로 한정(IM-25 A).
 * 관리자 경로 /api/admin/**는 관리자 설계대로 DB 세션 쿠키 + CSRF (IM-115 A, IM-123 A, admin.web.AdminSecurityConfig, @Order(2)).
 */
@Configuration
@EnableConfigurationProperties({JwtProperties.class, CryptoProperties.class, com.shop.common.crypto.ProofProperties.class})
public class SecurityConfig {

    /** 비밀번호 해시 Argon2id (공통 결정 5번, IM-22 A). 비용 값은 Spring Security 5.8 기본값(메모리 16MB, 반복 2). */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    @Order(1)
    SecurityFilterChain memberChain(HttpSecurity http, JwtService jwt,
                                    org.springframework.beans.factory.ObjectProvider<MemberAccessGuard> guard) throws Exception {
        // 권리 요청은 회원이면 토큰으로, 비회원이면 토큰 없이 받는다 (고객센터 CL-222 A)
        http.securityMatcher("/api/members/**", "/api/privacy-requests")
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/api/members/identity-verifications/**", "/api/members/signup", "/api/members/signup/identity",
                                "/api/members/login", "/api/members/token/**", "/api/members/account/**",
                                "/api/privacy-requests", "/api/members/social/**", "/api/members/signup/social", "/api/members/unsubscribe").permitAll()
                        .anyRequest().authenticated());
        http.addFilterAfter(new MemberGuardFilter(guard.getIfAvailable()), BearerTokenAuthenticationFilter.class);   // 탈퇴 유예 차단 (IM-240 A)
        return common(http, jwt, TokenAudience.MEMBER);
    }

    /** 그 밖의 경로: API가 없으므로 열어 두고, 없는 주소는 404 Problem으로 응답한다. */
    @Bean
    @Order(3)
    SecurityFilterChain defaultChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(a -> a.anyRequest().permitAll())
                .csrf(c -> c.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable()).formLogin(f -> f.disable());
        return http.build();
    }

    private static SecurityFilterChain common(HttpSecurity http, JwtService jwt, TokenAudience aud) throws Exception {
        http.csrf(c -> c.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable()).formLogin(f -> f.disable()).logout(l -> l.disable())
                .headers(Customizer.withDefaults())
                .oauth2ResourceServer(o -> o.jwt(j -> j.decoder(jwt.decoder(aud)))
                        .authenticationEntryPoint(ProblemResponses.unauthorized())
                        .accessDeniedHandler(ProblemResponses.forbidden()))
                .exceptionHandling(e -> e.authenticationEntryPoint(ProblemResponses.unauthorized())
                        .accessDeniedHandler(ProblemResponses.forbidden()))
                .addFilterAfter(new ActorFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
