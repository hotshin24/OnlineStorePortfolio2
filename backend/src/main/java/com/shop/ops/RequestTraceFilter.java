package com.shop.ops;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 요청마다 추적 번호를 만들어 응답 머리글, 로그, 오류 응답에 같은 값을 넣고 구역별 응답 시간을 잰다 (구현 IM-1051).
 * 번호는 늘 서버가 만든다. 바깥에서 온 머리글을 받으면 남이 로그를 어지럽힐 수 있어 읽지 않는다. 회원·주문 번호를 담지 않는 무작위 값이다.
 * 보안 필터보다 먼저 돌아 401·403도 센다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Trace-Id";
    static final String KEY = "traceId";

    private final ApiMetrics metrics;

    public RequestTraceFilter(ApiMetrics metrics) { this.metrics = metrics; }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String id = HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextLong());
        MDC.put(KEY, id);
        req.setAttribute(KEY, id);
        res.setHeader(HEADER, id);
        ApiArea area = ApiArea.of(req.getRequestURI().substring(req.getContextPath().length()));
        long from = System.nanoTime();
        boolean thrown = true;
        try {
            chain.doFilter(req, res);
            thrown = false;
        } finally {
            // 비동기 응답(SSE)은 연결을 오래 쥐는 것이 정상이라 응답 시간에 넣지 않는다
            if (area != null && !req.isAsyncStarted()) metrics.record(area, thrown ? 500 : res.getStatus(), System.nanoTime() - from);
            MDC.remove(KEY);
        }
    }
}
