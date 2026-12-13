package com.shop.admin.web;

import com.shop.admin.query.AccessReason;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.AdminAuthorization;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * @AdminPermission이 붙은 관리자 API의 권한 확인 (IM-119 A). 권한이 없으면 403 ADMIN_PERMISSION_DENIED.
 * @PiiQuery가 함께 붙은 개인정보 조회는 권한보다 먼저 조회 사유 머리글을 읽고(없으면 400, IM-315 A), 권한이 없으면 접속 기록 실패 행을 남긴다(IM-320 A).
 */
@Configuration
public class AdminPermissionInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private final AdminAuthorization auth;
    private final PiiAccessLogger accessLog;

    public AdminPermissionInterceptor(AdminAuthorization auth, PiiAccessLogger accessLog) {
        this.auth = auth;
        this.accessLog = accessLog;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/admin/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        if (!(handler instanceof HandlerMethod m)) return true;
        AdminPermission p = m.getMethodAnnotation(AdminPermission.class);
        if (p == null) return true;
        var actor = ActorContext.current();
        if (actor.type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.UNAUTHORIZED, "로그인이 필요합니다.");
        long adminUserId = Long.parseLong(actor.id());
        PiiQuery q = m.getMethodAnnotation(PiiQuery.class);
        if (q == null) {
            auth.requirePermission(adminUserId, p.menu(), p.action());
            return true;
        }
        req.setAttribute(AccessReason.ATTR, q.fixedReason().isEmpty() ? AccessReason.parse(req) : new AccessReason(q.fixedReason(), null));
        try {
            auth.requirePermission(adminUserId, p.menu(), p.action());
        } catch (BusinessException e) {
            Long session = req.getUserPrincipal() instanceof org.springframework.security.core.Authentication a && a.getPrincipal() instanceof AdminPrincipal ap
                    ? ap.adminSessionId() : null;
            accessLog.denied(req, adminUserId, session, q.type(), p.menu());
            throw e;
        }
        return true;
    }
}
