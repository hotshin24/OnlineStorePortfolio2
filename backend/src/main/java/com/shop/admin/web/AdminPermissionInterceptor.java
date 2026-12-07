package com.shop.admin.web;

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

/** @AdminPermission이 붙은 관리자 API의 권한 확인 (IM-119 A). 권한이 없으면 403 ADMIN_PERMISSION_DENIED */
@Configuration
public class AdminPermissionInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private final AdminAuthorization auth;

    public AdminPermissionInterceptor(AdminAuthorization auth) {
        this.auth = auth;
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
        auth.requirePermission(Long.parseLong(actor.id()), p.menu(), p.action());
        return true;
    }
}
