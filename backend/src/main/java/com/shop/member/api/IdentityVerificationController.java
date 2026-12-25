package com.shop.member.api;

import com.shop.member.MemberPolicy;
import com.shop.member.service.IdentityVerificationService;
import com.shop.member.service.IdentityTicket;
import com.shop.member.service.JoinTicketCodec;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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

    /** 비회원 문의를 여는 본인인증의 결과. 문의 API에만 보낸다 */
    public static final String GUEST_COOKIE = "SHOP_GIDV", GUEST_PATH = "/api/inquiries/guest";

    private final IdentityVerificationService service;
    private final JoinTicketCodec codec;
    private final MemberPolicy props;

    public IdentityVerificationController(IdentityVerificationService service, JoinTicketCodec codec, MemberPolicy props) {
        this.service = service;
        this.codec = codec;
        this.props = props;
    }

    public record StartRequest(@Pattern(regexp = "MOBILE_PHONE|SIMPLE_AUTHENTICATION") String method,
                               @Pattern(regexp = "JOIN|FIND_EMAIL|RESET_PASSWORD|UNLOCK_LOGIN|UPDATE_IDENTITY_INFO|GUEST_INQUIRY_RECOVERY|PRIVACY_REQUEST") String purpose) {}

    public record StartResponse(String transactionNo) {}

    /** 목적을 주지 않으면 가입. 본인 정보 변경은 회원 토큰이 있어야 하고 시작 때 회원 ID를 행에 채운다 (구현 IM-368 A·IM-377 A). */
    @PostMapping
    public StartResponse start(@Valid @RequestBody StartRequest body, HttpServletRequest req, @AuthenticationPrincipal Jwt jwt) {
        String purpose = body.purpose() == null ? IdentityVerificationService.JOIN : body.purpose();
        Long memberId = IdentityVerificationService.UPDATE_IDENTITY_INFO.equals(purpose) && jwt != null ? Long.valueOf(jwt.getSubject()) : null;
        return new StartResponse(service.start(body.method() == null ? "MOBILE_PHONE" : body.method(), purpose, memberId, req.getRemoteAddr()));
    }

    /** 가입이면 가입 진행 쿠키 SHOP_JOIN, 그 밖의 목적은 SHOP_IDV (수명 = 결과 유효 시간) */
    @PostMapping("/{transactionNo}/complete")
    public ResponseEntity<Void> complete(@PathVariable String transactionNo) {
        IdentityTicket t = service.complete(transactionNo);
        ResponseCookie c = IdentityVerificationService.JOIN.equals(t.purposeCd())
                ? AuthCookies.set(AuthCookies.JOIN, AuthCookies.JOIN_PATH, codec.encode(t.result()), props.identityResultValidity())
                : IdentityVerificationService.GUEST_INQUIRY_RECOVERY.equals(t.purposeCd()) || IdentityVerificationService.PRIVACY_REQUEST.equals(t.purposeCd())
                ? AuthCookies.set(GUEST_COOKIE, GUEST_PATH, codec.encode(t), props.identityResultValidity())
                : AuthCookies.set(AuthCookies.IDV, AuthCookies.IDV_PATH, codec.encode(t), props.identityResultValidity());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, c.toString()).build();
    }
}
