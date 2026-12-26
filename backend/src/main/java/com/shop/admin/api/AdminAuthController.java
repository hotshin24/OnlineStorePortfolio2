package com.shop.admin.api;

import com.shop.admin.AdminPolicy;
import com.shop.admin.domain.AdminUserRow;
import com.shop.admin.mapper.AdminMapper;
import com.shop.admin.service.AccessLogWriter.Request;
import com.shop.admin.service.AdminAuthService;
import com.shop.admin.service.AdminAuthService.LoginResult;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminSecurityConfig;
import com.shop.admin.web.AdminSessionFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 관리자 로그인·2차 인증·비밀번호 변경·로그아웃·내 정보 (IM-114 A, IM-124 A). 세션은 쿠키(IM-115 A, IM-123 A).
 * 로그인 응답에서 CSRF 토큰 쿠키도 만든다: 그 뒤 변경 요청은 X-CSRF-Token 머리글이 필요하다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminAuthController {

    private final AdminAuthService auth;
    private final AdminAuthorization authz;
    private final AdminMapper mapper;
    private final AdminPolicy props;

    public AdminAuthController(AdminAuthService auth, AdminAuthorization authz, AdminMapper mapper, AdminPolicy props) {
        this.auth = auth;
        this.authz = authz;
        this.mapper = mapper;
        this.props = props;
    }

    public record LoginRequest(@NotBlank @Size(max = 50) String loginId, @NotBlank @Size(max = 128) String password) {}

    /** mfaRequired는 언제나 true(로그인마다 2차 인증, AD-16 A). passwordChangeRequired면 2차 인증 뒤 비밀번호부터 바꾼다 */
    public record LoginResponse(boolean mfaRequired, boolean passwordChangeRequired) {}

    public record MfaRequest(@NotBlank @Size(max = 10) String code) {}

    public record PasswordRequest(@NotBlank String currentPassword, @NotBlank @Size(max = 128) String newPassword) {}

    public record MeResponse(long adminUserId, String loginId, String adminNm, String adminUserStatusCd, String stage,
                             List<String> permissions, List<Long> warehouseScopes, boolean superAdmin) {}

    @PostMapping("/auth/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest body, HttpServletRequest req, HttpServletResponse res) {
        LoginResult r = auth.login(body.loginId(), body.password(), request(req));
        CsrfToken csrf = (CsrfToken) req.getAttribute(CsrfToken.class.getName());
        if (csrf != null) csrf.getToken();  // 지연 토큰을 만들어 쿠키 SHOP_ADMIN_CSRF를 응답에 쓰게 한다
        // ResponseEntity 머리글로 쓰면 실제 서블릿 응답에서 CSRF 저장소가 넣은 Set-Cookie를 덮어써서, 응답 객체에 더한다
        res.addHeader(HttpHeaders.SET_COOKIE, sessionCookie(r.sessionToken()).toString());
        return ResponseEntity.ok(new LoginResponse(true, r.passwordChangeRequired()));
    }

    @PostMapping("/auth/mfa")
    public ResponseEntity<Void> mfa(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody MfaRequest body, HttpServletRequest req) {
        auth.verifyMfa(p.adminSessionId(), p.adminUserId(), body.code(), request(req));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/mfa/resend")
    public ResponseEntity<Void> resend(@AuthenticationPrincipal AdminPrincipal p) {
        auth.resend(p.adminUserId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/password")
    public ResponseEntity<Void> password(@AuthenticationPrincipal AdminPrincipal p, @Valid @RequestBody PasswordRequest body, HttpServletResponse res) {
        String token = auth.changePassword(p.adminUserId(), p.adminSessionId(), body.currentPassword(), body.newPassword());
        res.addHeader(HttpHeaders.SET_COOKIE, sessionCookie(token).toString());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, HttpServletResponse res) {
        auth.logout(p.adminSessionId(), p.adminUserId(), p.loginId(), request(req));
        res.addHeader(HttpHeaders.SET_COOKIE, clear(AdminSessionFilter.COOKIE, true, AdminSecurityConfig.PATH).toString());
        res.addHeader(HttpHeaders.SET_COOKIE, clear(AdminSecurityConfig.CSRF_COOKIE, false, AdminSecurityConfig.CSRF_COOKIE_PATH).toString());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public MeResponse me(@AuthenticationPrincipal AdminPrincipal p) {
        AdminUserRow u = mapper.findUser(p.adminUserId());
        return new MeResponse(u.adminUserId, u.loginId, u.adminNm, u.adminUserStatusCd, p.stage().name(),
                authz.permissions(p.adminUserId()), authz.warehouseScopes(p.adminUserId()), authz.isSuperAdmin(p.adminUserId()));
    }

    private ResponseCookie sessionCookie(String token) {
        return ResponseCookie.from(AdminSessionFilter.COOKIE, token).httpOnly(true).secure(props.cookieSecure())
                .sameSite("Strict").path(AdminSecurityConfig.PATH).build();
    }

    private ResponseCookie clear(String name, boolean httpOnly, String path) {
        return ResponseCookie.from(name, "").httpOnly(httpOnly).secure(props.cookieSecure()).sameSite("Strict")
                .path(path).maxAge(0).build();
    }

    static Request request(HttpServletRequest req) {
        return new Request(req.getRemoteAddr(), req.getHeader(HttpHeaders.USER_AGENT));
    }
}
