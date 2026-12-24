package com.shop.common.web;

import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

/**
 * JSON 본문의 크기 한도 (STB-88의 남은 일). 넘으면 풀지 않고 413으로 답한다. 파일 올리기의 한도는 application.yml의 multipart다.
 * 요청 주소가 아니라 본문을 받는 메서드에 거므로, 그 API에 닿은 요청이면 언제나 같은 한도다.
 * 길이를 알리지 않는 요청도 있어 머리글을 믿지 않고 실제로 읽은 크기로 센다.
 */
@RestControllerAdvice
public class BodyLimitAdvice extends RequestBodyAdviceAdapter {

    /** [제안] 가장 큰 화면 저장(상품 상세 문구)도 수십 KB다 */
    static final int DEFAULT_BYTES = 1024 * 1024;

    @Override
    public boolean supports(MethodParameter parameter, Type type, Class<? extends HttpMessageConverter<?>> converter) { return true; }

    @Override
    public HttpInputMessage beforeBodyRead(HttpInputMessage in, MethodParameter parameter, Type type, Class<? extends HttpMessageConverter<?>> converter) throws IOException {
        BodyLimit own = parameter.getMethodAnnotation(BodyLimit.class);
        int max = own != null ? own.value() : DEFAULT_BYTES;
        byte[] body = in.getHeaders().getContentLength() > max ? null : in.getBody().readNBytes(max + 1);
        if (body == null || body.length > max) throw new BusinessException(ErrorCode.CONTENT_TOO_LARGE, "본문이 받을 수 있는 크기를 넘습니다.");
        return new HttpInputMessage() {
            private final InputStream read = new ByteArrayInputStream(body);
            @Override public InputStream getBody() { return read; }
            @Override public HttpHeaders getHeaders() { return in.getHeaders(); }
        };
    }
}
