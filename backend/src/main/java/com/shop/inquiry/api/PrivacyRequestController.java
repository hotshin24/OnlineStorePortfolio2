package com.shop.inquiry.api;

import com.shop.common.web.SalesChannel;
import com.shop.inquiry.service.LegalRequestService;
import com.shop.inquiry.service.LegalRequestService.Input;
import com.shop.inquiry.service.LegalRequestService.Received;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** 개인정보 요구(열람·정정·삭제·처리정지·동의 철회)와 권리침해 요청의 접수 (CL-222 A). 화면에서는 접수까지만 되고 확인과 결과는 사람이 정한다 */
@RestController
@RequestMapping("/api/privacy-requests")
public class PrivacyRequestController {

    private final LegalRequestService requests;

    public PrivacyRequestController(LegalRequestService requests) {
        this.requests = requests;
    }

    /** 회원이면 토큰으로, 비회원이면 확인한 휴대폰 번호로 받는다. dueDate까지 답한다 */
    @PostMapping
    public ResponseEntity<Received> submit(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestBody Input body,
                                           @CookieValue(value = GuestInquiryController.CODE_COOKIE, required = false) String cookie, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(requests.submit(jwt == null ? null : MemberInquiryController.id(jwt), body, channel, cookie, req.getRemoteAddr()));
    }
}
