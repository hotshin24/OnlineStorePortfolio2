package com.shop.payment.api;

import com.shop.common.security.ProblemResponses;
import com.shop.common.web.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 로그인 없이 받는 PG 웹훅의 본문 크기 한도 (STB-88의 남은 일). 넘으면 JSON을 풀지 않고 413으로 답한다.
 * 길이를 알리지 않고 보내는 요청도 있어 머리글을 믿지 않고 실제로 읽은 크기로 센다.
 */
@Component
public class WebhookBodyLimitFilter extends OncePerRequestFilter {

    static final String PATH = "/api/pg/webhooks/";
    /**
     * [제안] 토스 문서에는 본문의 최대 크기가 없다 (2026-12-25 확인). 결제 상태 웹훅은 결제 한 건 전체(Payment 객체)이고 취소 이력이 부분 취소마다 는다.
     * 적힌 최대 길이로 어림하면 metadata(값 2,000자 5개)가 한글로 약 31KB, 취소 한 번이 1~2KB라 64KB는 빠듯하다. 진짜 웹훅을 거절하면 7번 뒤 끊기므로 넉넉히 둔다
     */
    static final int MAX_BYTES = 256 * 1024;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !req.getRequestURI().substring(req.getContextPath().length()).startsWith(PATH);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        byte[] body = req.getContentLengthLong() > MAX_BYTES ? null : req.getInputStream().readNBytes(MAX_BYTES + 1);
        if (body == null || body.length > MAX_BYTES) {
            ProblemResponses.write(res, ErrorCode.CONTENT_TOO_LARGE, "본문이 받을 수 있는 크기를 넘습니다.");
            return;
        }
        chain.doFilter(new Read(req, body), res);
    }

    /** 이미 읽은 본문을 다시 읽게 한다 */
    private static final class Read extends HttpServletRequestWrapper {
        private final byte[] body;

        Read(HttpServletRequest req, byte[] body) {
            super(req);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return in.read(); }
                @Override public int read(byte[] b, int off, int len) { return in.read(b, off, len); }
                @Override public boolean isFinished() { return in.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener l) { throw new UnsupportedOperationException(); }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
