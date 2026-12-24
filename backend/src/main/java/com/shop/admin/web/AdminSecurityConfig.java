package com.shop.admin.web;

import com.shop.admin.AdminPolicy;
import com.shop.admin.service.AdminSessionService;
import com.shop.common.security.ProblemResponses;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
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
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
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
    /** CSRF 쿠키 경로: 관리자 화면(/)의 스크립트가 읽어 머리글로 보내야 해서 "/" (세션 쿠키는 /api/admin·HttpOnly 그대로, 구현 IM-538 A 반영 해석) */
    public static final String CSRF_COOKIE_PATH = "/";

    @Bean
    @Order(2)
    SecurityFilterChain adminChain(HttpSecurity http, AdminSessionService sessions, AdminPolicy props) throws Exception {
        CookieCsrfTokenRepository csrf = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrf.setCookieName(CSRF_COOKIE);
        csrf.setHeaderName(CSRF_HEADER);
        csrf.setCookiePath(CSRF_COOKIE_PATH);
        csrf.setCookieCustomizer(c -> c.secure(props.cookieSecure()).sameSite("Strict"));
        http.securityMatcher(PATH + "/**")
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, PATH + "/auth/login").permitAll()
                        .requestMatchers(PATH + "/auth/mfa", PATH + "/auth/mfa/resend", PATH + "/auth/mfa/demo-code").hasAuthority("MFA_PENDING")   // demo-code: 가짜 문자 업체일 때만 있는 경로 (IM-542 B)
                        .requestMatchers(PATH + "/auth/logout").authenticated()
                        .requestMatchers(PATH + "/auth/password", PATH + "/me").hasAnyAuthority("PASSWORD_CHANGE", "ACTIVE")
                        .anyRequest().hasAuthority("ACTIVE"))
                // 세션은 요청마다 쿠키로 인증하는 DB 세션이라, 기본 CSRF 인증 전략(인증될 때마다 토큰 쿠키를 지움)을 끈다.
                // 켜 두면 로그인 뒤 첫 GET 응답이 CSRF 쿠키를 지워 화면의 다음 쓰기 요청이 403이 된다 (관리자 01 화면 확인에서 찾음, 구현 IM-538 A 반영 해석)
                .csrf(c -> c.csrfTokenRepository(csrf).csrfTokenRequestHandler(new HeaderOnlyCsrf())
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                        .ignoringRequestMatchers(PATH + "/auth/login"))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(b -> b.disable()).formLogin(f -> f.disable()).logout(l -> l.disable())
                .headers(Customizer.withDefaults())
                .exceptionHandling(e -> e.authenticationEntryPoint(ProblemResponses.unauthorized()).accessDeniedHandler(denied()))
                .addFilterBefore(new AdminSessionFilter(sessions), CsrfFilter.class);
        return http.build();
    }

    /** CSRF 토큰은 머리글에서만 읽는다. 기본 처리기는 머리글이 없으면 본문의 칸을 찾느라 본문을 다 푼다 (STB-88). 화면은 머리글로만 보낸다 */
    static final class HeaderOnlyCsrf extends CsrfTokenRequestAttributeHandler {
        @Override
        public String resolveCsrfTokenValue(HttpServletRequest request, CsrfToken csrfToken) {
            return request.getHeader(csrfToken.getHeaderName());
        }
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
