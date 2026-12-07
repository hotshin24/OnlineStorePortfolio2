package com.shop.common.security;

import com.shop.common.web.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 보안 필터 단계의 401·403도 GlobalExceptionHandler와 같은 Problem Details + code 형식으로 쓴다. */
public final class ProblemResponses {

    private ProblemResponses() {}

    public static AuthenticationEntryPoint unauthorized() {
        return (req, res, e) -> write(res, ErrorCode.UNAUTHORIZED, "로그인이 필요합니다.");
    }

    public static AccessDeniedHandler forbidden() {
        return (req, res, e) -> write(res, ErrorCode.FORBIDDEN, "접근할 수 없습니다.");
    }

    public static void write(HttpServletResponse res, ErrorCode code, String detail) throws IOException {
        res.setStatus(code.status().value());
        res.setContentType("application/problem+json");
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + code.status().getReasonPhrase() + "\",\"status\":"
                + code.status().value() + ",\"detail\":\"" + detail + "\",\"code\":\"" + code.name() + "\"}");
    }
}
