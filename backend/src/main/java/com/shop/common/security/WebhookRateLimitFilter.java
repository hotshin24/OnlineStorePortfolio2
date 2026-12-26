package com.shop.common.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class WebhookRateLimitFilter extends OncePerRequestFilter {
    private final WebhookRateLimiter limiter;
    private final Counter rejected;

    @Autowired
    public WebhookRateLimitFilter(
            @Value("${shop.security.webhook-rate-limit.requests:300}") int requests,
            @Value("${shop.security.webhook-rate-limit.window-seconds:60}") int windowSeconds,
            @Value("${shop.security.webhook-rate-limit.max-addresses:10000}") int maxAddresses,
            MeterRegistry registry) {
        this(new WebhookRateLimiter(requests, windowSeconds, maxAddresses, System::nanoTime), registry);
    }

    WebhookRateLimitFilter(WebhookRateLimiter limiter, MeterRegistry registry) {
        this.limiter = limiter;
        this.rejected = Counter.builder("shop.webhook.rejected").register(registry);
    }

    /** 60초가 아닌 창의 한도를 분당 값으로 잘못 표시하지 않는다. */
    public Integer limitPerMinute() { return limiter.limitPerMinute(); }

    public long rejectedSinceStartup() { return (long) rejected.count(); }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        String path = req.getRequestURI().substring(req.getContextPath().length());
        return !path.equals("/api/pg/webhooks") && !path.startsWith("/api/pg/webhooks/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        // 접속 주소는 기존 Tomcat native 프록시 신뢰 설정이 처리한 값을 사용한다.
        long retry = limiter.retryAfter(req.getRemoteAddr());
        if (retry == 0) {
            chain.doFilter(req, res);
            return;
        }
        rejected.increment();
        res.setStatus(429);
        res.setHeader("Retry-After", Long.toString(retry));
        res.setContentType("application/problem+json");
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,\"code\":\"WEBHOOK_RATE_LIMITED\"}");
    }
}
