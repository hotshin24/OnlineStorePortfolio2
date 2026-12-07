package com.shop.admin.web;

import com.shop.admin.AdminProperties;
import com.shop.admin.service.AdminSessionService;
import com.shop.common.security.ProblemResponses;
import com.shop.common.web.ErrorCode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * 관리자 경로 /api/admin/** 보안 (IM-115 A DB 세션, IM-123 A 쿠키·CSRF).
 * <ul>
 *   <li>세션 쿠키 SHOP_ADMIN_SESSION: HttpOnly·Secure·SameSite=Strict·경로 /api/admin (AdminAuthController가 씀)</li>
 *   <li>CSRF 이중 제출: 쿠키 SHOP_ADMIN_CSRF(스크립트가 읽음) 값을 변경 요청 머리글 X-CSRF-Token에 넣는다. 로그인 요청만 뺀다</li>
 *   <li>단계별 허용: 2차 인증 전은 /auth/mfa·/auth/mfa/resend·/auth/logout, 비밀번호 변경 필요는 /auth/password·/me·/auth/logout,
 *       그 밖은 2차 인증과 비밀번호 변경을 마친 세션만 (AD-5 A, AD-16 A)</li>
 * </ul>
 */
@Configuration
public class AdminSecurityConfig {

    public static final String CSRF_COOKIE = "SHOP_ADMIN_CSRF";
    public static final String CSRF_HEADER = "X-CSRF-Token";
    public static final String PATH = "/api/admin";

    @Bean
    @Order(2)
    SecurityFilterChain adminChain(HttpSecurity http, AdminSessionService sessions, AdminProperties props) throws Exception {
        CookieCsrfTokenRepository csrf = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieName(CSRF_COOKIE);
        csrf.setHeaderName(CSRF_HEADER);
        csrf.setCookiePath(PATH);
        csrf.setCookieCustomizer(c -> c.secure(props.cookieSecure()).sameSite("Strict"));
        http.securityMatcher(PATH + "/**")
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, PATH + "/auth/login").permitAll()
                        .requestMatchers(PATH + "/auth/mfa", PATH + "/auth/mfa/resend").hasAuthority("MFA_PENDING")
                        .requestMatchers(PATH + "/auth/logout").authenticated()
                        .requestMatchers(PATH + "/auth/password", PATH + "/me").hasAnyAuthority("PASSWORD_CHANGE", "ACTIVE")
                        .anyRequest().hasAuthority("ACTIVE"))
                .csrf(c -> c.csrfTokenRepository(csrf).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .ignoringRequestMatchers(PATH + "/auth/login"))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable()).formLogin(f -> f.disable()).logout(l -> l.disable())
                .headers(Customizer.withDefaults())
                .exceptionHandling(e -> e.authenticationEntryPoint(ProblemResponses.unauthorized()).accessDeniedHandler(denied()))
                .addFilterBefore(new AdminSessionFilter(sessions), CsrfFilter.class);
        return http.build();
    }

    /** 403의 이유를 code로 나눈다: CSRF, 2차 인증 전, 비밀번호 변경 필요 */
    private static AccessDeniedHandler denied() {
        return (req, res, e) -> {
            if (e instanceof CsrfException) {
                ProblemResponses.write(res, ErrorCode.CSRF_INVALID, "CSRF 토큰이 없거나 맞지 않습니다.");
                return;
            }
            Authentication a = SecurityContextHolder.getContext().getAuthentication();
            if (a != null && a.getPrincipal() instanceof AdminPrincipal p) {
                if (p.stage() == AdminPrincipal.Stage.MFA_PENDING) {
                    ProblemResponses.write(res, ErrorCode.ADMIN_MFA_REQUIRED, "2차 인증을 마쳐야 합니다.");
                    return;
                }
                if (p.stage() == AdminPrincipal.Stage.PASSWORD_CHANGE) {
                    ProblemResponses.write(res, ErrorCode.ADMIN_PASSWORD_CHANGE_REQUIRED, "비밀번호를 바꿔야 합니다.");
                    return;
                }
            }
            ProblemResponses.write(res, ErrorCode.FORBIDDEN, "접근할 수 없습니다.");
        };
    }
}
