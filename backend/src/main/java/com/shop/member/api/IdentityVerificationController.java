package com.shop.member.api;

import com.shop.member.MemberProperties;
import com.shop.member.service.IdentityVerificationService;
import com.shop.member.service.JoinTicket;
import com.shop.member.service.JoinTicketCodec;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 가입 본인인증. ① 시작: 업체 거래번호를 받아 화면이 업체 인증창을 연다. ② 완료: 업체 결과를 조회해 기록하고,
 * 성공이면 가입 진행 쿠키를 준다(행 ID를 화면 값으로 주고받지 않음, C-183). 실제 업체가 붙으면 ②는 업체 결과 수신 경로가 된다.
 */
@RestController
@RequestMapping("/api/members/identity-verifications")
public class IdentityVerificationController {

    private final IdentityVerificationService service;
    private final JoinTicketCodec codec;
    private final MemberProperties props;

    public IdentityVerificationController(IdentityVerificationService service, JoinTicketCodec codec, MemberProperties props) {
        this.service = service;
        this.codec = codec;
        this.props = props;
    }

    public record StartRequest(@Pattern(regexp = "MOBILE_PHONE|SIMPLE_AUTHENTICATION") String method) {}

    public record StartResponse(String transactionNo) {}

    @PostMapping
    public StartResponse start(@Valid @RequestBody StartRequest body, HttpServletRequest req) {
        return new StartResponse(service.start(body.method() == null ? "MOBILE_PHONE" : body.method(), req.getRemoteAddr()));
    }

    @PostMapping("/{transactionNo}/complete")
    public ResponseEntity<Void> complete(@PathVariable String transactionNo) {
        JoinTicket t = service.complete(transactionNo);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE,
                AuthCookies.set(AuthCookies.JOIN, AuthCookies.JOIN_PATH, codec.encode(t), props.identityResultValidity()).toString()).build();
    }
}
