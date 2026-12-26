package com.shop.inquiry.api;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.InquiryPolicy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 사진이 든 문의 요청 전체의 크기 한도. 앱의 파일 한도(211MB)는 관리자 영상에 맞춘 값이라 고객에게는 너무 크다.
 * 본문은 파일을 받는 주소가 읽을 때 풀리므로(STB-88) 여기서 거절하면 파일을 디스크에 쓰지 않는다. 길이를 말하지 않는 요청도 거절한다.
 */
@Configuration
public class InquiryUploadLimit implements WebMvcConfigurer {

    private final InquiryPolicy policy;

    public InquiryUploadLimit(InquiryPolicy policy) {
        this.policy = policy;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest q, HttpServletResponse s, Object handler) {
                String type = q.getContentType();
                if (handler instanceof HandlerMethod h && (h.getBeanType() == MemberInquiryController.class || h.getBeanType() == GuestInquiryController.class) && type != null && type.toLowerCase().startsWith("multipart/")) {
                    long length = q.getContentLengthLong();
                    if (length < 0 || length > policy.requestMaxBytes())
                        throw new BusinessException(ErrorCode.INQUIRY_REQUEST_TOO_LARGE, "사진을 합한 크기가 한도를 넘습니다. 사진을 줄이거나 나눠 올려 주세요.");
                }
                return true;
            }
        });
    }
}
