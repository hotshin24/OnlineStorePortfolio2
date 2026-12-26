package com.shop.member.eligibility;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

/** 임직원 인증 (C-332 A~C-336 A). 회사 이메일을 받을 수 있는지만 확인한다 */
@RestController
@RequestMapping("/api/members/me/employee")
public class MeEmployeeController {

    public record CodeRequest(String email) {}
    /** @param termsVer 화면이 보여 준 본인 사용·재판매 제한 글의 버전 */
    public record VerifyRequest(String code, boolean agreed, String termsVer) {}

    private final EmployeeService service;

    public MeEmployeeController(EmployeeService service) { this.service = service; }

    @GetMapping
    public EmployeeService.View view(@AuthenticationPrincipal Jwt jwt) { return service.view(id(jwt)); }

    @PostMapping("/verification-code")
    public ResponseEntity<Void> code(@AuthenticationPrincipal Jwt jwt, @RequestBody CodeRequest b) {
        service.requestCode(id(jwt), b.email());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/verification")
    public EmployeeService.View verify(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @AuthenticationPrincipal Jwt jwt, HttpServletRequest req, @RequestBody VerifyRequest b) {
        switch (service.verify(id(jwt), b.code(), b.agreed(), b.termsVer(), channel.name(), req.getRemoteAddr())) {
            case INVALID -> throw new BusinessException(ErrorCode.EMPLOYEE_CODE_INVALID, "That code isn't right.");
            case EXPIRED -> throw new BusinessException(ErrorCode.EMPLOYEE_CODE_EXPIRED, "This code has expired. Please request a new one.");
            case VERIFIED -> { }
        }
        return service.view(id(jwt));
    }

    private static long id(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
