package com.shop.ops;

import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/** 오류 응답(Problem Details)에 추적 번호를 더한다. 보안 필터가 쓰는 401·403은 본문을 직접 써서 머리글에만 있다 */
@RestControllerAdvice
class TraceIdAdvice implements ResponseBodyAdvice<Object> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) { return true; }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType type, Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        String id = response.getHeaders().getFirst(RequestTraceFilter.HEADER);
        if (body instanceof ProblemDetail p && id != null) p.setProperty(RequestTraceFilter.KEY, id);
        return body;
    }
}
